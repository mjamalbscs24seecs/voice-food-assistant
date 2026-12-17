package com.hci.voicefood.data

import org.json.JSONArray
import org.json.JSONObject

data class RestaurantSummary(
    val id: String,
    val name: String,
    val cuisine: String,
    val area: String,
    val rating: Double,
    val ratingCount: Int,
    val distanceKm: Double,
    val etaMinutes: Int,
    val deliveryFee: Int,
    val discountText: String?,
    val itemCount: Int,
)

/** One search result: an item at a vendor near the user. */
data class SearchOption(
    val restaurantId: String,
    val restaurantName: String,
    val area: String,
    val itemId: String,
    val itemName: String,
    val size: String,
    val price: Int,
    val rating: Double,
    val ratingCount: Int,
    val distanceKm: Double,
    val etaMinutes: Int,
    val deliveryFee: Int,
    val discountText: String?,
)

/** Where the order goes. Saved as "Home" in Settings. */
data class DeliveryAddress(val label: String, val text: String, val lat: Double, val lng: Double)

data class MenuItem(
    val id: String,
    val name: String,
    val price: Int,
    val category: String,
    val available: Boolean,
)

data class Restaurant(
    val id: String,
    val name: String,
    val cuisine: String,
    val area: String,
    val rating: Double,
    val ratingCount: Int,
    val deliveryFee: Int,
    val discounts: List<String>,
    val items: List<MenuItem>,
)

data class CartLine(
    val itemId: String,
    val name: String,
    val unitPrice: Int,
    val quantity: Int,
    val lineTotal: Int,
)

data class Totals(
    val subtotal: Int,
    val deliveryFee: Int,
    val total: Int,
    val discount: Int = 0,
    val discountText: String? = null,
) {
    companion object {
        val EMPTY = Totals(0, 0, 0)
    }
}

/** One change the backend made to the cart; used for feedback and the fly-to-cart animation. */
data class CartChange(val type: String, val itemId: String, val name: String, val from: Int, val to: Int)

data class Candidate(val itemId: String, val name: String, val price: Int, val available: Boolean)

/** A question the assistant asked ("Which burger?"), kept so the next answer can resolve it. */
data class Clarification(
    val question: String,
    val actionType: String,
    val quantity: Int?,
    val candidates: List<Candidate>,
    val raw: JSONObject,
)

/** An action sent to the backend from touch controls or clarification taps. */
data class CartAction(val type: String, val itemId: String, val quantity: Int?)

data class AssistantResult(
    val intent: String,
    val cart: List<CartLine>,
    val totals: Totals,
    val changes: List<CartChange>,
    val clarification: Clarification?,
    val problems: List<String>,
    val reply: String,
    val lastItemId: String?,
    val source: String?,
    val language: String?,
    val latencyMs: Long,
    val restaurantId: String?,
    val searchResults: List<SearchOption>?,
    val selected: SearchOption?,
    /** An app command to carry out on the phone, e.g. {"type":"navigate","target":"cart"}. */
    val command: JSONObject?,
)

data class OrderLine(val name: String, val quantity: Int, val lineTotal: Int)

data class Order(
    val id: String,
    val restaurantName: String,
    val lines: List<OrderLine>,
    val total: Int,
    val discount: Int,
    val createdAt: String,
    val inputMode: String,
    val addressText: String?,
    val etaMinutes: Int,
)

// ---------- JSON helpers ----------

internal fun JSONObject.str(key: String): String? = if (!has(key) || isNull(key)) null else optString(key)

internal inline fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    return (0 until length()).map { f(getJSONObject(it)) }
}

internal fun parseCartLines(arr: JSONArray?): List<CartLine> = arr.mapObjects {
    CartLine(
        itemId = it.getString("itemId"),
        name = it.optString("name"),
        unitPrice = it.optInt("unitPrice"),
        quantity = it.optInt("quantity"),
        lineTotal = it.optInt("lineTotal"),
    )
}

internal fun parseTotals(o: JSONObject?): Totals =
    if (o == null) Totals.EMPTY else Totals(
        subtotal = o.optInt("subtotal"),
        deliveryFee = o.optInt("deliveryFee"),
        total = o.optInt("total"),
        discount = o.optInt("discount"),
        discountText = o.str("discountText"),
    )

internal fun parseOption(o: JSONObject) = SearchOption(
    restaurantId = o.getString("restaurantId"),
    restaurantName = o.optString("restaurantName"),
    area = o.optString("area"),
    itemId = o.getString("itemId"),
    itemName = o.optString("itemName"),
    size = o.optString("size", "regular"),
    price = o.optInt("price"),
    rating = o.optDouble("rating", 0.0),
    ratingCount = o.optInt("ratingCount"),
    distanceKm = o.optDouble("distanceKm", 0.0),
    etaMinutes = o.optInt("etaMinutes"),
    deliveryFee = o.optInt("deliveryFee"),
    discountText = o.str("discountText"),
)

internal fun optionRef(o: SearchOption): JSONObject =
    JSONObject().put("restaurantId", o.restaurantId).put("itemId", o.itemId)

internal fun parseClarification(o: JSONObject?): Clarification? {
    if (o == null) return null
    val action = o.optJSONObject("action") ?: JSONObject()
    return Clarification(
        question = o.optString("question"),
        actionType = action.optString("type", "add"),
        quantity = if (action.has("quantity") && !action.isNull("quantity")) action.optInt("quantity") else null,
        candidates = o.optJSONArray("candidates").mapObjects {
            Candidate(it.getString("itemId"), it.optString("name"), it.optInt("price"), it.optBoolean("available", true))
        },
        raw = o,
    )
}

internal fun parseAssistantResult(o: JSONObject): AssistantResult = AssistantResult(
    intent = o.optString("intent", "modify_cart"),
    cart = parseCartLines(o.optJSONArray("cart")),
    totals = parseTotals(o.optJSONObject("totals")),
    changes = o.optJSONArray("changes").mapObjects {
        CartChange(it.optString("type"), it.optString("itemId"), it.optString("name"), it.optInt("from"), it.optInt("to"))
    },
    clarification = if (o.isNull("clarification")) null else parseClarification(o.optJSONObject("clarification")),
    problems = o.optJSONArray("problems")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
    reply = o.optString("reply"),
    lastItemId = o.str("lastItemId"),
    source = o.str("source"),
    language = o.str("language"),
    latencyMs = o.optLong("latencyMs"),
    restaurantId = o.str("restaurantId"),
    searchResults = if (o.has("searchResults")) o.optJSONArray("searchResults").mapObjects { parseOption(it) } else null,
    selected = o.optJSONObject("selected")?.let { parseOption(it) },
    command = o.optJSONObject("command"),
)

internal fun cartToJson(cart: List<CartLine>): JSONArray = JSONArray().apply {
    cart.forEach { put(JSONObject().put("itemId", it.itemId).put("quantity", it.quantity)) }
}
