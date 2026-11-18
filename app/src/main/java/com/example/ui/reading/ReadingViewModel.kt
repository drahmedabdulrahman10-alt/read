package com.example.ui.reading

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.ai.GeminiCallException
import com.example.data.ai.GeminiProvider
import com.example.data.ai.GeminiRequestBuilder
import com.example.data.ai.SentenceAiFeedback
import com.example.data.content.BundledContent
import com.example.data.local.AppRepository
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.AudioPlayer
import com.example.data.speech.ReadingCaptureResult
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.data.speech.WordSpeaker
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeSessionType
import com.example.domain.model.SpeechEngineMode
import com.example.domain.model.StoryText
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.practice.PracticeSessionAccumulator
import com.example.domain.reading.ArabicTextUtils
import com.example.domain.reading.alignReadingDetailed
import com.example.domain.reading.computeReadingMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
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
    val transcriptUsed: String,
    val words: List<WordResult>,
    val extraWords: List<String>,
    val durationMs: Long,
    val isLoadingAiFeedback: Boolean = false,
    val aiFeedback: SentenceAiFeedback? = null,
    val aiFeedbackError: String? = null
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
    val bundledCoverUri: String? = null,
    val illustrationFile: File? = null,
    val illustrationError: String? = null,
    val speakingWord: String? = null,
    val showTtsArabicNotice: Boolean = false,
    // Step 1: Listen
    val listenSentenceIdx: Int = 0,
    val listenWordIdx: Int = -1,
    val isPlayingModel: Boolean = false,
    val slowMode: Boolean = false,
    val ttsNotice: String? = null,
    // Step 2: Read one sentence at a time
    val readSentenceIdx: Int = 0,
    val isListening: Boolean = false,
    val isMicReady: Boolean = false,
    val micRmsLevel: Float = 0f,
    val isTranscribing: Boolean = false,
    val livePartialText: String = "",
    val listenError: String? = null,
    val listenParentTip: String? = null,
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
    val coachFeedbackError: String? = null,
    val isLoadingCoach: Boolean = false,
    val sessionPassed: Boolean = false
)

