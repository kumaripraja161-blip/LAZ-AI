package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class LanguageMode(val label: String, val shortLabel: String) {
    AUTO("Auto (EN / HI)", "AUTO"),
    EN("English", "EN"),
    HI("हिन्दी (Hindi)", "HI"),
    HINGLISH("Hinglish", "HINGLISH");

    companion object {
        fun fromRaw(raw: String?): LanguageMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: ASSISTANT
    }
}

enum class SourceMode {
    TEXT,
    VOICE,
    WAKE_WORD,
    GESTURE;

    companion object {
        fun fromRaw(raw: String?): SourceMode =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class RobotMood {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    HAPPY,
    ERROR
}

enum class HandGesture(val label: String) {
    NONE("No hand"),
    TRACKING("Hand detected"),
    OPEN_PALM("Open Palm"),
    THUMBS_UP("Thumbs Up"),
    MOVING_LEFT("Moving Left"),
    MOVING_RIGHT("Moving Right")
}

data class HandTrackingState(
    val active: Boolean = false,
    val handDetected: Boolean = false,
    val normalizedX: Float = 0.5f,
    val normalizedY: Float = 0.5f,
    val boxLeft: Float = 0f,
    val boxTop: Float = 0f,
    val boxRight: Float = 0f,
    val boxBottom: Float = 0f,
    val gesture: HandGesture = HandGesture.NONE
)

enum class WakeServiceStatus {
    STOPPED,
    LISTENING_WAKE_WORD,
    WAKE_DETECTED,
    LISTENING_COMMAND,
    PROCESSING,
    SPEAKING,
    PAUSED_MIC_BUSY,
    ERROR
}

data class BackgroundServiceState(
    val running: Boolean = false,
    val status: WakeServiceStatus = WakeServiceStatus.STOPPED,
    val micLevel: Float = 0f,
    val lastWakeWordAt: Long = 0L,
    val statusDetail: String = "Background assistant stopped"
)

@Keep
@IgnoreExtraProperties
data class ConversationMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.ASSISTANT.name,
    val content: String = "",
    val languageCode: String = LanguageMode.EN.name,
    val sourceMode: String = SourceMode.TEXT.name,
    val actionSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val parsedRole: MessageRole get() = MessageRole.fromRaw(role)
    val parsedLanguage: LanguageMode get() = LanguageMode.fromRaw(languageCode)
    val parsedSource: SourceMode get() = SourceMode.fromRaw(sourceMode)
}

@Keep
@IgnoreExtraProperties
data class UserPreferences(
    val userId: String = "",
    val languagePreference: String = LanguageMode.AUTO.name,
    val ttsEnabled: Boolean = true,
    val speechRate: Double = 1.0,
    val wakeWordSensitivity: Double = 0.65,
    val handTrackingEnabled: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedLanguage: LanguageMode get() = LanguageMode.fromRaw(languagePreference)
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface PendingDeviceAction {
    val title: String
    val description: String
    val originalPrompt: String
    val language: LanguageMode

    data class ToggleFlashlight(
        val turnOn: Boolean,
        override val title: String,
        override val description: String,
        override val originalPrompt: String,
        override val language: LanguageMode
    ) : PendingDeviceAction

    data class OpenSystemSettings(
        override val title: String,
        override val description: String,
        override val originalPrompt: String,
        override val language: LanguageMode
    ) : PendingDeviceAction

    data class ClearHistory(
        override val title: String,
        override val description: String,
        override val originalPrompt: String,
        override val language: LanguageMode
    ) : PendingDeviceAction
}
