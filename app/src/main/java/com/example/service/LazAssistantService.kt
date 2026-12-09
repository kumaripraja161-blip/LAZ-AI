package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ConversationRepository
import com.example.data.GeminiBrainRepository
import com.example.data.LocalSettingsStore
import com.example.model.LanguageMode
import com.example.model.MessageRole
import com.example.model.SourceMode
import com.example.model.WakeServiceStatus
import com.example.voice.DeviceControlManager
import com.example.voice.LanguageDetector
import com.example.voice.LazSpeechCoordinator
import com.example.voice.ParsedCommand
import com.example.voice.VoiceCommandParser
import com.example.voice.WakeWordEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "LazAssistantService"

class LazAssistantService : Service() {

    companion object {
        const val CHANNEL_ID = "laz_assistant_channel"
        const val NOTIFICATION_ID = 4041
        const val ACTION_START = "com.example.action.START_LAZ_ASSISTANT"
        const val ACTION_STOP = "com.example.action.STOP_LAZ_ASSISTANT"
        const val ACTION_TAP_TO_LISTEN = "com.example.action.TAP_TO_LISTEN"

        fun start(context: Context) {
            val intent = Intent(context, LazAssistantService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LazAssistantService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var wakeWordEngine: WakeWordEngine
    private lateinit var speechCoordinator: LazSpeechCoordinator
    private lateinit var deviceControlManager: DeviceControlManager
    private lateinit var localSettingsStore: LocalSettingsStore
    private lateinit var geminiBrain: GeminiBrainRepository
    private var conversationRepository: ConversationRepository? = null

    private var settingsJob: Job? = null
    private var activeCommandCycle = false
    private var currentLanguage = LanguageMode.AUTO
    private var ttsEnabled = true
    private var speechRate = 1.0f

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    override fun onCreate() {
        super.onCreate()
        wakeWordEngine = WakeWordEngine()
        speechCoordinator = LazSpeechCoordinator(this)
        deviceControlManager = DeviceControlManager(this)
        localSettingsStore = LocalSettingsStore(this)
        geminiBrain = GeminiBrainRepository()
        conversationRepository = try {
            ConversationRepository(this)
        } catch (e: Exception) {
            Log.w(TAG, "Firestore repo unavailable in service", e)
            null
        }
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAssistantAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TAP_TO_LISTEN -> {
                if (hasRecordAudioPermission()) {
                    ensureForegroundStarted("Tap-to-listen triggered…")
                    triggerWakeAndCommandCycle(fromManualTap = true)
                } else {
                    stopAssistantAndSelf()
                }
                return START_NOT_STICKY
            }
            else -> {
                if (!hasRecordAudioPermission()) {
                    Log.w(TAG, "RECORD_AUDIO permission missing; refusing to start service.")
                    LazAssistantBus.updateServiceState(
                        running = false,
                        status = WakeServiceStatus.ERROR,
                        statusDetail = "Microphone permission is required for Background Assistant."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureForegroundStarted("Listening locally for \"Hey LAZ\"")
                observeSettingsAndStartWakeLoop()
                return START_NOT_STICKY
            }
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensureForegroundStarted(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun observeSettingsAndStartWakeLoop() {
        settingsJob?.cancel()
        settingsJob = serviceScope.launch {
            localSettingsStore.settingsFlow.collect { settings ->
                currentLanguage = settings.languageMode
                ttsEnabled = settings.ttsEnabled
                speechRate = settings.speechRate
                wakeWordEngine.sensitivity = settings.wakeWordSensitivity
                wakeWordEngine.enrolledTemplate = settings.enrolledWakeTemplate
            }
        }
        startWakeWordListening()
    }

    private fun startWakeWordListening() {
        if (activeCommandCycle) return
        if (!hasRecordAudioPermission()) {
            stopAssistantAndSelf()
            return
        }

        LazAssistantBus.updateServiceState(
            running = true,
            status = WakeServiceStatus.LISTENING_WAKE_WORD,
            statusDetail = "Listening on-device for \"Hey LAZ\""
        )
        updateNotification("Listening locally for \"Hey LAZ\"")

        wakeWordEngine.start(
            scope = serviceScope,
            onAudioLevel = { level ->
                LazAssistantBus.updateServiceState(micLevel = level)
            },
            onWakeWordDetected = {
                serviceScope.launch {
                    triggerWakeAndCommandCycle(fromManualTap = false)
                }
            },
            onMicInterrupted = { reason ->
                LazAssistantBus.updateServiceState(
                    running = true,
                    status = WakeServiceStatus.PAUSED_MIC_BUSY,
                    micLevel = 0f,
                    statusDetail = reason
                )
                updateNotification("Mic paused: $reason")
            }
        )
    }

    private fun triggerWakeAndCommandCycle(fromManualTap: Boolean) {
        if (activeCommandCycle) return
        activeCommandCycle = true
        wakeWordEngine.stop()
        requestTransientAudioFocus()

        LazAssistantBus.updateServiceState(
            running = true,
            status = WakeServiceStatus.WAKE_DETECTED,
            lastWakeWordAt = System.currentTimeMillis(),
            statusDetail = if (fromManualTap) "Tap-to-Listen activated" else "\"Hey LAZ\" detected!"
        )
        updateNotification("Yes, I'm listening…")

        val greeting = when (currentLanguage) {
            LanguageMode.HI -> "हाँ, बोलिए।"
            LanguageMode.HINGLISH -> "Haan, boliye."
            else -> "Yes, I'm listening."
        }

        val startRecognition = {
            LazAssistantBus.updateServiceState(
                status = WakeServiceStatus.LISTENING_COMMAND,
                statusDetail = "Listening for your command…"
            )
            speechCoordinator.startListening(
                languageMode = currentLanguage,
                onResult = { spokenText ->
                    handleSpokenCommand(spokenText)
                },
                onError = { _, errMsg ->
                    Log.w(TAG, "Background SpeechRecognizer error: $errMsg")
                    LazAssistantBus.updateServiceState(
                        status = WakeServiceStatus.ERROR,
                        statusDetail = "$errMsg Use Tap to Listen to retry."
                    )
                    activeCommandCycle = false
                    abandonAudioFocus()
                    serviceScope.launch {
                        delay(1500)
                        if (LazAssistantBus.state.value.running) {
                            startWakeWordListening()
                        }
                    }
                }
            )
        }

        if (ttsEnabled) {
            speechCoordinator.speak(greeting, currentLanguage, speechRate) {
                startRecognition()
            }
        } else {
            startRecognition()
        }
    }

    private fun handleSpokenCommand(spokenText: String) {
        serviceScope.launch {
            LazAssistantBus.updateServiceState(
                status = WakeServiceStatus.PROCESSING,
                statusDetail = "Processing: \"$spokenText\""
            )
            updateNotification("Processing: $spokenText")

            val detectedLang = LanguageDetector.detect(spokenText, currentLanguage)
            val uid = Firebase.auth.currentUser?.uid
            if (uid != null) {
                conversationRepository?.addMessage(
                    userId = uid,
                    role = MessageRole.USER,
                    content = spokenText,
                    languageMode = detectedLang,
                    sourceMode = SourceMode.WAKE_WORD
                )
            }

            val parsed = VoiceCommandParser.parse(spokenText, detectedLang)
            var actionSummary: String? = null
            val replyText = when (parsed) {
                is ParsedCommand.GeminiChat -> {
                    try {
                        geminiBrain.generateReplyOnce(
                            userText = parsed.prompt,
                            targetLanguage = detectedLang
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Gemini failed in background service", e)
                        when (detectedLang) {
                            LanguageMode.HI -> "माफ़ कीजिए, अभी AI से कनेक्ट नहीं हो पा रहा है।"
                            LanguageMode.HINGLISH -> "Sorry, abhi AI se connect nahi ho pa raha hai."
                            else -> "Sorry, I couldn't reach Gemini right now: ${e.localizedMessage ?: "network error"}"
                        }
                    }
                }
                else -> {
                    val execResult = deviceControlManager.execute(
                        command = parsed,
                        language = detectedLang,
                        originalPrompt = spokenText,
                        confirmedSensitiveAction = false
                    )
                    actionSummary = execResult.actionSummary
                    execResult.spokenResponse
                }
            }

            if (uid != null) {
                conversationRepository?.addMessage(
                    userId = uid,
                    role = MessageRole.ASSISTANT,
                    content = replyText,
                    languageMode = detectedLang,
                    sourceMode = SourceMode.WAKE_WORD,
                    actionSummary = actionSummary
                )
            }

            LazAssistantBus.updateServiceState(
                status = WakeServiceStatus.SPEAKING,
                statusDetail = replyText
            )
            updateNotification(replyText.take(90))

            val finishCycle = {
                activeCommandCycle = false
                abandonAudioFocus()
                if (LazAssistantBus.state.value.running) {
                    startWakeWordListening()
                }
            }

            if (ttsEnabled) {
                speechCoordinator.speak(replyText, detectedLang, speechRate) {
                    finishCycle()
                }
            } else {
                delay(800)
                finishCycle()
            }
        }
    }

    private fun stopAssistantAndSelf() {
        settingsJob?.cancel()
        wakeWordEngine.stop()
        speechCoordinator.stopListening()
        speechCoordinator.stopSpeaking()
        activeCommandCycle = false
        abandonAudioFocus()
        LazAssistantBus.updateServiceState(
            running = false,
            status = WakeServiceStatus.STOPPED,
            micLevel = 0f,
            statusDetail = "Background assistant stopped"
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LazAssistantService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val listenIntent = Intent(this, LazAssistantService::class.java).apply {
            action = ACTION_TAP_TO_LISTEN
        }
        val listenPending = PendingIntent.getService(
            this,
            2,
            listenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("LAZ AI Background Assistant")
            .setContentText(contentText)
            .setContentIntent(openAppPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_media_play,
                getString(R.string.notification_listen_action),
                listenPending
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.notification_stop_action),
                stopPending
            )
            .build()
    }

    override fun onDestroy() {
        wakeWordEngine.stop()
        speechCoordinator.release()
        serviceScope.cancel()
        LazAssistantBus.updateServiceState(
            running = false,
            status = WakeServiceStatus.STOPPED,
            micLevel = 0f,
            statusDetail = "Background assistant stopped"
        )
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
