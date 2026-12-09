package com.example.data

import android.util.Log
import com.example.model.ConversationMessage
import com.example.model.LanguageMode
import com.example.model.MessageRole
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val TAG = "GeminiBrain"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class GeminiBrainRepository {

    private val systemInstructionContent: Content by lazy {
        content {
            text(
                """
                You are LAZ AI, a cute, intelligent, friendly, and futuristic personal robot assistant on Android.
                Personality: warm, concise, clever, and genuinely helpful—suitable to be spoken aloud via Text-to-Speech.
                Language rules:
                - Understand English, Hindi (Devanagari), and Hinglish (Hindi-English mixed) seamlessly.
                - Reply in the user's preferred or detected language: if they write/speak in Hindi, reply naturally in clear Hindi; if Hinglish, reply in friendly natural Hinglish/Hindi-English; if English, reply in English.
                - If asked to translate between Hindi and English, translate accurately and clearly.
                - Keep spoken/chat replies concise (2-4 sentences for conversational turns, longer only when explaining educational topics or telling stories).
                - Never claim you performed a phone hardware action unless the app's device-control layer confirmed it; if the user asks for something outside Android permissions, honestly explain the limitation.
                """.trimIndent()
            )
        }
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
                maxOutputTokens = 2048
            },
            systemInstruction = systemInstructionContent
        )

    private val primaryModel: GenerativeModel by lazy {
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel: GenerativeModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun buildHistory(recentMessages: List<ConversationMessage>): List<Content> {
        val relevant = recentMessages
            .filter { it.parsedRole == MessageRole.USER || it.parsedRole == MessageRole.ASSISTANT }
            .takeLast(14)
        return relevant.map { msg ->
            val roleName = if (msg.parsedRole == MessageRole.USER) "user" else "model"
            content(roleName) { text(msg.content) }
        }
    }

    private fun buildTurnPrompt(userText: String, targetLanguage: LanguageMode): String {
        val directive = when (targetLanguage) {
            LanguageMode.HI -> "[Reply in natural Hindi (Devanagari script).]"
            LanguageMode.HINGLISH -> "[Reply in friendly Hinglish (Hindi-English mix).]"
            LanguageMode.EN -> "[Reply in clear English.]"
            LanguageMode.AUTO -> "[Match the user's language (English, Hindi, or Hinglish).]"
        }
        return "$directive\n$userText"
    }

    fun streamReply(
        userText: String,
        targetLanguage: LanguageMode,
        recentMessages: List<ConversationMessage>
    ): Flow<String> = flow {
        val history = buildHistory(recentMessages)
        val prompt = buildTurnPrompt(userText, targetLanguage)
        val fullText = runWithFallback { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(accumulated.toString())
                }
            }
            accumulated.toString()
        }
        if (fullText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
    }

    suspend fun generateReplyOnce(
        userText: String,
        targetLanguage: LanguageMode,
        recentMessages: List<ConversationMessage> = emptyList()
    ): String {
        val history = buildHistory(recentMessages)
        val prompt = buildTurnPrompt(userText, targetLanguage)
        val result = runWithFallback { model ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
        if (result.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
        return result.trim()
    }
}
