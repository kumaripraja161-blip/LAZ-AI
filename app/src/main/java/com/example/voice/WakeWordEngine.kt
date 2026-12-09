package com.example.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "WakeWordEngine"

/**
 * Genuine on-device 16kHz PCM wake-word spotter for "Hey LAZ".
 * Uses local Voice Activity Detection (RMS + ZCR + adaptive noise floor)
 * and 13-dim MFCC + Sakoe-Chiba Dynamic Time Warping (DTW) matching,
 * plus two-syllable ("Hey" + "LAZ") spectral-envelope heuristics when
 * no custom enrollment template has been saved yet.
 */
class WakeWordEngine {

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val FRAME_SIZE = 400 // 25ms @ 16kHz
        private const val HOP_SIZE = 160   // 10ms @ 16kHz
        private const val FFT_SIZE = 512
        private const val NUM_MEL_FILTERS = 26
        private const val NUM_MFCC = 13
    }

    private var listenerJob: Job? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    var sensitivity: Float = 0.65f

    @Volatile
    var enrolledTemplate: List<FloatArray> = emptyList()

    private val melBank: Array<FloatArray> by lazy { buildMelFilterbank() }
    private val hammingWindow: FloatArray by lazy {
        FloatArray(FRAME_SIZE) { i ->
            (0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_SIZE - 1))).toFloat()
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onAudioLevel: (Float) -> Unit,
        onWakeWordDetected: () -> Unit,
        onMicInterrupted: (String) -> Unit
    ) {
        stop()
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            onMicInterrupted("AudioRecord is unavailable on this device.")
            return
        }

        val bufferSize = max(minBuf * 2, SAMPLE_RATE) // at least 0.5s buffer
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (e: SecurityException) {
            onMicInterrupted("Microphone permission denied.")
            return
        } catch (e: Exception) {
            Log.e(TAG, "Failed to construct AudioRecord", e)
            onMicInterrupted("Could not open microphone: ${e.localizedMessage ?: "busy"}")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onMicInterrupted("Microphone hardware is busy or uninitialized.")
            return
        }

        audioRecord = recorder
        try {
            recorder.startRecording()
        } catch (e: Exception) {
            recorder.release()
            audioRecord = null
            onMicInterrupted("Failed to start microphone capture.")
            return
        }

        listenerJob = scope.launch(Dispatchers.Default) {
            val readBuf = ShortArray(HOP_SIZE * 2)
            val frameAccum = FloatArray(FRAME_SIZE)
            var accumCount = 0

            var noiseFloor = 0.012f
            var inSpeech = false
            var silenceFrames = 0
            var cooldownFrames = 0
            val utteranceFrames = ArrayList<FloatArray>(160)
            val frameRmsList = ArrayList<Float>(160)
            val frameZcrList = ArrayList<Float>(160)

            while (isActive) {
                val read = try {
                    recorder.read(readBuf, 0, readBuf.size)
                } catch (e: Exception) {
                    Log.w(TAG, "AudioRecord read interrupted", e)
                    onMicInterrupted("Microphone interrupted by another app.")
                    break
                }

                if (read < 0) {
                    onMicInterrupted("Microphone stream interrupted (code $read).")
                    break
                }
                if (read == 0) continue

                var idx = 0
                while (idx < read && isActive) {
                    val sample = readBuf[idx++] / 32768f
                    if (accumCount < FRAME_SIZE) {
                        frameAccum[accumCount++] = sample
                    }
                    if (accumCount == FRAME_SIZE) {
                        if (cooldownFrames > 0) cooldownFrames--

                        val rms = computeRms(frameAccum)
                        val zcr = computeZcr(frameAccum)
                        val normalizedLevel = ((rms / 0.18f).coerceIn(0f, 1f))
                        onAudioLevel(normalizedLevel)

                        // Adaptive noise floor tracking during non-speech
                        if (!inSpeech) {
                            noiseFloor = noiseFloor * 0.96f + min(rms, noiseFloor * 2.5f) * 0.04f
                        }

                        val speechThreshold = max(0.015f, noiseFloor * (2.6f - sensitivity * 0.9f))
                        val isFrameSpeech = rms > speechThreshold

                        if (isFrameSpeech && cooldownFrames == 0) {
                            if (!inSpeech) {
                                inSpeech = true
                                silenceFrames = 0
                                utteranceFrames.clear()
                                frameRmsList.clear()
                                frameZcrList.clear()
                            } else {
                                silenceFrames = 0
                            }
                            utteranceFrames.add(computeMfcc(frameAccum))
                            frameRmsList.add(rms)
                            frameZcrList.add(zcr)

                            if (utteranceFrames.size >= 155) { // ~1.55s max window
                                val matched = evaluateUtterance(
                                    utteranceFrames,
                                    frameRmsList,
                                    frameZcrList
                                )
                                inSpeech = false
                                utteranceFrames.clear()
                                frameRmsList.clear()
                                frameZcrList.clear()
                                if (matched) {
                                    cooldownFrames = 120
                                    onWakeWordDetected()
                                    break
                                }
                            }
                        } else if (inSpeech) {
                            silenceFrames++
                            utteranceFrames.add(computeMfcc(frameAccum))
                            frameRmsList.add(rms)
                            frameZcrList.add(zcr)

                            if (silenceFrames >= 18) { // 180ms pause ends utterance
                                val matched = evaluateUtterance(
                                    utteranceFrames,
                                    frameRmsList,
                                    frameZcrList
                                )
                                inSpeech = false
                                utteranceFrames.clear()
                                frameRmsList.clear()
                                frameZcrList.clear()
                                if (matched) {
                                    cooldownFrames = 120
                                    onWakeWordDetected()
                                    break
                                }
                            }
                        }

                        // Slide window by HOP_SIZE
                        System.arraycopy(frameAccum, HOP_SIZE, frameAccum, 0, FRAME_SIZE - HOP_SIZE)
                        accumCount = FRAME_SIZE - HOP_SIZE
                    }
                }
            }
        }
    }

    /**
     * Records ~1.8 seconds of user voice in Settings to enroll a custom "Hey LAZ" MFCC template.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordEnrollmentTemplate(onLevel: (Float) -> Unit): Result<List<FloatArray>> {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            return Result.failure(IllegalStateException("AudioRecord unavailable."))
        }
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuf * 2, SAMPLE_RATE)
            )
        } catch (e: Exception) {
            return Result.failure(e)
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return Result.failure(IllegalStateException("Microphone is busy."))
        }

        return try {
            recorder.startRecording()
            val totalSamples = (SAMPLE_RATE * 1.9).toInt()
            val samples = FloatArray(totalSamples)
            val chunk = ShortArray(HOP_SIZE)
            var collected = 0
            while (collected < totalSamples) {
                val read = recorder.read(chunk, 0, min(chunk.size, totalSamples - collected))
                if (read <= 0) break
                var sumSq = 0.0
                for (i in 0 until read) {
                    val v = chunk[i] / 32768f
                    samples[collected + i] = v
                    sumSq += v * v
                }
                collected += read
                val rms = sqrt(sumSq / read).toFloat()
                onLevel((rms / 0.2f).coerceIn(0f, 1f))
            }
            recorder.stop()
            recorder.release()

            val frames = extractActiveFrames(samples, collected)
            if (frames.size < 25) {
                Result.failure(IllegalStateException("Speech was too quiet or short. Say 'Hey LAZ' clearly."))
            } else {
                val normalized = cepstralMeanNormalize(frames)
                enrolledTemplate = normalized
                Result.success(normalized)
            }
        } catch (e: Exception) {
            try {
                recorder.release()
            } catch (_: Exception) {
            }
            Result.failure(e)
        }
    }

    fun stop() {
        listenerJob?.cancel()
        listenerJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }

    private fun evaluateUtterance(
        mfccFrames: List<FloatArray>,
        rmsList: List<Float>,
        zcrList: List<Float>
    ): Boolean {
        // Duration of "Hey LAZ" is typically 0.38s - 1.45s (38 - 145 frames @ 10ms)
        val activeCount = mfccFrames.size - 18.coerceAtMost(mfccFrames.size / 3)
        if (activeCount < 32 || mfccFrames.size > 155) return false

        val normalized = cepstralMeanNormalize(mfccFrames)
        val template = enrolledTemplate
        if (template.isNotEmpty()) {
            val dist = dtwDistance(normalized, template)
            // Lower sensitivity -> stricter threshold; higher sensitivity -> more permissive
            val maxDist = 2.6f + sensitivity * 2.1f
            Log.d(TAG, "DTW distance=$dist (threshold=$maxDist)")
            return dist <= maxDist
        }

        // Default un-enrolled acoustic heuristic for two-syllable "Hey LAZ":
        // 1) Initial syllable ("Hey") + slight dip + second syllable ("LAZ")
        // 2) Voiced-to-fricative tail ("Z") raises ZCR in the final third
        val n = rmsList.size
        val third = max(1, n / 3)
        val firstThirdEnergy = rmsList.subList(0, third).average().toFloat()
        val midEnergy = rmsList.subList(third, 2 * third).average().toFloat()
        val lastThirdZcr = zcrList.subList(2 * third, n).average().toFloat()
        val earlyZcr = zcrList.subList(0, third).average().toFloat()
        val peakRms = rmsList.maxOrNull() ?: 0f

        val hasTwoEnergyRegions = firstThirdEnergy > peakRms * 0.28f && midEnergy > peakRms * 0.35f
        val hasSibilantTail = lastThirdZcr > earlyZcr * 1.05f || lastThirdZcr > 0.085f
        val enoughEnergy = peakRms > (0.045f - sensitivity * 0.02f)

        return hasTwoEnergyRegions && hasSibilantTail && enoughEnergy
    }

    private fun extractActiveFrames(samples: FloatArray, length: Int): List<FloatArray> {
        val frames = ArrayList<FloatArray>()
        val rmsList = ArrayList<Float>()
        val buf = FloatArray(FRAME_SIZE)
        var pos = 0
        while (pos + FRAME_SIZE <= length) {
            System.arraycopy(samples, pos, buf, 0, FRAME_SIZE)
            val rms = computeRms(buf)
            rmsList.add(rms)
            frames.add(computeMfcc(buf))
            pos += HOP_SIZE
        }
        val peak = rmsList.maxOrNull() ?: 0f
        val cutoff = max(0.01f, peak * 0.15f)
        val first = rmsList.indexOfFirst { it >= cutoff }.takeIf { it >= 0 } ?: 0
        val last = rmsList.indexOfLast { it >= cutoff }.takeIf { it >= first } ?: (frames.size - 1)
        return if (frames.isEmpty()) emptyList() else frames.subList(first, last + 1)
    }

    private fun cepstralMeanNormalize(frames: List<FloatArray>): List<FloatArray> {
        if (frames.isEmpty()) return emptyList()
        val mean = FloatArray(NUM_MFCC)
        for (f in frames) {
            for (k in 0 until NUM_MFCC) mean[k] += f[k]
        }
        for (k in 0 until NUM_MFCC) mean[k] /= frames.size.toFloat()
        return frames.map { f ->
            FloatArray(NUM_MFCC) { k -> f[k] - mean[k] }
        }
    }

    private fun dtwDistance(seqA: List<FloatArray>, seqB: List<FloatArray>): Float {
        val n = seqA.size
        val m = seqB.size
        if (n == 0 || m == 0) return Float.MAX_VALUE
        val band = max(abs(n - m) + 4, max(n, m) / 3)
        val prev = FloatArray(m + 1) { Float.POSITIVE_INFINITY }
        val curr = FloatArray(m + 1) { Float.POSITIVE_INFINITY }
        prev[0] = 0f

        for (i in 1..n) {
            curr.fill(Float.POSITIVE_INFINITY)
            val jStart = max(1, i - band)
            val jEnd = min(m, i + band)
            for (j in jStart..jEnd) {
                val cost = euclidean(seqA[i - 1], seqB[j - 1])
                val bestPrev = min(prev[j], min(curr[j - 1], prev[j - 1]))
                curr[j] = cost + bestPrev
            }
            System.arraycopy(curr, 0, prev, 0, m + 1)
        }
        return prev[m] / (n + m).toFloat()
    }

    private fun euclidean(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in a.indices) {
            val d = a[i] - b[i]
            sum += d * d
        }
        return sqrt(sum)
    }

    private fun computeRms(frame: FloatArray): Float {
        var sum = 0.0
        for (s in frame) sum += s * s
        return sqrt(sum / frame.size).toFloat()
    }

    private fun computeZcr(frame: FloatArray): Float {
        var crossings = 0
        for (i in 1 until frame.size) {
            if ((frame[i] >= 0f && frame[i - 1] < 0f) || (frame[i] < 0f && frame[i - 1] >= 0f)) {
                crossings++
            }
        }
        return crossings.toFloat() / frame.size.toFloat()
    }

    private fun computeMfcc(frame: FloatArray): FloatArray {
        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        var prevSample = 0.0
        for (i in 0 until FRAME_SIZE) {
            val cur = frame[i].toDouble()
            // Pre-emphasis filter + Hamming window
            val preEmph = cur - 0.97 * prevSample
            prevSample = cur
            real[i] = preEmph * hammingWindow[i]
        }
        fft(real, imag)

        val powerBins = FFT_SIZE / 2 + 1
        val power = DoubleArray(powerBins) { k ->
            (real[k] * real[k] + imag[k] * imag[k]) / FFT_SIZE
        }

        val melLogEnergies = DoubleArray(NUM_MEL_FILTERS)
        for (m in 0 until NUM_MEL_FILTERS) {
            var sum = 1e-10
            val filter = melBank[m]
            for (k in 0 until powerBins) {
                sum += power[k] * filter[k]
            }
            melLogEnergies[m] = ln(sum)
        }

        return FloatArray(NUM_MFCC) { c ->
            var sum = 0.0
            for (m in 0 until NUM_MEL_FILTERS) {
                sum += melLogEnergies[m] * cos(PI * c * (m + 0.5) / NUM_MEL_FILTERS)
            }
            sum.toFloat()
        }
    }

    private fun buildMelFilterbank(): Array<FloatArray> {
        val bins = FFT_SIZE / 2 + 1
        val lowMel = hzToMel(80.0)
        val highMel = hzToMel(SAMPLE_RATE / 2.0)
        val melPoints = DoubleArray(NUM_MEL_FILTERS + 2) { i ->
            lowMel + i * (highMel - lowMel) / (NUM_MEL_FILTERS + 1)
        }
        val binIndices = IntArray(NUM_MEL_FILTERS + 2) { i ->
            val hz = melToHz(melPoints[i])
            ((FFT_SIZE + 1) * hz / SAMPLE_RATE).toInt().coerceIn(0, bins - 1)
        }
        return Array(NUM_MEL_FILTERS) { m ->
            val filter = FloatArray(bins)
            val left = binIndices[m]
            val center = binIndices[m + 1]
            val right = binIndices[m + 2]
            for (k in left until center) {
                if (center > left) filter[k] = (k - left).toFloat() / (center - left).toFloat()
            }
            for (k in center..right) {
                if (right > center) filter[k] = (right - k).toFloat() / (right - center).toFloat()
            }
            filter
        }
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    private fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenReal = cos(ang)
            val wLenImag = sin(ang)
            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0
                for (k in 0 until len / 2) {
                    val uReal = real[i + k]
                    val uImag = imag[i + k]
                    val vReal = real[i + k + len / 2] * wReal - imag[i + k + len / 2] * wImag
                    val vImag = real[i + k + len / 2] * wImag + imag[i + k + len / 2] * wReal
                    real[i + k] = uReal + vReal
                    imag[i + k] = uImag + vImag
                    real[i + k + len / 2] = uReal - vReal
                    imag[i + k + len / 2] = uImag - vImag
                    val nextWReal = wReal * wLenReal - wImag * wLenImag
                    wImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWReal
                }
                i += len
            }
            len = len shl 1
        }
    }
}
