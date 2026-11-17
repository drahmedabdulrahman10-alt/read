package com.example.ui.reading

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.local.AppRepository
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.AudioPlayer
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.TtsEngine
import com.example.domain.model.MasteryConfig
import com.example.domain.model.StoryText
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.reading.alignReadingDetailed
import com.example.domain.reading.computeReadingMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt

enum class ReadingStep(val index: Int, val labelAr: String) {
    LISTEN(0, "استمع"),
    READ(1, "اقرأ"),
    CORRECT(2, "صحِّح"),
    RE_READ(3, "أعِد"),
    COMPREHEND(4, "افهم")
}

data class SentenceAttemptRecord(
    val attemptId: Long,
    val sentenceId: String,
    val expectedSentence: String,
    val words: List<WordResult>,
    val extraWords: List<String>,
    val durationMs: Long
)

data class ReadingRunSummary(
    val readingNumber: Int,
    val accuracy: Float,
    val wcpm: Float
)

data class ReadingUiState(
    val story: StoryText? = null,
    val settings: AppSettings = AppSettings(),
    val currentStep: ReadingStep = ReadingStep.LISTEN,
    val illustrationFile: File? = null,
    val illustrationError: String? = null,
    // Step 1: Listen
    val listenSentenceIdx: Int = 0,
    val listenWordIdx: Int = -1,
    val isPlayingModel: Boolean = false,
    val slowMode: Boolean = false,
    val ttsNotice: String? = null,
    // Step 2: Read one sentence at a time
    val readSentenceIdx: Int = 0,
    val isListening: Boolean = false,
    val isTranscribing: Boolean = false,
    val livePartialText: String = "",
    val listenError: String? = null,
    val sentenceAttempts: List<SentenceAttemptRecord> = emptyList(),
    // Step 3: Fix wrong words
    val isRetryingWrongWords: Boolean = false,
    val retryMessage: String? = null,
    // Step 4: Re-read full text up to 3 times
    val reReadCount: Int = 0,
    val runSummaries: List<ReadingRunSummary> = emptyList(),
    val reReadFeedback: String? = null,
    // Step 5: Comprehension & Coach
    val selectedOptionByQ: Map<Int, Int> = emptyMap(),
    val questionSolved: Set<Int> = emptySet(),
    val wrongAnswerHint: String? = null,
    val coachFeedback: String? = null,
    val isLoadingCoach: Boolean = false,
    val sessionPassed: Boolean = false
)

