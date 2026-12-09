package com.example

import com.example.model.LanguageMode
import com.example.voice.KnownApp
import com.example.voice.LanguageDetector
import com.example.voice.ParsedCommand
import com.example.voice.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LazCommandAndLanguageTest {

    @Test
    fun detectsHindiDevanagariAutomatically() {
        val detected = LanguageDetector.detect("LAZ, आज का मौसम बताओ।", LanguageMode.AUTO)
        assertEquals(LanguageMode.HI, detected)
    }

    @Test
    fun detectsHinglishAutomatically() {
        val detected = LanguageDetector.detect("Hey LAZ, Chrome kholo", LanguageMode.AUTO)
        assertEquals(LanguageMode.HINGLISH, detected)
    }

    @Test
    fun detectsEnglishAutomatically() {
        val detected = LanguageDetector.detect("Hey LAZ, open YouTube", LanguageMode.AUTO)
        assertEquals(LanguageMode.EN, detected)
    }

    @Test
    fun parsesBilingualAppAndDeviceCommands() {
        assertEquals(
            ParsedCommand.OpenKnownApp(KnownApp.YOUTUBE),
            VoiceCommandParser.parse("Hey LAZ, open YouTube", LanguageMode.EN)
        )
        assertEquals(
            ParsedCommand.OpenKnownApp(KnownApp.CHROME),
            VoiceCommandParser.parse("Hey LAZ, Chrome kholo", LanguageMode.HINGLISH)
        )
        assertEquals(
            ParsedCommand.OpenKnownApp(KnownApp.CALCULATOR),
            VoiceCommandParser.parse("LAZ, calculator open karo", LanguageMode.HINGLISH)
        )
        assertEquals(
            ParsedCommand.VolumeUp,
            VoiceCommandParser.parse("LAZ, volume badhao", LanguageMode.HINGLISH)
        )
        assertEquals(
            ParsedCommand.ToggleFlashlight(turnOn = true),
            VoiceCommandParser.parse("Turn on flashlight", LanguageMode.EN)
        )
        val chat = VoiceCommandParser.parse("LAZ, mujhe ek joke sunao", LanguageMode.HINGLISH)
        assertTrue(chat is ParsedCommand.GeminiChat)
    }
}
