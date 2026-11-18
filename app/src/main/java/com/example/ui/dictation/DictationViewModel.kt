package com.example.ui.dictation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.ai.PaperMistakeSuggestion
import com.example.data.content.BundledContent
import com.example.data.local.AppRepository
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.AudioPlayer
import com.example.data.speech.TtsEngine
import com.example.data.speech.WordSpeaker
import com.example.domain.dictation.checkDictation
import com.example.domain.model.DictationCategory
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.domain.model.DictationResult
import com.example.domain.model.DictationSentenceItem
import com.example.domain.model.PracticeSessionType
import com.example.domain.model.StoryText
import com.example.domain.practice.PracticeSessionAccumulator
import com.example.domain.reading.ArabicTextUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class LoggedDictationItem(
    val sentenceIndex: Int,
    val expectedSentence: String,
    val typedSentence: String,
    val results: List<DictationResult>,
    val mistakeIdByPosition: Map<Int, Long>
)

data class PaperWordMark(
    val position: Int,
    val word: String,
    val isMarkedWrong: Boolean = false,
    val category: DictationCategory = DictationCategory.OTHER,
    val mistakeId: Long? = null
)

data class DictationUiState(
    val story: StoryText? = null,
    val settings: AppSettings = AppSettings(),
    val mode: DictationMode = DictationMode.COPIED,
    val inputMethod: DictationInputMethod = DictationInputMethod.SCREEN,
    val sentences: List<DictationSentenceItem> = emptyList(),
    val currentIndex: Int = 0,
    val typedText: String = "",
    val slowMode: Boolean = false,
    // Mode 2 (المنظور): blurred after tapping "جاهز"
    val isObservedReady: Boolean = false,
    // Mode 4 (الاختباري): 1 replay allowed per sentence, no slower button, results only at end
    val replaysLeftByIndex: Map<Int, Int> = emptyMap(),
    val hasPlayedInitialByIndex: Set<Int> = emptySet(),
    val checkedItems: List<LoggedDictationItem> = emptyList(),
    val currentSentenceChecked: LoggedDictationItem? = null,
    val isSessionFinished: Boolean = false,
    // Paper mode
    val paperPhotoFile: File? = null,
    val showCameraCapture: Boolean = false,
    val paperWords: List<PaperWordMark> = emptyList(),
    val paperSelectedPosition: Int? = null,
    val isLoadingSuggestions: Boolean = false,
    val paperSuggestions: List<PaperMistakeSuggestion> = emptyList(),
    val paperAiTranscript: String? = null,
    val aiError: String? = null,
    val coachFeedback: String? = null,
    val speakingWord: String? = null,
    val showTtsArabicNotice: Boolean = false
)

