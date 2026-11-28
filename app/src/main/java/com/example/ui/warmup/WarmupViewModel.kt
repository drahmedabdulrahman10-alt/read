package com.example.ui.warmup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppRepository
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.WordSpeaker
import com.example.domain.model.PracticeSessionType
import com.example.domain.practice.PracticeSessionAccumulator
import com.example.domain.warmup.WarmupLogic
import com.example.domain.warmup.WarmupWordItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WarmupAnswerFeedback(
    val pickedOption: String,
    val isCorrect: Boolean
)

data class WarmupUiState(
    val isLoading: Boolean = true,
    val words: List<WarmupWordItem> = emptyList(),
    val currentIndex: Int = 0,
    val answerFeedback: WarmupAnswerFeedback? = null,
    val elapsedSeconds: Int = 0,
    val durationSeconds: Int = WarmupLogic.WARMUP_DURATION_SECONDS,
    val speakingWord: String? = null,
    val nextStoryId: String? = null,
    val nextRoundIndex: Int = 0,
    val isFinished: Boolean = false
) {
    val currentItem: WarmupWordItem?
        get() = words.getOrNull(currentIndex)
}

class WarmupViewModel(
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val wordSpeaker: WordSpeaker
) : ViewModel() {

    private val _uiState = MutableStateFlow(WarmupUiState())
    val uiState: StateFlow<WarmupUiState> = _uiState.asStateFlow()
    val noVoiceEvents: SharedFlow<Unit> = wordSpeaker.noVoiceEvents

    private val practiceAccumulator = PracticeSessionAccumulator()

    init {
        viewModelScope.launch {
            wordSpeaker.speakingWord.collect { activeWord ->
                _uiState.update { it.copy(speakingWord = activeWord) }
            }
        }

        viewModelScope.launch {
            val wordBank = repository.observeWordBank().first()
            val progressMap = repository.observeProgressMap().first()
            val unlockedLevels = repository.observeUnlockedLevels().first()
            val settings = settingsDataStore.settingsFlow.first()

            val nextTarget = WarmupLogic.findNextUnfinishedStoryRound(
                allStories = repository.allTexts,
                progressMap = progressMap,
                hiddenStoryIds = settings.hiddenStoryIds,
                unlockedLevels = unlockedLevels
            )
            val warmupWords = WarmupLogic.selectWarmupWords(
                wordBank = wordBank,
                nextStory = nextTarget?.story,
                maxWords = WarmupLogic.DEFAULT_WARMUP_WORDS
            )

            _uiState.update {
                it.copy(
                    isLoading = false,
                    words = warmupWords,
                    nextStoryId = nextTarget?.story?.id,
                    nextRoundIndex = nextTarget?.roundIndex ?: 0,
                    isFinished = warmupWords.isEmpty()
                )
            }
        }
    }

    fun onSessionResumed(nowMs: Long = System.currentTimeMillis()) {
        practiceAccumulator.onResume(nowMs)
    }

    fun onSessionUserActivity(nowMs: Long = System.currentTimeMillis()) {
        val sec = practiceAccumulator.onUserActivity(nowMs)
        if (sec > 0) {
            repository.recordPracticeSecondsAsync(sec, PracticeSessionType.READING)
        }
    }

    fun onSessionTick(nowMs: Long = System.currentTimeMillis()) {
        val activeMedia = !_uiState.value.speakingWord.isNullOrBlank()
        val sec = practiceAccumulator.onTick(nowMs, isMediaOrMicActive = activeMedia)
        if (sec > 0) {
            repository.recordPracticeSecondsAsync(sec, PracticeSessionType.READING)
        }
    }

    fun onSessionPaused(nowMs: Long = System.currentTimeMillis()) {
        val sec = practiceAccumulator.onPause(nowMs)
        if (sec > 0) {
            repository.recordPracticeSecondsAsync(sec, PracticeSessionType.READING)
        }
    }

    fun flushPracticeSeconds(nowMs: Long = System.currentTimeMillis()) {
        onSessionPaused(nowMs)
    }

    fun onTimerSecondTick() {
        _uiState.update { st ->
            if (st.isLoading || st.isFinished) {
                st
            } else {
                st.copy(elapsedSeconds = (st.elapsedSeconds + 1).coerceAtMost(st.durationSeconds))
            }
        }
    }

    fun speakCurrentWord() {
        onSessionUserActivity()
        val item = _uiState.value.currentItem ?: return
        wordSpeaker.speak(
            rawWord = item.target.rawWord,
            scope = viewModelScope,
            wordContext = item.audioContext
        )
    }

    fun onPickOption(option: String) {
        onSessionUserActivity()
        val state = _uiState.value
        val item = state.currentItem ?: return
        if (state.answerFeedback != null) return
        val isCorrect = option == item.target.correctSegment
        _uiState.update {
            it.copy(
                answerFeedback = WarmupAnswerFeedback(
                    pickedOption = option,
                    isCorrect = isCorrect
                )
            )
        }
    }

    fun onAdvanceWord() {
        onSessionUserActivity()
        wordSpeaker.stop()
        val state = _uiState.value
        val nextIndex = state.currentIndex + 1
        if (nextIndex >= state.words.size) {
            _uiState.update { it.copy(answerFeedback = null, isFinished = true) }
        } else {
            _uiState.update {
                it.copy(
                    currentIndex = nextIndex,
                    answerFeedback = null
                )
            }
        }
    }

    override fun onCleared() {
        flushPracticeSeconds()
        wordSpeaker.stop()
        super.onCleared()
    }

    class Factory(
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val wordSpeaker: WordSpeaker
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WarmupViewModel(
                repository = repository,
                settingsDataStore = settingsDataStore,
                wordSpeaker = wordSpeaker
            ) as T
        }
    }
}
