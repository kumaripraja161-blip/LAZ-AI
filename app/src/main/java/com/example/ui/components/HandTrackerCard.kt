package com.example.ui.components

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.HandTrackingState
import com.example.ui.theme.LazCyanCore
import com.example.ui.theme.LazEmeraldActive
import com.example.ui.theme.LazNavyBorder
import com.example.ui.theme.LazNavyElevated
import com.example.ui.theme.LazNavySurface
import com.example.ui.theme.LazPurpleBright
import com.example.ui.theme.LazTextPrimary
import com.example.ui.theme.LazTextSecondary
import com.example.ui.theme.LazVoidBlack
import com.example.vision.HandTrackerAnalyzer
import java.util.concurrent.Executors

@Composable
fun HandTrackerCameraCard(
    handState: HandTrackingState,
    onHandUpdated: (HandTrackingState) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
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
                    preview,
                    imageAnalysis
                )
            } catch (e: Exception) {
                Log.e("HandTrackerCard", "Failed to bind front camera", e)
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

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hand_tracking_card"),
        shape = RoundedCornerShape(20.dp),
        color = LazNavySurface,
        border = BorderStroke(1.dp, LazCyanCore.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(LazEmeraldActive)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "CAMERA ACTIVE • HAND TRACKING",
                        style = MaterialTheme.typography.labelMedium,
                        color = LazEmeraldActive
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("close_hand_tracking_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Turn off hand tracking camera",
                        tint = LazTextSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LazVoidBlack)
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (handState.handDetected) {
                            val left = handState.boxLeft * size.width
                            val top = handState.boxTop * size.height
                            val right = handState.boxRight * size.width
                            val bottom = handState.boxBottom * size.height
                            drawRect(
                                color = LazCyanCore,
                                topLeft = Offset(left, top),
                                size = Size((right - left).coerceAtLeast(8f), (bottom - top).coerceAtLeast(8f)),
                                style = Stroke(width = 3f)
                            )
                            drawCircle(
                                color = LazPurpleBright,
                                radius = 7f,
                                center = Offset(
                                    handState.normalizedX * size.width,
                                    handState.normalizedY * size.height
                                )
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = LazNavyElevated,
                        border = BorderStroke(1.dp, LazNavyBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PanTool,
                                contentDescription = null,
                                tint = if (handState.handDetected) LazCyanCore else LazTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = handState.gesture.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (handState.handDetected) LazCyanCore else LazTextPrimary
                            )
                        }
                    }
                    Text(
                        text = if (handState.handDetected) {
                            "Eyes locked on (${(handState.normalizedX * 100).toInt()}%, ${(handState.normalizedY * 100).toInt()}%)"
                        } else {
                            "Show your hand in front of the camera. Try Open Palm, Thumbs Up, or moving Left/Right."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = LazTextSecondary
                    )
                    Text(
                        text = "On-device only • Stops automatically in background",
                        style = MaterialTheme.typography.labelSmall,
                        color = LazTextSecondary
                    )
                }
            }
        }
    }
}
