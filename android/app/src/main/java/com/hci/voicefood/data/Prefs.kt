package com.hci.voicefood.data

import android.content.Context
import java.util.UUID

/** Small settings store. The device id is a random anonymous id used to group order history. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("voicefood", Context.MODE_PRIVATE)

    val deviceId: String
        get() = sp.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
            sp.edit().putString("deviceId", it).apply()
        }

    var micConsent: Boolean
        get() = sp.getBoolean("micConsent", false)
        set(v) = sp.edit().putBoolean("micConsent", v).apply()

    var reduceMotion: Boolean
        get() = sp.getBoolean("reduceMotion", false)
        set(v) = sp.edit().putBoolean("reduceMotion", v).apply()

    var speakReplies: Boolean
        get() = sp.getBoolean("speakReplies", true)
        set(v) = sp.edit().putBoolean("speakReplies", v).apply()

    var largeText: Boolean
        get() = sp.getBoolean("largeText", false)
        set(v) = sp.edit().putBoolean("largeText", v).apply()

    var speechRate: Float
        get() = sp.getFloat("speechRate", 1.0f)
        set(v) = sp.edit().putFloat("speechRate", v).apply()

    /** Language tag passed to Android speech recognition. */
    var recognitionLanguage: String
        get() = sp.getString("recognitionLanguage", "en-IN") ?: "en-IN"
        set(v) = sp.edit().putString("recognitionLanguage", v).apply()

    /** Backend server address; empty means the address built into the app. */
    var serverUrl: String
        get() = sp.getString("serverUrl", "") ?: ""
        set(v) = sp.edit().putString("serverUrl", v).apply()

    /** Keep listening after each reply (conversation mode). */
    var handsFree: Boolean
        get() = sp.getBoolean("handsFree", true)
        set(v) = sp.edit().putBoolean("handsFree", v).apply()

    var participantId: String
        get() = sp.getString("participantId", "") ?: ""
        set(v) = sp.edit().putString("participantId", v).apply()

    var studyCondition: String
        get() = sp.getString("studyCondition", "voice") ?: "voice"
        set(v) = sp.edit().putString("studyCondition", v).apply()

    /** Saved home address, or null if not set. */
    var home: DeliveryAddress?
        get() {
            if (!sp.contains("homeLat")) return null
            return DeliveryAddress(
                label = "Home",
                text = sp.getString("homeText", "") ?: "",
                lat = sp.getFloat("homeLat", 0f).toDouble(),
                lng = sp.getFloat("homeLng", 0f).toDouble(),
            )
        }
        set(v) {
            val e = sp.edit()
            if (v == null) e.remove("homeLat").remove("homeLng").remove("homeText")
            else e.putFloat("homeLat", v.lat.toFloat()).putFloat("homeLng", v.lng.toFloat()).putString("homeText", v.text)
            e.apply()
        }
}