class ReadingViewModel(
    private val textId: String,
    private val appContext: Context,
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val bundledContent: BundledContent,
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    private val wordSpeaker: WordSpeaker,
    private val readingCoordinator: ReadingCoordinator,
    private val aiProvider: AiProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReadingUiState())
    val uiState: StateFlow<ReadingUiState> = _uiState.asStateFlow()

    private val practiceAccumulator = PracticeSessionAccumulator()
    private var modelPlaybackJob: Job? = null
    private val feedbackJobs = mutableMapOf<String, Job>()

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
        val state = _uiState.value
        val activeMediaOrMic = state.isPlayingModel ||
            state.isListening ||
            state.isRetryingWrongWords ||
            state.isTranscribing ||
            !state.speakingWord.isNullOrBlank()
        val sec = practiceAccumulator.onTick(nowMs, isMediaOrMicActive = activeMediaOrMic)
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

    init {
        val story = repository.getTextById(textId)
        _uiState.update { it.copy(story = story) }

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

        viewModelScope.launch {
            if (story != null) {
                loadStoryIllustration(story)
            }
        }
    }

    fun dismissTtsArabicNotice() {
        viewModelScope.launch {
            settingsDataStore.dismissTtsNotice()
        }
    }

    private suspend fun loadStoryIllustration(story: StoryText) {
        val coverUri = bundledContent.coverUri(story.id)
        if (coverUri != null) {
            _uiState.update { it.copy(bundledCoverUri = coverUri, illustrationError = null) }
            return
        }
        val settings = settingsDataStore.settingsFlow.first()
        val cachedFile = GeminiRequestBuilder.resolveIllustrationCacheFile(
            cacheDir = File(appContext.filesDir, "illustrations"),
            textId = story.id,
            title = story.title,
            storyText = story.fullText,
            modelId = settings.modelsConfig.imageModel,
            evictStale = true
        )
        if (cachedFile.exists() && cachedFile.length() > 0L) {
            _uiState.update { it.copy(illustrationFile = cachedFile, illustrationError = null) }
            return
        }
        if (settings.aiEnabled && settings.hasApiKey) {
            aiProvider.generateStoryIllustration(
                textId = story.id,
                title = story.title,
                storyText = story.fullText,
                modelId = settings.modelsConfig.imageModel
            ).onSuccess { file ->
                _uiState.update { it.copy(illustrationFile = file, illustrationError = null) }
            }
            // On failure: silent fallback to default illustration card
        }
    }

    fun selectStep(step: ReadingStep) {
        stopPlayback()
        readingCoordinator.cancelCapture()
        _uiState.update {
            it.copy(
                currentStep = step,
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isRetryingWrongWords = false,
                listenError = null,
                listenParentTip = null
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
        val aiReady = settings.aiEnabled && settings.hasApiKey

        modelPlaybackJob = viewModelScope.launch {
            try {
                runSentenceNarrationSequence(
                    sentenceTexts = story.sentences.map { it.text },
                    aiReady = aiReady,
                    bundledAssetForIndex = { idx -> bundledContent.sentenceAudio(story.id, idx) },
                    fetchGeminiWav = { idx, text ->
                        aiProvider.generateTtsAudio(
                            textId = story.id,
                            sentenceIndex = idx,
                            text = text,
                            modelId = settings.modelsConfig.ttsModel,
                            voiceName = settings.modelsConfig.ttsVoice
                        )
                    },
                    onSentenceStarting = { idx ->
                        _uiState.update {
                            it.copy(
                                listenSentenceIdx = idx,
                                listenWordIdx = -1,
                                isPlayingModel = true
                            )
                        }
                    },
                    playBundledAsset = { assetPath ->
                        val speed = if (_uiState.value.slowMode) GEMINI_SLOW_SPEED else 1.0f
                        awaitAudioPlayback { onCompletion, onError ->
                            audioPlayer.playAsset(
                                context = appContext,
                                assetPath = assetPath,
                                speed = speed,
                                onCompletion = onCompletion,
                                onError = onError
                            )
                        }.isSuccess
                    },
                    playWavFile = { wavFile ->
                        val speed = if (_uiState.value.slowMode) GEMINI_SLOW_SPEED else 1.0f
                        awaitAudioPlayback { onCompletion, onError ->
                            audioPlayer.play(
                                file = wavFile,
                                speed = speed,
                                onCompletion = onCompletion,
                                onError = onError
                            )
                        }.isSuccess
                    },
                    speakAndroidTts = { text ->
                        speakSingleSentenceViaTts(text)
                    }
                )
            } finally {
                _uiState.update { it.copy(isPlayingModel = false, listenWordIdx = -1) }
            }
        }
    }

    private suspend fun awaitAudioPlayback(
        start: (onCompletion: () -> Unit, onError: (String) -> Unit) -> Unit
    ): Result<Unit> {
        return withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine<Result<Unit>> { cont ->
                cont.invokeOnCancellation {
                    audioPlayer.stop()
                }
                start(
                    {
                        if (cont.isActive) {
                            cont.resume(Result.success(Unit))
                        }
                    },
                    { msg ->
                        if (cont.isActive) {
                            cont.resume(Result.failure(IllegalStateException(msg)))
                        }
                    }
                )
            }
        } ?: run {
            audioPlayer.stop()
            Result.failure(IllegalStateException("انتهت مهلة تشغيل الصوت."))
        }
    }

    private suspend fun speakSingleSentenceViaTts(sentenceText: String) {
        ttsEngine.awaitReady(timeoutMs = 2_500L)
        val timeoutMs = (sentenceText.length * 180L).coerceIn(6_000L, 25_000L)
        val finished = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Boolean> { cont ->
                cont.invokeOnCancellation {
                    ttsEngine.stop()
                }
                val rate = if (_uiState.value.slowMode) 0.72f else 1.0f
                ttsEngine.speakSentence(
                    sentence = sentenceText,
                    speechRate = rate,
                    onWordIndex = { wIdx ->
                        _uiState.update { it.copy(listenWordIdx = wIdx) }
                    },
                    onDone = {
                        if (cont.isActive) {
                            cont.resume(true)
                        }
                    }
                )
            }
        }
        if (finished == null) {
            ttsEngine.stop()
            _uiState.update { it.copy(listenWordIdx = -1) }
        }
    }

    private fun stopModelPlaybackOnly() {
        modelPlaybackJob?.cancel()
        modelPlaybackJob = null
        _uiState.update { it.copy(isPlayingModel = false, listenWordIdx = -1) }
    }

    fun stopPlayback() {
        stopModelPlaybackOnly()
        wordSpeaker.stop()
    }

    fun speakWord(word: String) {
        if (_uiState.value.isListening || _uiState.value.isRetryingWrongWords) return
        wordSpeaker.speak(
            rawWord = word,
            scope = viewModelScope,
            onBeforePlay = { stopModelPlaybackOnly() }
        )
    }

    private fun hasHeardAnySpeech(capture: ReadingCaptureResult): Boolean {
        if (ArabicTextUtils.normalizeForReading(capture.primaryTranscript).isNotBlank()) {
            return true
        }
        return capture.alternatives.any { ArabicTextUtils.normalizeForReading(it).isNotBlank() }
    }

    private fun applyDevicePartialFallbackIfNeeded(
        capture: ReadingCaptureResult,
        lastPartial: String
    ): ReadingCaptureResult {
        if (hasHeardAnySpeech(capture)) return capture
        if (capture.effectiveMode != SpeechEngineMode.DEVICE) return capture
        val partialClean = lastPartial.trim()
        if (ArabicTextUtils.normalizeForReading(partialClean).isBlank()) return capture
        val updatedNote = listOfNotNull(
            capture.engineNote,
            "تم الاعتماد على آخر نتيجة جزئية مسموعة"
        ).joinToString(" | ").ifBlank { null }
        return capture.copy(
            primaryTranscript = partialClean,
            alternatives = listOf(partialClean),
            deviceTranscript = partialClean,
            engineNote = updatedNote,
            errorMessage = null
        )
    }

    private suspend fun handleEmptySpeechOrLogDiagnostic(
        textId: String,
        sentenceId: String,
        expectedSentence: String,
        capture: ReadingCaptureResult
    ) {
        if (capture.effectiveMode != SpeechEngineMode.DEVICE && !capture.engineNote.isNullOrBlank()) {
            repository.logReadingAttempt(
                textId = textId,
                sentenceId = sentenceId,
                expectedSentence = expectedSentence,
                engineMode = capture.effectiveMode,
                deviceTranscript = capture.deviceTranscript,
                geminiTranscript = capture.geminiTranscript,
                alternatives = capture.alternatives,
                wordResults = emptyList(),
                extraWords = emptyList(),
                durationMs = capture.durationMs,
                wavFileName = capture.wavFileName,
                engineNote = capture.engineNote
            )
        } else {
            deleteUnloggedWavIfAny(capture.wavFileName)
        }
    }

    private fun parentTipForEmptyCapture(capture: ReadingCaptureResult): String? =
        if (capture.effectiveMode == SpeechEngineMode.DEVICE) DEVICE_HESITANT_PARENT_TIP_AR else null

    private fun deleteUnloggedWavIfAny(wavFileName: String?) {
        if (!wavFileName.isNullOrBlank()) {
            runCatching { WavRecorder.getRecordingFile(appContext, wavFileName).delete() }
        }
    }

    // --- Step 2: Read one sentence at a time ---
    fun startSentenceRecording() {
        stopPlayback()
        val curState = _uiState.value
        val settings = curState.settings
        val expectedSentence = curState.story?.sentences?.getOrNull(curState.readSentenceIdx)?.text.orEmpty()
        _uiState.update {
            it.copy(
                isListening = true,
                isMicReady = false,
                micRmsLevel = 0f,
                livePartialText = "",
                listenError = null,
                listenParentTip = null
            )
        }
        readingCoordinator.startCapture(
            settings = settings,
            scope = viewModelScope,
            onLivePartial = { partial ->
                _uiState.update { it.copy(livePartialText = partial) }
            },
            onMicReady = {
                _uiState.update { it.copy(isMicReady = true) }
            },
            onRmsLevel = { rms ->
                _uiState.update { it.copy(micRmsLevel = rms) }
            },
            expectedText = expectedSentence
        )
    }

    fun finishSentenceRecording() {
        val story = _uiState.value.story ?: return
        val idx = _uiState.value.readSentenceIdx
        val sentence = story.sentences.getOrNull(idx) ?: return
        val lastPartial = _uiState.value.livePartialText

        _uiState.update {
            it.copy(
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isTranscribing = true
            )
        }

        viewModelScope.launch {
            val rawCapture = readingCoordinator.stopAndTranscribe()
            val capture = applyDevicePartialFallbackIfNeeded(rawCapture, lastPartial)
            if (!hasHeardAnySpeech(capture)) {
                handleEmptySpeechOrLogDiagnostic(story.id, sentence.id, sentence.text, capture)
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        livePartialText = "",
                        listenError = EMPTY_SPEECH_RETRY_MESSAGE,
                        listenParentTip = parentTipForEmptyCapture(capture)
                    )
                }
                return@launch
            }

            val allHeard = (listOf(capture.primaryTranscript) + capture.alternatives)
                .filter { it.isNotBlank() }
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

            val settings = _uiState.value.settings
            val aiReady = settings.aiEnabled && settings.hasApiKey
            val verbatim = capture.geminiTranscript?.takeIf { it.isNotBlank() }
                ?: capture.primaryTranscript

            val record = SentenceAttemptRecord(
                attemptId = attemptId,
                sentenceId = sentence.id,
                expectedSentence = sentence.text,
                transcriptUsed = verbatim,
                words = aligned.wordResults,
                extraWords = aligned.extraWords,
                durationMs = capture.durationMs,
                isLoadingAiFeedback = aiReady,
                aiFeedback = null
            )

            val updatedAttempts = _uiState.value.sentenceAttempts
                .filterNot { it.sentenceId == sentence.id } + record

            val allSentencesAttempted = story.sentences.all { s ->
                updatedAttempts.any { it.sentenceId == s.id }
            }

            if (allSentencesAttempted && _uiState.value.runSummaries.none { it.readingNumber == 1 }) {
                val allWords = updatedAttempts.flatMap { it.words }
                val totalMs = updatedAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
                val metrics = computeReadingMetrics(allWords, totalMs)
                repository.recordReadingSessionSummary(
                    textId = story.id,
                    readingNumber = 1,
                    accuracy = metrics.accuracy,
                    wcpm = metrics.wcpm
                )
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        sentenceAttempts = updatedAttempts,
                        runSummaries = listOf(ReadingRunSummary(1, metrics.accuracy, metrics.wcpm)),
                        reReadCount = 1,
                        livePartialText = ""
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        sentenceAttempts = updatedAttempts,
                        livePartialText = ""
                    )
                }
            }

            if (aiReady) {
                fetchSentenceAiFeedbackAsync(
                    attemptId = attemptId,
                    sentenceId = sentence.id,
                    expectedSentence = sentence.text,
                    verbatimTranscript = verbatim,
                    wordResults = aligned.wordResults,
                    modelId = settings.modelsConfig.coachModel
                )
            }
        }
    }

    private fun formatGeminiFailureForEngineNote(defaultOp: String, err: Throwable): String {
        return (err as? GeminiCallException)?.diagnostic?.toEngineNoteEntry()
            ?: "Gemini[$defaultOp]: ${err.message ?: err.javaClass.simpleName}"
    }

    private fun fetchSentenceAiFeedbackAsync(
        attemptId: Long,
        sentenceId: String,
        expectedSentence: String,
        verbatimTranscript: String,
        wordResults: List<WordResult>,
        modelId: String
    ) {
        feedbackJobs[sentenceId]?.cancel()
        val startMs = System.currentTimeMillis()
        feedbackJobs[sentenceId] = viewModelScope.launch {
            var resolvedFeedback: SentenceAiFeedback? = null
            var resolvedErrorAr: String? = null
            var engineNoteFailure: String? = null

            try {
                val res = withTimeout(GeminiProvider.TIMEOUT_TEACHER_NOTE_MS + 3_000L) {
                    aiProvider.generateSentenceReadingFeedback(
                        expectedSentence = expectedSentence,
                        verbatimTranscript = verbatimTranscript,
                        wordResults = wordResults,
                        modelId = modelId
                    )
                }
                res.fold(
                    onSuccess = { fb ->
                        if (fb.noteAr.isNotBlank()) {
                            resolvedFeedback = fb
                        } else {
                            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                            resolvedErrorAr = "لم تصل ملاحظة واضحة من المعلّم الذكي."
                            engineNoteFailure = "Gemini[teacher_note]: parse_error (${elapsed}ms)"
                        }
                    },
                    onFailure = { err ->
                        val detail = err.message?.takeIf { it.isNotBlank() }
                        resolvedErrorAr = detail ?: "تعذّر إعداد ملاحظة المعلّم الذكي حاليًا."
                        engineNoteFailure = formatGeminiFailureForEngineNote("teacher_note", err)
                    }
                )
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                resolvedErrorAr = "انتهت مهلة إعداد ملاحظة المعلّم الذكي."
                engineNoteFailure = "Gemini[teacher_note]: timeout (${elapsed}ms)"
            } catch (e: CancellationException) {
                resolvedErrorAr = "توقّف تحميل ملاحظة المعلّم الذكي."
                throw e
            } catch (t: Throwable) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                resolvedErrorAr = "تعذّر إعداد ملاحظة المعلّم الذكي حاليًا."
                engineNoteFailure = "Gemini[teacher_note]: error ${t.javaClass.simpleName} (${elapsed}ms)"
            } finally {
                // Guarantee spinner always stops even on timeout, error, or cancellation
                val fallbackErr = resolvedErrorAr ?: "تعذّر إعداد ملاحظة المعلّم الذكي حاليًا."
                _uiState.update { state ->
                    val updated = state.sentenceAttempts.map { rec ->
                        if (rec.sentenceId == sentenceId && rec.attemptId == attemptId) {
                            rec.copy(
                                isLoadingAiFeedback = false,
                                aiFeedback = resolvedFeedback ?: rec.aiFeedback,
                                aiFeedbackError = if (resolvedFeedback != null || rec.aiFeedback != null) {
                                    null
                                } else {
                                    fallbackErr
                                }
                            )
                        } else {
                            rec
                        }
                    }
                    state.copy(sentenceAttempts = updated)
                }
            }

            if (!engineNoteFailure.isNullOrBlank()) {
                runCatching { repository.appendAttemptEngineNote(attemptId, engineNoteFailure!!) }
            }
        }
    }

    fun retrySentenceAiFeedback(sentenceId: String) {
        val state = _uiState.value
        val settings = state.settings
        if (!settings.aiEnabled || !settings.hasApiKey) return
        val rec = state.sentenceAttempts.firstOrNull { it.sentenceId == sentenceId } ?: return
        _uiState.update { cur ->
            cur.copy(
                sentenceAttempts = cur.sentenceAttempts.map { item ->
                    if (item.sentenceId == sentenceId && item.attemptId == rec.attemptId) {
                        item.copy(
                            isLoadingAiFeedback = true,
                            aiFeedback = null,
                            aiFeedbackError = null
                        )
                    } else item
                }
            )
        }
        fetchSentenceAiFeedbackAsync(
            attemptId = rec.attemptId,
            sentenceId = rec.sentenceId,
            expectedSentence = rec.expectedSentence,
            verbatimTranscript = rec.transcriptUsed,
            wordResults = rec.words,
            modelId = settings.modelsConfig.coachModel
        )
    }

    fun advanceFromCurrentReadSentence() {
        val story = _uiState.value.story ?: return
        val nextIdx = _uiState.value.readSentenceIdx + 1
        if (nextIdx >= story.sentences.size) {
            selectStep(ReadingStep.CORRECT)
        } else {
            selectSentenceToRead(nextIdx)
        }
    }

    fun selectSentenceToRead(index: Int) {
        readingCoordinator.cancelCapture()
        _uiState.update {
            it.copy(
                readSentenceIdx = index,
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                livePartialText = "",
                listenError = null,
                listenParentTip = null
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
        val updatedFeedback = target.aiFeedback?.let { fb ->
            fb.copy(likelyCorrectWordPositions = fb.likelyCorrectWordPositions - wordPosition)
        }
        val updatedAttempt = target.copy(words = updatedWords, aiFeedback = updatedFeedback)
        val newAttempts = currentAttempts.map { if (it.sentenceId == sentenceId) updatedAttempt else it }
        _uiState.update { it.copy(sentenceAttempts = newAttempts) }

        viewModelScope.launch {
            repository.updateAttemptOverride(target.attemptId, updatedWords, overriddenWord)
            val story = _uiState.value.story ?: return@launch
            if (story.sentences.all { s -> newAttempts.any { it.sentenceId == s.id } }) {
                val allWords = newAttempts.flatMap { it.words }
                val totalMs = newAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
                val metrics = computeReadingMetrics(allWords, totalMs)
                repository.recordReadingSessionSummary(story.id, 1, metrics.accuracy, metrics.wcpm)
                _uiState.update { state ->
                    val updatedSummaries = if (state.runSummaries.any { it.readingNumber == 1 }) {
                        state.runSummaries.map {
                            if (it.readingNumber == 1) ReadingRunSummary(1, metrics.accuracy, metrics.wcpm) else it
                        }
                    } else {
                        listOf(ReadingRunSummary(1, metrics.accuracy, metrics.wcpm)) + state.runSummaries
                    }
                    state.copy(runSummaries = updatedSummaries)
                }
            }
        }
    }

    fun startRetryWrongWords() {
        val wrongWords = _uiState.value.sentenceAttempts
            .flatMap { it.words }
            .filter { it.status != WordStatus.CORRECT }
        if (wrongWords.isEmpty()) return

        stopPlayback()
        _uiState.update {
            it.copy(
                isRetryingWrongWords = true,
                isMicReady = false,
                micRmsLevel = 0f,
                retryMessage = null,
                listenParentTip = null,
                livePartialText = ""
            )
        }
        val expectedJoined = wrongWords.joinToString(" ") { it.expectedWord }
        readingCoordinator.startCapture(
            settings = _uiState.value.settings,
            scope = viewModelScope,
            onLivePartial = { partial -> _uiState.update { it.copy(livePartialText = partial) } },
            onMicReady = { _uiState.update { it.copy(isMicReady = true) } },
            onRmsLevel = { rms -> _uiState.update { it.copy(micRmsLevel = rms) } },
            expectedText = expectedJoined
        )
    }

    fun finishRetryWrongWords() {
        val story = _uiState.value.story ?: return
        val wrongItems = _uiState.value.sentenceAttempts.flatMap { rec ->
            rec.words.filter { it.status != WordStatus.CORRECT }.map { rec.sentenceId to it }
        }
        val expectedJoined = wrongItems.joinToString(" ") { it.second.expectedWord }
        val lastPartial = _uiState.value.livePartialText

        _uiState.update {
            it.copy(
                isRetryingWrongWords = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isTranscribing = true
            )
        }
        viewModelScope.launch {
            val rawCapture = readingCoordinator.stopAndTranscribe()
            val capture = applyDevicePartialFallbackIfNeeded(rawCapture, lastPartial)
            if (!hasHeardAnySpeech(capture)) {
                handleEmptySpeechOrLogDiagnostic(story.id, "retry_wrong_words", expectedJoined, capture)
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        livePartialText = "",
                        retryMessage = EMPTY_SPEECH_RETRY_MESSAGE,
                        listenParentTip = parentTipForEmptyCapture(capture)
                    )
                }
                return@launch
            }

            val allHeard = (listOf(capture.primaryTranscript) + capture.alternatives)
                .filter { it.isNotBlank() }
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
        stopPlayback()
        _uiState.update {
            it.copy(
                isListening = true,
                isMicReady = false,
                micRmsLevel = 0f,
                livePartialText = "",
                listenError = null,
                listenParentTip = null
            )
        }
        val fullText = _uiState.value.story?.fullText.orEmpty()
        readingCoordinator.startCapture(
            settings = _uiState.value.settings,
            scope = viewModelScope,
            onLivePartial = { partial -> _uiState.update { it.copy(livePartialText = partial) } },
            onMicReady = { _uiState.update { it.copy(isMicReady = true) } },
            onRmsLevel = { rms -> _uiState.update { it.copy(micRmsLevel = rms) } },
            expectedText = fullText
        )
    }

    fun finishFullReReading() {
        val story = _uiState.value.story ?: return
        val lastPartial = _uiState.value.livePartialText
        _uiState.update {
            it.copy(
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isTranscribing = true
            )
        }

        viewModelScope.launch {
            val rawCapture = readingCoordinator.stopAndTranscribe()
            val capture = applyDevicePartialFallbackIfNeeded(rawCapture, lastPartial)
            if (!hasHeardAnySpeech(capture)) {
                handleEmptySpeechOrLogDiagnostic(story.id, "full_reread", story.fullText, capture)
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        livePartialText = "",
                        listenError = EMPTY_SPEECH_RETRY_MESSAGE,
                        listenParentTip = parentTipForEmptyCapture(capture)
                    )
                }
                return@launch
            }

            val allHeard = (listOf(capture.primaryTranscript) + capture.alternatives)
                .filter { it.isNotBlank() }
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
                    reReadFeedback = feedback,
                    listenError = null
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
            wrongWords.forEach { w ->
                repository.addWordToBank(
                    word = w.expectedWord,
                    correctForm = w.expectedWord,
                    source = "القراءة",
                    category = null
                )
            }

            val settings = state.settings
            if (settings.aiEnabled && settings.hasApiKey && state.coachFeedback == null && !state.isLoadingCoach) {
                requestCoachFeedbackInternal(story, wrongWords, settings.modelsConfig.coachModel)
            }
        }
    }

    fun retryCoachFeedback() {
        val state = _uiState.value
        val story = state.story ?: return
        val settings = state.settings
        if (!settings.aiEnabled || !settings.hasApiKey || state.isLoadingCoach) return
        val wrongWords = state.sentenceAttempts
            .flatMap { it.words }
            .filter { it.status != WordStatus.CORRECT && !it.wasOverridden }
        viewModelScope.launch {
            requestCoachFeedbackInternal(story, wrongWords, settings.modelsConfig.coachModel)
        }
    }

    private suspend fun requestCoachFeedbackInternal(
        story: StoryText,
        wrongWords: List<WordResult>,
        modelId: String
    ) {
        _uiState.update { it.copy(isLoadingCoach = true, coachFeedbackError = null) }
        val summary = if (wrongWords.isEmpty()) {
            "النص: ${story.title}. قرأ الطالب النص بدقة عالية دون أخطاء مسجّلة."
        } else {
            "النص: ${story.title}. الكلمات التي تعثّر فيها الطالب: " +
                wrongWords.joinToString("، ") { "${it.expectedWord} (نُطقت: ${it.heardWord ?: "مفقودة"})" }
        }
        var resolvedMsg: String? = null
        var resolvedErr: String? = null
        try {
            val res = withTimeout(GeminiProvider.TIMEOUT_TEACHER_NOTE_MS + 3_000L) {
                aiProvider.generateCoachFeedback(summary, modelId)
            }
            res.fold(
                onSuccess = { msg ->
                    val clean = msg.trim()
                    if (clean.isNotEmpty()) {
                        resolvedMsg = clean
                    } else {
                        resolvedErr = "لم تصل توصية واضحة من المدرّب الذكي."
                    }
                },
                onFailure = { err ->
                    resolvedErr = err.message?.takeIf { it.isNotBlank() }
                        ?: "تعذّر تحميل توصية المدرّب الذكي حاليًا."
                    val lastAttemptId = _uiState.value.sentenceAttempts.lastOrNull()?.attemptId ?: 0L
                    if (lastAttemptId > 0L) {
                        runCatching {
                            repository.appendAttemptEngineNote(
                                lastAttemptId,
                                formatGeminiFailureForEngineNote("coach", err)
                            )
                        }
                    }
                }
            )
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            resolvedErr = "انتهت مهلة تحميل توصية المدرّب الذكي."
        } catch (e: CancellationException) {
            resolvedErr = "توقّف تحميل توصية المدرّب الذكي."
            throw e
        } catch (_: Throwable) {
            resolvedErr = "تعذّر تحميل توصية المدرّب الذكي حاليًا."
        } finally {
            _uiState.update { cur ->
                cur.copy(
                    coachFeedback = resolvedMsg ?: cur.coachFeedback,
                    coachFeedbackError = if (resolvedMsg != null || cur.coachFeedback != null) {
                        null
                    } else {
                        resolvedErr ?: "تعذّر تحميل توصية المدرّب الذكي حاليًا."
                    },
                    isLoadingCoach = false
                )
            }
        }
    }

    override fun onCleared() {
        onSessionPaused()
        super.onCleared()
        stopPlayback()
        readingCoordinator.cancelCapture()
    }

    companion object {
        const val GEMINI_SLOW_SPEED = 0.75f
        const val EMPTY_SPEECH_RETRY_MESSAGE = "لم أسمعك جيدًا، أعِد المحاولة"
        const val DEVICE_HESITANT_PARENT_TIP_AR =
            "نصيحة لوليّ الأمر: إضافة مفتاح Gemini في الإعدادات تساعد مع القراءة المتردّدة."

        internal suspend fun runSentenceNarrationSequence(
            sentenceTexts: List<String>,
            aiReady: Boolean,
            bundledAssetForIndex: (Int) -> String?,
            fetchGeminiWav: suspend (Int, String) -> Result<File>,
            onSentenceStarting: (Int) -> Unit,
            playBundledAsset: suspend (String) -> Boolean,
            playWavFile: suspend (File) -> Boolean,
            speakAndroidTts: suspend (String) -> Unit
        ) = coroutineScope {
            fun fetchSentenceAsync(index: Int): Deferred<Result<File>> = async {
                try {
                    fetchGeminiWav(index, sentenceTexts[index])
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }

            var prefetchedIdx: Int? = null
            var prefetchedDeferred: Deferred<Result<File>>? = null

            fun maybePrefetch(nextIdx: Int) {
                if (!aiReady || nextIdx >= sentenceTexts.size) return
                if (bundledAssetForIndex(nextIdx) != null) return
                if (prefetchedIdx == nextIdx && prefetchedDeferred != null) return
                prefetchedDeferred?.cancel()
                prefetchedIdx = nextIdx
                prefetchedDeferred = fetchSentenceAsync(nextIdx)
            }

            try {
                maybePrefetch(0)

                for (idx in sentenceTexts.indices) {
                    ensureActive()
                    onSentenceStarting(idx)

                    val bundledAsset = bundledAssetForIndex(idx)
                    if (bundledAsset != null) {
                        maybePrefetch(idx + 1)
                        val playedBundled = try {
                            playBundledAsset(bundledAsset)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            false
                        }
                        ensureActive()
                        if (playedBundled) {
                            continue
                        }
                    }

                    if (aiReady) {
                        val currentDeferred = if (prefetchedIdx == idx && prefetchedDeferred != null) {
                            prefetchedDeferred!!
                        } else {
                            prefetchedDeferred?.cancel()
                            fetchSentenceAsync(idx)
                        }
                        prefetchedIdx = null
                        prefetchedDeferred = null

                        val ttsRes = currentDeferred.await()
                        ensureActive()

                        // Always prefetch i+1 in the background even when sentence i fails or times out
                        maybePrefetch(idx + 1)

                        val wavFile = ttsRes.getOrNull()
                        if (wavFile != null) {
                            val playedGemini = try {
                                playWavFile(wavFile)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                false
                            }
                            ensureActive()
                            if (playedGemini) {
                                continue
                            }
                        }
                    }

                    try {
                        speakAndroidTts(sentenceTexts[idx])
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Never stop sentence-by-sentence narration on a single sentence failure
                    }
                    ensureActive()
                }
            } finally {
                prefetchedDeferred?.cancel()
            }
        }
    }

    class Factory(
        private val textId: String,
        private val context: Context,
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val bundledContent: BundledContent,
        private val ttsEngine: TtsEngine,
        private val audioPlayer: AudioPlayer,
        private val wordSpeaker: WordSpeaker,
        private val readingCoordinator: ReadingCoordinator,
        private val aiProvider: AiProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReadingViewModel(
                textId = textId,
                appContext = context.applicationContext,
                repository = repository,
                settingsDataStore = settingsDataStore,
                bundledContent = bundledContent,
                ttsEngine = ttsEngine,
                audioPlayer = audioPlayer,
                wordSpeaker = wordSpeaker,
                readingCoordinator = readingCoordinator,
                aiProvider = aiProvider
            ) as T
        }
    }
}
