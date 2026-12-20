package com.hci.voicefood.agent

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.hci.voicefood.BuildConfig
import com.hci.voicefood.data.Api
import com.hci.voicefood.data.Prefs
import com.hci.voicefood.speech.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Voice agent that works on top of any app.
 *
 * A floating mic bubble is drawn over other apps. Tap it and say what you want
 * ("sasta zinger burger Foodpanda se cart mein daalo"). The agent then repeats:
 * read the screen -> ask the backend planner for ONE next action -> perform it,
 * until the planner says done, asks you a question, or you tap the bubble to stop.
 *
 * It never presses pay / place order and never types passwords or codes: both the
 * backend and this class check that.
 */
class AgentService : AccessibilityService() {

    companion object {
        /** The running agent, so the main app can hand it a request ("do this in Foodpanda"). */
        @Volatile var instance: AgentService? = null
            private set

    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private lateinit var prefs: Prefs
    private lateinit var speaker: Speaker
    private var recognizer: SpeechRecognizer? = null

    private var windowManager: WindowManager? = null
    private var overlay: LinearLayout? = null
    private var bubble: ImageView? = null
    private var status: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    private val finalStep = Regex(
        "\\b(place (my )?order|pay( now)?|payment|confirm (order|payment|and pay)|order now|buy now|complete (order|purchase)|proceed to pay|submit order)\\b",
        RegexOption.IGNORE_CASE,
    )

    // ============================================================ lifecycle

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        speaker = Speaker(this).also { it.rate = prefs.speechRate }
        showBubble()
        instance = this
    }

