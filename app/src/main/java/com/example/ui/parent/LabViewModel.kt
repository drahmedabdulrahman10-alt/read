package com.example.ui.parent

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppRepository
import com.example.data.local.db.ReadingAttemptLogEntity
import com.example.data.speech.AudioPlayer
import com.example.data.speech.WavRecorder
import com.example.domain.model.WordResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    val attempts: List<LabAttemptUi> = emptyList(),
    val playingFileName: String? = null,
    val statusMessage: String? = null
)

class LabViewModel(
    private val context: Context,
    private val repository: AppRepository,
    private val audioPlayer: AudioPlayer
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LabUiState> = combine(
        repository.observeLabAttempts(),
        audioPlayer.playingFileName,
        statusMessage
    ) { rows, playing, msg ->
        LabUiState(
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
        audioPlayer.play(file) { err ->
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

    class Factory(
        private val context: Context,
        private val repository: AppRepository,
        private val audioPlayer: AudioPlayer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LabViewModel(context, repository, audioPlayer) as T
        }
    }
}
