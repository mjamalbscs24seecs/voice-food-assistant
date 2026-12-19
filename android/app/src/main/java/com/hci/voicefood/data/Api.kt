package com.hci.voicefood.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(message: String) : IOException(message)

/** Talks to the Node.js backend. All prices and totals come from the backend. */
class Api(baseUrl: String) {
    /** Server address, e.g. http://192.168.1.5:3000/. Can be changed from Settings. */
    @Volatile var baseUrl: String = baseUrl
    private val base get() = baseUrl.trim().trimEnd('/') + "/api"
    private val json = "application/json".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private suspend fun call(method: String, path: String, body: JSONObject? = null): String =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(base + path)
            when (method) {
                "GET" -> builder.get()
                "DELETE" -> builder.delete()
                else -> builder.method(method, (body ?: JSONObject()).toString().toRequestBody(json))
            }
            client.newCall(builder.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    throw ApiException(if (msg.isNullOrBlank()) "Server error ${res.code}" else msg)
                }
                text
            }
        }

    suspend fun restaurants(lat: Double?, lng: Double?): List<RestaurantSummary> {
        val q = if (lat != null && lng != null) "?lat=$lat&lng=$lng" else ""
        return JSONArray(call("GET", "/restaurants$q")).mapObjects {
            RestaurantSummary(
                id = it.getString("_id"),
                name = it.optString("name"),
                cuisine = it.optString("cuisine"),
                area = it.optString("area"),
                rating = it.optDouble("rating", 0.0),
                ratingCount = it.optInt("ratingCount"),
                distanceKm = it.optDouble("distanceKm", 0.0),
                etaMinutes = it.optInt("etaMinutes"),
                deliveryFee = it.optInt("deliveryFee"),
                discountText = it.str("discountText"),
                itemCount = it.optInt("itemCount"),
            )
        }
    }

    suspend fun restaurant(id: String): Restaurant {
        val o = JSONObject(call("GET", "/restaurants/$id"))
        return Restaurant(
            id = o.getString("_id"),
            name = o.optString("name"),
            cuisine = o.optString("cuisine"),
            area = o.optString("area"),
            rating = o.optDouble("rating", 0.0),
            ratingCount = o.optInt("ratingCount"),
            deliveryFee = o.optInt("deliveryFee"),
            discounts = o.optJSONArray("discounts").mapObjects { it.optString("text") },
            items = o.optJSONArray("items").mapObjects {
                MenuItem(
                    id = it.getString("_id"),
                    name = it.optString("name"),
                    price = it.optInt("price"),
                    category = it.optString("category"),
                    available = it.optBoolean("available", true),
                )
            },
        )
    }

    suspend fun interpret(
        restaurantId: String?,
        transcript: String,
        cart: List<CartLine>,
        lastItemId: String?,
        pending: Clarification?,
        location: Pair<Double, Double>?,
        results: List<SearchOption>,
        selected: SearchOption?,
    ): AssistantResult {
        val body = JSONObject()
            .put("restaurantId", restaurantId ?: JSONObject.NULL)
            .put("transcript", transcript)
            .put("cart", cartToJson(cart))
            .put("lastItemId", lastItemId ?: JSONObject.NULL)
            .put("pending", pending?.raw ?: JSONObject.NULL)
            .put("location", location?.let { JSONObject().put("lat", it.first).put("lng", it.second) } ?: JSONObject.NULL)
            .put("results", JSONArray().apply { results.forEach { put(optionRef(it)) } })
            .put("selected", selected?.let { optionRef(it) } ?: JSONObject.NULL)
        return parseAssistantResult(JSONObject(call("POST", "/voice/interpret", body)))
    }

    suspend fun applyActions(restaurantId: String, cart: List<CartLine>, actions: List<CartAction>): AssistantResult {
        val arr = JSONArray()
        actions.forEach {
            arr.put(
                JSONObject().put("type", it.type).put("itemId", it.itemId).put("itemText", "")
                    .put("quantity", it.quantity ?: JSONObject.NULL)
            )
        }
        val body = JSONObject().put("restaurantId", restaurantId).put("cart", cartToJson(cart)).put("actions", arr)
        return parseAssistantResult(JSONObject(call("POST", "/cart/apply", body)))
    }

    suspend fun quote(restaurantId: String, cart: List<CartLine>): Pair<List<CartLine>, Totals> {
        val body = JSONObject().put("restaurantId", restaurantId).put("cart", cartToJson(cart))
        val o = JSONObject(call("POST", "/cart/quote", body))
        return parseCartLines(o.optJSONArray("cart")) to parseTotals(o.optJSONObject("totals"))
    }

    /** Only called after the user explicitly confirms on the review screen. */
    suspend fun placeOrder(
        restaurantId: String,
        cart: List<CartLine>,
        deviceId: String,
        inputMode: String,
        address: DeliveryAddress?,
    ): Order {
        val body = JSONObject()
            .put("restaurantId", restaurantId)
            .put(
                "deliveryAddress",
                address?.let {
                    JSONObject().put("label", it.label).put("text", it.text).put("lat", it.lat).put("lng", it.lng)
                } ?: JSONObject.NULL,
            )
            .put("cart", cartToJson(cart))
            .put("confirmed", true)
            .put("deviceId", deviceId)
            .put("inputMode", inputMode)
        return parseOrder(JSONObject(call("POST", "/orders", body)))
    }

    suspend fun orders(deviceId: String): List<Order> =
        JSONArray(call("GET", "/orders?deviceId=$deviceId")).mapObjects { parseOrder(it) }

    suspend fun deleteOrders(deviceId: String): Int =
        JSONObject(call("DELETE", "/orders?deviceId=$deviceId")).optInt("deleted")

    suspend fun logStudyEvent(participantId: String, condition: String, taskId: String?, type: String, data: JSONObject) {
        val body = JSONObject()
            .put("participantId", participantId)
            .put("condition", condition)
            .put("taskId", taskId ?: JSONObject.NULL)
            .put("type", type)
            .put("data", data)
        call("POST", "/study/events", body)
    }

    private fun parseOrder(o: JSONObject) = Order(
        id = o.optString("_id"),
        restaurantName = o.optString("restaurantName"),
        lines = o.optJSONArray("lines").mapObjects { OrderLine(it.optString("name"), it.optInt("quantity"), it.optInt("lineTotal")) },
        total = o.optInt("total"),
        discount = o.optInt("discount"),
        createdAt = o.optString("createdAt"),
        inputMode = o.optString("inputMode"),
        addressText = o.optJSONObject("deliveryAddress")?.let { a ->
            listOf(a.optString("label"), a.optString("text")).filter { it.isNotBlank() }.joinToString(": ")
        },
        etaMinutes = o.optInt("etaMinutes"),
    )

    /** Screen agent: send the goal, steps so far and the current screen; get ONE next action back. */
    suspend fun agentStep(body: JSONObject): JSONObject = JSONObject(call("POST", "/agent/step", body))
}
