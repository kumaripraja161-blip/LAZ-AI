package com.example.ui.robot

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.model.HandGesture
import com.example.model.HandTrackingState
import com.example.model.RobotMood
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private val PureRobotScreenBlack = Color(0xFF07080C)
private val EyeCyanHighlight = Color(0xFFA6F7FF)
private val EyeCyanCore = Color(0xFF74E8F8)
private val EyeCyanEdge = Color(0xFF56DCF4)
private val EyeRimBluePurple = Color(0xFF3944D8)
private val EyeRimIndigoGlow = Color(0xFF4F46E5)
private val EyeErrorTint = Color(0xFFFF4D6D)

@Composable
fun LazRobotFace(
    mood: RobotMood,
    handTracking: HandTrackingState,
    micLevel: Float = 0f,
    modifier: Modifier = Modifier,
    blinkSignal: Int = 0
) {
    val infiniteTransition = rememberInfiniteTransition(label = "laz_eyes_loop")

    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_phase"
    )

    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )

    val speakPulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "speak_pulse"
    )

    val listenPulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "listen_pulse"
    )

    var eyelidTarget by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(blinkSignal) {
        if (blinkSignal > 0) {
            eyelidTarget = 0.04f
            delay(120)
            eyelidTarget = 1f
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(3200)
            eyelidTarget = 0.04f
            delay(125)
            eyelidTarget = 1f
            if ((System.currentTimeMillis() % 3L) == 0L) {
                delay(180)
                eyelidTarget = 0.04f
                delay(110)
                eyelidTarget = 1f
            }
        }
    }

    val eyelidOpenness by animateFloatAsState(
        targetValue = if (mood == RobotMood.HAPPY || handTracking.gesture == HandGesture.THUMBS_UP) {
            0.78f
        } else {
            eyelidTarget
        },
        animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
        label = "eyelid_openness"
    )

    var idleGazeX by remember { mutableFloatStateOf(0f) }
    var idleGazeY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(mood, handTracking.active, handTracking.handDetected) {
        if (!handTracking.handDetected) {
            val pattern = listOf(
                0f to 0f,
                -0.65f to -0.08f,
                0f to 0f,
                0.65f to -0.05f,
                0.15f to 0.22f,
                -0.30f to -0.20f,
                0f to 0f
            )
            var idx = 0
            while (true) {
                when (mood) {
                    RobotMood.THINKING -> {
                        val (tx, ty) = listOf(-0.45f to -0.45f, 0.45f to -0.45f)[idx % 2]
                        idleGazeX = tx
                        idleGazeY = ty
                        delay(800)
                    }
                    RobotMood.LISTENING -> {
                        idleGazeX = 0f
                        idleGazeY = 0f
                        delay(500)
                    }
                    RobotMood.ERROR -> {
                        idleGazeX = 0f
                        idleGazeY = 0.18f
                        delay(800)
                    }
                    else -> {
                        val (tx, ty) = pattern[idx % pattern.size]
                        idleGazeX = tx
                        idleGazeY = ty
                        delay(2200)
                    }
                }
                idx++
            }
        }
    }

    val targetGazeX = if (handTracking.active && handTracking.handDetected) {
        ((handTracking.normalizedX - 0.5f) * 2f).coerceIn(-1f, 1f)
    } else {
        idleGazeX
    }
    val targetGazeY = if (handTracking.active && handTracking.handDetected) {
        ((handTracking.normalizedY - 0.5f) * 2f).coerceIn(-1f, 1f)
    } else {
        idleGazeY
    }

    val animatedGazeX by animateFloatAsState(
        targetValue = targetGazeX,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = if (handTracking.handDetected) Spring.StiffnessMedium else Spring.StiffnessLow
        ),
        label = "gaze_x"
    )
    val animatedGazeY by animateFloatAsState(
        targetValue = targetGazeY,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = if (handTracking.handDetected) Spring.StiffnessMedium else Spring.StiffnessLow
        ),
        label = "gaze_y"
    )

    val statusDescription = "LAZ AI blue eyes, ${mood.name.lowercase()}"

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PureRobotScreenBlack)
            .testTag("laz_robot_face")
            .semantics { contentDescription = statusDescription },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val minDim = min(w, h)
            val isLandscape = w > h

            // Match reference image: two large circular blue-cyan eyes centered on pure black
            val eyeRadius = if (isLandscape) minDim * 0.21f else w * 0.175f
            val centerDistance = if (isLandscape) w * 0.34f else w * 0.48f
            val centerY = h * 0.50f

            val leftBase = Offset(w / 2f - centerDistance / 2f, centerY)
            val rightBase = Offset(w / 2f + centerDistance / 2f, centerY)

            val maxShiftX = eyeRadius * 0.42f
            val maxShiftY = eyeRadius * 0.34f
            val speakBounceY = if (mood == RobotMood.SPEAKING) {
                sin(speakPulsePhase) * eyeRadius * 0.045f
            } else 0f

            val gazeShift = Offset(
                x = animatedGazeX * maxShiftX,
                y = animatedGazeY * maxShiftY + speakBounceY
            )

            drawReferenceBlueEye(
                center = leftBase + gazeShift,
                radius = eyeRadius,
                eyelidOpenness = eyelidOpenness,
                mood = mood,
                breathPhase = breathPhase,
                orbitAngle = orbitAngle,
                listenPulse = listenPulse,
                speakPulsePhase = speakPulsePhase,
                micLevel = micLevel,
                isLeft = true
            )

            drawReferenceBlueEye(
                center = rightBase + gazeShift,
                radius = eyeRadius,
                eyelidOpenness = eyelidOpenness,
                mood = mood,
                breathPhase = breathPhase,
                orbitAngle = orbitAngle,
                listenPulse = listenPulse,
                speakPulsePhase = speakPulsePhase,
                micLevel = micLevel,
                isLeft = false
            )
        }
    }
}

