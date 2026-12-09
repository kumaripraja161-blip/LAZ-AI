package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DeviceLocalSettings
import com.example.model.LanguageMode
import com.example.model.UserPreferences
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
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    localSettings: DeviceLocalSettings,
    isEnrollingWakeWord: Boolean,
    enrollmentLevel: Float,
    userEmail: String?,
    onLanguageChange: (LanguageMode) -> Unit,
    onTtsToggle: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onEnrollWakeWord: () -> Unit,
    onClearEnrolledWakeWord: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 620.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "LAZ AI Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = LazTextPrimary
            )

            // 1. Language Settings
            SettingsCard(
                icon = { Icon(Icons.Default.Translate, contentDescription = null, tint = LazCyanCore) },
                title = "Language & Bilingual Mode"
            ) {
                Text(
                    text = "Choose how LAZ understands and replies in English, हिन्दी, or mixed Hinglish.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LazTextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LanguageMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.parsedLanguage == mode,
                            onClick = { onLanguageChange(mode) },
                            label = { Text(mode.shortLabel, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LazCyanCore.copy(alpha = 0.2f),
                                selectedLabelColor = LazCyanCore,
                                containerColor = LazNavyElevated,
                                labelColor = LazTextSecondary
                            ),
                            modifier = Modifier.testTag("settings_lang_${mode.name.lowercase()}")
                        )
                    }
                }
            }

            // 2. Voice & Text-to-Speech
            SettingsCard(
                icon = { Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = LazElectricBlue) },
                title = "Voice & Text-to-Speech"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Speak Responses Aloud", style = MaterialTheme.typography.titleMedium, color = LazTextPrimary)
                        Text("Use Android TTS for spoken answers", style = MaterialTheme.typography.bodySmall, color = LazTextSecondary)
                    }
                    Switch(
                        checked = preferences.ttsEnabled,
                        onCheckedChange = onTtsToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = LazVoidBlack,
                            checkedTrackColor = LazCyanCore
                        ),
                        modifier = Modifier.testTag("tts_switch")
                    )
                }

                Text(
                    text = "Voice Speed: ${((preferences.speechRate * 10).roundToInt() / 10f)}x",
                    style = MaterialTheme.typography.bodySmall,
                    color = LazTextSecondary
                )
                Slider(
                    value = preferences.speechRate.toFloat().coerceIn(0.6f, 1.8f),
                    onValueChange = onSpeechRateChange,
                    valueRange = 0.6f..1.8f,
                    colors = SliderDefaults.colors(
                        thumbColor = LazCyanCore,
                        activeTrackColor = LazCyanCore,
                        inactiveTrackColor = LazNavyElevated
                    ),
                    modifier = Modifier.testTag("speech_rate_slider")
                )
            }

            // 3. On-Device "Hey LAZ" Wake-Word Engine
            SettingsCard(
                icon = { Icon(Icons.Default.GraphicEq, contentDescription = null, tint = LazEmeraldActive) },
                title = "On-Device \"Hey LAZ\" Wake-Word"
            ) {
                Text(
                    text = "Processes 16kHz PCM audio locally using VAD + MFCC + DTW matching. Raw audio never leaves your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LazTextSecondary
                )

                Text(
                    text = "Detection Sensitivity: ${(preferences.wakeWordSensitivity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = LazTextPrimary
                )
                Slider(
                    value = preferences.wakeWordSensitivity.toFloat().coerceIn(0.2f, 0.95f),
                    onValueChange = onSensitivityChange,
                    valueRange = 0.2f..0.95f,
                    colors = SliderDefaults.colors(
                        thumbColor = LazEmeraldActive,
                        activeTrackColor = LazEmeraldActive,
                        inactiveTrackColor = LazNavyElevated
                    ),
                    modifier = Modifier.testTag("wake_sensitivity_slider")
                )

                val hasVoiceprint = localSettings.enrolledWakeTemplate.isNotEmpty()
                Text(
                    text = if (hasVoiceprint) {
                        "Custom \"Hey LAZ\" voiceprint enrolled (${localSettings.enrolledWakeTemplate.size} frames)."
                    } else {
                        "Optional: Record a 2-second \"Hey LAZ\" sample to personalize DTW matching for your voice."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasVoiceprint) LazEmeraldActive else LazTextSecondary
                )

                if (isEnrollingWakeWord) {
                    LinearProgressIndicator(
                        progress = { enrollmentLevel },
                        color = LazCyanCore,
                        trackColor = LazNavyElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onEnrollWakeWord,
                        enabled = !isEnrollingWakeWord,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LazElectricBlue,
                            contentColor = LazTextPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("enroll_wake_word_button")
                    ) {
                        Text(if (isEnrollingWakeWord) "Say \"Hey LAZ\" now…" else "Train \"Hey LAZ\"")
                    }

                    if (hasVoiceprint) {
                        OutlinedButton(
                            onClick = onClearEnrolledWakeWord,
                            border = BorderStroke(1.dp, LazNavyBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("clear_wake_word_button")
                        ) {
                            Text("Reset", color = LazTextSecondary)
                        }
                    }
                }
            }

            // 4. Android 14+ & Battery Restrictions
            SettingsCard(
                icon = { Icon(Icons.Default.BatteryChargingFull, contentDescription = null, tint = LazPurpleGlow) },
                title = "Background & Battery Limits (Android 14+)"
            ) {
                Text(
                    text = "• Background mode runs inside an explicit Microphone Foreground Service with a persistent notification and immediate Stop button.\n" +
                        "• For privacy, LAZ never auto-restarts microphone listening after reboot or force-stop.\n" +
                        "• OEM battery savers or Doze mode may pause background audio if unrestricted battery is not enabled. Use the notification's Tap to Listen action anytime as a fallback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LazTextSecondary
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            context.startActivity(
                                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    border = BorderStroke(1.dp, LazElectricBlue),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("battery_settings_button")
                ) {
                    Text("Open Battery Optimization Settings", color = LazCyanCore)
                }
            }

            // 5. Privacy & Security + Account
            SettingsCard(
                icon = { Icon(Icons.Default.PrivacyTip, contentDescription = null, tint = LazCyanCore) },
                title = "Privacy & Account"
            ) {
                Text(
                    text = "• Microphone: Used only when tapping Listen or when Background Assistant is started by you.\n" +
                        "• Camera: Used only in Normal App Mode for on-device hand-following eyes; never runs in background.\n" +
                        "• Signed in as: ${userEmail ?: "Google User"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = LazTextSecondary
                )
                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.dp, LazCoralError.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        tint = LazCoralError,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_out), color = LazCoralError)
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    icon: @Composable () -> Unit,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LazNavySurface,
        border = BorderStroke(1.dp, LazNavyBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                icon()
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = LazTextPrimary
                )
            }
            content()
        }
    }
}
