package com.example.data.speech

import android.content.Context
import android.os.Build
import com.example.data.ai.GeminiListener
import com.example.data.local.prefs.AppSettings
import com.example.domain.model.SpeechEngineMode
import kotlinx.coroutines.CoroutineScope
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
        onLivePartial: (String) -> Unit
    ) {
        cancelCapture()
        startTimeMs = System.currentTimeMillis()
        val aiReady = settings.aiEnabled && settings.hasApiKey
        val requestedMode = settings.engineMode
        val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        if (!aiReady) {
            activeMode = SpeechEngineMode.DEVICE
            activeNote = if (requestedMode != SpeechEngineMode.DEVICE) {
                "الذكاء الاصطناعي غير مفعّل؛ تم التحويل تلقائيًا إلى محرّك الجهاز."
            } else null

            if (isApi33Plus) {
                usingWavCapture = true
                activeWavFile = wavRecorder.startRecording("reading")
            } else {
                usingWavCapture = false
                activeLiveSession = deviceListener.startLiveContinuousSession(scope, onLivePartial)
                activeNote = listOfNotNull(
                    activeNote,
                    "أندرويد أقل من API 33: استمع محرّك الجهاز من الميكروفون مباشرةً دون ملف WAV."
                ).joinToString(" | ")
            }
            return
        }

        if (isApi33Plus) {
            usingWavCapture = true
            activeMode = requestedMode
            activeNote = null
            activeWavFile = wavRecorder.startRecording("reading")
        } else {
            // Below API 33: cannot share mic or pass EXTRA_AUDIO_SOURCE to SpeechRecognizer
            when (requestedMode) {
                SpeechEngineMode.DEVICE -> {
                    usingWavCapture = false
                    activeMode = SpeechEngineMode.DEVICE
                    activeNote = "أندرويد أقل من API 33: استمع محرّك الجهاز من الميكروفون مباشرةً دون ملف WAV."
                    activeLiveSession = deviceListener.startLiveContinuousSession(scope, onLivePartial)
                }
                SpeechEngineMode.GEMINI -> {
                    usingWavCapture = true
                    activeMode = SpeechEngineMode.GEMINI
                    activeNote = null
                    activeWavFile = wavRecorder.startRecording("reading")
                }
                SpeechEngineMode.BOTH -> {
                    usingWavCapture = true
                    activeMode = SpeechEngineMode.GEMINI
                    activeNote = "أندرويد أقل من API 33: لا يمكن مشاركة الميكروفون بين المحرّكين، تم تشغيل Gemini فقط من ملف WAV."
                    activeWavFile = wavRecorder.startRecording("reading")
                }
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
                SpeechEngineMode.BOTH -> {
                    val dev = deviceListener.transcribe(wavFile)
                    val gem = geminiListener.transcribe(wavFile)
                    val useGemini = gem.primary.isNotBlank()
                    val primary = if (useGemini) gem.primary else dev.primary
                    val alts = if (useGemini) {
                        (gem.alternatives + dev.alternatives).distinct()
                    } else {
                        dev.alternatives
                    }
                    val noteParts = mutableListOf<String>()
                    activeNote?.let { noteParts.add(it) }
                    if (!dev.errorMessage.isNullOrBlank()) noteParts.add("الجهاز: ${dev.errorMessage}")
                    if (!gem.errorMessage.isNullOrBlank()) noteParts.add("Gemini: ${gem.errorMessage}")
                    val err = if (primary.isBlank()) {
                        gem.errorMessage ?: dev.errorMessage ?: "لم يُلتقط كلام واضح."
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
