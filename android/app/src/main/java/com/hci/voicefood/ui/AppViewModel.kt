package com.hci.voicefood.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hci.voicefood.BuildConfig
import com.hci.voicefood.data.Api
import com.hci.voicefood.data.AssistantResult
import com.hci.voicefood.data.CartAction
import com.hci.voicefood.data.CartLine
import com.hci.voicefood.data.Candidate
import com.hci.voicefood.data.Clarification
import com.hci.voicefood.data.MenuItem
import com.hci.voicefood.data.Order
import com.hci.voicefood.data.Prefs
import com.hci.voicefood.data.Restaurant
import com.hci.voicefood.data.DeliveryAddress
import com.hci.voicefood.data.SearchOption
import com.hci.voicefood.location.LocationHelper
import com.hci.voicefood.data.RestaurantSummary
import com.hci.voicefood.data.Totals
import com.hci.voicefood.speech.Speaker
import com.hci.voicefood.speech.SpeechController
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

enum class Screen { Restaurants, Menu, Review, Confirmed, Orders, Settings }

/** The labelled states shown to the user (visibility of system status). */
enum class AssistantState(val label: String) {
    Ready("Ready"),
    Listening("Listening…"),
    Processing("Processing…"),
}

/** Emitted when an item is added, so the UI can play the fly-to-cart animation. */
data class AddedEvent(val itemId: String, val name: String, val count: Int, val fromVoice: Boolean)

/** Metrics for one usability-study task. */
data class StudyTask(
    val taskId: String,
    val startedAt: Long,
    var taps: Int = 0,
    var voiceCommands: Int = 0,
    var corrections: Int = 0,
    var recognitionFailures: Int = 0,
    var interpretationFailures: Int = 0,
)

