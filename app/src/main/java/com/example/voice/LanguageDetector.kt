package com.example.voice

import com.example.model.LanguageMode

object LanguageDetector {

    private val devanagariRegex = Regex("[\\u0900-\\u097F]")

    private val hinglishKeywords = setOf(
        "kholo", "karo", "chalu", "band", "badhao", "kam", "sunao", "batao",
        "kya", "kaise", "kahan", "mujhe", "aaj", "mausam", "mera", "meri",
        "haan", "nahi", "theek", "shukriya", "dhanyavad", "namaste", "bhai",
        "dost", "gana", "chalao", "dikhao", "likho", "samjhao", "bol", "bolo",
        "kitna", "samay", "baje", "kaun", "kyon", "zaroor", "acha", "accha"
    )

    fun detect(text: String, userPreference: LanguageMode): LanguageMode {
        if (userPreference != LanguageMode.AUTO) {
            return userPreference
        }
        if (devanagariRegex.containsMatchIn(text)) {
            return LanguageMode.HI
        }
        val tokens = text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val hinglishHits = tokens.count { it in hinglishKeywords }
        return if (hinglishHits >= 1) LanguageMode.HINGLISH else LanguageMode.EN
    }

    fun sttLocaleTag(mode: LanguageMode): String = when (mode) {
        LanguageMode.HI -> "hi-IN"
        LanguageMode.HINGLISH -> "hi-IN"
        LanguageMode.EN -> "en-IN"
        LanguageMode.AUTO -> "en-IN"
    }

    fun ttsLocaleTag(mode: LanguageMode): String = when (mode) {
        LanguageMode.HI -> "hi-IN"
        LanguageMode.HINGLISH -> "hi-IN"
        LanguageMode.EN -> "en-IN"
        LanguageMode.AUTO -> "en-IN"
    }
}
