package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.ConversationRepository
import com.example.data.GeminiBrainRepository
import com.example.data.LocalSettingsStore
import com.example.firebase.authStateFlow
import com.example.firebase.configureAppCheck
import com.example.firebase.signOut
import com.example.service.LazAssistantBus
import com.example.service.LazAssistantService
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LazAiTheme
import com.example.ui.theme.LazCyanCore
import com.example.ui.theme.LazNavyDeep
import com.example.ui.theme.LazNavyElevated
import com.example.ui.theme.LazNavySurface
import com.example.ui.theme.LazTextPrimary
import com.example.ui.theme.LazTextSecondary
import com.example.ui.theme.LazVoidBlack
import com.example.ui.viewmodel.LazAssistantViewModel
import com.example.voice.DeviceControlManager
import com.example.voice.LazSpeechCoordinator
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

const val ROUTE_ASSISTANT = "assistant"
const val ROUTE_HISTORY = "history"
const val ROUTE_SETTINGS = "settings"

private enum class LazTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    ASSISTANT(ROUTE_ASSISTANT, R.string.nav_assistant, Icons.Filled.SmartToy, Icons.Outlined.SmartToy),
    HISTORY(ROUTE_HISTORY, R.string.nav_history, Icons.Filled.Forum, Icons.Outlined.Forum),
    SETTINGS(ROUTE_SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
}

private enum class PermissionPurpose {
    VOICE_MIC,
    WAKE_ENROLL_MIC,
    BACKGROUND_SERVICE,
    HAND_CAMERA
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        setContent {
            LazAiTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.ui.graphics.Color(0xFF07080C)
                ) {
                    LazAppNavigation()
                }
            }
        }
    }
}