class ReadingViewModel(
    private val textId: String,
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    private val readingCoordinator: ReadingCoordinator,
    private val aiProvider: AiProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReadingUiState())
    val uiState: StateFlow<ReadingUiState> = _uiState.asStateFlow()

    private val sessionStartedAt = System.currentTimeMillis()
    private var practiceLogged = false
    private var modelPlaybackJob: Job? = null

    init {
        val story = repository.getTextById(textId)
        _uiState.update { it.copy(story = story) }

        viewModelScope.launch {
            settingsDataStore.settingsFlow.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }

        viewModelScope.launch {
            if (story != null) {
                val settings = settingsDataStore.settingsFlow.first()
                if (settings.aiEnabled && settings.hasApiKey) {
                    aiProvider.generateStoryIllustration(
                        textId = story.id,
                        title = story.title,
                        storyText = story.fullText,
                        modelId = settings.modelsConfig.imageModel
                    ).onSuccess { file ->
                        _uiState.update { it.copy(illustrationFile = file, illustrationError = null) }
                    }.onFailure { err ->
                        _uiState.update { it.copy(illustrationError = err.message) }
                    }
                }
            }
        }
    }

    fun selectStep(step: ReadingStep) {
        stopPlayback()
        readingCoordinator.cancelCapture()
        _uiState.update {
            it.copy(
                currentStep = step,
                isListening = false,
                isRetryingWrongWords = false,
                listenError = null
            )
        }
        if (step == ReadingStep.COMPREHEND) {
            saveWordBankAndFetchCoachIfNeeded()
        }
    }

    // --- Step 1: Listen ---
    fun toggleSlowMode() {
        val nextSlow = !_uiState.value.slowMode
        _uiState.update { it.copy(slowMode = nextSlow) }
        audioPlayer.setSpeed(if (nextSlow) GEMINI_SLOW_SPEED else 1.0f)
    }

    fun playModelStory() {
        val story = _uiState.value.story ?: return
        if (story.sentences.isEmpty()) return
        stopPlayback()
        _uiState.update {
            it.copy(
                isPlayingModel = true,
                listenSentenceIdx = 0,
                listenWordIdx = -1,
                ttsNotice = null
            )
        }

        val settings = _uiState.value.settings
        if (settings.aiEnabled && settings.hasApiKey) {
            modelPlaybackJob = viewModelScope.launch {
                fun fetchSentenceAsync(index: Int): Deferred<Result<File>> = async {
                    try {
                        aiProvider.generateTtsAudio(
                            textId = story.id,
                            sentenceIndex = index,
                            text = story.sentences[index].text,
                            modelId = settings.modelsConfig.ttsModel,
                            voiceName = settings.modelsConfig.ttsVoice
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Result.failure(t)
                    }
                }

                var prefetchedNext: Deferred<Result<File>>? = fetchSentenceAsync(0)

                for (idx in story.sentences.indices) {
                    ensureActive()
                    _uiState.update {
                        it.copy(
                            listenSentenceIdx = idx,
                            listenWordIdx = -1,
                            isPlayingModel = true
                        )
                    }

                    val currentDeferred = prefetchedNext ?: fetchSentenceAsync(idx)
                    val ttsRes = currentDeferred.await()
                    ensureActive()

                    val wavFile = ttsRes.getOrElse { err ->
                        prefetchedNext = null
                        _uiState.update {
                            it.copy(ttsNotice = "${err.message ?: "تعذّر الصوت الذكي"} — تم التبديل إلى الصوت المحلي.")
                        }
                        speakStoryViaAndroidTts(idx)
                        return@launch
                    }

                    // Pre-fetch the next sentence while the current sentence plays
                    prefetchedNext = if (idx + 1 < story.sentences.size) {
                        fetchSentenceAsync(idx + 1)
                    } else {
                        null
                    }

                    val speed = if (_uiState.value.slowMode) GEMINI_SLOW_SPEED else 1.0f
                    val playRes = playWavSentence(wavFile, speed)
                    ensureActive()

                    playRes.onFailure { err ->
                        prefetchedNext?.cancel()
                        prefetchedNext = null
                        _uiState.update {
                            it.copy(ttsNotice = "${err.message ?: "تعذّر تشغيل الملف الصوتي."} — تم التبديل إلى الصوت المحلي.")
                        }
                        speakStoryViaAndroidTts(idx)
                        return@launch
                    }
                }

                _uiState.update { it.copy(isPlayingModel = false, listenWordIdx = -1) }
            }
        } else {
            speakStoryViaAndroidTts(0)
        }
    }

    private suspend fun playWavSentence(file: File, speed: Float): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation {
                audioPlayer.stop()
            }
            audioPlayer.play(
                file = file,
                speed = speed,
                onCompletion = {
                    if (cont.isActive) {
                        cont.resume(Result.success(Unit))
                    }
                },
                onError = { msg ->
                    if (cont.isActive) {
                        cont.resume(Result.failure(IllegalStateException(msg)))
                    }
                }
            )
        }

    private fun speakStoryViaAndroidTts(index: Int) {
        val story = _uiState.value.story ?: return
        if (index >= story.sentences.size) {
            _uiState.update { it.copy(isPlayingModel = false, listenWordIdx = -1) }
            return
        }
        _uiState.update { it.copy(listenSentenceIdx = index, listenWordIdx = -1, isPlayingModel = true) }
        val rate = if (_uiState.value.slowMode) 0.72f else 1.0f
        ttsEngine.speakSentence(
            sentence = story.sentences[index].text,
            speechRate = rate,
            onWordIndex = { wIdx ->
                _uiState.update { it.copy(listenWordIdx = wIdx) }
            },
            onDone = {
                if (_uiState.value.isPlayingModel) {
                    speakStoryViaAndroidTts(index + 1)
                }
            }
        )
    }

    fun stopPlayback() {
        modelPlaybackJob?.cancel()
        modelPlaybackJob = null
        _uiState.update { it.copy(isPlayingModel = false, listenWordIdx = -1) }
        ttsEngine.stop()
        audioPlayer.stop()
    }

    fun speakWord(word: String) {
        ttsEngine.speakWord(word)
    }

    // --- Step 2: Read one sentence at a time ---
    fun startSentenceRecording() {
        val settings = _uiState.value.settings
        _uiState.update {
            it.copy(
                isListening = true,
                livePartialText = "",
                listenError = null
            )
        }
        readingCoordinator.startCapture(
            settings = settings,
            scope = viewModelScope,
            onLivePartial = { partial ->
                _uiState.update { it.copy(livePartialText = partial) }
            }
        )
    }

    fun finishSentenceRecording() {
        val story = _uiState.value.story ?: return
        val idx = _uiState.value.readSentenceIdx
        val sentence = story.sentences.getOrNull(idx) ?: return

        _uiState.update { it.copy(isListening = false, isTranscribing = true) }

        viewModelScope.launch {
            val capture = readingCoordinator.stopAndTranscribe()
            if (capture.primaryTranscript.isBlank() && capture.errorMessage != null) {
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        listenError = capture.errorMessage
                    )
                }
                return@launch
            }

            val allHeard = listOf(capture.primaryTranscript) + capture.alternatives
            val aligned = alignReadingDetailed(sentence.text, allHeard)

            val attemptId = repository.logReadingAttempt(
                textId = story.id,
                sentenceId = sentence.id,
                expectedSentence = sentence.text,
                engineMode = capture.effectiveMode,
                deviceTranscript = capture.deviceTranscript,
                geminiTranscript = capture.geminiTranscript,
                alternatives = capture.alternatives,
                wordResults = aligned.wordResults,
                extraWords = aligned.extraWords,
                durationMs = capture.durationMs,
                wavFileName = capture.wavFileName,
                engineNote = capture.engineNote
            )

            val record = SentenceAttemptRecord(
                attemptId = attemptId,
                sentenceId = sentence.id,
                expectedSentence = sentence.text,
                words = aligned.wordResults,
                extraWords = aligned.extraWords,
                durationMs = capture.durationMs
            )

            val updatedAttempts = _uiState.value.sentenceAttempts
                .filterNot { it.sentenceId == sentence.id } + record

            val nextIdx = idx + 1
            val doneAllSentences = nextIdx >= story.sentences.size

            if (doneAllSentences) {
                // Record initial full-text summary as reading #1 if none yet
                val allWords = updatedAttempts.flatMap { it.words }
                val totalMs = updatedAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
                val metrics = computeReadingMetrics(allWords, totalMs)
                repository.recordReadingSessionSummary(
                    textId = story.id,
                    readingNumber = 1,
                    accuracy = metrics.accuracy,
                    wcpm = metrics.wcpm
                )
                val summaries = listOf(
                    ReadingRunSummary(1, metrics.accuracy, metrics.wcpm)
                )
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        sentenceAttempts = updatedAttempts,
                        runSummaries = summaries,
                        reReadCount = 1,
                        currentStep = ReadingStep.CORRECT
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        sentenceAttempts = updatedAttempts,
                        readSentenceIdx = nextIdx,
                        livePartialText = ""
                    )
                }
            }
        }
    }

    fun selectSentenceToRead(index: Int) {
        readingCoordinator.cancelCapture()
        _uiState.update {
            it.copy(
                readSentenceIdx = index,
                isListening = false,
                livePartialText = "",
                listenError = null
            )
        }
    }

    // --- Step 3: Fix wrong words & manual override ---
    fun overrideWordAsCorrect(sentenceId: String, wordPosition: Int) {
        val currentAttempts = _uiState.value.sentenceAttempts
        val target = currentAttempts.firstOrNull { it.sentenceId == sentenceId } ?: return
        var overriddenWord = ""
        val updatedWords = target.words.map { w ->
            if (w.position == wordPosition && w.status != WordStatus.CORRECT) {
                overriddenWord = w.expectedWord
                w.copy(status = WordStatus.CORRECT, wasOverridden = true)
            } else {
                w
            }
        }
        val updatedAttempt = target.copy(words = updatedWords)
        val newAttempts = currentAttempts.map { if (it.sentenceId == sentenceId) updatedAttempt else it }
        _uiState.update { it.copy(sentenceAttempts = newAttempts) }

        viewModelScope.launch {
            repository.updateAttemptOverride(target.attemptId, updatedWords, overriddenWord)
            // Update reading #1 summary if overridden
            val story = _uiState.value.story ?: return@launch
            val allWords = newAttempts.flatMap { it.words }
            val totalMs = newAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
            val metrics = computeReadingMetrics(allWords, totalMs)
            repository.recordReadingSessionSummary(story.id, 1, metrics.accuracy, metrics.wcpm)
            _uiState.update { state ->
                val updatedSummaries = state.runSummaries.map {
                    if (it.readingNumber == 1) ReadingRunSummary(1, metrics.accuracy, metrics.wcpm) else it
                }
                state.copy(runSummaries = updatedSummaries)
            }
        }
    }

    fun startRetryWrongWords() {
        val wrongWords = _uiState.value.sentenceAttempts
            .flatMap { it.words }
            .filter { it.status != WordStatus.CORRECT }
        if (wrongWords.isEmpty()) return

        _uiState.update { it.copy(isRetryingWrongWords = true, retryMessage = null, livePartialText = "") }
        readingCoordinator.startCapture(
            settings = _uiState.value.settings,
            scope = viewModelScope,
            onLivePartial = { partial -> _uiState.update { it.copy(livePartialText = partial) } }
        )
    }

    fun finishRetryWrongWords() {
        val story = _uiState.value.story ?: return
        val wrongItems = _uiState.value.sentenceAttempts.flatMap { rec ->
            rec.words.filter { it.status != WordStatus.CORRECT }.map { rec.sentenceId to it }
        }
        val expectedJoined = wrongItems.joinToString(" ") { it.second.expectedWord }

        _uiState.update { it.copy(isRetryingWrongWords = false, isTranscribing = true) }
        viewModelScope.launch {
            val capture = readingCoordinator.stopAndTranscribe()
            val allHeard = listOf(capture.primaryTranscript) + capture.alternatives
            val aligned = alignReadingDetailed(expectedJoined, allHeard)

            repository.logReadingAttempt(
                textId = story.id,
                sentenceId = "retry_wrong_words",
                expectedSentence = expectedJoined,
                engineMode = capture.effectiveMode,
                deviceTranscript = capture.deviceTranscript,
                geminiTranscript = capture.geminiTranscript,
                alternatives = capture.alternatives,
                wordResults = aligned.wordResults,
                extraWords = aligned.extraWords,
                durationMs = capture.durationMs,
                wavFileName = capture.wavFileName,
                engineNote = capture.engineNote
            )

            // Mark any words correctly re-read as CORRECT
            val fixedPairs = wrongItems.zip(aligned.wordResults)
                .filter { (_, result) -> result.status == WordStatus.CORRECT }
                .map { (pair, _) -> pair.first to pair.second.position }
                .toSet()

            val updatedAttempts = _uiState.value.sentenceAttempts.map { rec ->
                rec.copy(
                    words = rec.words.map { w ->
                        if ((rec.sentenceId to w.position) in fixedPairs) {
                            w.copy(status = WordStatus.CORRECT, heardWord = w.expectedWord)
                        } else w
                    }
                )
            }
            val fixedCount = fixedPairs.size
            val msg = if (fixedCount > 0) {
                "ممتاز! صحّحتَ $fixedCount من الكلمات بنجاح."
            } else {
                "لم تتطابق الكلمات بعد؛ يمكنك الاستماع إليها أو الضغط على «قرأتُها صحيحة»."
            }
            _uiState.update {
                it.copy(
                    isTranscribing = false,
                    sentenceAttempts = updatedAttempts,
                    retryMessage = msg
                )
            }
        }
    }

    // --- Step 4: Re-read full text up to 3 times ---
    fun startFullReReading() {
        if (_uiState.value.reReadCount >= MasteryConfig.MAX_RE_READINGS) return
        _uiState.update { it.copy(isListening = true, livePartialText = "", listenError = null) }
        readingCoordinator.startCapture(
            settings = _uiState.value.settings,
            scope = viewModelScope,
            onLivePartial = { partial -> _uiState.update { it.copy(livePartialText = partial) } }
        )
    }

    fun finishFullReReading() {
        val story = _uiState.value.story ?: return
        _uiState.update { it.copy(isListening = false, isTranscribing = true) }

        viewModelScope.launch {
            val capture = readingCoordinator.stopAndTranscribe()
            if (capture.primaryTranscript.isBlank() && capture.errorMessage != null) {
                _uiState.update {
                    it.copy(isTranscribing = false, listenError = capture.errorMessage)
                }
                return@launch
            }

            val allHeard = listOf(capture.primaryTranscript) + capture.alternatives
            val aligned = alignReadingDetailed(story.fullText, allHeard)
            val metrics = computeReadingMetrics(aligned.wordResults, capture.durationMs)
            val nextRunNumber = _uiState.value.reReadCount + 1

            repository.logReadingAttempt(
                textId = story.id,
                sentenceId = "full_reread_$nextRunNumber",
                expectedSentence = story.fullText,
                engineMode = capture.effectiveMode,
                deviceTranscript = capture.deviceTranscript,
                geminiTranscript = capture.geminiTranscript,
                alternatives = capture.alternatives,
                wordResults = aligned.wordResults,
                extraWords = aligned.extraWords,
                durationMs = capture.durationMs,
                wavFileName = capture.wavFileName,
                engineNote = capture.engineNote
            )
            repository.recordReadingSessionSummary(
                textId = story.id,
                readingNumber = nextRunNumber,
                accuracy = metrics.accuracy,
                wcpm = metrics.wcpm
            )

            val newList = _uiState.value.runSummaries + ReadingRunSummary(
                readingNumber = nextRunNumber,
                accuracy = metrics.accuracy,
                wcpm = metrics.wcpm
            )
            val firstWcpm = newList.firstOrNull()?.wcpm ?: metrics.wcpm
            val diffWcpm = (metrics.wcpm - firstWcpm).roundToInt()
            val feedback = when {
                diffWcpm > 0 -> "تحسّنت $diffWcpm كلمة في الدقيقة عن قراءتك الأولى."
                metrics.accuracy >= MasteryConfig.PASS_ACCURACY_THRESHOLD -> "قراءة دقيقة ومتزنة (${(metrics.accuracy * 100).roundToInt()}%)."
                else -> "استمر في التدريب بهدوء؛ كل قراءة تزيد الطلاقة."
            }

            _uiState.update {
                it.copy(
                    isTranscribing = false,
                    reReadCount = nextRunNumber,
                    runSummaries = newList,
                    reReadFeedback = feedback
                )
            }
        }
    }

    // --- Step 5: Comprehension & Coach ---
    fun selectAnswer(questionIndex: Int, optionIndex: Int) {
        val story = _uiState.value.story ?: return
        val q = story.questions.getOrNull(questionIndex) ?: return
        val newSelected = _uiState.value.selectedOptionByQ.toMutableMap().apply {
            put(questionIndex, optionIndex)
        }

        if (optionIndex == q.correctIndex) {
            val newSolved = _uiState.value.questionSolved + questionIndex
            val bestAccuracy = _uiState.value.runSummaries.maxOfOrNull { it.accuracy } ?: 0f
            val passed = bestAccuracy >= MasteryConfig.PASS_ACCURACY_THRESHOLD &&
                newSolved.size >= MasteryConfig.REQUIRED_QUESTIONS_ANSWERED
            _uiState.update {
                it.copy(
                    selectedOptionByQ = newSelected,
                    questionSolved = newSolved,
                    wrongAnswerHint = null,
                    sessionPassed = passed
                )
            }
            viewModelScope.launch {
                repository.recordQuestionsAnswered(story.id, newSolved.size)
            }
        } else {
            _uiState.update {
                it.copy(
                    selectedOptionByQ = newSelected,
                    wrongAnswerHint = "إجابة قريبة — ارجع سريعًا للنص وجرّب خيارًا آخر."
                )
            }
        }
    }

    private fun saveWordBankAndFetchCoachIfNeeded() {
        val state = _uiState.value
        val story = state.story ?: return
        val wrongWords = state.sentenceAttempts
            .flatMap { it.words }
            .filter { it.status != WordStatus.CORRECT && !it.wasOverridden }

        viewModelScope.launch {
            if (!practiceLogged) {
                practiceLogged = true
                val elapsedSec = ((System.currentTimeMillis() - sessionStartedAt) / 1000L)
                    .toInt()
                    .coerceAtLeast(30)
                repository.addPracticeSeconds(elapsedSec)
            }
            wrongWords.forEach { w ->
                repository.addWordToBank(
                    word = w.expectedWord,
                    correctForm = w.expectedWord,
                    source = "القراءة",
                    category = null
                )
            }

            val settings = state.settings
            if (settings.aiEnabled && settings.hasApiKey && state.coachFeedback == null) {
                _uiState.update { it.copy(isLoadingCoach = true) }
                val summary = if (wrongWords.isEmpty()) {
                    "النص: ${story.title}. قرأ الطالب النص بدقة عالية دون أخطاء مسجّلة."
                } else {
                    "النص: ${story.title}. الكلمات التي تعثّر فيها الطالب: " +
                        wrongWords.joinToString("، ") { "${it.expectedWord} (نُطقت: ${it.heardWord ?: "مفقودة"})" }
                }
                aiProvider.generateCoachFeedback(summary, settings.modelsConfig.coachModel)
                    .onSuccess { msg ->
                        _uiState.update { it.copy(coachFeedback = msg, isLoadingCoach = false) }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(coachFeedback = err.message, isLoadingCoach = false) }
                    }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
        readingCoordinator.cancelCapture()
    }

    companion object {
        const val GEMINI_SLOW_SPEED = 0.75f
    }

    class Factory(
        private val textId: String,
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val ttsEngine: TtsEngine,
        private val audioPlayer: AudioPlayer,
        private val readingCoordinator: ReadingCoordinator,
        private val aiProvider: AiProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReadingViewModel(
                textId = textId,
                repository = repository,
                settingsDataStore = settingsDataStore,
                ttsEngine = ttsEngine,
                audioPlayer = audioPlayer,
                readingCoordinator = readingCoordinator,
                aiProvider = aiProvider
            ) as T
        }
    }
}
