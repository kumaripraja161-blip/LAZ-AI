package com.example.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import com.example.model.LanguageMode
import com.example.model.PendingDeviceAction

data class CommandExecutionResult(
    val handled: Boolean,
    val spokenResponse: String,
    val actionSummary: String? = null,
    val success: Boolean = true,
    val requiresConfirmation: PendingDeviceAction? = null
)

class DeviceControlManager(private val context: Context) {

    private val appContext = context.applicationContext

    fun execute(
        command: ParsedCommand,
        language: LanguageMode,
        originalPrompt: String,
        confirmedSensitiveAction: Boolean = false
    ): CommandExecutionResult {
        return when (command) {
            is ParsedCommand.OpenKnownApp -> openKnownApp(command.appKey, language)
            is ParsedCommand.OpenInstalledApp -> openInstalledApp(command.appQuery, language)
            is ParsedCommand.SearchGoogle -> searchGoogle(command.query, language)
            is ParsedCommand.VolumeUp -> adjustVolume(AudioManager.ADJUST_RAISE, language)
            is ParsedCommand.VolumeDown -> adjustVolume(AudioManager.ADJUST_LOWER, language)
            is ParsedCommand.VolumeMute -> adjustVolume(AudioManager.ADJUST_MUTE, language)
            is ParsedCommand.OpenSettings -> {
                if (!confirmedSensitiveAction) {
                    CommandExecutionResult(
                        handled = true,
                        spokenResponse = localize(
                            language,
                            en = "Please confirm if you want me to open Android Settings.",
                            hi = "कृपया पुष्टि करें कि क्या मैं Android सेटिंग्स खोलूँ।",
                            hinglish = "Confirm karein, kya main Android Settings open karun?"
                        ),
                        requiresConfirmation = PendingDeviceAction.OpenSystemSettings(
                            title = "Open Android Settings?",
                            description = "LAZ AI will open your device's system Settings screen.",
                            originalPrompt = originalPrompt,
                            language = language
                        )
                    )
                } else {
                    openSettingsNow(language)
                }
            }
            is ParsedCommand.ToggleFlashlight -> {
                if (!confirmedSensitiveAction) {
                    val actionWord = if (command.turnOn) "turn on" else "turn off"
                    val hiWord = if (command.turnOn) "चालू" else "बंद"
                    CommandExecutionResult(
                        handled = true,
                        spokenResponse = localize(
                            language,
                            en = "Please confirm to $actionWord your device flashlight.",
                            hi = "कृपया टॉर्च $hiWord करने की पुष्टि करें।",
                            hinglish = "Confirm karein, kya main flashlight ${if (command.turnOn) "on" else "off"} karun?"
                        ),
                        requiresConfirmation = PendingDeviceAction.ToggleFlashlight(
                            turnOn = command.turnOn,
                            title = if (command.turnOn) "Turn On Flashlight?" else "Turn Off Flashlight?",
                            description = "LAZ AI requests confirmation before changing the camera flash hardware state.",
                            originalPrompt = originalPrompt,
                            language = language
                        )
                    )
                } else {
                    setFlashlight(command.turnOn, language)
                }
            }
            is ParsedCommand.NavigateBack -> {
                CommandExecutionResult(
                    handled = true,
                    spokenResponse = localize(
                        language,
                        en = "Android restricts apps from pressing Back inside other apps without a system Accessibility Service. Returning to the main LAZ screen if you are in a sub-tab.",
                        hi = "Android सुरक्षा के कारण मैं अन्य ऐप्स में Back नहीं दबा सकती, लेकिन LAZ के अंदर मुख्य स्क्रीन पर वापस जा सकती हूँ।",
                        hinglish = "Android security ki wajah se main doosre apps me Back nahi daba sakti, par LAZ ke main screen par aa sakti hoon."
                    ),
                    actionSummary = "Back navigation handled inside LAZ AI",
                    success = true
                )
            }
            is ParsedCommand.GeminiChat -> CommandExecutionResult(handled = false, spokenResponse = "")
        }
    }

    fun executeConfirmed(action: PendingDeviceAction): CommandExecutionResult {
        return when (action) {
            is PendingDeviceAction.ToggleFlashlight -> setFlashlight(action.turnOn, action.language)
            is PendingDeviceAction.OpenSystemSettings -> openSettingsNow(action.language)
            is PendingDeviceAction.ClearHistory -> CommandExecutionResult(
                handled = true,
                spokenResponse = localize(
                    action.language,
                    en = "Conversation history cleared.",
                    hi = "चैट इतिहास साफ़ कर दिया गया है।",
                    hinglish = "Conversation history clear kar di gayi hai."
                ),
                actionSummary = "Cleared conversation history"
            )
        }
    }

