package com.example.ui.screens

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.BackgroundServiceState
import com.example.model.ConversationMessage
import com.example.model.HandTrackingState
import com.example.model.LanguageMode
import com.example.model.MessageRole
import com.example.model.PendingDeviceAction
import com.example.model.RobotMood
import com.example.model.UiState
import com.example.model.WakeServiceStatus
import com.example.ui.components.HandTrackerCameraCard
import com.example.ui.robot.LazRobotFace
import com.example.ui.theme.LazAmberWarn
import com.example.ui.theme.LazCoralError
import com.example.ui.theme.LazCyanCore
import com.example.ui.theme.LazElectricBlue
import com.example.ui.theme.LazEmeraldActive
import com.example.ui.theme.LazNavyBorder
import com.example.ui.theme.LazNavyElevated
import com.example.ui.theme.LazNavySurface
import com.example.ui.theme.LazPurpleGlow
import com.example.ui.theme.LazTextPrimary
import com.example.ui.theme.LazTextSecondary
import com.example.ui.theme.LazVoidBlack
import com.example.vision.HandTrackerAnalyzer
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    robotMood: RobotMood,
    messagesState: UiState<List<ConversationMessage>>,
    streamingReply: String,
    languageMode: LanguageMode,
    isListening: Boolean,
    isSpeaking: Boolean,
    partialTranscript: String,
    micRmsLevel: Float,
    foregroundMicLevel: Float,
    handTracking: HandTrackingState,
    backgroundState: BackgroundServiceState,
    pendingAction: PendingDeviceAction?,
    statusMessage: String?,
    errorBanner: String?,
    onScreenEntered: () -> Unit,
    onTestVoice: () -> Unit,
    onSendMessage: (String) -> Unit,
    onMicToggle: () -> Unit,
    onStopSpeaking: () -> Unit,
    onLanguageChange: (LanguageMode) -> Unit,
    onToggleHandTracking: () -> Unit,
    onHandTrackingUpdated: (HandTrackingState) -> Unit,
    onStartBackgroundAssistant: () -> Unit,
    onStopBackgroundAssistant: () -> Unit,
    onTapToListenFallback: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmAction: () -> Unit,
    onDismissAction: () -> Unit,
    onDismissError: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showControlHub by rememberSaveable { mutableStateOf(false) }
    var inputText by rememberSaveable { mutableStateOf("") }
    var blinkSignal by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        onScreenEntered()
    }

    // Headless CameraX analyzer when Hand Tracking is enabled and Control Hub is closed,
    // so the screen shows ONLY the two blue eyes while still tracking the user's hand.
    if (handTracking.active && !showControlHub) {
        HeadlessFrontHandTracker(onHandUpdated = onHandTrackingUpdated)
    }

    if (pendingAction != null) {
        AlertDialog(
            onDismissRequest = onDismissAction,
            containerColor = LazNavyElevated,
            title = {
                Text(
                    text = pendingAction.title,
                    color = LazTextPrimary,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = pendingAction.description,
                    color = LazTextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LazCyanCore,
                        contentColor = LazVoidBlack
                    ),
                    modifier = Modifier.testTag("confirm_device_action_button")
                ) {
                    Text(stringResource(R.string.confirm_action_allow))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissAction,
                    modifier = Modifier.testTag("cancel_device_action_button")
                ) {
                    Text(stringResource(R.string.confirm_action_cancel), color = LazTextSecondary)
                }
            }
        )
    }

    val effectiveMood = when {
        backgroundState.running && backgroundState.status == WakeServiceStatus.LISTENING_COMMAND -> RobotMood.LISTENING
        backgroundState.running && backgroundState.status == WakeServiceStatus.SPEAKING -> RobotMood.SPEAKING
        else -> robotMood
    }

    // Pure full-screen black screen with ONLY the two blue eyes.
    // Tap: blink + start/stop voice mic (or stop speaking).
    // Long-press or Swipe Up: open LAZ Control Hub sheet.
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF07080C))
            .pointerInput(isSpeaking, isListening) {
                detectTapGestures(
                    onTap = {
                        blinkSignal++
                        if (isSpeaking) {
                            onStopSpeaking()
                        } else {
                            onMicToggle()
                        }
                    },
                    onLongPress = {
                        showControlHub = true
                    }
                )
            }
            .pointerInput(Unit) {
                var accumulatedDrag = 0f
                detectVerticalDragGestures(
                    onDragStart = { accumulatedDrag = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        accumulatedDrag += dragAmount
                        if (accumulatedDrag < -75f) {
                            showControlHub = true
                        }
                    }
                )
            }
    ) {
        LazRobotFace(
            mood = effectiveMood,
            handTracking = handTracking,
            micLevel = when {
                isListening -> micRmsLevel
                backgroundState.running -> backgroundState.micLevel
                else -> foregroundMicLevel
            },
            blinkSignal = blinkSignal,
            modifier = Modifier.fillMaxSize()
        )
    }

    if (showControlHub) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val latestMessages = (messagesState as? UiState.Success)?.data.orEmpty().takeLast(4)

        ModalBottomSheet(
            onDismissRequest = { showControlHub = false },
            sheetState = sheetState,
            containerColor = LazNavySurface,
            contentColor = LazTextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header + Navigation to History / Settings
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LAZ AI Controls",
                        style = MaterialTheme.typography.titleLarge,
                        color = LazCyanCore
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                showControlHub = false
                                onOpenHistory()
                            },
                            modifier = Modifier.testTag("hub_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forum,
                                contentDescription = "Conversation History",
                                tint = LazTextPrimary
                            )
                        }
                        IconButton(
                            onClick = {
                                showControlHub = false
                                onOpenSettings()
                            },
                            modifier = Modifier.testTag("hub_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings",
                                tint = LazTextPrimary
                            )
                        }
                    }
                }

                // Error & Status Alerts
                if (errorBanner != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LazCoralError.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, LazCoralError.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = errorBanner,
                                style = MaterialTheme.typography.bodySmall,
                                color = LazCoralError,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissError) {
                                Text("Dismiss", color = LazCoralError)
                            }
                        }
                    }
                }

                if (statusMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LazElectricBlue.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, LazElectricBlue.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = LazCyanCore,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissStatus) {
                                Text("OK", color = LazCyanCore)
                            }
                        }
                    }
                }

                // Language & Camera Hand Tracking Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LanguageMode.entries.forEach { mode ->
                        FilterChip(
                            selected = languageMode == mode,
                            onClick = { onLanguageChange(mode) },
                            label = { Text(mode.shortLabel, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LazCyanCore.copy(alpha = 0.2f),
                                selectedLabelColor = LazCyanCore,
                                containerColor = LazNavyElevated,
                                labelColor = LazTextSecondary
                            ),
                            modifier = Modifier.testTag("lang_chip_${mode.name.lowercase()}")
                        )
                    }
                    FilterChip(
                        selected = handTracking.active,
                        onClick = onToggleHandTracking,
                        leadingIcon = {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = if (handTracking.active) "Hand Eyes ON" else "Hand Eyes",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LazEmeraldActive.copy(alpha = 0.2f),
                            selectedLabelColor = LazEmeraldActive,
                            selectedLeadingIconColor = LazEmeraldActive,
                            containerColor = LazNavyElevated,
                            labelColor = LazTextSecondary
                        ),
                        modifier = Modifier.testTag("toggle_hand_tracking_button")
                    )
                    SuggestionChip(
                        onClick = onTestVoice,
                        label = { Text("Speak / Test Voice", style = MaterialTheme.typography.labelMedium, color = LazCyanCore) },
                        colors = SuggestionChipDefaults.suggestionChipColors(containerColor = LazNavyElevated),
                        border = BorderStroke(1.dp, LazCyanCore.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("test_voice_button")
                    )
                }

                if (handTracking.active) {
                    HandTrackerCameraCard(
                        handState = handTracking,
                        onHandUpdated = onHandTrackingUpdated,
                        onClose = onToggleHandTracking
                    )
                }

                // Background Voice Assistant Controls
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = LazNavyElevated,
                    border = BorderStroke(
                        1.dp,
                        if (backgroundState.running) LazEmeraldActive.copy(alpha = 0.6f) else LazNavyBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Background Voice Assistant (\"Hey LAZ\")",
                            style = MaterialTheme.typography.titleMedium,
                            color = LazTextPrimary
                        )
                        Text(
                            text = backgroundState.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (backgroundState.running) LazEmeraldActive else LazTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (backgroundState.running) {
                            LinearProgressIndicator(
                                progress = { backgroundState.micLevel },
                                color = LazCyanCore,
                                trackColor = LazNavySurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onStartBackgroundAssistant,
                                enabled = !backgroundState.running,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LazElectricBlue,
                                    contentColor = LazTextPrimary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_background_assistant_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Start", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onStopBackgroundAssistant,
                                enabled = backgroundState.running,
                                border = BorderStroke(
                                    1.dp,
                                    if (backgroundState.running) LazCoralError else LazNavyBorder
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("stop_background_assistant_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp), tint = if (backgroundState.running) LazCoralError else LazTextSecondary)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.stop_background_assistant),
                                    maxLines = 1,
                                    color = if (backgroundState.running) LazCoralError else LazTextSecondary
                                )
                            }
                        }
                        if (backgroundState.running) {
                            TextButton(
                                onClick = onTapToListenFallback,
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("Tap to Listen Fallback", color = LazCyanCore)
                            }
                        }
                    }
                }

                // Recent Messages & Live Transcript
                if (isListening && partialTranscript.isNotBlank()) {
                    Text(
                        text = "Hearing: \"$partialTranscript\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LazCyanCore
                    )
                }

                latestMessages.forEach { msg ->
                    val isUser = msg.parsedRole == MessageRole.USER
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isUser) LazElectricBlue.copy(alpha = 0.16f) else LazNavyElevated)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = if (isUser) "You • ${msg.parsedLanguage.shortLabel}" else "LAZ AI • ${msg.parsedLanguage.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isUser) LazCyanCore else LazPurpleGlow
                        )
                        Text(
                            text = msg.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LazTextPrimary
                        )
                    }
                }

                if (streamingReply.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(LazNavyElevated)
                            .padding(10.dp)
                    ) {
                        Text("LAZ AI • Thinking…", style = MaterialTheme.typography.labelSmall, color = LazCyanCore)
                        Text(streamingReply, style = MaterialTheme.typography.bodyMedium, color = LazTextPrimary)
                    }
                }

                // Quick Commands
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Open YouTube", "Chrome kholo", "Volume badhao", "Mujhe ek joke sunao").forEach { cmd ->
                        SuggestionChip(
                            onClick = { onSendMessage(cmd) },
                            label = { Text(cmd, style = MaterialTheme.typography.bodySmall, color = LazTextPrimary) },
                            colors = SuggestionChipDefaults.suggestionChipColors(containerColor = LazNavyElevated),
                            border = BorderStroke(1.dp, LazNavyBorder)
                        )
                    }
                }

                // Text Input + Mic + Stop Speaking
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.input_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LazTextSecondary
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LazCyanCore,
                            unfocusedBorderColor = LazNavyBorder,
                            focusedContainerColor = LazNavyElevated,
                            unfocusedContainerColor = LazNavyElevated,
                            focusedTextColor = LazTextPrimary,
                            unfocusedTextColor = LazTextPrimary,
                            cursorColor = LazCyanCore
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (inputText.isNotBlank()) {
                                    onSendMessage(inputText)
                                    inputText = ""
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_input_field")
                    )

                    if (isSpeaking) {
                        IconButton(
                            onClick = onStopSpeaking,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(LazAmberWarn.copy(alpha = 0.22f))
                                .testTag("stop_speaking_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = stringResource(R.string.stop_speaking_desc),
                                tint = LazAmberWarn
                            )
                        }
                    }

                    IconButton(
                        onClick = onMicToggle,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (isListening) LazCoralError else LazElectricBlue)
                            .testTag("mic_button")
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = stringResource(
                                if (isListening) R.string.mic_stop_desc else R.string.mic_listen_desc
                            ),
                            tint = LazTextPrimary
                        )
                    }

                    IconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                onSendMessage(inputText)
                                inputText = ""
                            }
                        },
                        enabled = inputText.isNotBlank(),
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (inputText.isNotBlank()) LazCyanCore else LazNavyElevated)
                            .testTag("send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.send_message_desc),
                            tint = if (inputText.isNotBlank()) LazVoidBlack else LazTextSecondary
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun HeadlessFrontHandTracker(
    onHandUpdated: (HandTrackingState) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(analysisExecutor, HandTrackerAnalyzer(onHandUpdated))
                    }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    imageAnalysis
                )
            } catch (e: Exception) {
                Log.e("HeadlessHandTracker", "Failed to bind front camera analysis", e)
            }
        }
        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            try {
                cameraProviderFuture.get().unbindAll()
            } catch (_: Exception) {
            }
            analysisExecutor.shutdown()
        }
    }
}
