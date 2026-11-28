package com.example.ui.parent

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.ai.GeminiDiagnosticError
import com.example.data.ai.GeminiFullDiagnosticsReport
import com.example.data.ai.GeminiTtsQuotaState
import com.example.data.ai.ResolvedModelUsage
import com.example.data.local.AppRepository
import com.example.data.local.db.ReadingAttemptLogEntity
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.AudioPlayer
import com.example.data.speech.DeviceListener
import com.example.data.speech.TtsDiagnostics
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.WordResult
import com.example.domain.reading.ENGINE_MODE_HUMAN
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LabDiagnosticsUi(
    val ttsEnginePackage: String = "—",
    val ttsArabicAvailability: String = "—",
    val ttsChosenVoiceName: String = "—",
    val recognizerModeSummary: String = "—",
    val aiEnabledSummary: String = "—",
    val configuredModelsSummary: String = "—",
    val actualModelsSummary: String? = null,
    val ttsQuotaNoteAr: String? = null,
    val lastGeminiErrorSummary: String = "لا يوجد خطأ مسجّل"
)

data class LabAttemptUi(
    val id: Long,
    val timestamp: Long,
    val expectedSentence: String,
    val engineMode: String,
    val deviceTranscript: String?,
    val geminiTranscript: String?,
    val alternatives: List<String>,
    val wordResults: List<WordResult>,
    val extraWords: List<String>,
    val durationMs: Long,
    val overriddenCount: Int,
    val overriddenWords: List<String>,
    val wavFileName: String?,
    val hasPlayableAudio: Boolean = false,
    val engineNote: String?,
    val isHumanGraded: Boolean = false
)

data class LabUiState(
    val diagnostics: LabDiagnosticsUi = LabDiagnosticsUi(),
    val modelsConfig: GeminiModelsConfig = GeminiModelsConfig(),
    val resolvedModels: List<ResolvedModelUsage> = emptyList(),
    val attempts: List<LabAttemptUi> = emptyList(),
    val playingFileName: String? = null,
    val keepDiagnosticRecordings: Boolean = false,
    val statusMessage: String? = null,
    val isRunningGeminiDiag: Boolean = false,
    val geminiDiagReport: GeminiFullDiagnosticsReport? = null
)

