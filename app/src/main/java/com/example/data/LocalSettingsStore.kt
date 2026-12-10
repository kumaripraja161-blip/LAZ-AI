package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.LanguageMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.lazDataStore by preferencesDataStore(name = "laz_device_settings")

data class DeviceLocalSettings(
    val languageMode: LanguageMode = LanguageMode.AUTO,
    val ttsEnabled: Boolean = true,
    val speechRate: Float = 1.0f,
    val wakeWordSensitivity: Float = 0.65f,
    val handTrackingEnabled: Boolean = false,
    val enrolledWakeTemplate: List<FloatArray> = emptyList()
)

class LocalSettingsStore(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language_mode")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val SPEECH_RATE = doublePreferencesKey("speech_rate")
        val WAKE_SENSITIVITY = doublePreferencesKey("wake_sensitivity")
        val HAND_TRACKING = booleanPreferencesKey("hand_tracking_enabled")
        val ENROLLED_TEMPLATE = stringPreferencesKey("enrolled_wake_template_json")
    }

    val settingsFlow: Flow<DeviceLocalSettings> = appContext.lazDataStore.data.map { prefs ->
        DeviceLocalSettings(
            languageMode = LanguageMode.fromRaw(prefs[Keys.LANGUAGE]),
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.0).toFloat().coerceIn(0.5f, 2.0f),
            wakeWordSensitivity = (prefs[Keys.WAKE_SENSITIVITY] ?: 0.65).toFloat().coerceIn(0.2f, 0.95f),
            handTrackingEnabled = prefs[Keys.HAND_TRACKING] ?: false,
            enrolledWakeTemplate = decodeTemplate(prefs[Keys.ENROLLED_TEMPLATE])
        )
    }

    suspend fun getSnapshot(): DeviceLocalSettings = settingsFlow.first()

    suspend fun updateFromPreferences(
        languageMode: LanguageMode,
        ttsEnabled: Boolean,
        speechRate: Float,
        wakeWordSensitivity: Float,
        handTrackingEnabled: Boolean = false
    ) {
        appContext.lazDataStore.edit { prefs ->
            prefs[Keys.LANGUAGE] = languageMode.name
            prefs[Keys.TTS_ENABLED] = ttsEnabled
            prefs[Keys.SPEECH_RATE] = speechRate.toDouble().coerceIn(0.5, 2.0)
            prefs[Keys.WAKE_SENSITIVITY] = wakeWordSensitivity.toDouble().coerceIn(0.2, 0.95)
            prefs[Keys.HAND_TRACKING] = handTrackingEnabled
        }
    }

    suspend fun saveEnrolledWakeTemplate(frames: List<FloatArray>) {
        val json = JSONArray().apply {
            frames.forEach { frame ->
                val arr = JSONArray()
                frame.forEach { arr.put(it.toDouble()) }
                put(arr)
            }
        }.toString()
        appContext.lazDataStore.edit { prefs ->
            prefs[Keys.ENROLLED_TEMPLATE] = json
        }
    }

    suspend fun clearEnrolledWakeTemplate() {
        appContext.lazDataStore.edit { prefs ->
            prefs.remove(Keys.ENROLLED_TEMPLATE)
        }
    }

    private fun decodeTemplate(raw: String?): List<FloatArray> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val outer = JSONArray(raw)
            List(outer.length()) { i ->
                val inner = outer.getJSONArray(i)
                FloatArray(inner.length()) { j -> inner.getDouble(j).toFloat() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
