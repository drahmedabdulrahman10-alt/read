package com.example.data.speech

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.data.ai.GeminiListener
import com.example.data.ai.GeminiProvider
import com.example.data.local.prefs.AppSettings
import com.example.domain.model.SpeechEngineMode
import com.example.domain.reading.ArabicTextUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.util.Locale

data class ReadingCaptureResult(
    val effectiveMode: SpeechEngineMode,
    val primaryTranscript: String,
    val alternatives: List<String>,
    val deviceTranscript: String?,
    val geminiTranscript: String?,
    val wavFileName: String?,
    val durationMs: Long,
    val engineNote: String?,
    val errorMessage: String?,
    val lowConfidence: Boolean = false
)

class ReadingCoordinator(
    private val context: Context,
    private val wavRecorder: WavRecorder,
    private val deviceListener: DeviceListener,
    private val geminiListener: SpeechListener
) {
    private var activeLiveSession: LiveSpeechSession? = null
    private var activeWavFile: File? = null
    private var activeMode: SpeechEngineMode = SpeechEngineMode.DEVICE
    private var activeNote: String? = null
    private var startTimeMs: Long = 0L
    private var usingWavCapture: Boolean = false
    private var lastLivePartial: String = ""
    private var activeExpectedText: String = ""

    fun startCapture(
        settings: AppSettings,
        scope: CoroutineScope,
        onLivePartial: (String) -> Unit,
        onMicReady: () -> Unit = {},
        onRmsLevel: (Float) -> Unit = {},
        expectedText: String = ""
    ) {
        cancelCapture()
        startTimeMs = System.currentTimeMillis()
        lastLivePartial = ""
        activeExpectedText = expectedText
        deviceListener.setExpectedTextHint(expectedText)
        val partialCallback: (String) -> Unit = { partial ->
            val trimmed = partial.trim()
            if (ArabicTextUtils.normalizeForReading(trimmed).isNotBlank()) {
                lastLivePartial = DeviceListener.chooseBetterPartial(lastLivePartial, trimmed)
            }
            onLivePartial(partial)
        }
        val aiReady = settings.aiEnabled && settings.hasApiKey
        val requestedMode = settings.engineMode
        val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        if (!aiReady) {
            usingWavCapture = false
            activeMode = SpeechEngineMode.DEVICE
            activeNote = null
            activeLiveSession = deviceListener.startLiveContinuousSession(
                scope = scope,
                onPartialSegment = partialCallback,
                onReady = onMicReady,
                onRmsLevel = onRmsLevel,
                expectedText = expectedText
            )
            return
        }

        when (requestedMode) {
            SpeechEngineMode.DEVICE -> {
                if (isApi33Plus) {
                    usingWavCapture = true
                    activeMode = SpeechEngineMode.DEVICE
                    activeNote = null
                    activeWavFile = wavRecorder.startRecording(
                        filePrefix = "reading",
                        onReady = onMicReady,
                        onRmsLevel = onRmsLevel
                    )
                } else {
                    usingWavCapture = false
                    activeMode = SpeechEngineMode.DEVICE
                    activeNote = null
                    activeLiveSession = deviceListener.startLiveContinuousSession(
                        scope = scope,
                        onPartialSegment = partialCallback,
                        onReady = onMicReady,
                        onRmsLevel = onRmsLevel,
                        expectedText = expectedText
                    )
                }
            }
            SpeechEngineMode.GEMINI -> {
                usingWavCapture = true
                activeMode = SpeechEngineMode.GEMINI
                activeNote = null
                activeWavFile = wavRecorder.startRecording(
                    filePrefix = "reading",
                    onReady = onMicReady,
                    onRmsLevel = onRmsLevel
                )
            }
            SpeechEngineMode.BOTH -> {
                usingWavCapture = true
                if (isApi33Plus) {
                    activeMode = SpeechEngineMode.BOTH
                    activeNote = null
                } else {
                    activeMode = SpeechEngineMode.GEMINI
                    activeNote = "أندرويد أقل من API 33: لا يمكن مشاركة الميكروفون بين المحرّكين، تم تشغيل Gemini فقط من ملف WAV."
                }
                activeWavFile = wavRecorder.startRecording(
                    filePrefix = "reading",
                    onReady = onMicReady,
                    onRmsLevel = onRmsLevel
                )
            }
        }
    }

    suspend fun stopAndTranscribe(): ReadingCaptureResult {
        val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1000L)
        val capturedPartial = lastLivePartial.trim()
        val expectedText = activeExpectedText
        lastLivePartial = ""

        if (usingWavCapture) {
            val wavFile = wavRecorder.stopRecording()
            activeWavFile = null
            return transcribeRecordedWav(
                mode = activeMode,
                wavFile = wavFile,
                durationMs = durationMs,
                initialNote = activeNote,
                fallbackPartial = capturedPartial,
                expectedText = expectedText
            )
        } else {
            val live = activeLiveSession
            activeLiveSession = null
            val dev = live?.stopAndCollect() ?: EngineTranscript("")
            return buildDeviceCaptureResult(
                dev = dev,
                fallbackPartial = capturedPartial,
                wavName = null,
                durationMs = durationMs,
                initialNote = activeNote
            )
        }
    }

    internal suspend fun transcribeRecordedWav(
        mode: SpeechEngineMode,
        wavFile: File?,
        durationMs: Long,
        initialNote: String? = null,
        fallbackPartial: String = "",
        expectedText: String = ""
    ): ReadingCaptureResult {
        val wavExists = wavFile != null && wavFile.exists() && wavFile.length() > 44L
        val wavName = wavFile?.name
        val speechMetrics = if (wavExists) AudioSpeechGate.analyzeWav(wavFile) else null
        if (expectedText.isNotEmpty()) {
            deviceListener.setExpectedTextHint(expectedText)
        }

        fun formatMetricsTag(m: WavSpeechMetrics): String = String.format(
            Locale.US,
            "rms=%.4f peak=%.4f voicedRatio=%.2f voicedMs=%d/%d",
            m.overallRms,
            m.peakFrameRms,
            m.voicedFrameRatio,
            m.voicedDurationMs,
            m.totalDurationMs
        )

        fun logDiag(msg: String) {
            runCatching { Log.i(GeminiProvider.DIAG_LOG_TAG, msg) }
        }

        return when (mode) {
            SpeechEngineMode.DEVICE -> {
                val dev = safeTranscribe(deviceListener, wavFile)
                val devCapture = buildDeviceCaptureResult(
                    dev = dev,
                    fallbackPartial = fallbackPartial,
                    wavName = wavName,
                    durationMs = durationMs,
                    initialNote = initialNote
                )
                if (ArabicTextUtils.normalizeForReading(devCapture.primaryTranscript).isBlank() && wavExists) {
                    if (speechMetrics != null && !speechMetrics.hasSpeech) {
                        val metricsTag = formatMetricsTag(speechMetrics)
                        logDiag("ENERGY_GATE mode=DEVICE action=skip_gemini $metricsTag")
                        val note = listOfNotNull(
                            initialNote,
                            "بوابة الصوت: لم يُلتقَط كلام واضح ($metricsTag)"
                        ).joinToString(" | ").ifBlank { null }
                        return devCapture.copy(
                            engineNote = note,
                            errorMessage = SILENCE_RETRY_MESSAGE_AR
                        )
                    }
                    val gem = safeTranscribe(geminiListener, wavFile)
                    if (ArabicTextUtils.normalizeForReading(gem.primary).isNotBlank()) {
                        val voicedMs = speechMetrics?.voicedDurationMs ?: durationMs
                        if (AudioSpeechGate.isUnreliableGeminiTranscript(
                                expectedSentence = expectedText,
                                geminiTranscript = gem.primary,
                                deviceTranscript = null,
                                voicedDurationMs = voicedMs
                            )
                        ) {
                            logDiag("HALLUCINATION_GUARD mode=DEVICE action=reject_unreliable voicedMs=$voicedMs")
                            val note = listOfNotNull(
                                initialNote,
                                "تفريغ غير موثوق (تطابق=0، صوت=${voicedMs}ms)؛ طُلب إعادة المحاولة"
                            ).joinToString(" | ").ifBlank { null }
                            return ReadingCaptureResult(
                                effectiveMode = SpeechEngineMode.BOTH,
                                primaryTranscript = "",
                                alternatives = emptyList(),
                                deviceTranscript = null,
                                geminiTranscript = gem.primary,
                                wavFileName = wavName,
                                durationMs = durationMs,
                                engineNote = note,
                                errorMessage = SILENCE_RETRY_MESSAGE_AR,
                                lowConfidence = true
                            )
                        }
                        val note = listOfNotNull(
                            initialNote,
                            "محرّك الجهاز لم يُرجع نصًا؛ تم التقييم عبر Gemini"
                        ).joinToString(" | ").ifBlank { null }
                        return ReadingCaptureResult(
                            effectiveMode = SpeechEngineMode.BOTH,
                            primaryTranscript = gem.primary,
                            alternatives = gem.alternatives.ifEmpty { listOf(gem.primary) },
                            deviceTranscript = null,
                            geminiTranscript = gem.primary,
                            wavFileName = wavName,
                            durationMs = durationMs,
                            engineNote = note,
                            errorMessage = null,
                            lowConfidence = true
                        )
                    }
                }
                devCapture
            }
            SpeechEngineMode.GEMINI -> {
                if (wavExists && speechMetrics != null && !speechMetrics.hasSpeech) {
                    val metricsTag = formatMetricsTag(speechMetrics)
                    logDiag("ENERGY_GATE mode=GEMINI action=skip_gemini $metricsTag")
                    val note = listOfNotNull(
                        initialNote,
                        "بوابة الصوت: لم يُلتقَط كلام واضح ($metricsTag)"
                    ).joinToString(" | ").ifBlank { null }
                    return ReadingCaptureResult(
                        effectiveMode = SpeechEngineMode.GEMINI,
                        primaryTranscript = "",
                        alternatives = emptyList(),
                        deviceTranscript = null,
                        geminiTranscript = null,
                        wavFileName = wavName,
                        durationMs = durationMs,
                        engineNote = note,
                        errorMessage = SILENCE_RETRY_MESSAGE_AR
                    )
                }
                val gem = if (wavExists || (wavFile != null && wavFile.exists())) {
                    safeTranscribe(geminiListener, wavFile)
                } else {
                    EngineTranscript(primary = "", errorMessage = "ملف WAV غير متوفر لإرساله إلى Gemini.")
                }
                val voicedMs = speechMetrics?.voicedDurationMs ?: durationMs
                if (ArabicTextUtils.normalizeForReading(gem.primary).isNotBlank() &&
                    AudioSpeechGate.isUnreliableGeminiTranscript(
                        expectedSentence = expectedText,
                        geminiTranscript = gem.primary,
                        deviceTranscript = null,
                        voicedDurationMs = voicedMs
                    )
                ) {
                    logDiag("HALLUCINATION_GUARD mode=GEMINI action=reject_unreliable voicedMs=$voicedMs")
                    val note = listOfNotNull(
                        initialNote,
                        "تفريغ غير موثوق (تطابق=0، صوت=${voicedMs}ms)؛ طُلب إعادة المحاولة"
                    ).joinToString(" | ").ifBlank { null }
                    return ReadingCaptureResult(
                        effectiveMode = SpeechEngineMode.GEMINI,
                        primaryTranscript = "",
                        alternatives = emptyList(),
                        deviceTranscript = null,
                        geminiTranscript = gem.primary,
                        wavFileName = wavName,
                        durationMs = durationMs,
                        engineNote = note,
                        errorMessage = SILENCE_RETRY_MESSAGE_AR,
                        lowConfidence = true
                    )
                }
                if (ArabicTextUtils.normalizeForReading(gem.primary).isBlank() &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    wavFile != null && wavFile.exists()
                ) {
                    val fallbackDev = safeTranscribe(deviceListener, wavFile)
                    val devPrimary = fallbackDev.primary.trim().ifEmpty { fallbackPartial.trim() }
                    if (ArabicTextUtils.normalizeForReading(devPrimary).isNotBlank()) {
                        val note = listOfNotNull(
                            initialNote,
                            gem.errorMessage?.let { "Gemini: $it" },
                            "تم التحويل تلقائيًا لمحرّك الجهاز"
                        ).joinToString(" | ").ifBlank { null }
                        return ReadingCaptureResult(
                            effectiveMode = SpeechEngineMode.BOTH,
                            primaryTranscript = devPrimary,
                            alternatives = fallbackDev.alternatives.ifEmpty { listOf(devPrimary) },
                            deviceTranscript = devPrimary,
                            geminiTranscript = null,
                            wavFileName = wavName,
                            durationMs = durationMs,
                            engineNote = note,
                            errorMessage = null,
                            lowConfidence = true
                        )
                    }
                }
                val note = listOfNotNull(
                    initialNote,
                    gem.errorMessage?.let { "Gemini: $it" }
                ).joinToString(" | ").ifBlank { null }
                ReadingCaptureResult(
                    effectiveMode = SpeechEngineMode.GEMINI,
                    primaryTranscript = gem.primary,
                    alternatives = gem.alternatives,
                    deviceTranscript = null,
                    geminiTranscript = gem.primary.ifBlank { null },
                    wavFileName = wavName,
                    durationMs = durationMs,
                    engineNote = note,
                    errorMessage = if (gem.primary.isBlank()) gem.errorMessage else null
                )
            }
            SpeechEngineMode.BOTH -> coroutineScope {
                val hasWav = wavFile != null && wavFile.exists()
                if (wavExists && speechMetrics != null && !speechMetrics.hasSpeech) {
                    val metricsTag = formatMetricsTag(speechMetrics)
                    logDiag("ENERGY_GATE mode=BOTH action=skip_gemini $metricsTag")
                    val note = listOfNotNull(
                        initialNote,
                        "بوابة الصوت: لم يُلتقَط كلام واضح ($metricsTag)"
                    ).joinToString(" | ").ifBlank { null }
                    return@coroutineScope ReadingCaptureResult(
                        effectiveMode = SpeechEngineMode.BOTH,
                        primaryTranscript = "",
                        alternatives = emptyList(),
                        deviceTranscript = null,
                        geminiTranscript = null,
                        wavFileName = wavName,
                        durationMs = durationMs,
                        engineNote = note,
                        errorMessage = SILENCE_RETRY_MESSAGE_AR
                    )
                }

                val gemDeferred = async {
                    if (hasWav) {
                        safeTranscribe(geminiListener, wavFile)
                    } else {
                        EngineTranscript(primary = "", errorMessage = "ملف WAV غير متوفر لإرساله إلى Gemini.")
                    }
                }
                val devDeferred = async {
                    if (hasWav) {
                        safeTranscribe(deviceListener, wavFile)
                    } else {
                        EngineTranscript(primary = "")
                    }
                }
                val dev = devDeferred.await()
                // Always wait for Gemini's verbatim transcript when WAV exists (especially when device is empty on hesitant reading)
                val gem = gemDeferred.await()

                val devEffective = dev.primary.trim().ifEmpty { fallbackPartial.trim() }
                val usedPartialInBoth = dev.primary.isBlank() && devEffective.isNotBlank()
                val voicedMs = speechMetrics?.voicedDurationMs ?: durationMs
                val gemUnreliable = ArabicTextUtils.normalizeForReading(gem.primary).isNotBlank() &&
                    AudioSpeechGate.isUnreliableGeminiTranscript(
                        expectedSentence = expectedText,
                        geminiTranscript = gem.primary,
                        deviceTranscript = devEffective,
                        voicedDurationMs = voicedMs
                    )
                if (gemUnreliable) {
                    logDiag("HALLUCINATION_GUARD mode=BOTH action=reject_unreliable voicedMs=$voicedMs")
                }

                val useGemini = !gemUnreliable && ArabicTextUtils.normalizeForReading(gem.primary).isNotBlank()
                val primary = if (useGemini) gem.primary else devEffective
                val alts = if (useGemini) {
                    (gem.alternatives + dev.alternatives + listOfNotNull(devEffective.takeIf { it.isNotBlank() }))
                        .filter { it.isNotBlank() }
                        .distinct()
                } else {
                    (dev.alternatives + listOfNotNull(devEffective.takeIf { it.isNotBlank() }))
                        .filter { it.isNotBlank() }
                        .distinct()
                }
                val noteParts = mutableListOf<String>()
                initialNote?.let { noteParts.add(it) }
                if (gemUnreliable) {
                    noteParts.add("تفريغ غير موثوق (تطابق=0، صوت=${voicedMs}ms)؛ طُلب إعادة المحاولة")
                }
                if (devEffective.isBlank()) {
                    noteParts.add("محرّك الجهاز لم يُرجع نصًا من الملف المسجَّل")
                } else if (usedPartialInBoth && !useGemini) {
                    noteParts.add("تم الاعتماد على آخر نتيجة جزئية مسموعة")
                }
                if (!dev.errorMessage.isNullOrBlank()) noteParts.add("الجهاز: ${dev.errorMessage}")
                if (!gem.errorMessage.isNullOrBlank()) noteParts.add("Gemini: ${gem.errorMessage}")
                val err = if (ArabicTextUtils.normalizeForReading(primary).isBlank()) {
                    if (gemUnreliable) {
                        SILENCE_RETRY_MESSAGE_AR
                    } else {
                        gem.errorMessage ?: dev.errorMessage ?: SILENCE_RETRY_MESSAGE_AR
                    }
                } else null

                val isFallbackLowConf = gemUnreliable ||
                    usedPartialInBoth ||
                    (useGemini && devEffective.isBlank())

                ReadingCaptureResult(
                    effectiveMode = SpeechEngineMode.BOTH,
                    primaryTranscript = primary,
                    alternatives = alts,
                    deviceTranscript = devEffective.ifBlank { null },
                    geminiTranscript = gem.primary.ifBlank { null },
                    wavFileName = wavName,
                    durationMs = durationMs,
                    engineNote = noteParts.joinToString(" | ").ifBlank { null },
                    errorMessage = err,
                    lowConfidence = isFallbackLowConf
                )
            }
        }
    }

    internal fun buildDeviceCaptureResult(
        dev: EngineTranscript,
        fallbackPartial: String,
        wavName: String?,
        durationMs: Long,
        initialNote: String? = null
    ): ReadingCaptureResult {
        val devPrimary = dev.primary.trim()
        val partialClean = fallbackPartial.trim()
        val usedPartialFallback = devPrimary.isEmpty() && partialClean.isNotEmpty()
        val effectivePrimary = if (devPrimary.isNotEmpty()) devPrimary else partialClean
        val effectiveAlts = when {
            dev.alternatives.isNotEmpty() -> dev.alternatives
            effectivePrimary.isNotEmpty() -> listOf(effectivePrimary)
            else -> emptyList()
        }
        val note = listOfNotNull(
            initialNote,
            if (usedPartialFallback) "تم الاعتماد على آخر نتيجة جزئية مسموعة" else null,
            dev.errorMessage
        ).joinToString(" | ").ifBlank { null }

        return ReadingCaptureResult(
            effectiveMode = SpeechEngineMode.DEVICE,
            primaryTranscript = effectivePrimary,
            alternatives = effectiveAlts,
            deviceTranscript = effectivePrimary.ifBlank { null },
            geminiTranscript = null,
            wavFileName = wavName,
            durationMs = durationMs,
            engineNote = note,
            errorMessage = if (effectivePrimary.isBlank()) dev.errorMessage else null,
            lowConfidence = usedPartialFallback
        )
    }

    private suspend fun safeTranscribe(listener: SpeechListener, wavFile: File?): EngineTranscript {
        return try {
            listener.transcribe(wavFile)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            EngineTranscript(primary = "", errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun cancelCapture() {
        lastLivePartial = ""
        activeExpectedText = ""
        wavRecorder.cancelRecording()
        activeWavFile = null
        activeLiveSession?.cancel()
        activeLiveSession = null
    }

    companion object {
        const val SILENCE_RETRY_MESSAGE_AR = "لم أسمعك جيدًا، أعِد المحاولة"
    }
}
