package com.example.voice

import com.example.model.LanguageMode

sealed interface ParsedCommand {
    data class OpenKnownApp(val appKey: KnownApp) : ParsedCommand
    data class OpenInstalledApp(val appQuery: String) : ParsedCommand
    data class SearchGoogle(val query: String) : ParsedCommand
    data object VolumeUp : ParsedCommand
    data object VolumeDown : ParsedCommand
    data object VolumeMute : ParsedCommand
    data class ToggleFlashlight(val turnOn: Boolean) : ParsedCommand
    data object OpenSettings : ParsedCommand
    data object NavigateBack : ParsedCommand
    data class GeminiChat(val prompt: String) : ParsedCommand
}

enum class KnownApp(val displayName: String, val hindiName: String) {
    YOUTUBE("YouTube", "यूट्यूब"),
    CHROME("Chrome", "क्रोम"),
    CALCULATOR("Calculator", "कैलकुलेटर"),
    CAMERA("Camera", "कैमरा"),
    MAPS("Google Maps", "मैप्स"),
    CLOCK("Clock", "घड़ी"),
    PLAY_STORE("Play Store", "प्ले स्टोर")
}

object VoiceCommandParser {

    private val wakePrefixRegex = Regex(
        "^(?:hey\\s+laz|hi\\s+laz|ok\\s+laz|hello\\s+laz|हे\\s+लैज़|हे\\s+लाज़|ओके\\s+लैज़|laz)[,\\s:!-]*",
        RegexOption.IGNORE_CASE
    )

    fun stripWakeWord(raw: String): String {
        return raw.trim().replace(wakePrefixRegex, "").trim()
    }

    fun parse(rawInput: String, languageMode: LanguageMode): ParsedCommand {
        val cleaned = stripWakeWord(rawInput)
        if (cleaned.isBlank()) {
            return ParsedCommand.GeminiChat(rawInput)
        }
        val lower = cleaned.lowercase()

        // 1. Flashlight ON / OFF (English + Hindi + Hinglish)
        val mentionsFlash = listOf("flashlight", "torch", "flash light", "टॉर्च", "फ्लैशलाइट", "फ्लैश")
            .any { it in lower }
        if (mentionsFlash) {
            val turnOff = listOf("off", "band", "disable", "stop", "बंद", "ऑफ")
                .any { it in lower }
            return ParsedCommand.ToggleFlashlight(turnOn = !turnOff)
        }

        // 2. Volume controls (English + Hindi + Hinglish)
        val mentionsVolume = listOf("volume", "sound", "awaz", "aawaz", "आवाज़", "आवाज", "वॉल्यूम")
            .any { it in lower }
        if (mentionsVolume) {
            return when {
                listOf("mute", "silent", "चुप", "म्यूट", "band").any { it in lower } -> ParsedCommand.VolumeMute
                listOf("down", "decrease", "lower", "kam", "ghatao", "कम", "घटाओ", "नीचे").any { it in lower } -> ParsedCommand.VolumeDown
                else -> ParsedCommand.VolumeUp
            }
        }

        // 3. Go back
        if (lower in setOf("go back", "back", "peeche jao", "piche jao", "वापस जाओ", "पीछे जाओ")) {
            return ParsedCommand.NavigateBack
        }

        // 4. Google Search
        val searchPrefixes = listOf(
            "search google for ", "search on google ", "google search ", "search for ", "search ",
            "गूगल पर खोजो ", "गूगल सर्च ", "खोजो "
        )
        for (prefix in searchPrefixes) {
            if (lower.startsWith(prefix)) {
                val q = cleaned.substring(prefix.length).trim()
                if (q.isNotBlank()) return ParsedCommand.SearchGoogle(q)
            }
        }
        if (lower.contains("google pe ") && (lower.contains("search") || lower.contains("kholo") || lower.contains("khojo"))) {
            val q = cleaned.replace(Regex("(?i)google\\s+pe|search|kholo|khojo|karo"), "").trim()
            if (q.isNotBlank()) return ParsedCommand.SearchGoogle(q)
        }

        // 5. Open / Launch commands
        val isOpenIntent = listOf(
            "open ", "launch ", "start ", "kholo", "chalao", "open karo", "khol",
            "खोलो", "चलाओ", "ओपन करो", "खोल दो"
        ).any { it in lower }

        if (isOpenIntent) {
            when {
                "youtube" in lower || "यूट्यूब" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.YOUTUBE)
                "chrome" in lower || "क्रोम" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.CHROME)
                "calculator" in lower || "calc" in lower || "कैलकुलेटर" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.CALCULATOR)
                "settings" in lower || "सेटिंग्स" in lower || "सेटिंग" in lower -> return ParsedCommand.OpenSettings
                "camera" in lower || "कैमरा" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.CAMERA)
                "maps" in lower || "मैप्स" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.MAPS)
                "clock" in lower || "alarm" in lower || "अलार्म" in lower || "घड़ी" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.CLOCK)
                "play store" in lower || "प्ले स्टोर" in lower -> return ParsedCommand.OpenKnownApp(KnownApp.PLAY_STORE)
                else -> {
                    val appName = cleaned
                        .replace(Regex("(?i)\\b(open|launch|start|karo|kholo|khol|chalao|app|please|laz)\\b"), "")
                        .replace(Regex("(खोलो|चलाओ|ओपन|करो|खोल|दो|ऐप)"), "")
                        .trim()
                    if (appName.isNotBlank() && appName.length <= 40) {
                        return ParsedCommand.OpenInstalledApp(appName)
                    }
                }
            }
        }

        return ParsedCommand.GeminiChat(cleaned)
    }
}
