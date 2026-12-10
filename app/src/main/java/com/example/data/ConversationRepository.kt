package com.example.data

import android.content.Context
import com.example.model.ConversationMessage
import com.example.model.LanguageMode
import com.example.model.MessageRole
import com.example.model.SourceMode
import com.example.model.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class ConversationRepository(
    private val messageDao: LazMessageDao,
    private val localSettingsStore: LocalSettingsStore
) {
    constructor(context: Context) : this(
        messageDao = LazDatabase.getInstance(context).messageDao(),
        localSettingsStore = LocalSettingsStore(context)
    )

    fun observeMessages(): Flow<List<ConversationMessage>> =
        messageDao.observeMessages().map { entities ->
            entities.map { it.toDomain() }
        }

    suspend fun addMessage(
        role: MessageRole,
        content: String,
        languageMode: LanguageMode,
        sourceMode: SourceMode,
        actionSummary: String? = null
    ): Result<Unit> {
        val trimmed = content.trim().take(8000)
        if (trimmed.isEmpty()) return Result.success(Unit)
        return try {
            messageDao.insertMessage(
                LazMessageEntity(
                    id = UUID.randomUUID().toString(),
                    role = role.name,
                    content = trimmed,
                    languageCode = languageMode.name,
                    sourceMode = sourceMode.name,
                    actionSummary = actionSummary?.trim()?.take(256)?.takeIf { it.isNotBlank() },
                    createdAtMillis = System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(messageId: String): Result<Unit> {
        return try {
            require(messageId.isNotBlank()) { "Message ID cannot be blank" }
            messageDao.deleteMessageById(messageId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearAllMessages(): Result<Unit> {
        return try {
            messageDao.clearAllMessages()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observePreferences(): Flow<UserPreferences> =
        localSettingsStore.settingsFlow.map { local ->
            UserPreferences(
                languagePreference = local.languageMode.name,
                ttsEnabled = local.ttsEnabled,
                speechRate = local.speechRate.toDouble(),
                wakeWordSensitivity = local.wakeWordSensitivity.toDouble(),
                handTrackingEnabled = local.handTrackingEnabled
            )
        }

    suspend fun savePreferences(preferences: UserPreferences): Result<Unit> {
        return try {
            localSettingsStore.updateFromPreferences(
                languageMode = preferences.parsedLanguage,
                ttsEnabled = preferences.ttsEnabled,
                speechRate = preferences.speechRate.toFloat().coerceIn(0.5f, 2.0f),
                wakeWordSensitivity = preferences.wakeWordSensitivity.toFloat().coerceIn(0.2f, 0.95f),
                handTrackingEnabled = preferences.handTrackingEnabled
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
