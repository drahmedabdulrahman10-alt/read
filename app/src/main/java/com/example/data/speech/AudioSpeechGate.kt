package com.example.data.speech

import com.example.domain.reading.ArabicTextUtils
import com.example.domain.reading.alignReadingDetailed
import com.example.domain.model.WordStatus
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class WavSpeechMetrics(
    val overallRms: Float,
    val peakFrameRms: Float,
    val voicedFrameRatio: Float,
    val voicedDurationMs: Long,
    val totalDurationMs: Long,
    val hasSpeech: Boolean
)

/**
 * Pure-Kotlin speech-energy gate and unreliable-transcript guard for reading WAV recordings.
 * Prevents sending silence/low noise to Gemini and catches short-clip hallucinations.
 */
object AudioSpeechGate {
    const val FRAME_DURATION_MS = 20
    const val DEFAULT_SAMPLE_RATE = WavRecorder.SAMPLE_RATE

    // 16-bit normalized AC RMS thresholds (0.0 .. 1.0)
    const val FRAME_VOICED_RMS_THRESHOLD = 0.012f
    const val MIN_OVERALL_RMS = 0.005f
    const val MIN_PEAK_FRAME_RMS = 0.020f
    const val MIN_VOICED_DURATION_MS = 160L
    const val MIN_VOICED_FRAME_RATIO = 0.03f
    const val LONG_RECORDING_VOICED_OVERRIDE_MS = 400L

    // If voiced duration is below this AND device heard nothing AND 0 overlap with expected -> unreliable
    const val SHORT_VOICED_DURATION_MS = 600L

    private val EMPTY_METRICS = WavSpeechMetrics(
        overallRms = 0f,
        peakFrameRms = 0f,
        voicedFrameRatio = 0f,
        voicedDurationMs = 0L,
        totalDurationMs = 0L,
        hasSpeech = false
    )

    fun analyzeWav(wavFile: File?): WavSpeechMetrics {
        if (wavFile == null || !wavFile.exists()) return EMPTY_METRICS
        val bytes = runCatching { wavFile.readBytes() }.getOrNull() ?: return EMPTY_METRICS
        return analyzeWavBytes(bytes)
    }

