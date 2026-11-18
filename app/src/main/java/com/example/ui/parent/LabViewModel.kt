package com.example.ui.parent

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.ai.GeminiDiagnosticError
import com.example.data.local.AppRepository
import com.example.data.local.db.ReadingAttemptLogEntity
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.AudioPlayer
import com.example.data.speech.DeviceListener
import com.example.data.speech.TtsDiagnostics
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.domain.model.WordResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LabDiagnosticsUi(
    val ttsEnginePackage: String = "—",
    val ttsArabicAvailability: String = "—",
    val ttsChosenVoiceName: String = "—",
    val recognizerModeSummary: String = "—",
    val aiEnabledSummary: String = "—",
    val configuredModelsSummary: String = "—",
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
    val engineNote: String?
)

data class LabUiState(
    val diagnostics: LabDiagnosticsUi = LabDiagnosticsUi(),
    val attempts: List<LabAttemptUi> = emptyList(),
    val playingFileName: String? = null,
    val statusMessage: String? = null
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

    private val diagInputsFlow = combine(
        settingsDataStore.settingsFlow,
        ttsEngine.diagnostics,
        aiProvider.lastError
    ) { settings, ttsDiag, lastErr ->
        Triple(settings, ttsDiag, lastErr)
    }

    val uiState: StateFlow<LabUiState> = combine(
        repository.observeLabAttempts(),
        audioPlayer.playingFileName,
        statusMessage,
        diagInputsFlow
    ) { rows, playing, msg, (settings, ttsDiag, lastErr) ->
        LabUiState(
            diagnostics = buildDiagnosticsUi(settings, ttsDiag, lastErr, rows),
            attempts = rows.map { it.toUi() },
            playingFileName = playing,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LabUiState()
    )

    private fun ReadingAttemptLogEntity.toUi(): LabAttemptUi {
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
            wavFileName = wavFileName,
            engineNote = engineNote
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
            rows: List<ReadingAttemptLogEntity>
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
                "تفريغ=${m.transcriptionModel} | معلّم=${m.coachModel} | رؤية=${m.visionModel} | صور=${m.imageModel} | صوت=${m.ttsModel} (${m.ttsVoice})"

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
