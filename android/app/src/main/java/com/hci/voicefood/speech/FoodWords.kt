package com.hci.voicefood.speech

import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent

/**
 * Food words used to steer speech recognition, so "chicken strips" is not heard as
 * "chicken tips" and "zinger" is not heard as "singer".
 */
object FoodWords {
    val LIST = listOf(
        "Foodpanda", "zinger", "zinger burger", "chicken strips", "strips", "hot wings", "wings", "nuggets",
        "broast", "biryani", "chicken biryani", "karahi", "chicken karahi", "nihari", "haleem", "paratha roll",
        "shawarma", "burger", "beef burger", "smash burger", "pizza", "fajita pizza", "tikka pizza", "fries",
        "loaded fries", "sandwich", "club sandwich", "pasta", "BBQ", "tikka", "seekh kabab", "chapli kabab",
        "naan", "lassi", "cold drink", "Pepsi", "Coke", "large", "medium", "small", "regular", "add to cart",
        "cart", "cheapest", "sasta", "fast delivery", "rating", "discount", "deal", "stop", "bas",
    )

    /** Adds the biasing hint (Android 13+) and asks for several alternatives. */
    fun apply(intent: Intent) {
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        if (Build.VERSION.SDK_INT >= 33) {
            intent.putExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(LIST))
        }
    }
}
