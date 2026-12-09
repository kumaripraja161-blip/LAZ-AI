package com.example.ui.viewmodel

import android.speech.SpeechRecognizer
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ConversationRepository
import com.example.data.DeviceLocalSettings
import com.example.data.GeminiBrainRepository
import com.example.data.LocalSettingsStore
import com.example.model.BackgroundServiceState
import com.example.model.ConversationMessage
import com.example.model.HandGesture
import com.example.model.HandTrackingState
import com.example.model.LanguageMode
import com.example.model.MessageRole
import com.example.model.PendingDeviceAction
import com.example.model.RobotMood
import com.example.model.SourceMode
import com.example.model.UiState
import com.example.model.UserPreferences
import com.example.service.LazAssistantBus
import com.example.voice.DeviceControlManager
import com.example.voice.LanguageDetector
import com.example.voice.LazSpeechCoordinator
import com.example.voice.ParsedCommand
import com.example.voice.VoiceCommandParser
import com.example.voice.WakeWordEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "LazAssistantVM"
private const val STOP_TIMEOUT_MS = 5000L

class LazAssistantViewModel(
    private val conversationRepository: ConversationRepository,
    private val localSettingsStore: LocalSettingsStore,
    private val geminiBrain: GeminiBrainRepository,
    private val deviceControlManager: DeviceControlManager,
    private val speechCoordinator: LazSpeechCoordinator,
    val currentUserId: String
) : ViewModel() {

    val messagesState: StateFlow<UiState<List<ConversationMessage>>> =
        conversationRepository.observeMessages(currentUserId)
            .map<List<ConversationMessage>, UiState<List<ConversationMessage>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing messages", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load conversation history."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val preferencesState: StateFlow<UserPreferences> =
        conversationRepository.observePreferences(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Preferences stream fallback to defaults", firestoreError ?: error)
                emit(UserPreferences(userId = currentUserId))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UserPreferences(userId = currentUserId)
            )

    val localSettings: StateFlow<DeviceLocalSettings> =
        localSettingsStore.settingsFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = DeviceLocalSettings()
        )

    val backgroundServiceState: StateFlow<BackgroundServiceState> = LazAssistantBus.state
    val isListening: StateFlow<Boolean> = speechCoordinator.isListening
    val isSpeaking: StateFlow<Boolean> = speechCoordinator.isSpeaking
    val partialTranscript: StateFlow<String> = speechCoordinator.partialTranscript
    val micRmsLevel: StateFlow<Float> = speechCoordinator.rmsLevel

    private val _robotMood = MutableStateFlow(RobotMood.IDLE)
    val robotMood: StateFlow<RobotMood> = _robotMood.asStateFlow()

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    private val _handTracking = MutableStateFlow(HandTrackingState())
    val handTracking: StateFlow<HandTrackingState> = _handTracking.asStateFlow()

    private val _pendingAction = MutableStateFlow<PendingDeviceAction?>(null)
    val pendingAction: StateFlow<PendingDeviceAction?> = _pendingAction.asStateFlow()

    private val _isEnrollingWakeWord = MutableStateFlow(false)
    val isEnrollingWakeWord: StateFlow<Boolean> = _isEnrollingWakeWord.asStateFlow()

    private val _enrollmentLevel = MutableStateFlow(0f)
    val enrollmentLevel: StateFlow<Float> = _enrollmentLevel.asStateFlow()

    private val _foregroundMicLevel = MutableStateFlow(0f)
    val foregroundMicLevel: StateFlow<Float> = _foregroundMicLevel.asStateFlow()

    private val enrollmentEngine = WakeWordEngine()
    private val foregroundWakeEngine = WakeWordEngine()

    private var generationJob: Job? = null
    private var moodResetJob: Job? = null
    private var wakeResumeJob: Job? = null
    private var lastGestureReactionMs = 0L

    private var isForegroundVisible = false
    private var hasMicPermission = false
    private var isForegroundWakeRunning = false
    private var isForegroundWakeCycleActive = false
    private var hasGreetedOnStartup = false

    init {
        viewModelScope.launch {
            preferencesState.collect { prefs ->
                localSettingsStore.updateFromPreferences(
                    languageMode = prefs.parsedLanguage,
                    ttsEnabled = prefs.ttsEnabled,
                    speechRate = prefs.speechRate.toFloat(),
                    wakeWordSensitivity = prefs.wakeWordSensitivity.toFloat()
                )
            }
        }

        viewModelScope.launch {
            localSettings.collect { local ->
                foregroundWakeEngine.sensitivity = local.wakeWordSensitivity
                foregroundWakeEngine.enrolledTemplate = local.enrolledWakeTemplate
            }
        }

        viewModelScope.launch {
            backgroundServiceState.collect { bg ->
                if (bg.running) {
                    stopForegroundWake()
                } else {
                    scheduleForegroundWakeSync()
                }
            }
        }

        viewModelScope.launch {
            speechCoordinator.isListening.collect { listening ->
                if (listening) {
                    stopForegroundWake()
                    _robotMood.value = RobotMood.LISTENING
                } else {
                    if (_robotMood.value == RobotMood.LISTENING && generationJob?.isActive != true) {
                        _robotMood.value = RobotMood.IDLE
                    }
                    scheduleForegroundWakeSync()
                }
            }
        }

        viewModelScope.launch {
            speechCoordinator.isSpeaking.collect { speaking ->
                if (speaking) {
                    stopForegroundWake()
                    _robotMood.value = RobotMood.SPEAKING
                } else {
                    if (_robotMood.value == RobotMood.SPEAKING) {
                        _robotMood.value = RobotMood.IDLE
                    }
                    scheduleForegroundWakeSync()
                }
            }
        }
    }

    fun updateForegroundWakeEligibility(visible: Boolean, micGranted: Boolean) {
        isForegroundVisible = visible
        hasMicPermission = micGranted
        if (!visible || !micGranted) {
            stopForegroundWake()
        } else {
            scheduleForegroundWakeSync()
        }
    }

    fun greetOnStartupIfNeeded(micGranted: Boolean) {
        hasMicPermission = micGranted
        isForegroundVisible = true
        if (hasGreetedOnStartup) {
            scheduleForegroundWakeSync()
            return
        }
        hasGreetedOnStartup = true

        val prefs = preferencesState.value
        if (!prefs.ttsEnabled) {
            scheduleForegroundWakeSync()
            return
        }

        stopForegroundWake()
        val lang = prefs.parsedLanguage
        val greeting = when {
            micGranted && lang == LanguageMode.HI ->
                "नमस्ते! मैं LAZ हूँ। बात करने के लिए Hey LAZ बोलें या मेरी आँखों पर टैप करें।"
            micGranted && lang == LanguageMode.HINGLISH ->
                "Hi! Main LAZ hoon. Baat karne ke liye Hey LAZ bolein ya meri eyes par tap karein."
            micGranted ->
                "Hi! I'm LAZ. Say Hey LAZ or tap my eyes to talk with me."
            lang == LanguageMode.HI ->
                "नमस्ते! मैं LAZ हूँ। बात करने के लिए मेरी आँखों पर टैप करें।"
            lang == LanguageMode.HINGLISH ->
                "Hi! Main LAZ hoon. Baat karne ke liye meri eyes par tap karein."
            else ->
                "Hi! I'm LAZ. Tap my eyes to talk with me, or swipe up for controls."
        }
        speechCoordinator.speak(greeting, lang, prefs.speechRate.toFloat()) {
            scheduleForegroundWakeSync()
        }
    }

    fun speakMicPermissionNotice() {
        val prefs = preferencesState.value
        if (!prefs.ttsEnabled) return
        val lang = prefs.parsedLanguage
        val msg = when (lang) {
            LanguageMode.HI -> "मुझसे बात करने के लिए कृपया माइक्रोफ़ोन की अनुमति दें।"
            LanguageMode.HINGLISH -> "Mujhse baat karne ke liye please microphone allow karein."
            else -> "Please allow microphone access so we can talk."
        }
        speechCoordinator.speak(msg, lang, prefs.speechRate.toFloat())
    }

    fun testVoice() {
        val prefs = preferencesState.value
        val lang = prefs.parsedLanguage
        val sample = when (lang) {
            LanguageMode.HI -> "नमस्ते! LAZ AI की आवाज़ बिल्कुल सही काम कर रही है।"
            LanguageMode.HINGLISH -> "Hello! LAZ AI ki voice bilkul sahi kaam kar rahi hai."
            else -> "Hello! LAZ AI voice is active. Say Hey LAZ or tap my eyes anytime."
        }
        stopForegroundWake()
        speechCoordinator.speak(sample, lang, prefs.speechRate.toFloat()) {
            scheduleForegroundWakeSync()
        }
    }

    private fun stopForegroundWake() {
        wakeResumeJob?.cancel()
        if (isForegroundWakeRunning) {
            foregroundWakeEngine.stop()
            isForegroundWakeRunning = false
        }
        _foregroundMicLevel.value = 0f
    }

    private fun scheduleForegroundWakeSync(delayMs: Long = 320L) {
        wakeResumeJob?.cancel()
        wakeResumeJob = viewModelScope.launch {
            delay(delayMs)
            val canListenWakeWord =
                isForegroundVisible &&
                    hasMicPermission &&
                    !backgroundServiceState.value.running &&
                    !isListening.value &&
                    !isSpeaking.value &&
                    !isEnrollingWakeWord.value &&
                    !isForegroundWakeCycleActive &&
                    generationJob?.isActive != true

            if (!canListenWakeWord) {
                stopForegroundWake()
                return@launch
            }
            if (isForegroundWakeRunning) return@launch

            isForegroundWakeRunning = true
            foregroundWakeEngine.sensitivity = localSettings.value.wakeWordSensitivity
            foregroundWakeEngine.enrolledTemplate = localSettings.value.enrolledWakeTemplate
            foregroundWakeEngine.start(
                scope = viewModelScope,
                onAudioLevel = { level ->
                    _foregroundMicLevel.value = level
                },
                onWakeWordDetected = {
                    viewModelScope.launch {
                        if (!isForegroundVisible || backgroundServiceState.value.running) return@launch
                        startVoiceInput(triggeredByWakeWord = true)
                    }
                },
                onMicInterrupted = { reason ->
                    Log.w(TAG, "Foreground wake mic interrupted: $reason")
                    isForegroundWakeRunning = false
                    _foregroundMicLevel.value = 0f
                }
            )
        }
    }

    fun dismissError() {
        _errorBanner.value = null
        if (_robotMood.value == RobotMood.ERROR) {
            _robotMood.value = RobotMood.IDLE
        }
    }

    fun dismissStatus() {
        _statusMessage.value = null
    }

    fun sendUserMessage(rawText: String, sourceMode: SourceMode = SourceMode.TEXT) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        _errorBanner.value = null
        stopForegroundWake()
        val prefs = preferencesState.value
        val activeLang = LanguageDetector.detect(text, prefs.parsedLanguage)

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            val currentMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()
            conversationRepository.addMessage(
                userId = currentUserId,
                role = MessageRole.USER,
                content = text,
                languageMode = activeLang,
                sourceMode = sourceMode
            ).onFailure { e ->
                _errorBanner.value = e.localizedMessage ?: "Failed to save message."
            }

            val parsed = VoiceCommandParser.parse(text, activeLang)
            if (parsed !is ParsedCommand.GeminiChat) {
                val result = deviceControlManager.execute(
                    command = parsed,
                    language = activeLang,
                    originalPrompt = text,
                    confirmedSensitiveAction = false
                )
                if (result.requiresConfirmation != null) {
                    _pendingAction.value = result.requiresConfirmation
                    _robotMood.value = RobotMood.THINKING
                    if (prefs.ttsEnabled) {
                        speechCoordinator.speak(result.spokenResponse, activeLang, prefs.speechRate.toFloat()) {
                            scheduleForegroundWakeSync()
                        }
                    }
                    return@launch
                }

                saveAndSpeakAssistantReply(
                    replyText = result.spokenResponse,
                    language = activeLang,
                    sourceMode = sourceMode,
                    actionSummary = result.actionSummary,
                    isSuccess = result.success
                )
                return@launch
            }

            // Gemini AI via Firebase AI Logic
            _robotMood.value = RobotMood.THINKING
            _streamingReply.value = ""
            try {
                var finalReply = ""
                geminiBrain.streamReply(
                    userText = parsed.prompt,
                    targetLanguage = activeLang,
                    recentMessages = currentMessages
                ).collect { accumulated ->
                    finalReply = accumulated
                    _streamingReply.value = accumulated
                }

                _streamingReply.value = ""
                if (finalReply.isNotBlank()) {
                    saveAndSpeakAssistantReply(
                        replyText = finalReply,
                        language = activeLang,
                        sourceMode = sourceMode,
                        actionSummary = null,
                        isSuccess = true
                    )
                } else {
                    val emptyMsg = "Gemini returned an empty response."
                    setTemporaryMood(RobotMood.ERROR)
                    _errorBanner.value = emptyMsg
                    speakFailureNotice(activeLang, prefs, emptyMsg)
                }
            } catch (e: TimeoutCancellationException) {
                _streamingReply.value = ""
                setTemporaryMood(RobotMood.ERROR)
                val msg = "AI response timed out. Please check your network and try again."
                _errorBanner.value = msg
                speakFailureNotice(activeLang, prefs, msg)
            } catch (e: CancellationException) {
                _streamingReply.value = ""
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini AI request failed", e)
                _streamingReply.value = ""
                setTemporaryMood(RobotMood.ERROR)
                val msg = e.localizedMessage ?: "Unable to reach Gemini AI right now."
                _errorBanner.value = msg
                speakFailureNotice(
                    activeLang,
                    prefs,
                    when (activeLang) {
                        LanguageMode.HI -> "माफ़ कीजिए, अभी इंटरनेट या AI से कनेक्ट नहीं हो पा रहा है।"
                        LanguageMode.HINGLISH -> "Sorry, abhi AI se connect nahi ho pa raha hai. Internet check karein."
                        else -> "Sorry, I couldn't reach Gemini right now. Please check your internet connection."
                    }
                )
            }
        }
    }

    private fun speakFailureNotice(lang: LanguageMode, prefs: UserPreferences, spokenText: String) {
        if (prefs.ttsEnabled) {
            speechCoordinator.speak(spokenText, lang, prefs.speechRate.toFloat()) {
                scheduleForegroundWakeSync()
            }
        } else {
            scheduleForegroundWakeSync()
        }
    }

    private suspend fun saveAndSpeakAssistantReply(
        replyText: String,
        language: LanguageMode,
        sourceMode: SourceMode,
        actionSummary: String?,
        isSuccess: Boolean
    ) {
        val prefs = preferencesState.value
        conversationRepository.addMessage(
            userId = currentUserId,
            role = MessageRole.ASSISTANT,
            content = replyText,
            languageMode = language,
            sourceMode = sourceMode,
            actionSummary = actionSummary
        ).onFailure { e ->
            _errorBanner.value = e.localizedMessage ?: "Failed to save assistant reply."
        }

        if (prefs.ttsEnabled) {
            speechCoordinator.speak(replyText, language, prefs.speechRate.toFloat()) {
                scheduleForegroundWakeSync()
            }
        } else {
            setTemporaryMood(if (isSuccess) RobotMood.HAPPY else RobotMood.ERROR)
            scheduleForegroundWakeSync()
        }
    }

    fun startVoiceInput(triggeredByWakeWord: Boolean = false) {
        val prefs = preferencesState.value
        if (backgroundServiceState.value.running) {
            val notice = "Background Assistant is active. Say \"Hey LAZ\" or swipe up to stop it."
            _statusMessage.value = notice
            if (prefs.ttsEnabled) {
                speechCoordinator.speak(notice, prefs.parsedLanguage, prefs.speechRate.toFloat())
            }
            return
        }
        if (isForegroundWakeCycleActive) return

        _errorBanner.value = null
        stopForegroundWake()
        isForegroundWakeCycleActive = true

        val prefLang = prefs.parsedLanguage

        val beginListening = {
            if (!isForegroundVisible || backgroundServiceState.value.running) {
                isForegroundWakeCycleActive = false
            } else {
                speechCoordinator.startListening(
                    languageMode = prefLang,
                    onResult = { spokenText ->
                        isForegroundWakeCycleActive = false
                        sendUserMessage(
                            spokenText,
                            if (triggeredByWakeWord) SourceMode.WAKE_WORD else SourceMode.VOICE
                        )
                    },
                    onError = { errorCode, errMsg ->
                        isForegroundWakeCycleActive = false
                        if (errorCode == -1) {
                            setTemporaryMood(RobotMood.ERROR)
                            _errorBanner.value = errMsg
                            val unavailableReply = when (prefLang) {
                                LanguageMode.HI -> "इस डिवाइस पर वॉइस रिकग्निशन उपलब्ध नहीं है। टाइप करने के लिए ऊपर स्वाइप करें।"
                                LanguageMode.HINGLISH -> "Is device par voice recognition available nahi hai. Type karne ke liye swipe up karein."
                                else -> "Voice recognition isn't available on this device. Swipe up to chat by text."
                            }
                            speakFailureNotice(prefLang, prefs, unavailableReply)
                        } else if (!triggeredByWakeWord) {
                            setTemporaryMood(RobotMood.ERROR)
                            _errorBanner.value = errMsg
                            val retryReply = if (
                                errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                                errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            ) {
                                when (prefLang) {
                                    LanguageMode.HI -> "मैं समझ नहीं पाई। फिर से बोलने के लिए मेरी आँखों पर टैप करें।"
                                    LanguageMode.HINGLISH -> "Main sun nahi payi. Dobara bolne ke liye meri eyes par tap karein."
                                    else -> "I didn't catch that. Tap my eyes to try again, or swipe up to type."
                                }
                            } else {
                                errMsg
                            }
                            speakFailureNotice(prefLang, prefs, retryReply)
                        } else {
                            // Wake-word false alarm or silence timeout: quietly resume wake listening
                            setTemporaryMood(RobotMood.IDLE, durationMs = 200L)
                            scheduleForegroundWakeSync(delayMs = 500L)
                        }
                    }
                )
            }
        }

        if (prefs.ttsEnabled) {
            val prompt = when (prefLang) {
                LanguageMode.HI -> "हाँ, बोलिए।"
                LanguageMode.HINGLISH -> "Haan, boliye."
                else -> "Yes, I'm listening."
            }
            speechCoordinator.speak(prompt, prefLang, prefs.speechRate.toFloat()) {
                beginListening()
            }
        } else {
            beginListening()
        }
    }

    fun stopVoiceInput() {
        isForegroundWakeCycleActive = false
        speechCoordinator.stopListening()
        scheduleForegroundWakeSync()
    }

    fun stopSpeaking() {
        isForegroundWakeCycleActive = false
        speechCoordinator.stopSpeaking()
        _robotMood.value = RobotMood.IDLE
        scheduleForegroundWakeSync()
    }

    fun confirmPendingAction() {
        val action = _pendingAction.value ?: return
        _pendingAction.value = null
        viewModelScope.launch {
            if (action is PendingDeviceAction.ClearHistory) {
                conversationRepository.clearAllMessages(currentUserId)
                    .onSuccess {
                        _statusMessage.value = "Conversation history cleared."
                        setTemporaryMood(RobotMood.HAPPY)
                    }
                    .onFailure { e ->
                        _errorBanner.value = e.localizedMessage ?: "Failed to clear history."
                        setTemporaryMood(RobotMood.ERROR)
                    }
                return@launch
            }

            val result = deviceControlManager.executeConfirmed(action)
            saveAndSpeakAssistantReply(
                replyText = result.spokenResponse,
                language = action.language,
                sourceMode = SourceMode.TEXT,
                actionSummary = result.actionSummary,
                isSuccess = result.success
            )
        }
    }

    fun dismissPendingAction() {
        _pendingAction.value = null
        _robotMood.value = RobotMood.IDLE
    }

    fun requestClearHistory() {
        val lang = preferencesState.value.parsedLanguage
        _pendingAction.value = PendingDeviceAction.ClearHistory(
            title = "Clear Conversation History?",
            description = "This will permanently delete all saved LAZ AI messages from your cloud account.",
            originalPrompt = "clear history",
            language = lang
        )
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            conversationRepository.deleteMessage(currentUserId, messageId)
                .onFailure { e ->
                    _errorBanner.value = e.localizedMessage ?: "Failed to delete message."
                }
        }
    }

    fun updateLanguage(mode: LanguageMode) {
        val current = preferencesState.value
        savePreferences(current.copy(languagePreference = mode.name))
    }

    fun updateTtsEnabled(enabled: Boolean) {
        if (!enabled) speechCoordinator.stopSpeaking()
        val current = preferencesState.value
        savePreferences(current.copy(ttsEnabled = enabled))
    }

    fun updateSpeechRate(rate: Float) {
        val current = preferencesState.value
        savePreferences(current.copy(speechRate = rate.toDouble().coerceIn(0.5, 2.0)))
    }

    fun updateWakeWordSensitivity(sensitivity: Float) {
        val current = preferencesState.value
        savePreferences(current.copy(wakeWordSensitivity = sensitivity.toDouble().coerceIn(0.2, 0.95)))
    }

    fun setHandTrackingActive(active: Boolean) {
        _handTracking.value = if (active) {
            _handTracking.value.copy(active = true)
        } else {
            HandTrackingState(active = false)
        }
        val current = preferencesState.value
        if (current.handTrackingEnabled != active) {
            savePreferences(current.copy(handTrackingEnabled = active))
        }
    }

    fun onHandTrackingUpdated(state: HandTrackingState) {
        _handTracking.value = state
        if (!state.active || !state.handDetected) return
        val now = System.currentTimeMillis()
        if (now - lastGestureReactionMs > 5500L &&
            (state.gesture == HandGesture.THUMBS_UP || state.gesture == HandGesture.OPEN_PALM)
        ) {
            lastGestureReactionMs = now
            setTemporaryMood(RobotMood.HAPPY, durationMs = 1500L)
            _statusMessage.value = when (state.gesture) {
                HandGesture.THUMBS_UP -> "Gesture detected: Thumbs Up!"
                HandGesture.OPEN_PALM -> "Gesture detected: Open Palm!"
                else -> null
            }
        }
    }

    fun enrollWakeWord() {
        if (_isEnrollingWakeWord.value) return
        stopForegroundWake()
        _errorBanner.value = null
        _isEnrollingWakeWord.value = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val result = enrollmentEngine.recordEnrollmentTemplate { level ->
                _enrollmentLevel.value = level
            }
            _isEnrollingWakeWord.value = false
            _enrollmentLevel.value = 0f
            result.onSuccess { template ->
                localSettingsStore.saveEnrolledWakeTemplate(template)
                _statusMessage.value = "Voiceprint saved! LAZ will now match your \"Hey LAZ\" voice locally."
                scheduleForegroundWakeSync()
            }.onFailure { e ->
                _errorBanner.value = e.localizedMessage ?: "Voice enrollment failed."
                scheduleForegroundWakeSync()
            }
        }
    }

    fun clearEnrolledWakeWord() {
        viewModelScope.launch {
            localSettingsStore.clearEnrolledWakeTemplate()
            _statusMessage.value = "Custom voiceprint cleared. Using default acoustic Hey LAZ detector."
        }
    }

    private fun savePreferences(updated: UserPreferences) {
        viewModelScope.launch {
            localSettingsStore.updateFromPreferences(
                languageMode = updated.parsedLanguage,
                ttsEnabled = updated.ttsEnabled,
                speechRate = updated.speechRate.toFloat(),
                wakeWordSensitivity = updated.wakeWordSensitivity.toFloat()
            )
            conversationRepository.savePreferences(currentUserId, updated)
                .onFailure { e ->
                    _errorBanner.value = e.localizedMessage ?: "Failed to sync settings."
                }
        }
    }

    private fun setTemporaryMood(mood: RobotMood, durationMs: Long = 2200L) {
        moodResetJob?.cancel()
        _robotMood.value = mood
        moodResetJob = viewModelScope.launch {
            delay(durationMs)
            if (_robotMood.value == mood) {
                _robotMood.value = RobotMood.IDLE
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopForegroundWake()
        enrollmentEngine.stop()
        speechCoordinator.release()
    }
}
