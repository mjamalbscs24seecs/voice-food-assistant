package com.hci.voicefood.speech

/** Recognizes a spoken "stop" in English or Urdu, e.g. "stop", "please stop it", "bas karo", "ruk jao". */
object StopWords {
    private val words = Regex(
        "\\b(stop|stopped|cancel|ruk|ruko|rukjao|rukja|bas|enough|band|chup|quit|exit|halt|nevermind|khatam)\\b",
    )
    private val phrases = listOf("that's all", "thats all", "that is all", "thank you", "thanks", "shukriya",
        "kuch nahi", "nothing else", "never mind", "no more", "mat karo", "rehne do",
        "بس", "رک", "رکو", "روکو", "بند", "شکریہ")

    fun isStop(text: String?): Boolean {
        val t = text?.lowercase()?.replace(Regex("[^a-z'\\u0600-\\u06FF ]"), " ")?.replace(Regex("\\s+"), " ")?.trim() ?: return false
        if (t.isEmpty()) return false
        // Only short utterances count, so "stop at the burger shop and add fries" is not a stop.
        if (t.split(' ').size > 6) return false
        return words.containsMatchIn(t) || phrases.any { t.contains(it) }
    }
}