private data class Snapshot(val cart: List<CartLine>, val totals: Totals)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    private val api = Api(prefs.serverUrl.ifBlank { BuildConfig.BACKEND_URL })
    val speech = SpeechController(app)
    private val speaker = Speaker(app).also { it.rate = prefs.speechRate }
    private val locationHelper = LocationHelper(app)

    // ---- Navigation and data ----
    var screen by mutableStateOf(Screen.Restaurants)
        private set
    var restaurants by mutableStateOf<List<RestaurantSummary>>(emptyList())
        private set
    var restaurant by mutableStateOf<Restaurant?>(null)
        private set
    var cart by mutableStateOf<List<CartLine>>(emptyList())
        private set
    var totals by mutableStateOf(Totals.EMPTY)
        private set
    var orders by mutableStateOf<List<Order>>(emptyList())
        private set
    var lastOrder by mutableStateOf<Order?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    // ---- Location and voice search ----
    /** Phone location (lat, lng), or null until known. The backend falls back to NUST H-12. */
    var location by mutableStateOf<Pair<Double, Double>?>(null)
        private set
    var locationNote by mutableStateOf("Finding your location…")
        private set
    var searchResults by mutableStateOf<List<SearchOption>>(emptyList())
        private set
    var searchTitle by mutableStateOf("")
        private set
    var selectedOption by mutableStateOf<SearchOption?>(null)
        private set
    var home by mutableStateOf(prefs.home)
        private set

    /** Set by MainActivity: returns true if it had to ask for the location permission. */
    var needsLocationPermission: (() -> Boolean)? = null

    // ---- Assistant ----
    var assistant by mutableStateOf(AssistantState.Ready)
        private set
    var transcript by mutableStateOf("")
        private set
    var reply by mutableStateOf("")
        private set
    var clarification by mutableStateOf<Clarification?>(null)
        private set
    var showConsent by mutableStateOf(false)
    var consecutiveFailures by mutableIntStateOf(0)
        private set
    private var lastItemId: String? = null
    private val history = ArrayDeque<Snapshot>()
    private var usedVoiceThisOrder = false
    private var usedTouchThisOrder = false

    private val _added = MutableSharedFlow<AddedEvent>(extraBufferCapacity = 16)
    val added: SharedFlow<AddedEvent> = _added

    // ---- Settings (mirrored in Compose state so the UI updates) ----
    var reduceMotion by mutableStateOf(prefs.reduceMotion)
        private set
    var speakReplies by mutableStateOf(prefs.speakReplies)
        private set
    var largeText by mutableStateOf(prefs.largeText)
        private set
    var speechRate by mutableStateOf(prefs.speechRate)
        private set
    var recognitionLanguage by mutableStateOf(prefs.recognitionLanguage)
        private set

    var serverUrl by mutableStateOf(api.baseUrl)
        private set

    // ---- Usability study ----
    var participantId by mutableStateOf(prefs.participantId)
        private set
    var studyCondition by mutableStateOf(prefs.studyCondition)
        private set
    var studyTask by mutableStateOf<StudyTask?>(null)
        private set
    var pendingRatingFor by mutableStateOf<String?>(null)
        private set
    val studyEnabled get() = participantId.isNotBlank()

    init {
        loadRestaurants()
        reply = "Tap the microphone and say, for example: tell me the good burgers in my area."
    }

    // ===================== Navigation =====================

    fun loadRestaurants() = launchSafely {
        try {
            restaurants = api.restaurants(location?.first, location?.second)
        } catch (e: java.io.IOException) {
            if (e is com.hci.voicefood.data.ApiException) throw e
            // Server not reachable (e.g. the built-in emulator address on a real phone):
            // look for the backend on this Wi-Fi network once, then retry.
            serverSearchLock.withLock {
                if (!autoSearchDone) { autoSearchDone = true; searchForServer() }
            }
            try {
                restaurants = api.restaurants(location?.first, location?.second)
            } catch (e2: java.io.IOException) {
                if (e2 is com.hci.voicefood.data.ApiException) throw e2
                throw java.io.IOException(cantReach())
            }
        }
    }

    // ===================== Finding the backend on the Wi-Fi =====================

    private var autoSearchDone = false
    private val serverSearchLock = Mutex()
    var searchingServer by mutableStateOf(false)
        private set

    private fun cantReach() =
        "Can't reach the server at ${api.baseUrl}. Start the backend on your laptop, put the phone on the same " +
            "Wi-Fi, then tap Find server in Settings (or type the laptop's address there)."

    /** Settings button: scan the Wi-Fi for the backend and connect to it. */
    fun findServerNow() = launchSafely {
        if (searchForServer() == null) throw java.io.IOException(cantReach())
        restaurants = api.restaurants(location?.first, location?.second)
    }

    /** Tries port 3000 on every address of the phone's local networks. Returns the URL it saved, or null. */
    private suspend fun searchForServer(): String? {
        searchingServer = true
        locationNote = "Looking for the server on your Wi-Fi..."
        try {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val prefixes = java.net.NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<java.net.Inet4Address>()
                    .filter { it.isSiteLocalAddress }
                    .map { it.hostAddress!!.substringBeforeLast('.') }
                    .distinct()
                val candidates = prefixes.flatMap { p -> (1..254).map { "$p.$it" } }
                var hit: String? = null
                for (batch in candidates.chunked(64)) {
                    val results = kotlinx.coroutines.coroutineScope {
                        batch.map { ip -> async { if (isBackend(ip)) ip else null } }.map { it.await() }
                    }
                    hit = results.firstOrNull { it != null }
                    if (hit != null) break
                }
                hit
            } ?: return null
            updateServerUrl("http://$found:3000/", reload = false)
            return serverUrl
        } finally {
            searchingServer = false
            locationNote = if (location != null) "Using your current location" else ""
        }
    }

    private fun isBackend(ip: String): Boolean = runCatching {
        val c = java.net.URL("http://$ip:3000/api/health").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 700
        c.readTimeout = 1200
        try {
            c.responseCode == 200 && c.inputStream.bufferedReader().readText().contains("\"ok\":true")
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    // ===================== Location =====================

    /** Called once the screen is shown, and again after the permission answer. */
    fun refreshLocation() {
        if (needsLocationPermission?.invoke() == true) return
        viewModelScope.launch {
            val loc = runCatching { locationHelper.current() }.getOrNull()
            if (loc != null) {
                location = loc.latitude to loc.longitude
                locationNote = "Using your current location"
                loadRestaurants()
            } else {
                locationNote = "Location unavailable, showing places near NUST H-12"
            }
        }
    }

    fun onLocationPermissionDenied() {
        locationNote = "Location off, showing places near NUST H-12"
    }

    /** Saves the current location (plus optional house details) as the Home delivery address. */
    fun saveCurrentLocationAsHome(details: String) {
        val loc = location
        if (loc == null) {
            say("I don't know your location yet. Turn on location and try again.")
            refreshLocation()
            return
        }
        viewModelScope.launch {
            val street = locationHelper.addressFor(loc.first, loc.second)
            val text = listOf(details.trim(), street ?: "").filter { it.isNotBlank() }.joinToString(", ")
                .ifBlank { "Pinned location %.4f, %.4f".format(loc.first, loc.second) }
            val addr = DeliveryAddress("Home", text, loc.first, loc.second)
            prefs.home = addr
            home = addr
            say("Home address saved: $text")
        }
    }

    fun clearHome() {
        prefs.home = null
        home = null
    }

    /** Home if saved, otherwise the current location, otherwise null. */
    private fun deliveryAddress(): DeliveryAddress? =
        home ?: location?.let { DeliveryAddress("Current location", "Your current location", it.first, it.second) }

    fun deliveryAddressText(): String = deliveryAddress()?.let { "${it.label}: ${it.text}" }
        ?: "No address yet. Save your home in Settings."

    // ===================== Voice search =====================

    /** Tapping a search result does the same as saying "select the second one". */
    fun selectOption(o: SearchOption) = launchSafely {
        openRestaurantForSelection(o, cartFromServer = null, totalsFromServer = null)
        say(
            "Selected ${o.itemName} from ${o.restaurantName}, ${o.price} rupees, about ${o.etaMinutes} minutes, rated ${o.rating} stars. " +
                (o.discountText?.let { "Discount: $it. " } ?: "No discount right now. ") + "Say add to cart to order it.",
        )
    }

    private suspend fun openRestaurantForSelection(o: SearchOption, cartFromServer: List<CartLine>?, totalsFromServer: Totals?) {
        selectedOption = o
        if (restaurant?.id != o.restaurantId) {
            restaurant = api.restaurant(o.restaurantId)
            cart = cartFromServer ?: emptyList()
            totals = totalsFromServer ?: Totals.EMPTY
            history.clear()
            clarification = null
        }
        lastItemId = o.itemId
        screen = Screen.Menu
    }

    fun openRestaurant(id: String) = launchSafely {
        val r = api.restaurant(id)
        if (restaurant?.id != r.id) {
            cart = emptyList()
            totals = Totals.EMPTY
            history.clear()
            clarification = null
            lastItemId = null
            usedTouchThisOrder = false
            usedVoiceThisOrder = false
            if (selectedOption?.restaurantId != r.id) selectedOption = null
        }
        restaurant = r
        reply = "Tap the microphone and say what you'd like, or use the plus buttons."
        transcript = ""
        screen = Screen.Menu
    }

    fun go(to: Screen) {
        if (to == Screen.Orders) refreshOrders()
        screen = to
    }

    fun back() {
        speech.cancel()
        assistant = AssistantState.Ready
        screen = when (screen) {
            Screen.Menu -> Screen.Restaurants
            Screen.Review -> Screen.Menu
            Screen.Confirmed -> Screen.Restaurants
            Screen.Orders, Screen.Settings -> if (restaurant != null) Screen.Menu else Screen.Restaurants
            Screen.Restaurants -> Screen.Restaurants
        }
    }

    fun clearError() {
        error = null
    }

    // ===================== Voice =====================

    // Conversation mode: after each spoken reply the mic opens again by itself,
    // until the user says "stop"/"bas", stays silent twice, or taps the mic.
    var handsFree by mutableStateOf(prefs.handsFree)
        private set
    private var conversation = false
    private var silentTries = 0

    fun updateHandsFree(v: Boolean) { handsFree = v; prefs.handsFree = v; if (!v) conversation = false }

    fun onMicPressed() {
        if (!prefs.micConsent) {
            showConsent = true
            return
        }
        when (assistant) {
            AssistantState.Listening -> {
                if (conversation) {
                    conversation = false
                    speech.cancel()
                    assistant = AssistantState.Ready
                    reply = "Stopped listening. Tap the microphone when you need me."
                } else speech.stop()
            }
            AssistantState.Processing -> Unit
            AssistantState.Ready -> {
                conversation = handsFree
                silentTries = 0
                startListening()
            }
        }
    }

    private fun listenAgainIfTalking() {
        if (conversation && handsFree && assistant == AssistantState.Ready && !showConsent) startListening()
    }

    private val stopWords = setOf("stop", "cancel", "bas", "ruk jao", "band karo", "that's all", "thats all",
        "thank you", "thanks", "shukriya", "kuch nahi", "nothing")

    private val otherApps = Regex("\\b(food ?panda|cheetay|kfc app|mcdonald'?s app|careem|daraz)\\b", RegexOption.IGNORE_CASE)

    fun onConsentAnswered(agreed: Boolean) {
        showConsent = false
        if (agreed) {
            prefs.micConsent = true
            startListening()
        }
    }

    /** Called by the Activity when the RECORD_AUDIO permission is missing or denied. */
    fun onMicPermissionDenied() {
        say("Microphone permission was not given. You can still order with the buttons.")
    }

    var needsMicPermission: (() -> Boolean)? = null

    private fun startListening() {
        if (needsMicPermission?.invoke() == true) return
        if (!speech.isAvailable()) {
            say("Speech recognition is not available on this device. Please use the buttons.")
            return
        }
        speaker.stop() // don't let the recognizer hear our own voice
        assistant = AssistantState.Listening
        speech.start(
            languageTag = recognitionLanguage,
            onReady = { assistant = AssistantState.Listening },
            onResult = { text -> onTranscript(text) },
            onError = { code, message ->
                assistant = AssistantState.Ready
                val silence = code == android.speech.SpeechRecognizer.ERROR_NO_MATCH ||
                    code == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (conversation && silence && silentTries < 1) {
                    silentTries++
                    viewModelScope.launch { kotlinx.coroutines.delay(300); listenAgainIfTalking() }
                    return@start
                }
                if (conversation && silence) {
                    conversation = false
                    reply = "I'll stop listening now. Tap the microphone when you need me."
                    return@start
                }
                conversation = false
                studyTask?.let { it.recognitionFailures++ }
                logStudy("recognition_failure", JSONObject().put("errorCode", code))
                registerFailure(message)
            },
        )
    }

    /** Also used by the "type instead" text box, which helps testing on an emulator. */
    fun onTranscript(text: String) {
        silentTries = 0
        val spoken = text.trim().lowercase().trimEnd('.', '!')
        if (conversation && spoken in stopWords) {
            conversation = false
            transcript = text
            say("Okay. Tap the microphone when you need me.")
            return
        }
        // Requests about another app (e.g. Foodpanda) go to the screen agent.
        if (otherApps.containsMatchIn(text)) {
            transcript = text
            val agent = com.hci.voicefood.agent.AgentService.instance
            if (agent != null) {
                conversation = false
                reply = "Okay, doing that in the other app. The red bubble will keep you posted."
                agent.startGoal(text)
            } else {
                conversation = false
                say("To do that in Foodpanda, turn on the voice agent in Settings first.")
            }
            return
        }
        val r = restaurant
        transcript = text
        assistant = AssistantState.Processing
        usedVoiceThisOrder = true
        studyTask?.let { it.voiceCommands++ }
        val pending = clarification
        viewModelScope.launch {
            try {
                val result = api.interpret(r?.id, text, cart, lastItemId, pending, location, searchResults, selectedOption)
                handleResult(result, fromVoice = true)
                logStudy(
                    "voice_command",
                    JSONObject()
                        .put("transcript", text)
                        .put("intent", result.intent)
                        .put("source", result.source ?: "")
                        .put("language", result.language ?: "")
                        .put("changes", result.changes.size)
                        .put("clarification", result.clarification != null)
                        .put("problems", result.problems.size)
                        .put("latencyMs", result.latencyMs),
                )
            } catch (e: Exception) {
                say("I can't reach the server right now. Please check the connection, or use the buttons.")
                error = e.message
            } finally {
                assistant = AssistantState.Ready
            }
        }
    }

    private suspend fun handleResult(result: AssistantResult, fromVoice: Boolean) {
        when (result.intent) {
            "search" -> {
                searchResults = result.searchResults ?: emptyList()
                searchTitle = transcript
                selectedOption = null
                if (screen != Screen.Restaurants) screen = Screen.Restaurants
            }
            "select" -> {
                val o = result.selected
                if (o != null) openRestaurantForSelection(o, result.cart, result.totals)
            }
            "ask_info", "needs_restaurant", "read_menu", "read_results", "help" -> Unit
            "navigate", "open_restaurant", "set_setting", "set_home", "repeat" -> {
                if (runCommand(result)) return
            }
            "modify_cart", "clear_cart" -> applyCartResult(result, fromVoice)
            "undo" -> {
                undo()
                return
            }
            "checkout" -> {
                clarification = null
                if (cart.isNotEmpty()) screen = Screen.Review
            }
            "confirm_order" -> {
                if (cart.isNotEmpty()) {
                    if (screen == Screen.Review) {
                        confirmOrder()
                        return
                    }
                    // Never place an order the user has not reviewed: show the summary first.
                    screen = Screen.Review
                    say(
                        "Here is your order. ${summaryText()} Delivering to ${deliveryAddressText()}. " +
                            "Say confirm, or tap Confirm order, to place it.",
                    )
                    return
                }
            }
            "cancel_order" -> {
                clarification = null
                if (screen == Screen.Review) screen = Screen.Menu
            }
            "unknown" -> {
                studyTask?.let { it.interpretationFailures++ }
                registerFailure(result.reply)
                return
            }
        }
        val failed = result.intent == "modify_cart" && result.changes.isEmpty() && result.clarification == null &&
            result.problems.isNotEmpty()
        if (failed) {
            studyTask?.let { it.interpretationFailures++ }
            registerFailure(result.reply)
        } else {
            consecutiveFailures = 0
            say(result.reply)
        }
    }

    /**
     * Carries out an app command the backend recognised ("go back", "open my cart", "speak slower"...).
     * Returns true when the command already gave its own spoken feedback.
     */
    private fun runCommand(result: AssistantResult): Boolean {
        val c = result.command ?: return false
        when (c.optString("type")) {
            "navigate" -> when (c.optString("target")) {
                "back" -> back()
                "home" -> go(Screen.Restaurants)
                "menu" -> if (restaurant != null) go(Screen.Menu) else {
                    say("Open a restaurant first, for example: open Burger Point.")
                    return true
                }
                "cart" -> {
                    openReview() // speaks the summary, or says the cart is empty
                    return true
                }
                "orders" -> go(Screen.Orders)
                "settings" -> go(Screen.Settings)
            }
            "open_restaurant" -> {
                val id = c.optString("restaurantId")
                if (id.isNotBlank()) openRestaurantQuietly(id)
            }
            "set_setting" -> {
                val value = c.optString("value")
                when (c.optString("name")) {
                    "speak_replies" -> updateSpeakReplies(value != "off")
                    "reduce_motion" -> updateReduceMotion(value != "off")
                    "large_text" -> updateLargeText(value != "off")
                    "speech_rate" -> updateSpeechRate(
                        when (value) {
                            "slower" -> (speechRate - 0.2f).coerceAtLeast(0.6f)
                            "faster" -> (speechRate + 0.2f).coerceAtMost(1.6f)
                            else -> 1.0f
                        },
                    )
                }
                if (c.optString("name") == "speak_replies" && value == "off") {
                    reply = result.reply // show it, but stay quiet
                    return true
                }
            }
            "set_home" -> {
                saveCurrentLocationAsHome("")
                return true // saveCurrentLocationAsHome speaks the saved address
            }
            "repeat" -> {
                repeatReply()
                return true
            }
        }
        return false
    }

    /** Opens a restaurant for a voice command without replacing the spoken reply. */
    private fun openRestaurantQuietly(id: String) = launchSafely {
        val r = api.restaurant(id)
        if (restaurant?.id != r.id) {
            cart = emptyList()
            totals = Totals.EMPTY
            history.clear()
            clarification = null
            lastItemId = null
            selectedOption = null
        }
        restaurant = r
        screen = Screen.Menu
    }

    private fun applyCartResult(result: AssistantResult, fromVoice: Boolean) {
        if (result.changes.isNotEmpty()) {
            pushHistory()
            cart = result.cart
            totals = result.totals
            result.changes.forEach { c ->
                if (c.to > c.from) _added.tryEmit(AddedEvent(c.itemId, c.name, c.to - c.from, fromVoice))
                if (c.to < c.from) studyTask?.let { it.corrections++ }
            }
        }
        clarification = result.clarification
        result.lastItemId?.let { lastItemId = it }
    }

    private fun registerFailure(message: String) {
        consecutiveFailures++
        // After repeated failures, offer a calm prompt and the touch alternative.
        val text = if (consecutiveFailures >= 2) {
            "$message No problem, you can also tap the plus buttons to add items."
        } else message
        say(text)
    }

    private fun say(text: String) {
        reply = text
        if (speakReplies) speaker.speak(text) { listenAgainIfTalking() }
        else viewModelScope.launch { kotlinx.coroutines.delay(700); listenAgainIfTalking() }
    }

    fun repeatReply() {
        speaker.speak(reply)
    }

    // ===================== Touch editing =====================

    fun addItem(item: MenuItem) = touchAction(CartAction("add", item.id, 1))
    fun increment(line: CartLine) = touchAction(CartAction("add", line.itemId, 1))
    fun decrement(line: CartLine) = touchAction(CartAction("remove", line.itemId, 1))
    fun removeLine(line: CartLine) = touchAction(CartAction("remove", line.itemId, null))

    fun chooseCandidate(c: Candidate) {
        val pending = clarification ?: return
        touchAction(CartAction(pending.actionType, c.itemId, pending.quantity), fromVoice = true)
    }

    fun dismissClarification() {
        clarification = null
        say("Okay, nothing changed.")
    }

    private fun touchAction(action: CartAction, fromVoice: Boolean = false) {
        val r = restaurant ?: return
        if (!fromVoice) usedTouchThisOrder = true
        launchSafely(showLoading = false) {
            val result = api.applyActions(r.id, cart, listOf(action))
            applyCartResult(result, fromVoice)
            if (result.changes.isEmpty() && result.reply.isNotBlank()) say(result.reply)
            else if (fromVoice) say(result.reply)
            else reply = result.reply // touch: show feedback without talking over the user
        }
    }

    // ===================== Undo / review / order =====================

    private fun pushHistory() {
        history.addLast(Snapshot(cart, totals))
        if (history.size > 30) history.removeFirst()
    }

    fun undo() {
        val prev = history.removeLastOrNull()
        if (prev == null) {
            say("There is nothing to undo.")
            return
        }
        cart = prev.cart
        totals = prev.totals
        clarification = null
        studyTask?.let { it.corrections++ }
        say("Undone. ${summaryText()}")
    }

    fun summaryText(): String {
        if (cart.isEmpty()) return "Your cart is empty."
        val items = cart.joinToString(", ") { "${it.quantity} ${it.name}" }
        val money = if (totals.discount > 0) {
            "Subtotal ${totals.subtotal}, discount ${totals.discount}, delivery ${totals.deliveryFee}. Your full total is ${totals.total} rupees."
        } else {
            "Subtotal ${totals.subtotal} plus ${totals.deliveryFee} delivery. Your full total is ${totals.total} rupees."
        }
        return "You have $items from ${restaurant?.name ?: "this restaurant"}. $money"
    }

    fun openReview() {
        if (cart.isEmpty()) {
            say("Your cart is empty.")
            return
        }
        clarification = null
        screen = Screen.Review
        say("${summaryText()} Delivering to ${deliveryAddressText()}. Say confirm, or tap Confirm order, to place it.")
    }

    fun readCartAloud() = say(summaryText())

    fun confirmOrder() {
        val r = restaurant ?: return
        val mode = when {
            usedVoiceThisOrder && usedTouchThisOrder -> "mixed"
            usedVoiceThisOrder -> "voice"
            else -> "touch"
        }
        launchSafely {
            val order = api.placeOrder(r.id, cart, prefs.deviceId, mode, deliveryAddress())
            lastOrder = order
            logStudy("order_placed", JSONObject().put("total", order.total).put("inputMode", mode))
            cart = emptyList()
            totals = Totals.EMPTY
            history.clear()
            lastItemId = null
            usedVoiceThisOrder = false
            usedTouchThisOrder = false
            screen = Screen.Confirmed
            selectedOption = null
            searchResults = emptyList()
            say(
                "Your order from ${order.restaurantName} is placed. Total ${order.total} rupees, arriving in about " +
                    "${order.etaMinutes} minutes. This is a simulated order, so nothing will actually be delivered.",
            )
        }
    }

    fun cancelReview() {
        screen = Screen.Menu
        say("Okay, not placed. You can keep editing your cart.")
    }

    fun refreshOrders() = launchSafely {
        orders = api.orders(prefs.deviceId)
    }

    fun deleteHistory() = launchSafely {
        val n = api.deleteOrders(prefs.deviceId)
        orders = emptyList()
        say("Deleted $n saved orders.")
    }

    // ===================== Settings =====================

    fun updateReduceMotion(v: Boolean) { reduceMotion = v; prefs.reduceMotion = v }
    fun updateSpeakReplies(v: Boolean) { speakReplies = v; prefs.speakReplies = v; if (!v) speaker.stop() }
    fun updateLargeText(v: Boolean) { largeText = v; prefs.largeText = v }
    fun updateSpeechRate(v: Float) { speechRate = v; prefs.speechRate = v; speaker.rate = v }
    fun updateRecognitionLanguage(v: String) { recognitionLanguage = v; prefs.recognitionLanguage = v }
    fun revokeMicConsent() { prefs.micConsent = false }
    fun updateParticipant(id: String) { participantId = id.trim(); prefs.participantId = id.trim() }
    fun updateCondition(c: String) { studyCondition = c; prefs.studyCondition = c }

    /** Point the app at another server (e.g. the PC's Wi-Fi address) and reload. */
    fun updateServerUrl(raw: String, reload: Boolean = true) {
        var url = raw.trim()
        if (url.isBlank()) url = BuildConfig.BACKEND_URL
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
        if (!Regex(":\\d+").containsMatchIn(url.substringAfter("://")) && url.startsWith("http://")) {
            url = url.trimEnd('/') + ":3000"
        }
        if (!url.endsWith("/")) url += "/"
        api.baseUrl = url
        serverUrl = url
        prefs.serverUrl = if (url == BuildConfig.BACKEND_URL) "" else url
        autoSearchDone = false
        if (reload) loadRestaurants()
    }

    // ===================== Usability study =====================

    /** Counted by MainActivity for every finger press while a task runs. */
    fun onScreenTouch() {
        studyTask?.let { it.taps++ }
    }

    fun startTask(taskId: String) {
        studyTask = StudyTask(taskId, System.currentTimeMillis())
        logStudy("task_start", JSONObject())
    }

    fun endTask(completed: Boolean) {
        val t = studyTask ?: return
        val data = JSONObject()
            .put("completed", completed)
            .put("durationMs", System.currentTimeMillis() - t.startedAt)
            .put("taps", t.taps)
            .put("voiceCommands", t.voiceCommands)
            .put("corrections", t.corrections)
            .put("recognitionFailures", t.recognitionFailures)
            .put("interpretationFailures", t.interpretationFailures)
        logStudy("task_end", data)
        studyTask = null
        pendingRatingFor = t.taskId
    }

    fun submitRating(ease: Int, comment: String) {
        val taskId = pendingRatingFor ?: return
        logStudy("rating", JSONObject().put("ease", ease).put("comment", comment), taskId)
        pendingRatingFor = null
    }

    private fun logStudy(type: String, data: JSONObject, taskId: String? = studyTask?.taskId) {
        if (!studyEnabled) return
        val pid = participantId
        val cond = studyCondition
        viewModelScope.launch {
            runCatching { api.logStudyEvent(pid, cond, taskId, type, data) }
        }
    }

    // ===================== Helpers =====================

    private fun launchSafely(showLoading: Boolean = true, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (showLoading) loading = true
            try {
                block()
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Something went wrong"
            } finally {
                if (showLoading) loading = false
            }
        }
    }

    override fun onCleared() {
        speech.destroy()
        speaker.shutdown()
    }
}
