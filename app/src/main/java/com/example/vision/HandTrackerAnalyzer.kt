package com.example.vision

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.model.HandGesture
import com.example.model.HandTrackingState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * On-device CameraX ImageAnalysis hand & gesture tracker.
 * Runs locally on downsampled YUV_420_888 front-camera frames using YCbCr skin
 * segmentation + spatial blob bounds + temporal motion tracking so LAZ's cyan
 * eyes smoothly follow the user's hand and recognize Open Palm, Thumbs Up, and
 * Left/Right movement without transmitting video off-device.
 */
class HandTrackerAnalyzer(
    private val onHandStateUpdated: (HandTrackingState) -> Unit
) : ImageAnalysis.Analyzer {

    private var smoothedX = 0.5f
    private var smoothedY = 0.5f
    private var prevX = 0.5f
    private var missingFrames = 0
    private var lastAnalyzedMs = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastAnalyzedMs < 45L) { // ~22 fps cap for battery efficiency
                return
            }
            lastAnalyzedMs = now

            val yPlane = image.planes.getOrNull(0) ?: return
            val uPlane = image.planes.getOrNull(1) ?: return
            val vPlane = image.planes.getOrNull(2) ?: return

            val width = image.width
            val height = image.height
            val rotation = image.imageInfo.rotationDegrees

            val gridW = 64
            val gridH = 48
            val mask = BooleanArray(gridW * gridH)

            val yBuf = yPlane.buffer
            val uBuf = uPlane.buffer
            val vBuf = vPlane.buffer
            val yRowStride = yPlane.rowStride
            val yPixelStride = yPlane.pixelStride
            val uvRowStride = uPlane.rowStride
            val uvPixelStride = uPlane.pixelStride

            var minGX = gridW
            var maxGX = -1
            var minGY = gridH
            var maxGY = -1
            var skinCount = 0
            var sumGX = 0f
            var sumGY = 0f

            for (gy in 0 until gridH) {
                for (gx in 0 until gridW) {
                    // Map grid coordinate respecting sensor rotation to upright portrait coordinates
                    val normU = gx.toFloat() / (gridW - 1)
                    val normV = gy.toFloat() / (gridH - 1)

                    val (srcNormX, srcNormY) = when (rotation) {
                        90 -> normV to (1f - normU)
                        180 -> (1f - normU) to (1f - normV)
                        270 -> (1f - normV) to normU
                        else -> normU to normV
                    }

                    val px = (srcNormX * (width - 1)).toInt().coerceIn(0, width - 1)
                    val py = (srcNormY * (height - 1)).toInt().coerceIn(0, height - 1)

                    val yIdx = py * yRowStride + px * yPixelStride
                    val uvX = px / 2
                    val uvY = py / 2
                    val uIdx = uvY * uvRowStride + uvX * uvPixelStride
                    val vIdx = uvY * uvRowStride + uvX * uvPixelStride

                    if (yIdx < yBuf.limit() && uIdx < uBuf.limit() && vIdx < vBuf.limit()) {
                        val y = yBuf.get(yIdx).toInt() and 0xFF
                        val cb = uBuf.get(uIdx).toInt() and 0xFF
                        val cr = vBuf.get(vIdx).toInt() and 0xFF

                        val isSkin = y in 55..245 && cb in 76..132 && cr in 133..178
                        if (isSkin) {
                            mask[gy * gridW + gx] = true
                            skinCount++
                            sumGX += gx
                            sumGY += gy
                            if (gx < minGX) minGX = gx
                            if (gx > maxGX) maxGX = gx
                            if (gy < minGY) minGY = gy
                            if (gy > maxGY) maxGY = gy
                        }
                    }
                }
            }

            // Require at least ~2.5% skin coverage to filter noise
            val totalCells = gridW * gridH
            if (skinCount < totalCells * 0.025f || maxGX <= minGX || maxGY <= minGY) {
                missingFrames++
                if (missingFrames > 6) {
                    onHandStateUpdated(
                        HandTrackingState(
                            active = true,
                            handDetected = false,
                            normalizedX = 0.5f,
                            normalizedY = 0.5f,
                            gesture = HandGesture.NONE
                        )
                    )
                }
                return
            }

            missingFrames = 0
            // Mirror X for natural front-camera interaction
            val rawCenterX = 1f - (sumGX / skinCount) / (gridW - 1)
            val rawCenterY = (sumGY / skinCount) / (gridH - 1)

            smoothedX = smoothedX * 0.55f + rawCenterX * 0.45f
            smoothedY = smoothedY * 0.55f + rawCenterY * 0.45f

            val dx = smoothedX - prevX
            prevX = smoothedX

            val boxW = (maxGX - minGX + 1).toFloat() / gridW
            val boxH = (maxGY - minGY + 1).toFloat() / gridH
            val boxArea = (maxGX - minGX + 1) * (maxGY - minGY + 1)
            val fillRatio = skinCount.toFloat() / max(1, boxArea)

            // Analyze top quartile width vs middle width to distinguish Thumbs-Up vs Open Palm
            val topEndY = min(gridH - 1, minGY + max(1, (maxGY - minGY) / 4))
            var topWidthSum = 0
            var topRows = 0
            for (gy in minGY..topEndY) {
                var rowHits = 0
                for (gx in minGX..maxGX) {
                    if (mask[gy * gridW + gx]) rowHits++
                }
                topWidthSum += rowHits
                topRows++
            }
            val avgTopWidthRatio = if (topRows > 0 && (maxGX - minGX + 1) > 0) {
                (topWidthSum.toFloat() / topRows) / (maxGX - minGX + 1)
            } else 0.5f

            // Count finger-gap transitions across upper-mid scanline for open palm spread
            val scanY = min(gridH - 1, minGY + ((maxGY - minGY) * 0.32f).toInt())
            var transitions = 0
            var prevCell = false
            for (gx in minGX..maxGX) {
                val cur = mask[scanY * gridW + gx]
                if (cur != prevCell) {
                    transitions++
                    prevCell = cur
                }
            }

            val gesture = when {
                dx < -0.045f -> HandGesture.MOVING_LEFT
                dx > 0.045f -> HandGesture.MOVING_RIGHT
                boxH > boxW * 1.15f && avgTopWidthRatio < 0.42f && fillRatio in 0.25f..0.72f ->
                    HandGesture.THUMBS_UP
                transitions >= 4 || (fillRatio in 0.32f..0.72f && boxW >= 0.18f && boxH >= 0.20f) ->
                    HandGesture.OPEN_PALM
                else -> HandGesture.TRACKING
            }

            val mirroredLeft = (1f - maxGX.toFloat() / (gridW - 1)).coerceIn(0f, 1f)
            val mirroredRight = (1f - minGX.toFloat() / (gridW - 1)).coerceIn(0f, 1f)

            onHandStateUpdated(
                HandTrackingState(
                    active = true,
                    handDetected = true,
                    normalizedX = smoothedX.coerceIn(0f, 1f),
                    normalizedY = smoothedY.coerceIn(0f, 1f),
                    boxLeft = min(mirroredLeft, mirroredRight),
                    boxTop = (minGY.toFloat() / (gridH - 1)).coerceIn(0f, 1f),
                    boxRight = max(mirroredLeft, mirroredRight),
                    boxBottom = (maxGY.toFloat() / (gridH - 1)).coerceIn(0f, 1f),
                    gesture = gesture
                )
            )
        } finally {
            image.close()
        }
    }
}