    private fun openKnownApp(app: KnownApp, language: LanguageMode): CommandExecutionResult {
        val packageCandidates = when (app) {
            KnownApp.YOUTUBE -> listOf("com.google.android.youtube")
            KnownApp.CHROME -> listOf("com.android.chrome")
            KnownApp.CALCULATOR -> listOf("com.google.android.calculator", "com.android.calculator2")
            KnownApp.MAPS -> listOf("com.google.android.apps.maps")
            KnownApp.CLOCK -> listOf("com.google.android.deskclock", "com.android.deskclock")
            KnownApp.PLAY_STORE -> listOf("com.android.vending")
            KnownApp.CAMERA -> emptyList()
        }

        val pm = appContext.packageManager
        for (pkg in packageCandidates) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return startIntentSafely(
                    launchIntent,
                    language,
                    en = "Opening ${app.displayName}.",
                    hi = "${app.hindiName} खोल रही हूँ।",
                    hinglish = "${app.displayName} khol rahi hoon.",
                    summary = "Opened ${app.displayName}"
                )
            }
        }

        // Category / standard Intent fallbacks
        val fallbackIntent = when (app) {
            KnownApp.YOUTUBE -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))
            KnownApp.CHROME -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
            KnownApp.CALCULATOR -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
            KnownApp.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            KnownApp.MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
            KnownApp.CLOCK -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            KnownApp.PLAY_STORE -> Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store"))
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return startIntentSafely(
            fallbackIntent,
            language,
            en = "Opening ${app.displayName}.",
            hi = "${app.hindiName} खोल रही हूँ।",
            hinglish = "${app.displayName} open kar rahi hoon.",
            summary = "Opened ${app.displayName}"
        )
    }

    private fun openInstalledApp(query: String, language: LanguageMode): CommandExecutionResult {
        val pm = appContext.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val normalizedQuery = query.lowercase().trim()
        val match = apps.firstOrNull { resolveInfo ->
            val label = resolveInfo.loadLabel(pm).toString().lowercase()
            label == normalizedQuery || label.contains(normalizedQuery)
        }

        if (match != null) {
            val pkg = match.activityInfo.packageName
            val launchIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                val appLabel = match.loadLabel(pm).toString()
                return startIntentSafely(
                    launchIntent,
                    language,
                    en = "Opening $appLabel.",
                    hi = "$appLabel खोल रही हूँ।",
                    hinglish = "$appLabel open kar rahi hoon.",
                    summary = "Opened $appLabel"
                )
            }
        }

        return CommandExecutionResult(
            handled = true,
            spokenResponse = localize(
                language,
                en = "I couldn't find an installed app named $query on this device.",
                hi = "मुझे इस फ़ोन में $query नाम का कोई ऐप नहीं मिला।",
                hinglish = "Mujhe is phone me $query naam ka installed app nahi mila."
            ),
            success = false
        )
    }

    private fun searchGoogle(query: String, language: LanguageMode): CommandExecutionResult {
        val webSearch = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackUri = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val intentToUse = if (webSearch.resolveActivity(appContext.packageManager) != null) {
            webSearch
        } else {
            fallbackUri
        }

        return startIntentSafely(
            intentToUse,
            language,
            en = "Searching Google for $query.",
            hi = "गूगल पर $query खोज रही हूँ।",
            hinglish = "Google par $query search kar rahi hoon.",
            summary = "Google search: $query"
        )
    }

    private fun adjustVolume(direction: Int, language: LanguageMode): CommandExecutionResult {
        return try {
            val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI
            )
            when (direction) {
                AudioManager.ADJUST_RAISE -> CommandExecutionResult(
                    handled = true,
                    spokenResponse = localize(
                        language,
                        en = "Media volume increased.",
                        hi = "मीडिया वॉल्यूम बढ़ा दिया गया है।",
                        hinglish = "Volume badha diya gaya hai."
                    ),
                    actionSummary = "Increased media volume"
                )
                AudioManager.ADJUST_LOWER -> CommandExecutionResult(
                    handled = true,
                    spokenResponse = localize(
                        language,
                        en = "Media volume decreased.",
                        hi = "मीडिया वॉल्यूम कम कर दिया गया है।",
                        hinglish = "Volume kam kar diya gaya hai."
                    ),
                    actionSummary = "Decreased media volume"
                )
                else -> CommandExecutionResult(
                    handled = true,
                    spokenResponse = localize(
                        language,
                        en = "Media volume muted.",
                        hi = "मीडिया वॉल्यूम म्यूट कर दिया गया है।",
                        hinglish = "Volume mute kar diya hai."
                    ),
                    actionSummary = "Muted media volume"
                )
            }
        } catch (e: SecurityException) {
            Log.w("DeviceControl", "Volume adjustment restricted by system policy", e)
            CommandExecutionResult(
                handled = true,
                spokenResponse = localize(
                    language,
                    en = "Android's Do Not Disturb policy prevented changing volume.",
                    hi = "Do Not Disturb नियम के कारण वॉल्यूम नहीं बदला जा सका।",
                    hinglish = "Do Not Disturb setting ki wajah se volume change nahi ho paya."
                ),
                success = false
            )
        }
    }

    private fun openSettingsNow(language: LanguageMode): CommandExecutionResult {
        val intent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntentSafely(
            intent,
            language,
            en = "Opening Android Settings.",
            hi = "Android सेटिंग्स खोल रही हूँ।",
            hinglish = "Android Settings open kar rahi hoon.",
            summary = "Opened Android Settings"
        )
    }

    private fun setFlashlight(turnOn: Boolean, language: LanguageMode): CommandExecutionResult {
        if (!appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            return CommandExecutionResult(
                handled = true,
                spokenResponse = localize(
                    language,
                    en = "This device does not have a camera flashlight.",
                    hi = "इस डिवाइस में टॉर्च या कैमरा फ़्लैश उपलब्ध नहीं है।",
                    hinglish = "Is device me flashlight hardware available nahi hai."
                ),
                success = false
            )
        }
        return try {
            val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (cameraId == null) {
                CommandExecutionResult(
                    handled = true,
                    spokenResponse = localize(
                        language,
                        en = "No controllable flashlight unit was found.",
                        hi = "कोई नियंत्रित करने योग्य फ़्लैशलाइट नहीं मिली।",
                        hinglish = "Flashlight unit nahi mila."
                    ),
                    success = false
                )
            } else {
                cameraManager.setTorchMode(cameraId, turnOn)
                CommandExecutionResult(
                    handled = true,
                    spokenResponse = if (turnOn) {
                        localize(
                            language,
                            en = "Flashlight turned on.",
                            hi = "टॉर्च चालू कर दी गई है।",
                            hinglish = "Flashlight on kar di hai."
                        )
                    } else {
                        localize(
                            language,
                            en = "Flashlight turned off.",
                            hi = "टॉर्च बंद कर दी गई है।",
                            hinglish = "Flashlight off kar di hai."
                        )
                    },
                    actionSummary = if (turnOn) "Flashlight ON" else "Flashlight OFF"
                )
            }
        } catch (e: Exception) {
            Log.e("DeviceControl", "Failed to toggle torch", e)
            CommandExecutionResult(
                handled = true,
                spokenResponse = localize(
                    language,
                    en = "Couldn't toggle flashlight right now: ${e.localizedMessage ?: "camera busy"}",
                    hi = "अभी टॉर्च चालू या बंद नहीं हो सकी।",
                    hinglish = "Abhi flashlight toggle nahi ho saki."
                ),
                success = false
            )
        }
    }

    private fun startIntentSafely(
        intent: Intent,
        language: LanguageMode,
        en: String,
        hi: String,
        hinglish: String,
        summary: String
    ): CommandExecutionResult {
        return try {
            appContext.startActivity(intent)
            CommandExecutionResult(
                handled = true,
                spokenResponse = localize(language, en, hi, hinglish),
                actionSummary = summary,
                success = true
            )
        } catch (e: Exception) {
            Log.e("DeviceControl", "Failed to launch intent", e)
            CommandExecutionResult(
                handled = true,
                spokenResponse = localize(
                    language,
                    en = "No compatible app was found on this device to complete that action.",
                    hi = "इस कार्य को पूरा करने के लिए कोई उपयुक्त ऐप नहीं मिला।",
                    hinglish = "Is action ke liye phone me compatible app nahi mila."
                ),
                success = false
            )
        }
    }

    private fun localize(language: LanguageMode, en: String, hi: String, hinglish: String): String {
        return when (language) {
            LanguageMode.HI -> hi
            LanguageMode.HINGLISH -> hinglish
            LanguageMode.EN, LanguageMode.AUTO -> en
        }
    }
}