class DictationViewModel(
    private val textId: String,
    private val mode: DictationMode,
    private val inputMethod: DictationInputMethod,
    private val appContext: Context,
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val bundledContent: BundledContent,
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    private val wordSpeaker: WordSpeaker,
    private val aiProvider: AiProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DictationUiState(mode = mode, inputMethod = inputMethod)
    )
    val uiState: StateFlow<DictationUiState> = _uiState.asStateFlow()

    private val practiceAccumulator = PracticeSessionAccumulator()
    private val hasExplicitDictationSentences: Boolean

    fun onSessionResumed(nowMs: Long = System.currentTimeMillis()) {
        practiceAccumulator.onResume(nowMs)
    }

    fun onSessionUserActivity(nowMs: Long = System.currentTimeMillis()) {
        val sec = practiceAccumulator.onUserActivity(nowMs)
        if (sec > 0) {
            repository.recordPracticeSecondsAsync(sec, PracticeSessionType.DICTATION)
        }
    }

    fun onSessionTick(nowMs: Long = System.currentTimeMillis()) {
        val state = _uiState.value
        val activeMedia = !state.speakingWord.isNullOrBlank() || state.isLoadingSuggestions
        val sec = practiceAccumulator.onTick(nowMs, isMediaOrMicActive = activeMedia)
        if (sec > 0) {
            repository.recordPracticeSecondsAsync(sec, PracticeSessionType.DICTATION)
        }
    }

    fun onSessionPaused(nowMs: Long = System.currentTimeMillis()) {
        val sec = practiceAccumulator.onPause(nowMs)
        if (sec > 0) {
            repository.recordPracticeSecondsAsync(sec, PracticeSessionType.DICTATION)
        }
    }

    init {
        val story = repository.getTextById(textId)
        hasExplicitDictationSentences = story?.dictationSentences?.isNotEmpty() == true
        val sentences = story?.dictationSentences.orEmpty().ifEmpty {
            story?.sentences?.map { DictationSentenceItem(it.text, story.reviewed) }.orEmpty()
        }
        val initialReplays = sentences.indices.associateWith { 1 }
        val paperWords = buildPaperWords(sentences)

        _uiState.update {
            it.copy(
                story = story,
                sentences = sentences,
                replaysLeftByIndex = initialReplays,
                paperWords = paperWords
            )
        }

        viewModelScope.launch {
            combine(
                settingsDataStore.settingsFlow,
                ttsEngine.arabicUnavailable
            ) { settings, arabicUnavailable ->
                settings to arabicUnavailable
            }.collect { (settings, arabicUnavailable) ->
                _uiState.update {
                    it.copy(
                        settings = settings,
                        showTtsArabicNotice = arabicUnavailable && !settings.ttsNoticeDismissed
                    )
                }
            }
        }

        viewModelScope.launch {
            wordSpeaker.speakingWord.collect { activeWord ->
                _uiState.update { it.copy(speakingWord = activeWord) }
            }
        }
    }

    fun dismissTtsArabicNotice() {
        viewModelScope.launch {
            settingsDataStore.dismissTtsNotice()
        }
    }

    fun speakWord(word: String) {
        wordSpeaker.speak(rawWord = word, scope = viewModelScope)
    }

    private fun buildPaperWords(sentences: List<DictationSentenceItem>): List<PaperWordMark> {
        val full = sentences.joinToString(" ") { it.text }
        return ArabicTextUtils.tokenizeRawWords(full).mapIndexed { idx, w ->
            PaperWordMark(position = idx, word = w)
        }
    }

    fun updateTypedText(text: String) {
        onSessionUserActivity()
        _uiState.update { it.copy(typedText = text) }
    }

    fun toggleSlowMode() {
        if (mode == DictationMode.TEST) return
        val nextSlow = !_uiState.value.slowMode
        _uiState.update { it.copy(slowMode = nextSlow) }
        audioPlayer.setSpeed(if (nextSlow) BUNDLED_SLOW_SPEED else 1.0f)
    }

    fun speakCurrentSentence(isReplay: Boolean = false) {
        val state = _uiState.value
        val sentence = state.sentences.getOrNull(state.currentIndex)?.text ?: return
        if (state.mode == DictationMode.TEST) {
            val alreadyInitial = state.currentIndex in state.hasPlayedInitialByIndex
            if (alreadyInitial) {
                val left = state.replaysLeftByIndex[state.currentIndex] ?: 0
                if (left <= 0) return
                _uiState.update {
                    it.copy(
                        replaysLeftByIndex = it.replaysLeftByIndex.toMutableMap().apply {
                            put(state.currentIndex, left - 1)
                        }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(hasPlayedInitialByIndex = it.hasPlayedInitialByIndex + state.currentIndex)
                }
            }
        } else if (isReplay && state.mode == DictationMode.OBSERVED && !state.isObservedReady) {
            // Allow listening anytime in non-test modes
        }

        ttsEngine.stop()
        audioPlayer.stop()

        val slowActive = state.slowMode && state.mode != DictationMode.TEST
        val ttsRate = if (slowActive) 0.72f else 1.0f
        val bundledPath = if (hasExplicitDictationSentences) {
            bundledContent.dictationAudio(textId, state.currentIndex)
        } else {
            null
        }
        if (bundledPath != null) {
            val speed = if (slowActive) BUNDLED_SLOW_SPEED else 1.0f
            audioPlayer.playAsset(
                context = appContext,
                assetPath = bundledPath,
                speed = speed,
                onError = {
                    ttsEngine.speakSentence(sentence, speechRate = ttsRate)
                }
            )
        } else {
            ttsEngine.speakSentence(sentence, speechRate = ttsRate)
        }
    }

    fun markObservedReady() {
        _uiState.update { it.copy(isObservedReady = true) }
        speakCurrentSentence(isReplay = false)
    }

    fun submitCurrentScreenSentence() {
        val state = _uiState.value
        val sentence = state.sentences.getOrNull(state.currentIndex)?.text ?: return
        val typed = state.typedText

        viewModelScope.launch {
            val results = checkDictation(sentence, typed)
            val mistakeIds = mutableMapOf<Int, Long>()
            for (r in results) {
                if (!r.isCorrect && r.category != null) {
                    val id = repository.logDictationMistake(
                        textId = textId,
                        mode = state.mode,
                        inputMethod = DictationInputMethod.SCREEN,
                        expectedWord = r.expectedWord,
                        typedWord = r.typedWord ?: "—",
                        category = r.category
                    )
                    mistakeIds[r.position] = id
                }
            }

            val logged = LoggedDictationItem(
                sentenceIndex = state.currentIndex,
                expectedSentence = sentence,
                typedSentence = typed,
                results = results,
                mistakeIdByPosition = mistakeIds
            )
            val updatedList = state.checkedItems.filterNot { it.sentenceIndex == state.currentIndex } + logged

            if (state.mode == DictationMode.TEST) {
                // In TEST mode, hide results until all sentences are finished
                val nextIdx = state.currentIndex + 1
                if (nextIdx >= state.sentences.size) {
                    finishScreenSession(updatedList)
                } else {
                    _uiState.update {
                        it.copy(
                            checkedItems = updatedList,
                            currentIndex = nextIdx,
                            typedText = "",
                            currentSentenceChecked = null
                        )
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        checkedItems = updatedList,
                        currentSentenceChecked = logged
                    )
                }
            }
        }
    }

    fun goToNextScreenSentence() {
        ttsEngine.stop()
        audioPlayer.stop()
        val state = _uiState.value
        val nextIdx = state.currentIndex + 1
        if (nextIdx >= state.sentences.size) {
            viewModelScope.launch {
                finishScreenSession(state.checkedItems)
            }
        } else {
            _uiState.update {
                it.copy(
                    currentIndex = nextIdx,
                    typedText = "",
                    isObservedReady = false,
                    currentSentenceChecked = null
                )
            }
        }
    }

    private suspend fun finishScreenSession(items: List<LoggedDictationItem>) {
        repository.recordDictationModePassed(textId, mode)
        _uiState.update {
            it.copy(
                checkedItems = items,
                isSessionFinished = true,
                currentSentenceChecked = null
            )
        }
        fetchCoachIfAiEnabled(items)
    }

    fun overrideScreenWord(sentenceIndex: Int, wordPosition: Int) {
        val state = _uiState.value
        val targetItem = state.checkedItems.firstOrNull { it.sentenceIndex == sentenceIndex } ?: return
        val mistakeId = targetItem.mistakeIdByPosition[wordPosition]
        val updatedResults = targetItem.results.map { r ->
            if (r.position == wordPosition && !r.isCorrect) {
                r.copy(isCorrect = true, wasOverridden = true)
            } else r
        }
        val updatedItem = targetItem.copy(results = updatedResults)
        val updatedList = state.checkedItems.map { if (it.sentenceIndex == sentenceIndex) updatedItem else it }
        val updatedCurrent = if (state.currentSentenceChecked?.sentenceIndex == sentenceIndex) updatedItem else state.currentSentenceChecked

        _uiState.update {
            it.copy(checkedItems = updatedList, currentSentenceChecked = updatedCurrent)
        }

        if (mistakeId != null) {
            viewModelScope.launch {
                repository.overrideDictationMistake(mistakeId)
            }
        }
    }

    // --- Paper mode ---
    fun setShowCameraCapture(show: Boolean) {
        _uiState.update { it.copy(showCameraCapture = show) }
    }

    fun onPaperPhotoCaptured(file: File) {
        _uiState.update {
            it.copy(
                paperPhotoFile = file,
                showCameraCapture = false,
                paperSuggestions = emptyList(),
                paperAiTranscript = null,
                aiError = null
            )
        }
    }

    fun togglePaperWordWrong(position: Int, category: DictationCategory = DictationCategory.OTHER) {
        val words = _uiState.value.paperWords
        val target = words.firstOrNull { it.position == position } ?: return

        viewModelScope.launch {
            if (target.isMarkedWrong) {
                // Override back to correct
                target.mistakeId?.let { repository.overrideDictationMistake(it) }
                val updated = words.map {
                    if (it.position == position) it.copy(isMarkedWrong = false, mistakeId = null) else it
                }
                _uiState.update { it.copy(paperWords = updated, paperSelectedPosition = null) }
            } else {
                val id = repository.logDictationMistake(
                    textId = textId,
                    mode = mode,
                    inputMethod = DictationInputMethod.PAPER,
                    expectedWord = ArabicTextUtils.stripTashkeelKeepSpaces(target.word),
                    typedWord = "على الورق",
                    category = category
                )
                val updated = words.map {
                    if (it.position == position) it.copy(isMarkedWrong = true, category = category, mistakeId = id) else it
                }
                _uiState.update { it.copy(paperWords = updated, paperSelectedPosition = position) }
            }
        }
    }

    fun requestPaperAiSuggestions() {
        val state = _uiState.value
        val photo = state.paperPhotoFile ?: return
        val fullExpected = state.sentences.joinToString(" ") { it.text }

        _uiState.update { it.copy(isLoadingSuggestions = true, aiError = null) }
        viewModelScope.launch {
            aiProvider.suggestPaperMistakes(
                imageFile = photo,
                expectedText = fullExpected,
                modelId = state.settings.modelsConfig.visionModel
            ).onSuccess { analysis ->
                _uiState.update {
                    it.copy(
                        isLoadingSuggestions = false,
                        paperAiTranscript = analysis.rawTranscription,
                        paperSuggestions = analysis.suggestions
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingSuggestions = false,
                        aiError = err.message ?: "تعذّر تحليل الصورة حاليًا."
                    )
                }
            }
        }
    }

    fun acceptPaperSuggestion(suggestion: PaperMistakeSuggestion) {
        val words = _uiState.value.paperWords
        val matchIdx = words.indexOfFirst {
            !it.isMarkedWrong && ArabicTextUtils.stripTashkeelKeepSpaces(it.word) == suggestion.expectedWord
        }
        val cat = DictationCategory.entries.firstOrNull { it.labelAr == suggestion.reasonAr }
            ?: DictationCategory.OTHER

        if (matchIdx >= 0) {
            togglePaperWordWrong(words[matchIdx].position, cat)
        }
        _uiState.update {
            it.copy(paperSuggestions = it.paperSuggestions.filterNot { s -> s == suggestion })
        }
    }

    fun rejectPaperSuggestion(suggestion: PaperMistakeSuggestion) {
        _uiState.update {
            it.copy(paperSuggestions = it.paperSuggestions.filterNot { s -> s == suggestion })
        }
    }

    fun finishPaperSession() {
        viewModelScope.launch {
            repository.recordDictationModePassed(textId, mode)
            _uiState.update { it.copy(isSessionFinished = true) }
        }
    }

    private fun fetchCoachIfAiEnabled(items: List<LoggedDictationItem>) {
        val settings = _uiState.value.settings
        if (!settings.aiEnabled || !settings.hasApiKey) return
        val mistakes = items.flatMap { it.results }.filter { !it.isCorrect && !it.wasOverridden }
        val summary = if (mistakes.isEmpty()) {
            "إملاء صحيح بالكامل دون أخطاء."
        } else {
            mistakes.joinToString("؛ ") {
                "الصواب: ${it.expectedWord}، كُتبت: ${it.typedWord ?: "ناقصة"}، النوع: ${it.category?.labelAr}"
            }
        }
        viewModelScope.launch {
            aiProvider.generateCoachFeedback(summary, settings.modelsConfig.coachModel)
                .onSuccess { msg ->
                    _uiState.update { it.copy(coachFeedback = msg.takeIf { s -> s.isNotBlank() }) }
                }
                .onFailure {
                    // Silent fallback on failure
                    _uiState.update { it.copy(coachFeedback = null) }
                }
        }
    }

    override fun onCleared() {
        onSessionPaused()
        super.onCleared()
        wordSpeaker.stop()
    }

    companion object {
        const val BUNDLED_SLOW_SPEED = 0.75f
    }

    class Factory(
        private val textId: String,
        private val mode: DictationMode,
        private val inputMethod: DictationInputMethod,
        private val context: Context,
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val bundledContent: BundledContent,
        private val ttsEngine: TtsEngine,
        private val audioPlayer: AudioPlayer,
        private val wordSpeaker: WordSpeaker,
        private val aiProvider: AiProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DictationViewModel(
                textId = textId,
                mode = mode,
                inputMethod = inputMethod,
                appContext = context.applicationContext,
                repository = repository,
                settingsDataStore = settingsDataStore,
                bundledContent = bundledContent,
                ttsEngine = ttsEngine,
                audioPlayer = audioPlayer,
                wordSpeaker = wordSpeaker,
                aiProvider = aiProvider
            ) as T
        }
    }
}
