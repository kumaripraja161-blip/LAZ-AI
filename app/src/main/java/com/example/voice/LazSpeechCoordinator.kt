package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.model.LanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "LazSpeechCoordinator"

private data class PendingUtterance(
    val text: String,
    val languageMode: LanguageMode,
    val speechRate: Float,
    val onComplete: (() -> Unit)?
)

class LazSpeechCoordinator(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitFailed = false
    private var pendingUtterance: PendingUtterance? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var focusRequest: AudioFocusRequest? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private var pendingSpeechCallback: ((String, Boolean) -> Unit)? = null

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(appContext) { status ->
                mainHandler.post {
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        ttsInitFailed = false
                        tts?.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                _isSpeaking.value = true
                            }

                            override fun onDone(utteranceId: String?) {
                                _isSpeaking.value = false
                                abandonAudioFocus()
                                pendingSpeechCallback?.let { cb ->
                                    pendingSpeechCallback = null
                                    mainHandler.post { cb(utteranceId ?: "", true) }
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                _isSpeaking.value = false
                                abandonAudioFocus()
                                pendingSpeechCallback?.let { cb ->
                                    pendingSpeechCallback = null
                                    mainHandler.post { cb(utteranceId ?: "", false) }
                                }
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                Log.w(TAG, "TTS utterance errorCode=$errorCode id=$utteranceId")
                                _isSpeaking.value = false
                                abandonAudioFocus()
                                pendingSpeechCallback?.let { cb ->
                                    pendingSpeechCallback = null
                                    mainHandler.post { cb(utteranceId ?: "", false) }
                                }
                            }
                        })

                        pendingUtterance?.let { queued ->
                            pendingUtterance = null
                            speakNow(
                                cleanText = queued.text,
                                languageMode = queued.languageMode,
                                speechRate = queued.speechRate,
                                onComplete = queued.onComplete
                            )
                        }
                    } else {
                        Log.e(TAG, "TextToSpeech init failed with status=$status")
                        ttsInitFailed = true
                        ttsReady = false
                        pendingUtterance?.let { queued ->
                            pendingUtterance = null
                            queued.onComplete?.invoke()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to construct TextToSpeech", e)
            ttsInitFailed = true
            ttsReady = false
        }
    }

    fun speak(
        text: String,
        languageMode: LanguageMode,
        speechRate: Float = 1.0f,
        onComplete: (() -> Unit)? = null
    ) {
        val cleanText = text
            .replace(Regex("[*#_`~]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleanText.isEmpty()) {
            mainHandler.post { onComplete?.invoke() }
            return
        }

        mainHandler.post {
            if (ttsInitFailed) {
                Log.w(TAG, "TTS unavailable; skipping speech and invoking callback")
                onComplete?.invoke()
                return@post
            }
            if (!ttsReady || tts == null) {
                Log.d(TAG, "TTS not ready yet; queueing utterance")
                pendingUtterance?.onComplete?.invoke()
                pendingUtterance = PendingUtterance(cleanText, languageMode, speechRate, onComplete)
                return@post
            }
            speakNow(cleanText, languageMode, speechRate, onComplete)
        }
    }

    private fun speakNow(
        cleanText: String,
        languageMode: LanguageMode,
        speechRate: Float,
        onComplete: (() -> Unit)?
    ) {
        val engine = tts
        if (engine == null) {
            onComplete?.invoke()
            return
        }

        val preferred = Locale.forLanguageTag(LanguageDetector.ttsLocaleTag(languageMode))
        val candidates = listOf(preferred, Locale.US, Locale.UK, Locale.ENGLISH, Locale.getDefault())
        for (candidate in candidates) {
            val avail = try {
                engine.isLanguageAvailable(candidate)
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (avail >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = candidate
                break
            }
        }
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))

        requestTransientAudioFocus()

        val utteranceId = UUID.randomUUID().toString()
        pendingSpeechCallback = if (onComplete != null) {
            { _, _ -> onComplete() }
        } else null

        _isSpeaking.value = true
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val result = engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "TextToSpeech.speak returned ERROR")
            _isSpeaking.value = false
            abandonAudioFocus()
            pendingSpeechCallback = null
            onComplete?.invoke()
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            pendingUtterance = null
            pendingSpeechCallback = null
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
            _isSpeaking.value = false
            abandonAudioFocus()
        }
    }

    fun isSpeechRecognitionAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(
        languageMode: LanguageMode,
        onResult: (String) -> Unit,
        onError: (Int, String) -> Unit
    ) {
        mainHandler.post {
            pendingUtterance = null
            pendingSpeechCallback = null
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
            _isSpeaking.value = false
            abandonAudioFocus()

            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _isListening.value = false
                onError(
                    -1,
                    "Speech recognition service is unavailable on this device."
                )
                return@post
            }

            destroyRecognizer()
            _partialTranscript.value = ""
            _isListening.value = true

            val recognizer = try {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "createSpeechRecognizer failed", e)
                _isListening.value = false
                onError(-2, "Could not start speech recognizer.")
                return@post
            }
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsLevel.value = norm
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val message = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network error."
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech matched. Try speaking clearly."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                        else -> "Speech recognition error ($error)."
                    }
                    onError(error, message)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = best
                    if (best.isNotEmpty()) {
                        onResult(best)
                    } else {
                        onError(SpeechRecognizer.ERROR_NO_MATCH, "Could not hear anything clearly.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, LanguageDetector.sttLocaleTag(languageMode))
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "recognizer.startListening failed", e)
                _isListening.value = false
                destroyRecognizer()
                onError(-3, "Failed to open voice recognition: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            _isListening.value = false
            _rmsLevel.value = 0f
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
        }
    }

    private fun requestTransientAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        }
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    fun release() {
        mainHandler.post {
            pendingUtterance = null
            pendingSpeechCallback = null
            destroyRecognizer()
            abandonAudioFocus()
            tts?.stop()
            tts?.shutdown()
            tts = null
            ttsReady = false
            _isListening.value = false
            _isSpeaking.value = false
        }
    }
}