private fun DrawScope.drawReferenceBlueEye(
    center: Offset,
    radius: Float,
    eyelidOpenness: Float,
    mood: RobotMood,
    breathPhase: Float,
    orbitAngle: Float,
    listenPulse: Float,
    speakPulsePhase: Float,
    micLevel: Float,
    isLeft: Boolean
) {
    val speakScale = if (mood == RobotMood.SPEAKING) {
        1.0f + 0.04f * kotlin.math.abs(sin(speakPulsePhase))
    } else if (mood == RobotMood.LISTENING) {
        1.02f + micLevel * 0.07f
    } else {
        1.0f
    }
    val effectiveRadius = radius * speakScale
    val eyeHeight = (effectiveRadius * 2f * eyelidOpenness).coerceAtLeast(effectiveRadius * 0.09f)

    // Subtle soft aura around each eye
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                EyeRimIndigoGlow.copy(alpha = 0.24f + breathPhase * 0.08f),
                Color.Transparent
            ),
            center = center,
            radius = effectiveRadius * 1.55f
        ),
        radius = effectiveRadius * 1.55f,
        center = center
    )

    // Listening ripple ring
    if (mood == RobotMood.LISTENING) {
        drawCircle(
            color = EyeCyanCore.copy(alpha = (1f - listenPulse) * 0.45f),
            radius = effectiveRadius * (1.06f + listenPulse * 0.35f),
            center = center,
            style = Stroke(width = effectiveRadius * 0.06f)
        )
    }

    // Thinking orbital arc
    if (mood == RobotMood.THINKING) {
        val start = if (isLeft) orbitAngle else 360f - orbitAngle
        drawArc(
            color = EyeCyanCore.copy(alpha = 0.85f),
            startAngle = start,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = Offset(center.x - effectiveRadius * 1.18f, center.y - effectiveRadius * 1.18f),
            size = Size(effectiveRadius * 2.36f, effectiveRadius * 2.36f),
            style = Stroke(width = effectiveRadius * 0.075f, cap = StrokeCap.Round)
        )
    }

    // Exact lower-right offset indigo/blue-purple shadow-rim crescent from user's reference photo
    val rimColor = if (mood == RobotMood.ERROR) EyeErrorTint else EyeRimBluePurple
    val rimOffset = Offset(effectiveRadius * 0.10f, effectiveRadius * 0.11f)
    val rimCenter = center + rimOffset
    val rimPath = Path().apply {
        addOval(
            Rect(
                left = rimCenter.x - effectiveRadius * 1.03f,
                top = rimCenter.y - (eyeHeight * 1.03f) / 2f,
                right = rimCenter.x + effectiveRadius * 1.03f,
                bottom = rimCenter.y + (eyeHeight * 1.03f) / 2f
            )
        )
    }
    clipPath(rimPath) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    rimColor,
                    EyeRimIndigoGlow
                ),
                center = rimCenter,
                radius = effectiveRadius * 1.15f
            ),
            radius = effectiveRadius * 1.06f,
            center = rimCenter
        )
    }

    // Main luminous circular cyan-blue eye clipped to eyelid openness
    val eyePath = Path().apply {
        addOval(
            Rect(
                left = center.x - effectiveRadius,
                top = center.y - eyeHeight / 2f,
                right = center.x + effectiveRadius,
                bottom = center.y + eyeHeight / 2f
            )
        )
    }
    clipPath(eyePath) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    EyeCyanHighlight,
                    EyeCyanCore,
                    EyeCyanEdge
                ),
                center = Offset(center.x - effectiveRadius * 0.15f, center.y - effectiveRadius * 0.15f),
                radius = effectiveRadius * 1.18f
            ),
            radius = effectiveRadius,
            center = center
        )

        // Happy crescent smile cutout when joyful
        if (mood == RobotMood.HAPPY) {
            drawCircle(
                color = PureRobotScreenBlack,
                radius = effectiveRadius * 0.88f,
                center = Offset(center.x, center.y + effectiveRadius * 0.78f)
            )
        }
    }
}