    /** Called by the main app: run [goal] now, then keep listening for follow-ups. */
    fun startGoal(goal: String) {
        scope.launch {
            job?.cancel()
            job = scope.launch { conversation(goal) }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        stopTask("Stopped.")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        job?.cancel()
        scope.cancel()
        recognizer?.destroy()
        if (::speaker.isInitialized) speaker.shutdown()
        overlay?.let { runCatching { windowManager?.removeView(it) } }
        super.onDestroy()
    }

    private val running get() = job?.isActive == true

    // ============================================================ floating bubble

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun showBubble() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val size = dp(58)
        val mic = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#C62828")) }
            elevation = dp(6).toFloat()
            contentDescription = "Voice agent. Tap to speak, tap again to stop."
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
        val label = TextView(this).apply {
            setTextColor(Color.parseColor("#212121"))
            textSize = 13f
            maxWidth = dp(240)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.parseColor("#F2FFFFFF")) }
            elevation = dp(4).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(mic)
            addView(label)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val sp = getSharedPreferences("voicefood", MODE_PRIVATE)
            x = sp.getInt("bubbleX", resources.displayMetrics.widthPixels - size - dp(12))
            y = sp.getInt("bubbleY", resources.displayMetrics.heightPixels / 3)
        }
        clamp(lp, size)

        // Drag to move, tap to start or stop.
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        mic.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; startX = lp.x; startY = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (moved || dx * dx + dy * dy > dp(8) * dp(8)) {
                        moved = true
                        lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        clamp(lp, size)
                        runCatching { wm.updateViewLayout(box, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onBubbleTap()
                    else getSharedPreferences("voicefood", MODE_PRIVATE).edit()
                        .putInt("bubbleX", lp.x).putInt("bubbleY", lp.y).apply()
                    true
                }
                else -> false
            }
        }

        runCatching { wm.addView(box, lp) }
        overlay = box; bubble = mic; status = label; params = lp
    }

    /** Keeps the bubble fully on screen, below the status bar and above the navigation bar. */
    private fun clamp(lp: WindowManager.LayoutParams, size: Int) {
        val dm = resources.displayMetrics
        lp.x = lp.x.coerceIn(0, (dm.widthPixels - size).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(dp(48), (dm.heightPixels - size - dp(96)).coerceAtLeast(dp(48)))
    }

    /** Called from the app's Settings: put the bubble back on the right side, in view. */
    fun resetBubble() {
        scope.launch {
            getSharedPreferences("voicefood", MODE_PRIVATE).edit().remove("bubbleX").remove("bubbleY").apply()
            overlay?.let { runCatching { windowManager?.removeView(it) } }
            overlay = null
            showBubble()
            setStatus("I'm here. Tap me and speak.")
            delay(3000)
            if (!running) setStatus(null)
        }
    }

    private fun setStatus(text: String?) {
        val s = status ?: return
        if (text.isNullOrBlank()) { s.visibility = View.GONE; return }
        s.text = text
        s.visibility = View.VISIBLE
    }

    private fun setListening(on: Boolean) {
        (bubble?.background as? GradientDrawable)?.setColor(Color.parseColor(if (on) "#2E7D32" else "#C62828"))
    }

    private fun onBubbleTap() {
        if (running) { stopTask("Stopped."); return }
        job = scope.launch { conversation(null) }
    }

    private fun stopTask(message: String) {
        watchJob?.cancel()
        watchJob = null
        job?.cancel()
        job = null
        recognizer?.cancel()
        setListening(false)
        if (::speaker.isInitialized) speaker.speak(message)
        setStatus(message)
        scope.launch { delay(2500); if (!running) setStatus(null) }
    }

    // ============================================================ voice

    private fun micAllowed() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Listens once and returns what was said, or null. */
    /** Listens once and returns what was said, or null. With a null [prompt] it listens quietly (stop watch). */
    private suspend fun listen(prompt: String?): String? {
        if (!micAllowed()) {
            setStatus("Open the Voice Food app once and allow the microphone.")
            speaker.speak("Please open the Voice Food app once and allow the microphone.")
            return null
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("Speech recognition is not available on this phone.")
            return null
        }
        if (prompt != null) { setStatus(prompt); setListening(true) }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        val heard = suspendCancellableCoroutine<String?> { cont ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val all = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    if (prompt != null) lastAlternatives = all.take(5)
                    val text = all.firstOrNull()
                    if (cont.isActive) cont.resume(text?.takeIf { it.isNotBlank() })
                }
                override fun onError(error: Int) { if (cont.isActive) cont.resume(null) }
                override fun onPartialResults(partialResults: Bundle?) {
                    val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (prompt == null) {
                        // Stop as soon as "stop" is heard, without waiting for the end of speech.
                        if (isStop(p) && cont.isActive) cont.resume(p)
                    } else p?.takeIf { it.isNotBlank() }?.let { setStatus("\"$it\"") }
                }
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.recognitionLanguage)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                com.hci.voicefood.speech.FoodWords.apply(this)
            }
            r.startListening(intent)
            cont.invokeOnCancellation { r.cancel() }
        }
        if (prompt != null) setListening(false)
        return heard
    }

    /** Shows and speaks [text] without waiting (narration while the agent works). */
    private fun say(text: String) {
        if (text.isBlank()) return
        setStatus(text)
        if (prefs.speakReplies) speaker.speak(text)
    }

    /** Shows and speaks [text] and waits until it has been spoken, so the mic does not hear it. */
    private suspend fun sayAndWait(text: String) {
        if (text.isBlank()) return
        setStatus(text)
        if (prefs.speakReplies) speaker.speakAndWait(text) else delay(800)
    }

    private fun isStop(text: String?) = com.hci.voicefood.speech.StopWords.isStop(text)

    // ------------------------------------------------------------ "stop" while the agent works
    // While the agent taps and talks, the mic keeps listening quietly for "stop" / "bas" / "ruk jao".
    private var watchJob: Job? = null

    /** What the recognizer thought you might have said, best first; sent to the planner to fix mishearing. */
    private var lastAlternatives: List<String> = emptyList()
    private var goalAlternatives: List<String> = emptyList()

    private fun startStopWatch() {
        if (!micAllowed() || watchJob?.isActive == true) return
        watchJob = scope.launch {
            while (isActive && running) {
                val heard = listen(null)
                if (!isActive) break
                if (isStop(heard)) {
                    watchJob = null
                    stopTask("Okay, stopped.")
                    break
                }
                if (heard == null) delay(250)
            }
        }
    }

    private fun stopStopWatch() {
        watchJob?.cancel()
        watchJob = null
        recognizer?.cancel()
    }

    // ============================================================ the agent loop

    /**
     * Hands-free conversation: run a request, then keep listening for the next one
     * until the user says "stop"/"bas" or stays silent twice. One tap starts it.
     */
    private suspend fun conversation(firstGoal: String?) {
        speaker.stop()
        var goal = firstGoal ?: listen("Listening... say what you want")
        var silent = 0
        while (true) {
            if (goal == null) {
                if (++silent >= 2) break
                goal = listen("Still listening... say what you want, or \"stop\"")
                continue
            }
            if (isStop(goal)) { sayAndWait("Okay."); break }
            silent = 0
            goalAlternatives = if (lastAlternatives.firstOrNull() == goal) lastAlternatives else listOf(goal)
            startStopWatch()
            try { runAgent(goal) } finally { stopStopWatch() }
            goal = listen("Anything else? Listening...")
        }
        setListening(false)
        setStatus(null)
    }

    private suspend fun runAgent(goal: String) {
        val api = Api(prefs.serverUrl.ifBlank { BuildConfig.BACKEND_URL })
        val history = JSONArray()
        val answers = JSONArray()
        say("Got it: \"$goal\"")
        var lastPackage = ""

        for (step in 1..30) {
            if (!scope.isActive || job?.isActive != true) return
            delay(if (step == 1) 400 else 1300) // let the screen settle after the last action

            val snap = ScreenReader.read(rootInActiveWindow)
            lastPackage = snap.packageName
            rememberApp(snap.packageName)
            val body = JSONObject()
                .put("goal", goal)
                .put("history", history)
                .put("answers", answers)
                .put("heard", JSONArray(goalAlternatives))
                .put("apps", JSONArray(installedApps()))
                .put("recentApp", recentApp)
                .put("screen", JSONObject()
                    .put("package", snap.packageName)
                    .put("appName", appName(snap.packageName))
                    .put("elements", snap.elements))

            val res = try {
                api.agentStep(body)
            } catch (e: Exception) {
                sayAndWait("I can't reach the Voice Food server. Open the Voice Food app once so it finds the server, then try again.")
                return
            }

            var action = res.optString("action")
            val target = if (res.isNull("target")) -1 else res.optInt("target", -1)
            val text = res.optString("text").takeIf { !res.isNull("text") }.orEmpty()
            var sentence = res.optString("say")

            // Second safety check on the phone itself.
            if (action == "tap" && target >= 0 && finalStep.containsMatchIn(snap.labelWithChildren(target))) {
                action = "done"
                sentence = "Your order is ready. Please check it and tap the order button yourself."
            }

            when (action) {
                "done" -> { sayAndWait(sentence.ifBlank { "Done." }); return }
                "ask_user" -> {
                    stopStopWatch()
                    sayAndWait(sentence.ifBlank { "What should I do?" })
                    val answer = listen("Listening for your answer...")
                    startStopWatch()
                    if (answer == null || isStop(answer)) { sayAndWait("Okay, stopped."); return }
                    answers.put(answer)
                    history.put(JSONObject().put("action", "ask_user").put("text", answer).put("result", "ok"))
                    continue
                }
            }

            if (sentence.isNotBlank()) say(sentence)
            val ok = perform(action, target, text, res.optBoolean("submit", true), res.optString("direction", "down"), snap)
            history.put(JSONObject()
                .put("action", action)
                .put("target", target)
                .put("targetLabel", res.optString("targetLabel").ifBlank { if (target >= 0) snap.label(target) else "" })
                .put("text", text)
                .put("direction", res.optString("direction"))
                .put("picked", res.optBoolean("picked"))
                .put("added", res.optBoolean("added"))
                .put("result", if (ok) "ok" else "failed")
                .put("app", lastPackage))
        }
        sayAndWait("I stopped after 30 steps. Tell me what to do next.")
    }

    // ============================================================ actions

    private suspend fun perform(action: String, target: Int, text: String, submit: Boolean, direction: String, snap: ScreenSnapshot): Boolean =
        when (action) {
            "tap" -> snap.node(target)?.let { tap(it) } ?: false
            "type" -> snap.node(target)?.let { type(it, text, submit) } ?: false
            "scroll" -> scroll(if (target >= 0) snap.node(target) else null, direction != "up", snap)
            "back" -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "open_app" -> openApp(text)
            "wait" -> { delay(1500); true }
            else -> false
        }

    private suspend fun tap(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
        }
        val r = Rect().also { node.getBoundsInScreen(it) }
        return gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), 60)
    }

    private suspend fun type(node: AccessibilityNodeInfo, text: String, submit: Boolean): Boolean {
        // Many apps open a separate search screen when the box is tapped, so tap first
        // and then type into whatever text box has focus.
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        delay(700)
        val field = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: node
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            delay(300)
            field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    private suspend fun scroll(target: AccessibilityNodeInfo?, down: Boolean, snap: ScreenSnapshot): Boolean {
        val node = target?.takeIf { it.isScrollable } ?: snap.firstScrollable()
        val act = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (node != null && node.performAction(act)) return true
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val (y1, y2) = if (down) dm.heightPixels * 0.7f to dm.heightPixels * 0.3f else dm.heightPixels * 0.3f to dm.heightPixels * 0.7f
        return gesture(x, y1, x, y2, 350)
    }

    private suspend fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        return suspendCancellableCoroutine { cont ->
            val sent = dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                override fun onCancelled(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(false) }
            }, null)
            if (!sent && cont.isActive) cont.resume(false)
        }
    }

    private fun openApp(name: String): Boolean {
        val want = name.lowercase().replace(" ", "")
        if (want.isBlank()) return false
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0).map {
            it.activityInfo.packageName to it.loadLabel(packageManager).toString().lowercase().replace(" ", "")
        }
        val pkg = apps.firstOrNull { it.second == want }?.first
            ?: apps.firstOrNull { it.second.contains(want) || want.contains(it.second) && it.second.length > 3 }?.first
            ?: apps.firstOrNull { it.first.lowercase().contains(want) }?.first
            ?: return false
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { startActivity(intent) }.isSuccess
    }

    // ------------------------------------------------------------ installed and recent apps

    private var appsCache: List<String>? = null

    /** Names of apps on the home screen, so "Bheem app" can be matched to "Brim". */
    private fun installedApps(): List<String> = appsCache ?: run {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() }
            .distinct().sorted().take(150)
            .also { appsCache = it }
    }

    private val homePackage: String by lazy {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName.orEmpty()
    }

    /** The last app (other than this one and the home screen) the agent worked in. */
    private val recentApp: String
        get() = getSharedPreferences("voicefood", MODE_PRIVATE).getString("agentRecentApp", "").orEmpty()

    private fun rememberApp(pkg: String) {
        if (pkg.isBlank() || pkg == packageName || pkg == homePackage || pkg.startsWith("com.android.systemui")) return
        val name = appName(pkg).ifBlank { return }
        getSharedPreferences("voicefood", MODE_PRIVATE).edit().putString("agentRecentApp", name).apply()
    }

    private fun appName(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault("")
}