class LabViewModel(
    private val context: Context,
    private val repository: AppRepository,
    private val audioPlayer: AudioPlayer,
    private val settingsDataStore: SettingsDataStore,
    private val ttsEngine: TtsEngine,
    private val aiProvider: AiProvider
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)
    private val geminiDiagState = MutableStateFlow<Pair<Boolean, GeminiFullDiagnosticsReport?>>(false to null)

    private data class DiagInputs(
        val settings: AppSettings,
        val ttsDiag: TtsDiagnostics,
        val lastErr: GeminiDiagnosticError?,
        val resolvedModels: Map<String, ResolvedModelUsage>,
        val ttsQuota: GeminiTtsQuotaState
    )

    private val diagInputsFlow = combine(
        settingsDataStore.settingsFlow,
        ttsEngine.diagnostics,
        aiProvider.lastError,
        aiProvider.resolvedModels,
        aiProvider.ttsQuotaState
    ) { settings, ttsDiag, lastErr, resolved, ttsQuota ->
        DiagInputs(settings, ttsDiag, lastErr, resolved, ttsQuota)
    }

    val uiState: StateFlow<LabUiState> = combine(
        repository.observeLabAttempts(),
        audioPlayer.playingFileName,
        statusMessage,
        diagInputsFlow,
        geminiDiagState
    ) { rows, playing, msg, inputs, (runningDiag, diagReport) ->
        LabUiState(
            modelsConfig = inputs.settings.modelsConfig,
            resolvedModels = inputs.resolvedModels.values.toList(),
            diagnostics = buildDiagnosticsUi(
                settings = inputs.settings,
                ttsDiag = inputs.ttsDiag,
                lastErr = inputs.lastErr,
                rows = rows,
                resolvedModels = inputs.resolvedModels,
                ttsQuotaState = inputs.ttsQuota
            ),
            attempts = rows.map { it.toUi(inputs.settings.keepDiagnosticRecordings) },
            playingFileName = playing,
            keepDiagnosticRecordings = inputs.settings.keepDiagnosticRecordings,
            statusMessage = msg,
            isRunningGeminiDiag = runningDiag,
            geminiDiagReport = diagReport
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LabUiState()
    )

    private fun ReadingAttemptLogEntity.toUi(keepAudio: Boolean): LabAttemptUi {
        val human = isHumanGraded || engineMode == ENGINE_MODE_HUMAN
        val playable = !human && keepAudio &&
            !wavFileName.isNullOrBlank() &&
            WavRecorder.getRecordingFile(context, wavFileName).exists()
        return LabAttemptUi(
            id = id,
            timestamp = timestamp,
            expectedSentence = expectedSentence,
            engineMode = engineMode,
            deviceTranscript = deviceTranscript,
            geminiTranscript = geminiTranscript,
            alternatives = repository.decodeStringList(alternativesJson),
            wordResults = repository.decodeWordResults(perWordResultJson),
            extraWords = repository.decodeStringList(extraWordsJson),
            durationMs = durationMs,
            overriddenCount = overriddenCount,
            overriddenWords = repository.decodeStringList(overriddenWordsJson),
            wavFileName = if (playable) wavFileName else null,
            hasPlayableAudio = playable,
            engineNote = engineNote,
            isHumanGraded = human
        )
    }

    fun togglePlayWav(wavFileName: String) {
        val file = WavRecorder.getRecordingFile(context, wavFileName)
        audioPlayer.play(file, toggleIfSameFile = true) { err ->
            statusMessage.value = err
        }
    }

    fun exportAndShareJson() {
        viewModelScope.launch {
            runCatching {
                val file = repository.exportLabJsonFile()
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "سجل مختبر القراءة - قراءة وإملاء")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(shareIntent, "تصدير سجل المختبر (JSON)")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
            }.onFailure { err ->
                statusMessage.value = "تعذّر التصدير: ${err.localizedMessage}"
            }
        }
    }

    fun runGeminiDiagnostics() {
        if (geminiDiagState.value.first) return
        geminiDiagState.value = true to geminiDiagState.value.second
        viewModelScope.launch {
            var report: GeminiFullDiagnosticsReport? = geminiDiagState.value.second
            try {
                val config = settingsDataStore.settingsFlow.first().modelsConfig
                report = aiProvider.runGeminiDiagnostics(config)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                statusMessage.value = "تعذّر تشغيل تشخيص Gemini: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                geminiDiagState.value = false to report
            }
        }
    }

    fun saveModelsConfig(config: GeminiModelsConfig) {
        viewModelScope.launch {
            settingsDataStore.setModelsConfig(config)
            statusMessage.value = "تم حفظ إعدادات الموديلات."
        }
    }

    fun clearStatus() {
        statusMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        audioPlayer.stop()
    }

    companion object {
        internal fun buildDiagnosticsUi(
            settings: AppSettings,
            ttsDiag: TtsDiagnostics,
            lastErr: GeminiDiagnosticError?,
            rows: List<ReadingAttemptLogEntity>,
            resolvedModels: Map<String, ResolvedModelUsage> = emptyMap(),
            ttsQuotaState: GeminiTtsQuotaState = GeminiTtsQuotaState()
        ): LabDiagnosticsUi {
            val forceOnline = DeviceListener.isForceOnlineRecognition
            val persistedUnsupported = settings.offlineArabicUnsupported
            val recognizerSummary = if (forceOnline || persistedUnsupported) {
                "سحابي مثبّت (Online · forceOnline=$forceOnline, persisted=$persistedUnsupported)"
            } else {
                "محلي على الجهاز (Offline · forceOnline=false, persisted=false)"
            }

            val aiSummary = when {
                settings.aiEnabled && settings.hasApiKey ->
                    "مفعّل (مفتاح محفوظ · وضع الاستماع: ${settings.engineMode.labelAr})"
                settings.hasApiKey ->
                    "متوقف (مفتاح محفوظ · وضع الاستماع: ${settings.engineMode.labelAr})"
                else ->
                    "متوقف (بدون مفتاح · وضع الاستماع: ${settings.engineMode.labelAr})"
            }

            val m = settings.modelsConfig
            val modelsSummary =
                "تفريغ=${GeminiModelsConfig.displayModelLabel(m.transcriptionModel)} | معلّم=${GeminiModelsConfig.displayModelLabel(m.coachModel)} | رؤية=${GeminiModelsConfig.displayModelLabel(m.visionModel)} | صور=${m.imageModel} | صوت=${m.ttsModel} (${m.ttsVoice})"

            val actualModelsSummary = if (resolvedModels.isEmpty()) {
                null
            } else {
                resolvedModels.values.joinToString(" | ") { u ->
                    when {
                        u.didFallback -> "${u.roleLabelAr}=${u.actualModel} (بديل عن ${u.configuredModel})"
                        GeminiModelsConfig.isAutoFastFlash(u.configuredModel) -> "${u.roleLabelAr}=${u.actualModel} (تلقائي)"
                        else -> "${u.roleLabelAr}=${u.actualModel}"
                    }
                }
            }

            val persistedGeminiErr = rows.asSequence()
                .mapNotNull { it.engineNote }
                .flatMap { note -> note.split("|").asSequence().map { seg -> seg.trim() } }
                .firstOrNull { it.startsWith("Gemini", ignoreCase = true) }

            val lastErrorSummary = lastErr?.toDisplaySummary()
                ?: persistedGeminiErr
                ?: "لا يوجد خطأ مسجّل"

            return LabDiagnosticsUi(
                ttsEnginePackage = ttsDiag.enginePackage,
                ttsArabicAvailability = ttsDiag.arabicAvailability,
                ttsChosenVoiceName = ttsDiag.chosenVoiceName ?: "غير متاح",
                recognizerModeSummary = recognizerSummary,
                aiEnabledSummary = aiSummary,
                configuredModelsSummary = modelsSummary,
                actualModelsSummary = actualModelsSummary,
                ttsQuotaNoteAr = ttsQuotaState.activeNoteAr(),
                lastGeminiErrorSummary = lastErrorSummary
            )
        }
    }

    class Factory(
        private val context: Context,
        private val repository: AppRepository,
        private val audioPlayer: AudioPlayer,
        private val settingsDataStore: SettingsDataStore,
        private val ttsEngine: TtsEngine,
        private val aiProvider: AiProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LabViewModel(
                context = context,
                repository = repository,
                audioPlayer = audioPlayer,
                settingsDataStore = settingsDataStore,
                ttsEngine = ttsEngine,
                aiProvider = aiProvider
            ) as T
        }
    }
}
