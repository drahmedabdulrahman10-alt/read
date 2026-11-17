package com.example.data.speech

import android.content.Context
import android.os.Build
import com.example.data.ai.GeminiListener
import com.example.data.local.prefs.AppSettings
import com.example.domain.model.SpeechEngineMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File

data class ReadingCaptureResult(
    val effectiveMode: SpeechEngineMode,
    val primaryTranscript: String,
    val alternatives: List<String>,
    val deviceTranscript: String?,
    val geminiTranscript: String?,
    val wavFileName: String?,
    val durationMs: Long,
    val engineNote: String?,
    val errorMessage: String?
)

class ReadingCoordinator(
    private val context: Context,
    private val wavRecorder: WavRecorder,
    private val deviceListener: DeviceListener,
    private val geminiListener: GeminiListener
) {
    private var activeLiveSession: LiveSpeechSession? = null
    private var activeWavFile: File? = null
    private var activeMode: SpeechEngineMode = SpeechEngineMode.DEVICE
    private var activeNote: String? = null
    private var startTimeMs: Long = 0L
    private var usingWavCapture: Boolean = false

    fun startCapture(
        settings: AppSettings,
        scope: CoroutineScope,
        onLivePartial: (String) -> Unit,
        onMicReady: () -> Unit = {},
        onRmsLevel: (Float) -> Unit = {}
    ) {
        cancelCapture()
        startTimeMs = System.currentTimeMillis()
        val aiReady = settings.aiEnabled && settings.hasApiKey
        val requestedMode = settings.engineMode
        val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        if (!aiReady) {
            usingWavCapture = false
            activeMode = SpeechEngineMode.DEVICE
            activeNote = if (requestedMode != SpeechEngineMode.DEVICE) {
                "الذكاء الاصطناعي غير مفعّل؛ تم التحويل تلقائيًا إلى محرّك الجهاز."
            } else null
            activeLiveSession = deviceListener.startLiveContinuousSession(
                scope = scope,
                onPartialSegment = onLivePartial,
                onReady = onMicReady,
                onRmsLevel = onRmsLevel
            )
            return
        }

        when (requestedMode) {
            SpeechEngineMode.DEVICE -> {
                usingWavCapture = false
                activeMode = SpeechEngineMode.DEVICE
                activeNote = null
                activeLiveSession = deviceListener.startLiveContinuousSession(
                    scope = scope,
                    onPartialSegment = onLivePartial,
                    onReady = onMicReady,
                    onRmsLevel = onRmsLevel
                )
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

        if (usingWavCapture) {
            val wavFile = wavRecorder.stopRecording()
            activeWavFile = null
            val wavName = wavFile?.name

            return when (activeMode) {
                SpeechEngineMode.DEVICE -> {
                    val dev = deviceListener.transcribe(wavFile)
                    val note = listOfNotNull(activeNote, dev.errorMessage).joinToString(" | ").ifBlank { null }
                    ReadingCaptureResult(
                        effectiveMode = SpeechEngineMode.DEVICE,
                        primaryTranscript = dev.primary,
                        alternatives = dev.alternatives,
                        deviceTranscript = dev.primary.ifBlank { null },
                        geminiTranscript = null,
                        wavFileName = wavName,
                        durationMs = durationMs,
                        engineNote = note,
                        errorMessage = if (dev.primary.isBlank()) dev.errorMessage else null
                    )
                }
                SpeechEngineMode.GEMINI -> {
                    val gem = geminiListener.transcribe(wavFile)
                    if (gem.primary.isBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val fallbackDev = deviceListener.transcribe(wavFile)
                        if (fallbackDev.primary.isNotBlank()) {
                            val note = listOfNotNull(
                                activeNote,
                                gem.errorMessage?.let { "Gemini: $it" },
                                "تم التحويل تلقائيًا لمحرّك الجهاز"
                            ).joinToString(" | ").ifBlank { null }
                            return ReadingCaptureResult(
                                effectiveMode = SpeechEngineMode.BOTH,
                                primaryTranscript = fallbackDev.primary,
                                alternatives = fallbackDev.alternatives,
                                deviceTranscript = fallbackDev.primary,
                                geminiTranscript = null,
                                wavFileName = wavName,
                                durationMs = durationMs,
                                engineNote = note,
                                errorMessage = null
                            )
                        }
                    }
                    val note = listOfNotNull(activeNote, gem.errorMessage).joinToString(" | ").ifBlank { null }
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
                    val gemDeferred = async { geminiListener.transcribe(wavFile) }
                    val devDeferred = async { deviceListener.transcribe(wavFile) }
                    val gem = gemDeferred.await()
                    val dev = devDeferred.await()
                    val useGemini = gem.primary.isNotBlank()
                    val primary = if (useGemini) gem.primary else dev.primary
                    val alts = if (useGemini) {
                        (gem.alternatives + dev.alternatives).distinct()
                    } else {
                        dev.alternatives
                    }
                    val noteParts = mutableListOf<String>()
                    activeNote?.let { noteParts.add(it) }
                    if (dev.primary.isBlank()) {
                        noteParts.add("محرّك الجهاز لم يُرجع نصًا من الملف المسجَّل")
                    }
                    if (!dev.errorMessage.isNullOrBlank()) noteParts.add("الجهاز: ${dev.errorMessage}")
                    if (!gem.errorMessage.isNullOrBlank()) noteParts.add("Gemini: ${gem.errorMessage}")
                    val err = if (primary.isBlank()) {
                        dev.errorMessage ?: "لم أسمعك جيدًا، أعِد المحاولة"
                    } else null

                    ReadingCaptureResult(
                        effectiveMode = SpeechEngineMode.BOTH,
                        primaryTranscript = primary,
                        alternatives = alts,
                        deviceTranscript = dev.primary.ifBlank { null },
                        geminiTranscript = gem.primary.ifBlank { null },
                        wavFileName = wavName,
                        durationMs = durationMs,
                        engineNote = noteParts.joinToString(" | ").ifBlank { null },
                        errorMessage = err
                    )
                }
            }
        } else {
            val live = activeLiveSession
            activeLiveSession = null
            val dev = live?.stopAndCollect() ?: EngineTranscript("")
            val note = listOfNotNull(activeNote, dev.errorMessage).joinToString(" | ").ifBlank { null }
            return ReadingCaptureResult(
                effectiveMode = SpeechEngineMode.DEVICE,
                primaryTranscript = dev.primary,
                alternatives = dev.alternatives,
                deviceTranscript = dev.primary.ifBlank { null },
                geminiTranscript = null,
                wavFileName = null,
                durationMs = durationMs,
                engineNote = note,
                errorMessage = if (dev.primary.isBlank()) dev.errorMessage else null
            )
        }
    }

    fun cancelCapture() {
        wavRecorder.cancelRecording()
        activeWavFile = null
        activeLiveSession?.cancel()
        activeLiveSession = null
    }
}