@Composable
fun LazAppNavigation() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(
            onAuthSuccess = { /* AuthStateListener updates currentUser reactively */ }
        )
    } else {
        key(user.uid) {
            LazAuthenticatedApp(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun LazAuthenticatedApp(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: LazAssistantViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                LazAssistantViewModel(
                    conversationRepository = ConversationRepository(app),
                    localSettingsStore = LocalSettingsStore(app),
                    geminiBrain = GeminiBrainRepository(),
                    deviceControlManager = DeviceControlManager(app),
                    speechCoordinator = LazSpeechCoordinator(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val robotMood by viewModel.robotMood.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferencesState.collectAsStateWithLifecycle()
    val localSettings by viewModel.localSettings.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val micRmsLevel by viewModel.micRmsLevel.collectAsStateWithLifecycle()
    val foregroundMicLevel by viewModel.foregroundMicLevel.collectAsStateWithLifecycle()
    val handTracking by viewModel.handTracking.collectAsStateWithLifecycle()
    val backgroundState by viewModel.backgroundServiceState.collectAsStateWithLifecycle()
    val pendingAction by viewModel.pendingAction.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errorBanner by viewModel.errorBanner.collectAsStateWithLifecycle()
    val isEnrollingWakeWord by viewModel.isEnrollingWakeWord.collectAsStateWithLifecycle()
    val enrollmentLevel by viewModel.enrollmentLevel.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_ASSISTANT
    val showSystemChrome = currentRoute != ROUTE_ASSISTANT

    val hasMicPermissionNow = {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    // Ensure front-camera hand tracking & foreground wake-word ONLY run in foreground Assistant view
    DisposableEffect(lifecycleOwner, currentRoute) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    LazAssistantBus.isForegroundUiVisible = true
                    viewModel.updateForegroundWakeEligibility(
                        visible = currentRoute == ROUTE_ASSISTANT,
                        micGranted = hasMicPermissionNow()
                    )
                }
                Lifecycle.Event.ON_STOP -> {
                    LazAssistantBus.isForegroundUiVisible = false
                    viewModel.updateForegroundWakeEligibility(
                        visible = false,
                        micGranted = hasMicPermissionNow()
                    )
                    if (viewModel.handTracking.value.active) {
                        viewModel.setHandTrackingActive(false)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.updateForegroundWakeEligibility(
            visible = currentRoute == ROUTE_ASSISTANT &&
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
            micGranted = hasMicPermissionNow()
        )
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var rationalePurpose by remember { mutableStateOf<PermissionPurpose?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateForegroundWakeEligibility(
            visible = currentRoute == ROUTE_ASSISTANT,
            micGranted = granted
        )
        if (granted) {
            viewModel.startVoiceInput()
        } else {
            rationalePurpose = PermissionPurpose.VOICE_MIC
        }
    }

    val enrollMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.enrollWakeWord()
        } else {
            rationalePurpose = PermissionPurpose.WAKE_ENROLL_MIC
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setHandTrackingActive(true)
        } else {
            rationalePurpose = PermissionPurpose.HAND_CAMERA
        }
    }

    val backgroundPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            LazAssistantService.start(context)
        } else {
            rationalePurpose = PermissionPurpose.BACKGROUND_SERVICE
        }
    }

    val launchVoiceWithPermission = {
        if (hasMicPermissionNow()) {
            viewModel.startVoiceInput()
        } else {
            viewModel.speakMicPermissionNotice()
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val launchEnrollWithPermission = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            viewModel.enrollWakeWord()
        } else {
            enrollMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val toggleCameraWithPermission = {
        if (handTracking.active) {
            viewModel.setHandTrackingActive(false)
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            viewModel.setHandTrackingActive(true)
        } else {
            rationalePurpose = PermissionPurpose.HAND_CAMERA
        }
    }

    val startBackgroundWithPermission = {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            LazAssistantService.start(context)
        } else {
            rationalePurpose = PermissionPurpose.BACKGROUND_SERVICE
        }
    }

    if (rationalePurpose != null) {
        val purpose = rationalePurpose!!
        val (title, body) = when (purpose) {
            PermissionPurpose.VOICE_MIC -> "Microphone Permission" to
                "LAZ AI needs microphone access so you can speak commands and ask questions in English or Hindi."
            PermissionPurpose.WAKE_ENROLL_MIC -> "Microphone for Voice Training" to
                "LAZ AI records a 2-second local audio sample to calibrate on-device \"Hey LAZ\" recognition. Nothing is uploaded."
            PermissionPurpose.BACKGROUND_SERVICE -> "Background Assistant Permissions" to
                "Background Assistant needs Microphone access for local \"Hey LAZ\" detection and Notifications to display the persistent Stop Assistant control (required on Android 14+)."
            PermissionPurpose.HAND_CAMERA -> "Front Camera for Hand Tracking" to
                "LAZ AI uses your front camera locally in Normal Mode so the robot's cyan eyes follow your hand and recognize Open Palm / Thumbs Up gestures. Video is never saved or transmitted, and stops automatically in the background."
        }
        AlertDialog(
            onDismissRequest = { rationalePurpose = null },
            containerColor = LazNavyElevated,
            title = { Text(title, color = LazTextPrimary) },
            text = { Text(body, color = LazTextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        rationalePurpose = null
                        when (purpose) {
                            PermissionPurpose.VOICE_MIC -> micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            PermissionPurpose.WAKE_ENROLL_MIC -> enrollMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            PermissionPurpose.HAND_CAMERA -> cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            PermissionPurpose.BACKGROUND_SERVICE -> {
                                val perms = buildList {
                                    add(Manifest.permission.RECORD_AUDIO)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }.toTypedArray()
                                backgroundPermissionsLauncher.launch(perms)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LazCyanCore, contentColor = LazVoidBlack)
                ) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = { rationalePurpose = null }) {
                    Text("Not Now", color = LazTextSecondary)
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color(0xFF07080C))
    ) {
        val useNavRail = maxWidth >= 680.dp && showSystemChrome

        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentWindowInsets = if (showSystemChrome) WindowInsets.safeDrawing else WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showSystemChrome && !useNavRail) {
                    NavigationBar(
                        containerColor = LazNavySurface,
                        tonalElevation = 0.dp
                    ) {
                        LazTab.entries.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = LazCyanCore,
                                    selectedTextColor = LazCyanCore,
                                    indicatorColor = LazCyanCore.copy(alpha = 0.16f),
                                    unselectedIconColor = LazTextSecondary,
                                    unselectedTextColor = LazTextSecondary
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = LazNavySurface
                    ) {
                        LazTab.entries.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = LazCyanCore,
                                    selectedTextColor = LazCyanCore,
                                    indicatorColor = LazCyanCore.copy(alpha = 0.16f),
                                    unselectedIconColor = LazTextSecondary,
                                    unselectedTextColor = LazTextSecondary
                                ),
                                modifier = Modifier.testTag("nav_rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_ASSISTANT
                    ) {
                        composable(ROUTE_ASSISTANT) {
                            AssistantScreen(
                                robotMood = robotMood,
                                messagesState = messagesState,
                                streamingReply = streamingReply,
                                languageMode = preferences.parsedLanguage,
                                isListening = isListening,
                                isSpeaking = isSpeaking,
                                partialTranscript = partialTranscript,
                                micRmsLevel = micRmsLevel,
                                foregroundMicLevel = foregroundMicLevel,
                                handTracking = handTracking,
                                backgroundState = backgroundState,
                                pendingAction = pendingAction,
                                statusMessage = statusMessage,
                                errorBanner = errorBanner,
                                onScreenEntered = {
                                    viewModel.greetOnStartupIfNeeded(hasMicPermissionNow())
                                },
                                onTestVoice = { viewModel.testVoice() },
                                onSendMessage = { viewModel.sendUserMessage(it) },
                                onMicToggle = {
                                    if (isListening) viewModel.stopVoiceInput() else launchVoiceWithPermission()
                                },
                                onStopSpeaking = { viewModel.stopSpeaking() },
                                onLanguageChange = { viewModel.updateLanguage(it) },
                                onToggleHandTracking = toggleCameraWithPermission,
                                onHandTrackingUpdated = { viewModel.onHandTrackingUpdated(it) },
                                onStartBackgroundAssistant = startBackgroundWithPermission,
                                onStopBackgroundAssistant = { LazAssistantService.stop(context) },
                                onTapToListenFallback = {
                                    val intent = android.content.Intent(context, LazAssistantService::class.java).apply {
                                        action = LazAssistantService.ACTION_TAP_TO_LISTEN
                                    }
                                    context.startService(intent)
                                },
                                onOpenHistory = {
                                    navController.navigate(ROUTE_HISTORY) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenSettings = {
                                    navController.navigate(ROUTE_SETTINGS) {
                                        launchSingleTop = true
                                    }
                                },
                                onConfirmAction = { viewModel.confirmPendingAction() },
                                onDismissAction = { viewModel.dismissPendingAction() },
                                onDismissError = { viewModel.dismissError() },
                                onDismissStatus = { viewModel.dismissStatus() }
                            )
                        }
                        composable(ROUTE_HISTORY) {
                            HistoryScreen(
                                messagesState = messagesState,
                                onDeleteMessage = { viewModel.deleteMessage(it) },
                                onRequestClearHistory = { viewModel.requestClearHistory() }
                            )
                        }
                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                preferences = preferences,
                                localSettings = localSettings,
                                isEnrollingWakeWord = isEnrollingWakeWord,
                                enrollmentLevel = enrollmentLevel,
                                userEmail = userEmail,
                                onLanguageChange = { viewModel.updateLanguage(it) },
                                onTtsToggle = { viewModel.updateTtsEnabled(it) },
                                onSpeechRateChange = { viewModel.updateSpeechRate(it) },
                                onSensitivityChange = { viewModel.updateWakeWordSensitivity(it) },
                                onEnrollWakeWord = launchEnrollWithPermission,
                                onClearEnrolledWakeWord = { viewModel.clearEnrolledWakeWord() },
                                onSignOut = {
                                    LazAssistantService.stop(context)
                                    viewModel.stopSpeaking()
                                    scope.launch {
                                        signOut(credentialManager, scope)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