    fun analyzeWavBytes(bytes: ByteArray): WavSpeechMetrics {
        if (bytes.size <= 44) return EMPTY_METRICS

        var sampleRate = DEFAULT_SAMPLE_RATE
        var dataOffset = 44
        var dataSize = bytes.size - 44

        if (isRiffWave(bytes)) {
            val headerBuf = ByteBuffer.wrap(bytes, 0, minOf(bytes.size, 44)).order(ByteOrder.LITTLE_ENDIAN)
            val parsedRate = headerBuf.getInt(24)
            if (parsedRate in 8_000..48_000) {
                sampleRate = parsedRate
            }
            // Locate the "data" subchunk in case extra metadata chunks exist before it
            var offset = 12
            while (offset + 8 <= bytes.size) {
                val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(bytes, offset + 4, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .int
                    .coerceAtLeast(0)
                if (chunkId == "data") {
                    dataOffset = offset + 8
                    dataSize = minOf(chunkSize, bytes.size - dataOffset).coerceAtLeast(0)
                    break
                }
                val step = 8 + chunkSize + (chunkSize and 1)
                if (step <= 0) break
                offset += step
            }
        }

        val sampleCount = dataSize / 2
        if (sampleCount <= 0 || dataOffset + 2 > bytes.size) return EMPTY_METRICS

        val samples = ShortArray(sampleCount)
        var byteIdx = dataOffset
        for (i in 0 until sampleCount) {
            if (byteIdx + 1 >= bytes.size) break
            val lo = bytes[byteIdx].toInt() and 0xFF
            val hi = bytes[byteIdx + 1].toInt()
            samples[i] = ((hi shl 8) or lo).toShort()
            byteIdx += 2
        }
        return analyzePcm16(samples, sampleRate)
    }

    fun analyzePcm16(samples: ShortArray, sampleRate: Int = DEFAULT_SAMPLE_RATE): WavSpeechMetrics {
        if (samples.isEmpty() || sampleRate <= 0) return EMPTY_METRICS

        val safeRate = sampleRate.coerceIn(8_000, 48_000)
        val frameSize = ((safeRate * FRAME_DURATION_MS) / 1000).coerceAtLeast(1)
        val totalDurationMs = (samples.size.toLong() * 1_000L) / safeRate.toLong()

        var totalFrames = 0
        var voicedFrames = 0
        var peakFrameRms = 0f
        var sumSqAll = 0.0
        var totalCountedSamples = 0

        var start = 0
        while (start < samples.size) {
            val end = minOf(start + frameSize, samples.size)
            val count = end - start
            if (count < frameSize / 2 && totalFrames > 0) break

            // Remove per-frame DC offset before computing energy so mic DC bias never looks like speech
            var meanSum = 0.0
            for (i in start until end) {
                meanSum += samples[i].toDouble()
            }
            val mean = meanSum / count

            var frameSq = 0.0
            for (i in start until end) {
                val centered = (samples[i].toDouble() - mean) / 32768.0
                frameSq += centered * centered
            }
            val frameRms = sqrt(frameSq / count).toFloat()
            if (frameRms > peakFrameRms) {
                peakFrameRms = frameRms
            }
            if (frameRms >= FRAME_VOICED_RMS_THRESHOLD) {
                voicedFrames++
            }
            sumSqAll += frameSq
            totalCountedSamples += count
            totalFrames++
            start += frameSize
        }

        if (totalFrames == 0 || totalCountedSamples == 0) return EMPTY_METRICS

        val overallRms = sqrt(sumSqAll / totalCountedSamples).toFloat()
        val voicedFrameRatio = voicedFrames.toFloat() / totalFrames.toFloat()
        val voicedDurationMs = voicedFrames.toLong() * FRAME_DURATION_MS.toLong()

        val hasEnoughVoiced = voicedDurationMs >= MIN_VOICED_DURATION_MS &&
            (voicedFrameRatio >= MIN_VOICED_FRAME_RATIO || voicedDurationMs >= LONG_RECORDING_VOICED_OVERRIDE_MS)
        val hasEnoughEnergy = overallRms >= MIN_OVERALL_RMS && peakFrameRms >= MIN_PEAK_FRAME_RMS
        val hasSpeech = hasEnoughVoiced && hasEnoughEnergy

        return WavSpeechMetrics(
            overallRms = overallRms,
            peakFrameRms = peakFrameRms,
            voicedFrameRatio = voicedFrameRatio,
            voicedDurationMs = voicedDurationMs,
            totalDurationMs = totalDurationMs,
            hasSpeech = hasSpeech
        )
    }

    fun hasExpectedOverlap(expectedSentence: String, transcript: String): Boolean {
        val normExpected = ArabicTextUtils.normalizeForReading(expectedSentence)
        val normTranscript = ArabicTextUtils.normalizeForReading(transcript)
        if (normExpected.isBlank() || normTranscript.isBlank()) return false

        val aligned = alignReadingDetailed(
            expected = expectedSentence,
            heard = listOf(transcript),
            lowConfidence = false,
            maxFlaggedWords = Int.MAX_VALUE
        )
        if (aligned.wordResults.any { it.status == WordStatus.CORRECT }) {
            return true
        }

        val expectedTokens = normExpected.split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()
        val heardTokens = normTranscript.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return heardTokens.any { h ->
            h in expectedTokens || expectedTokens.any { exp ->
                exp.length >= 4 && ArabicTextUtils.charEditDistance(exp, h) <= 1
            }
        }
    }

    /**
     * Guards against Gemini hallucinations on very brief/noisy clips:
     * returns true when Gemini produced text that has zero overlap with the expected sentence,
     * the device recognizer heard nothing, AND voiced duration in the WAV is very short.
     */
    fun isUnreliableGeminiTranscript(
        expectedSentence: String,
        geminiTranscript: String,
        deviceTranscript: String?,
        voicedDurationMs: Long,
        shortVoicedThresholdMs: Long = SHORT_VOICED_DURATION_MS
    ): Boolean {
        if (ArabicTextUtils.normalizeForReading(geminiTranscript).isBlank()) return false
        if (ArabicTextUtils.normalizeForReading(expectedSentence).isBlank()) return false
        if (!deviceTranscript.isNullOrBlank() &&
            ArabicTextUtils.normalizeForReading(deviceTranscript).isNotBlank()
        ) {
            return false
        }
        if (voicedDurationMs >= shortVoicedThresholdMs) return false
        return !hasExpectedOverlap(expectedSentence, geminiTranscript)
    }

    private fun isRiffWave(bytes: ByteArray): Boolean {
        return bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
    }
}
