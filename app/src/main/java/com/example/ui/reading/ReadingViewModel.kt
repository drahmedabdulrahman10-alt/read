package com.example.ui.reading

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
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
import com.example.data.speech.DeviceListener
import com.example.data.speech.ReadingCaptureResult
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.data.speech.WordAudioContext
import com.example.data.speech.WordSpeaker
import com.example.domain.dictation.DictationStage
import com.example.domain.dictation.DictationTargetWord
import com.example.domain.dictation.StagedDictationEngine
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeSessionType
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.SentenceItem
import com.example.domain.model.SpeechEngineMode
import com.example.domain.model.StoryRound
import com.example.domain.model.StoryText
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.practice.PracticeGoalLogic
import com.example.domain.practice.PracticeSessionAccumulator
import com.example.domain.reading.ArabicTextUtils
import com.example.domain.reading.HUMAN_EVALUATION_LABEL_AR
import com.example.domain.reading.LOCKED_STEP_HINT_AR
import com.example.domain.reading.NO_PIN_CONFIGURED_MESSAGE_AR
import com.example.domain.reading.PinLockoutTracker
import com.example.domain.reading.WRONG_PIN_CALM_MESSAGE_AR
import com.example.domain.reading.alignReadingDetailed
import com.example.domain.reading.buildHumanGradedWordResults
import com.example.domain.reading.canChildSelectStep
import com.example.domain.reading.computeReadingMetrics
import com.example.domain.reading.findNextUnattemptedSentenceIndex
import com.example.domain.reading.formatPinLockoutMessageAr
import com.example.domain.reading.isRoundCompletable
import com.example.domain.reading.resolveInitialReadingListenerMode
import com.example.domain.reading.toggleHumanFlaggedPosition
import com.example.ui.dictation.StagedDictationState
import com.example.ui.dictation.StagedFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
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
    CORRECT(2, "تدرّب"),
    DICTATION(3, "إملاء"),
    FINISH(4, "إنجاز")
}

enum class HumanLessonDecision {
    PENDING,
    PASSED,
    DEFERRED
}

data class SentenceAttemptRecord(
    val attemptId: Long,
    val sentenceId: String,
    val expectedSentence: String,
    val transcriptUsed: String,
    val words: List<WordResult>,
    val extraWords: List<String>,
    val durationMs: Long,
    val isHumanGraded: Boolean = false,
    val isLoadingAiFeedback: Boolean = false,
    val aiFeedback: SentenceAiFeedback? = null,
    val aiFeedbackError: String? = null
)

data class ReadingRunSummary(
    val readingNumber: Int,
    val accuracy: Float,
    val wcpm: Float
)

data class ParentSkipDialogState(
    val targetStep: ReadingStep,
    val isPinConfigured: Boolean,
    val errorOrInfoMessageAr: String? = null,
    val failedAttempts: Int = 0,
    val isLockedOut: Boolean = false,
    val remainingLockoutSeconds: Int = 0
)

data class ReadingUiState(
    val story: StoryText? = null,
    val activeRound: StoryRound? = null,
    val roundSentences: List<SentenceItem> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val currentStep: ReadingStep = ReadingStep.LISTEN,
    val maxReachedStepIndex: Int = ReadingStep.LISTEN.index,
    val parentSkipped: Boolean = false,
    val stepGateHintAr: String? = null,
    val parentSkipDialog: ParentSkipDialogState? = null,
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
    val activeListenerMode: ReadingListenerMode = ReadingListenerMode.APP,
    val hasResolvedInitialListenerMode: Boolean = false,
    val showListenerModeChooser: Boolean = true,
    val listenerModePreselectedDueToMic: Boolean = false,
    val isPlayingReadSentence: Boolean = false,
    val humanFlaggedPositions: Set<Int> = emptySet(),
    val humanMaxFlaggedNotice: Boolean = false,
    val humanRetrySentenceNotice: Boolean = false,
    val humanTapToHearWord: Boolean = false,
    val isListening: Boolean = false,
    val isMicReady: Boolean = false,
    val micRmsLevel: Float = 0f,
    val isTranscribing: Boolean = false,
    val livePartialText: String = "",
    val listenError: String? = null,
    val listenParentTip: String? = null,
    val sentenceAttempts: List<SentenceAttemptRecord> = emptyList(),
    // Step 3: Practice flagged words (max 2 per sentence)
    val isRetryingWrongWords: Boolean = false,
    val retryMessage: String? = null,
    // Step 4: Round staged dictation (2 target words)
    val dictationState: StagedDictationState = StagedDictationState(),
    // Step 5: Finish / optional comprehension questions on last round
    val humanLessonDecision: HumanLessonDecision = HumanLessonDecision.PENDING,
    val runSummaries: List<ReadingRunSummary> = emptyList(),
    val personalBestMessageAr: String? = null,
    val speakingComprehensionKey: String? = null,
    val selectedOptionByQ: Map<Int, Int> = emptyMap(),
    val questionSolved: Set<Int> = emptySet(),
    val wrongAnswerHint: String? = null,
    val coachFeedback: String? = null,
    val coachFeedbackError: String? = null,
    val isLoadingCoach: Boolean = false,
    val roundCompletedSaved: Boolean = false,
    val todayRoundsAfterCompletion: Int = 0,
    val showMovementBreak: Boolean = false,
    val showDailySoftCap: Boolean = false,
    val softCapBypassed: Boolean = false
) {
    val isHumanListenerMode: Boolean
        get() = activeListenerMode == ReadingListenerMode.HUMAN

    val usedHumanEvaluationInRound: Boolean
        get() = isHumanListenerMode || sentenceAttempts.any { it.isHumanGraded }
}

class ReadingViewModel(
    private val textId: String,
    private val initialRoundIndex: Int = 0,
    private val appContext: Context,
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val bundledContent: BundledContent,
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    private val wordSpeaker: WordSpeaker,
    private val readingCoordinator: ReadingCoordinator,
    private val aiProvider: AiProvider,
    private val isMicPermissionGranted: () -> Boolean = {
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    },
    private val isSpeechRecognitionAvailable: () -> Boolean = {
        DeviceListener.isRecognitionSupported(appContext)
    },
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    internal val captureOverrideForTest: (suspend () -> ReadingCaptureResult)? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReadingUiState())
    val uiState: StateFlow<ReadingUiState> = _uiState.asStateFlow()
    val noVoiceEvents: SharedFlow<Unit> = wordSpeaker.noVoiceEvents

    private val practiceAccumulator = PracticeSessionAccumulator()
    private val pinLockoutTracker = PinLockoutTracker(clockMs = clockMs)
    private var modelPlaybackJob: Job? = null
    private var readSentencePlaybackJob: Job? = null
    private var comprehensionPlaybackJob: Job? = null
    private val feedbackJobs = mutableMapOf<String, Job>()
    private var hasExplicitDictationSentences: Boolean = false
    private var humanSentenceStartedAtMs: Long = System.currentTimeMillis()
    private var hasCapturedRoundBaselineWcpm: Boolean = false
    private var roundBaselineBestWcpm: Float? = null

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
            state.isPlayingReadSentence ||
            !state.speakingComprehensionKey.isNullOrBlank() ||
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

    fun onMicPermissionChanged(granted: Boolean) {
        val state = _uiState.value
        if (
            granted &&
            state.activeListenerMode == ReadingListenerMode.HUMAN &&
            state.listenerModePreselectedDueToMic
        ) {
            selectListenerMode(ReadingListenerMode.APP)
        }
    }

    init {
        val story = repository.getTextById(textId)
        if (story != null) {
            // In-lesson dictation uses the story's own sentences (see selectTargetWordsForRound).
            hasExplicitDictationSentences = false
            loadRoundIntoState(story, initialRoundIndex)
        }

        viewModelScope.launch {
            combine(
                settingsDataStore.settingsFlow,
                ttsEngine.arabicUnavailable
            ) { settings, arabicUnavailable ->
                settings to arabicUnavailable
            }.collect { (settings, arabicUnavailable) ->
                _uiState.update { cur ->
                    val base = cur.copy(
                        settings = settings,
                        showTtsArabicNotice = arabicUnavailable && !settings.ttsNoticeDismissed
                    )
                    if (!cur.hasResolvedInitialListenerMode) {
                        val resolution = resolveInitialReadingListenerMode(
                            defaultPreference = settings.readingListenerDefault,
                            lastChoice = settings.lastReadingListenerMode,
                            hasMicPermission = isMicPermissionGranted(),
                            isRecognitionAvailable = isSpeechRecognitionAvailable()
                        )
                        base.copy(
                            activeListenerMode = resolution.selectedMode,
                            hasResolvedInitialListenerMode = true,
                            showListenerModeChooser = resolution.showChooser,
                            listenerModePreselectedDueToMic = resolution.preselectedHumanBecauseMicUnavailable
                        )
                    } else {
                        base
                    }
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
                // Check if daily soft cap is already reached when starting a new session
                val settings = settingsDataStore.settingsFlow.first()
                val todayRounds = repository.getTodayRoundsSnapshot()
                val todaySeconds = repository.getTodaySecondsSnapshot()
                if (PracticeGoalLogic.shouldShowDailySoftCap(todayRounds, settings.dailyGoalRounds, todaySeconds)) {
                    _uiState.update {
                        it.copy(
                            todayRoundsAfterCompletion = todayRounds,
                            showDailySoftCap = true
                        )
                    }
                }
            }
        }
    }

    private fun loadRoundIntoState(story: StoryText, targetRoundIndex: Int) {
        val rounds = PracticeGoalLogic.splitStoryIntoRounds(story)
        val round = rounds.getOrNull(targetRoundIndex) ?: rounds.firstOrNull()
        val roundSentences = round?.sentences ?: story.sentences
        val dictTargets = StagedDictationEngine.selectTargetWordsForRound(
            story = story,
            roundIndex = round?.roundIndex ?: 0,
            targetCount = MasteryConfig.DICTATION_TARGETS_PER_ROUND
        )
        _uiState.update { cur ->
            cur.copy(
                story = story,
                activeRound = round,
                roundSentences = roundSentences,
                currentStep = ReadingStep.LISTEN,
                maxReachedStepIndex = ReadingStep.LISTEN.index,
                parentSkipped = false,
                stepGateHintAr = null,
                parentSkipDialog = null,
                listenSentenceIdx = 0,
                listenWordIdx = -1,
                readSentenceIdx = 0,
                isPlayingReadSentence = false,
                humanFlaggedPositions = emptySet(),
                humanMaxFlaggedNotice = false,
                humanRetrySentenceNotice = false,
                humanTapToHearWord = false,
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isTranscribing = false,
                livePartialText = "",
                listenError = null,
                listenParentTip = null,
                sentenceAttempts = emptyList(),
                isRetryingWrongWords = false,
                retryMessage = null,
                dictationState = StagedDictationState(
                    targets = dictTargets,
                    isFinished = dictTargets.isEmpty()
                ),
                humanLessonDecision = HumanLessonDecision.PENDING,
                runSummaries = emptyList(),
                personalBestMessageAr = null,
                speakingComprehensionKey = null,
                roundCompletedSaved = false,
                showMovementBreak = false
            )
        }
        hasCapturedRoundBaselineWcpm = false
        roundBaselineBestWcpm = null
        humanSentenceStartedAtMs = System.currentTimeMillis()
    }

    fun startNextRoundInStory() {
        val state = _uiState.value
        val story = state.story ?: return
        val round = state.activeRound ?: return
        val nextIdx = round.roundIndex + 1
        if (nextIdx < round.totalRounds) {
            stopPlayback()
            readingCoordinator.cancelCapture()
            loadRoundIntoState(story, nextIdx)
        }
    }

    fun dismissMovementBreak() {
        viewModelScope.launch {
            val settings = _uiState.value.settings
            val todayRounds = _uiState.value.todayRoundsAfterCompletion
            val todaySeconds = repository.getTodaySecondsSnapshot()
            val hitCap = !_uiState.value.softCapBypassed &&
                PracticeGoalLogic.shouldShowDailySoftCap(todayRounds, settings.dailyGoalRounds, todaySeconds)
            _uiState.update {
                it.copy(
                    showMovementBreak = false,
                    showDailySoftCap = hitCap
                )
            }
        }
    }

    fun continuePastSoftCap() {
        _uiState.update {
            it.copy(
                showDailySoftCap = false,
                softCapBypassed = true
            )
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
        }
    }

    fun selectStep(step: ReadingStep) {
        val cur = _uiState.value
        if (!canChildSelectStep(step.index, cur.maxReachedStepIndex)) {
            _uiState.update { it.copy(stepGateHintAr = LOCKED_STEP_HINT_AR) }
            return
        }
        transitionToStep(step = step, raiseMaxReached = false)
    }

    fun dismissStepGateHint() {
        _uiState.update { it.copy(stepGateHintAr = null) }
    }

    fun advanceFromListenToRead() {
        transitionToStep(step = ReadingStep.READ, raiseMaxReached = true)
    }

    fun advanceFromCorrectToDictation() {
        transitionToStep(step = ReadingStep.DICTATION, raiseMaxReached = true)
    }

    fun advanceFromDictationToFinish() {
        val ds = _uiState.value.dictationState
        if (!ds.isFinished && ds.targets.isNotEmpty()) {
            _uiState.update { it.copy(stepGateHintAr = LOCKED_STEP_HINT_AR) }
            return
        }
        transitionToStep(step = ReadingStep.FINISH, raiseMaxReached = true)
    }

    fun requestParentSkip(targetStep: ReadingStep) {
        val cur = _uiState.value
        if (canChildSelectStep(targetStep.index, cur.maxReachedStepIndex)) {
            selectStep(targetStep)
            return
        }
        fun buildDialogState(pinConfigured: Boolean): ParentSkipDialogState {
            val lockedOut = pinLockoutTracker.isLockedOut()
            val remainingSec = pinLockoutTracker.remainingLockoutSeconds()
            val msg = when {
                !pinConfigured -> NO_PIN_CONFIGURED_MESSAGE_AR
                lockedOut -> formatPinLockoutMessageAr(remainingSec)
                else -> null
            }
            return ParentSkipDialogState(
                targetStep = targetStep,
                isPinConfigured = pinConfigured,
                errorOrInfoMessageAr = msg,
                failedAttempts = pinLockoutTracker.failedAttempts,
                isLockedOut = lockedOut,
                remainingLockoutSeconds = remainingSec
            )
        }
        _uiState.update {
            it.copy(
                stepGateHintAr = null,
                parentSkipDialog = buildDialogState(cur.settings.isPinSet)
            )
        }
        viewModelScope.launch {
            val latestPinSet = settingsDataStore.settingsFlow.first().isPinSet
            _uiState.update { state ->
                val existing = state.parentSkipDialog ?: return@update state
                if (existing.targetStep != targetStep || existing.isPinConfigured == latestPinSet) {
                    state
                } else {
                    state.copy(parentSkipDialog = buildDialogState(latestPinSet))
                }
            }
        }
    }

    fun dismissParentSkipDialog() {
        _uiState.update { it.copy(parentSkipDialog = null) }
    }

    fun refreshParentSkipLockout() {
        val dialog = _uiState.value.parentSkipDialog ?: return
        if (!dialog.isPinConfigured) return
        val lockedOut = pinLockoutTracker.isLockedOut()
        val remainingSec = pinLockoutTracker.remainingLockoutSeconds()
        if (dialog.isLockedOut != lockedOut || dialog.remainingLockoutSeconds != remainingSec) {
            _uiState.update { cur ->
                val d = cur.parentSkipDialog ?: return@update cur
                cur.copy(
                    parentSkipDialog = d.copy(
                        isLockedOut = lockedOut,
                        remainingLockoutSeconds = remainingSec,
                        failedAttempts = pinLockoutTracker.failedAttempts,
                        errorOrInfoMessageAr = if (lockedOut) {
                            formatPinLockoutMessageAr(remainingSec)
                        } else {
                            null
                        }
                    )
                )
            }
        }
    }

    fun submitParentSkipPin(pin: String) {
        val dialog = _uiState.value.parentSkipDialog ?: return
        viewModelScope.launch {
            val pinConfigured = settingsDataStore.settingsFlow.first().isPinSet
            if (!pinConfigured) {
                _uiState.update { cur ->
                    val d = cur.parentSkipDialog ?: return@update cur
                    cur.copy(
                        parentSkipDialog = d.copy(
                            isPinConfigured = false,
                            errorOrInfoMessageAr = NO_PIN_CONFIGURED_MESSAGE_AR
                        )
                    )
                }
                return@launch
            }

            if (pinLockoutTracker.isLockedOut()) {
                val remainingSec = pinLockoutTracker.remainingLockoutSeconds()
                _uiState.update { cur ->
                    val d = cur.parentSkipDialog ?: return@update cur
                    cur.copy(
                        parentSkipDialog = d.copy(
                            isLockedOut = true,
                            remainingLockoutSeconds = remainingSec,
                            failedAttempts = pinLockoutTracker.failedAttempts,
                            errorOrInfoMessageAr = formatPinLockoutMessageAr(remainingSec)
                        )
                    )
                }
                return@launch
            }

            val clean = pin.trim()
            if (clean.length != 4 || !clean.all(Char::isDigit)) {
                _uiState.update { cur ->
                    val d = cur.parentSkipDialog ?: return@update cur
                    cur.copy(
                        parentSkipDialog = d.copy(
                            errorOrInfoMessageAr = "أدخل الرقم السري المكون من 4 أرقام."
                        )
                    )
                }
                return@launch
            }

            if (settingsDataStore.verifyParentPin(clean)) {
                pinLockoutTracker.recordSuccess()
                transitionToStep(
                    step = dialog.targetStep,
                    raiseMaxReached = true,
                    markParentSkipped = true
                )
            } else {
                val outcome = pinLockoutTracker.recordWrongAttempt()
                val msg = if (outcome.isLockedOut) {
                    formatPinLockoutMessageAr(outcome.remainingSeconds)
                } else {
                    WRONG_PIN_CALM_MESSAGE_AR
                }
                _uiState.update { cur ->
                    val d = cur.parentSkipDialog ?: return@update cur
                    cur.copy(
                        parentSkipDialog = d.copy(
                            failedAttempts = outcome.failedAttempts,
                            isLockedOut = outcome.isLockedOut,
                            remainingLockoutSeconds = outcome.remainingSeconds,
                            errorOrInfoMessageAr = msg
                        )
                    )
                }
            }
        }
    }

    private fun transitionToStep(
        step: ReadingStep,
        raiseMaxReached: Boolean,
        markParentSkipped: Boolean = false
    ) {
        if (step == ReadingStep.FINISH && !markParentSkipped && !isStateRoundCompletable(_uiState.value)) {
            _uiState.update { it.copy(stepGateHintAr = LOCKED_STEP_HINT_AR) }
            return
        }

        stopPlayback()
        readingCoordinator.cancelCapture()
        if (step == ReadingStep.READ) {
            humanSentenceStartedAtMs = System.currentTimeMillis()
        }
        _uiState.update { cur ->
            cur.copy(
                currentStep = step,
                maxReachedStepIndex = if (raiseMaxReached) {
                    maxOf(cur.maxReachedStepIndex, step.index)
                } else {
                    cur.maxReachedStepIndex
                },
                parentSkipped = cur.parentSkipped || markParentSkipped,
                stepGateHintAr = null,
                parentSkipDialog = null,
                isPlayingReadSentence = false,
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isRetryingWrongWords = false,
                humanMaxFlaggedNotice = false,
                humanRetrySentenceNotice = false,
                listenError = null,
                listenParentTip = null
            )
        }
        if (step == ReadingStep.FINISH) {
            completeCurrentRoundIfNeeded()
        }
    }

    private fun computeCurrentRoundHumanMetrics(state: ReadingUiState): Pair<Float, Float>? {
        val allWords = state.sentenceAttempts.flatMap { it.words }
        if (allWords.isEmpty()) return null
        val totalMs = state.sentenceAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
        val metrics = computeReadingMetrics(allWords, totalMs)
        return metrics.accuracy to metrics.wcpm
    }

    private suspend fun captureBaselineBestWcpmIfNeeded(storyId: String): Float? {
        if (!hasCapturedRoundBaselineWcpm) {
            roundBaselineBestWcpm = repository.observeProgressMap().first()[storyId]?.bestWcpm
            hasCapturedRoundBaselineWcpm = true
        }
        return roundBaselineBestWcpm
    }

    private fun completeCurrentRoundIfNeeded() {
        val state = _uiState.value
        val story = state.story ?: return
        val round = state.activeRound ?: return
        if (state.roundCompletedSaved) return
        if (!isStateRoundCompletable(state)) return

        val isLastRound = round.roundIndex + 1 >= round.totalRounds
        if (state.usedHumanEvaluationInRound) {
            // On the final round of the story in human-listener mode, wait for the listener's
            // explicit "يجتاز الدرس" or "نعيد القصة لاحقًا" decision, while still computing personal best.
            if (isLastRound) {
                viewModelScope.launch {
                    val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
                    val metrics = computeCurrentRoundHumanMetrics(_uiState.value)
                    val pbMsg = formatPersonalBestMessageAr(
                        currentWcpm = metrics?.second,
                        previousBestWcpm = previousBest
                    )
                    _uiState.update { it.copy(personalBestMessageAr = pbMsg) }
                }
                return
            }

            viewModelScope.launch {
                val flaggedWords = state.sentenceAttempts
                    .flatMap { it.words }
                    .filter { it.status.isFlaggedForPractice && !it.wasOverridden }
                flaggedWords.forEach { w ->
                    repository.addWordToBank(
                        word = w.expectedWord,
                        correctForm = w.expectedWord,
                        source = "القراءة",
                        category = null
                    )
                }

                val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
                val metrics = computeCurrentRoundHumanMetrics(state)
                val pbMsg = formatPersonalBestMessageAr(
                    currentWcpm = metrics?.second,
                    previousBestWcpm = previousBest
                )
                val newTodayRounds = repository.recordHumanStoryRoundCompleted(
                    textId = story.id,
                    roundIndex = round.roundIndex,
                    totalRounds = round.totalRounds,
                    accuracy = metrics?.first,
                    wcpm = metrics?.second
                )
                val todaySeconds = repository.getTodaySecondsSnapshot()
                val showBreak = PracticeGoalLogic.shouldShowMovementBreak(newTodayRounds)
                val showCap = !showBreak &&
                    !_uiState.value.softCapBypassed &&
                    PracticeGoalLogic.shouldShowDailySoftCap(
                        todayRounds = newTodayRounds,
                        dailyGoalRounds = state.settings.dailyGoalRounds,
                        todaySeconds = todaySeconds
                    )

                _uiState.update {
                    it.copy(
                        personalBestMessageAr = pbMsg,
                        roundCompletedSaved = true,
                        todayRoundsAfterCompletion = newTodayRounds,
                        showMovementBreak = showBreak,
                        showDailySoftCap = showCap
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            // Save flagged words to word bank (never uncertain words)
            val flaggedWords = state.sentenceAttempts
                .flatMap { it.words }
                .filter { it.status.isFlaggedForPractice && !it.wasOverridden }
            flaggedWords.forEach { w ->
                repository.addWordToBank(
                    word = w.expectedWord,
                    correctForm = w.expectedWord,
                    source = "القراءة",
                    category = null
                )
            }

            val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
            val curState = _uiState.value
            val sessionWcpm = curState.runSummaries.lastOrNull()?.wcpm
                ?: computeCurrentRoundHumanMetrics(curState)?.second
            val pbMsg = formatPersonalBestMessageAr(
                currentWcpm = sessionWcpm,
                previousBestWcpm = previousBest
            )

            val newTodayRounds = repository.recordStoryRoundCompleted(
                textId = story.id,
                roundIndex = round.roundIndex,
                totalRounds = round.totalRounds
            )
            val todaySeconds = repository.getTodaySecondsSnapshot()
            val showBreak = PracticeGoalLogic.shouldShowMovementBreak(newTodayRounds)
            val showCap = !showBreak &&
                !_uiState.value.softCapBypassed &&
                PracticeGoalLogic.shouldShowDailySoftCap(
                    todayRounds = newTodayRounds,
                    dailyGoalRounds = state.settings.dailyGoalRounds,
                    todaySeconds = todaySeconds
                )

            _uiState.update {
                it.copy(
                    personalBestMessageAr = pbMsg,
                    roundCompletedSaved = true,
                    todayRoundsAfterCompletion = newTodayRounds,
                    showMovementBreak = showBreak,
                    showDailySoftCap = showCap
                )
            }

            val settings = state.settings
            if (settings.aiEnabled && settings.hasApiKey && state.coachFeedback == null && !state.isLoadingCoach) {
                requestCoachFeedbackInternal(story, flaggedWords, settings.modelsConfig.coachModel)
            }
        }
    }

    fun confirmHumanLessonPass() {
        onSessionUserActivity()
        val state = _uiState.value
        val story = state.story ?: return
        val round = state.activeRound ?: return
        if (state.humanLessonDecision == HumanLessonDecision.PASSED) return
        if (!isStateRoundCompletable(state)) return

        viewModelScope.launch {
            val flaggedWords = state.sentenceAttempts
                .flatMap { it.words }
                .filter { it.status.isFlaggedForPractice && !it.wasOverridden }
            flaggedWords.forEach { w ->
                repository.addWordToBank(
                    word = w.expectedWord,
                    correctForm = w.expectedWord,
                    source = "القراءة",
                    category = null
                )
            }

            val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
            val metrics = computeCurrentRoundHumanMetrics(state)
            val pbMsg = formatPersonalBestMessageAr(
                currentWcpm = metrics?.second,
                previousBestWcpm = previousBest
            )
            val newTodayRounds = repository.recordHumanStoryPass(
                textId = story.id,
                totalRounds = round.totalRounds,
                accuracy = metrics?.first ?: 1f,
                wcpm = metrics?.second ?: 0f,
                incrementRound = !state.roundCompletedSaved
            )
            val todaySeconds = repository.getTodaySecondsSnapshot()
            val showBreak = !state.roundCompletedSaved &&
                PracticeGoalLogic.shouldShowMovementBreak(newTodayRounds)
            val showCap = !state.roundCompletedSaved &&
                !showBreak &&
                !_uiState.value.softCapBypassed &&
                PracticeGoalLogic.shouldShowDailySoftCap(
                    todayRounds = newTodayRounds,
                    dailyGoalRounds = state.settings.dailyGoalRounds,
                    todaySeconds = todaySeconds
                )

            _uiState.update {
                it.copy(
                    humanLessonDecision = HumanLessonDecision.PASSED,
                    personalBestMessageAr = pbMsg,
                    roundCompletedSaved = true,
                    todayRoundsAfterCompletion = newTodayRounds,
                    showMovementBreak = showBreak,
                    showDailySoftCap = showCap
                )
            }
        }
    }

    fun deferHumanLessonForLater() {
        onSessionUserActivity()
        val state = _uiState.value
        val story = state.story ?: return
        if (state.humanLessonDecision == HumanLessonDecision.DEFERRED) return
        if (!isStateRoundCompletable(state)) return

        viewModelScope.launch {
            val flaggedWords = state.sentenceAttempts
                .flatMap { it.words }
                .filter { it.status.isFlaggedForPractice && !it.wasOverridden }
            flaggedWords.forEach { w ->
                repository.addWordToBank(
                    word = w.expectedWord,
                    correctForm = w.expectedWord,
                    source = "القراءة",
                    category = null
                )
            }

            val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
            val metrics = computeCurrentRoundHumanMetrics(state)
            val pbMsg = formatPersonalBestMessageAr(
                currentWcpm = metrics?.second,
                previousBestWcpm = previousBest
            )
            val newTodayRounds = repository.recordHumanStoryDeferred(
                textId = story.id,
                accuracy = metrics?.first,
                wcpm = metrics?.second,
                incrementRound = !state.roundCompletedSaved
            )
            val todaySeconds = repository.getTodaySecondsSnapshot()
            val showBreak = !state.roundCompletedSaved &&
                PracticeGoalLogic.shouldShowMovementBreak(newTodayRounds)
            val showCap = !state.roundCompletedSaved &&
                !showBreak &&
                !_uiState.value.softCapBypassed &&
                PracticeGoalLogic.shouldShowDailySoftCap(
                    todayRounds = newTodayRounds,
                    dailyGoalRounds = state.settings.dailyGoalRounds,
                    todaySeconds = todaySeconds
                )

            _uiState.update {
                it.copy(
                    humanLessonDecision = HumanLessonDecision.DEFERRED,
                    personalBestMessageAr = pbMsg,
                    roundCompletedSaved = true,
                    todayRoundsAfterCompletion = newTodayRounds,
                    showMovementBreak = showBreak,
                    showDailySoftCap = showCap
                )
            }
        }
    }

    // --- Step 1: Listen (only this round's sentences) ---
    fun selectListenSentence(index: Int) {
        val sentences = _uiState.value.roundSentences
        if (index !in sentences.indices) return
        onSessionUserActivity()
        if (_uiState.value.isPlayingModel) {
            stopPlayback()
        }
        _uiState.update {
            it.copy(
                listenSentenceIdx = index,
                listenWordIdx = -1
            )
        }
    }

    fun setReadingRulerEnabled(enabled: Boolean) {
        onSessionUserActivity()
        _uiState.update { cur ->
            cur.copy(settings = cur.settings.copy(readingRulerEnabled = enabled))
        }
        viewModelScope.launch {
            settingsDataStore.setReadingRulerEnabled(enabled)
        }
    }

    fun toggleSlowMode() {
        val nextSlow = !_uiState.value.slowMode
        _uiState.update { it.copy(slowMode = nextSlow) }
        audioPlayer.setSpeed(if (nextSlow) GEMINI_SLOW_SPEED else 1.0f)
    }

    fun playModelStory() {
        val state = _uiState.value
        val story = state.story ?: return
        val sentences = state.roundSentences
        if (sentences.isEmpty()) return
        val startOffset = state.activeRound?.sentenceStartIndex ?: 0

        stopPlayback()
        _uiState.update {
            it.copy(
                isPlayingModel = true,
                listenSentenceIdx = 0,
                listenWordIdx = -1,
                ttsNotice = null
            )
        }

        val settings = state.settings
        val aiReady = !state.isHumanListenerMode && settings.aiEnabled && settings.hasApiKey

        modelPlaybackJob = viewModelScope.launch {
            var currentLocalIdx = 0
            try {
                runSentenceNarrationSequence(
                    sentenceTexts = sentences.map { it.text },
                    aiReady = aiReady,
                    bundledAssetForIndex = { localIdx ->
                        bundledContent.sentenceAudio(story.id, startOffset + localIdx)
                    },
                    fetchGeminiWav = { localIdx, text ->
                        aiProvider.generateTtsAudio(
                            textId = story.id,
                            sentenceIndex = startOffset + localIdx,
                            text = text,
                            modelId = settings.modelsConfig.ttsModel,
                            voiceName = settings.modelsConfig.ttsVoice
                        )
                    },
                    onSentenceStarting = { localIdx ->
                        currentLocalIdx = localIdx
                        _uiState.update {
                            it.copy(
                                listenSentenceIdx = localIdx,
                                listenWordIdx = -1,
                                isPlayingModel = true
                            )
                        }
                    },
                    playBundledAsset = { assetPath ->
                        val globalSentenceIdx = startOffset + currentLocalIdx
                        val wordTimings = bundledContent.sentenceWordTimings(story.id, globalSentenceIdx)
                        val speed = if (_uiState.value.slowMode) GEMINI_SLOW_SPEED else 1.0f
                        coroutineScope {
                            val karaokeJob = if (!wordTimings.isNullOrEmpty()) {
                                launch {
                                    while (true) {
                                        val posMs = audioPlayer.currentPositionMs()
                                        if (posMs != null) {
                                            val wIdx = findActiveWordIndexForPosition(wordTimings, posMs)
                                            if (_uiState.value.listenWordIdx != wIdx) {
                                                _uiState.update { it.copy(listenWordIdx = wIdx) }
                                            }
                                        }
                                        delay(KARAOKE_POLL_MS)
                                    }
                                }
                            } else {
                                null
                            }
                            try {
                                awaitAudioPlayback { onCompletion, onError ->
                                    audioPlayer.playAsset(
                                        context = appContext,
                                        assetPath = assetPath,
                                        speed = speed,
                                        onCompletion = onCompletion,
                                        onError = onError
                                    )
                                }.isSuccess
                            } finally {
                                karaokeJob?.cancel()
                                _uiState.update { it.copy(listenWordIdx = -1) }
                            }
                        }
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
                cont.invokeOnCancellation { audioPlayer.stop() }
                start(
                    { if (cont.isActive) cont.resume(Result.success(Unit)) },
                    { msg -> if (cont.isActive) cont.resume(Result.failure(IllegalStateException(msg))) }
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
                cont.invokeOnCancellation { ttsEngine.stop() }
                val rate = if (_uiState.value.slowMode) 0.72f else 1.0f
                ttsEngine.speakSentence(
                    sentence = sentenceText,
                    speechRate = rate,
                    onWordIndex = { wIdx -> _uiState.update { it.copy(listenWordIdx = wIdx) } },
                    onDone = { if (cont.isActive) cont.resume(true) }
                )
            }
        }
        if (finished == null) {
            ttsEngine.stop()
            _uiState.update { it.copy(listenWordIdx = -1) }
        }
    }

    private suspend fun speakPlainTextViaTts(text: String) {
        ttsEngine.awaitReady(timeoutMs = 2_500L)
        val timeoutMs = (text.length * 180L).coerceIn(6_000L, 25_000L)
        val finished = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Boolean> { cont ->
                cont.invokeOnCancellation { ttsEngine.stop() }
                val rate = if (_uiState.value.slowMode) 0.72f else 1.0f
                ttsEngine.speakSentence(
                    sentence = text,
                    speechRate = rate,
                    onDone = { if (cont.isActive) cont.resume(true) }
                )
            }
        }
        if (finished == null) {
            ttsEngine.stop()
        }
    }

    private fun stopModelPlaybackOnly() {
        modelPlaybackJob?.cancel()
        modelPlaybackJob = null
        readSentencePlaybackJob?.cancel()
        readSentencePlaybackJob = null
        comprehensionPlaybackJob?.cancel()
        comprehensionPlaybackJob = null
        _uiState.update {
            it.copy(
                isPlayingModel = false,
                isPlayingReadSentence = false,
                speakingComprehensionKey = null,
                listenWordIdx = -1
            )
        }
    }

    fun toggleSpeakComprehension(itemKey: String, text: String, slotIndex: Int) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        onSessionUserActivity()
        if (_uiState.value.speakingComprehensionKey == itemKey) {
            stopPlayback()
            return
        }
        stopPlayback()
        _uiState.update { it.copy(speakingComprehensionKey = itemKey) }
        comprehensionPlaybackJob = viewModelScope.launch {
            try {
                val curState = _uiState.value
                val settings = curState.settings
                val storyId = curState.story?.id ?: textId
                // Content text only (no child data): Gemini TTS when AI is on and has a usable key.
                val aiAllowed = settings.aiEnabled && settings.hasApiKey
                var playedGemini = false
                if (aiAllowed) {
                    val ttsRes = aiProvider.generateTtsAudio(
                        textId = "${storyId}_comp",
                        sentenceIndex = slotIndex,
                        text = cleanText,
                        modelId = settings.modelsConfig.ttsModel,
                        voiceName = settings.modelsConfig.ttsVoice
                    )
                    ensureActive()
                    val wavFile = ttsRes.getOrNull()
                    if (wavFile != null && wavFile.exists()) {
                        val speed = if (_uiState.value.slowMode) GEMINI_SLOW_SPEED else 1.0f
                        playedGemini = awaitAudioPlayback { onCompletion, onError ->
                            audioPlayer.play(
                                file = wavFile,
                                speed = speed,
                                onCompletion = onCompletion,
                                onError = onError
                            )
                        }.isSuccess
                    }
                }
                ensureActive()
                if (!playedGemini) {
                    speakPlainTextViaTts(cleanText)
                }
            } finally {
                _uiState.update { cur ->
                    if (cur.speakingComprehensionKey == itemKey) {
                        cur.copy(speakingComprehensionKey = null)
                    } else {
                        cur
                    }
                }
            }
        }
    }

    fun stopPlayback() {
        stopModelPlaybackOnly()
        wordSpeaker.stop()
        audioPlayer.stop()
        ttsEngine.stop()
    }

    private fun storySentenceIndexForId(sentenceId: String): Int? {
        val story = _uiState.value.story ?: return null
        return story.sentences.indexOfFirst { it.id == sentenceId }.takeIf { it >= 0 }
    }

    fun speakWord(word: String, wordContext: WordAudioContext? = null) {
        if (_uiState.value.isListening || _uiState.value.isRetryingWrongWords) return
        onSessionUserActivity()
        wordSpeaker.speak(
            rawWord = word,
            scope = viewModelScope,
            allowAi = true,
            wordContext = wordContext,
            onBeforePlay = { stopModelPlaybackOnly() }
        )
    }

    fun speakWordInRoundSentence(word: String, localSentenceIdx: Int, wordIdx: Int) {
        val state = _uiState.value
        val storyId = state.story?.id
        val startOffset = state.activeRound?.sentenceStartIndex ?: 0
        val ctx = if (!storyId.isNullOrBlank() && localSentenceIdx >= 0 && wordIdx >= 0) {
            WordAudioContext(
                storyId = storyId,
                sentenceIndex = startOffset + localSentenceIdx,
                wordIndex = wordIdx
            )
        } else {
            null
        }
        speakWord(word, ctx)
    }

    fun speakWordInSentenceById(word: String, sentenceId: String, wordIdx: Int) {
        val storyId = _uiState.value.story?.id
        val sentenceIdx = storySentenceIndexForId(sentenceId)
        val ctx = if (!storyId.isNullOrBlank() && sentenceIdx != null && wordIdx >= 0) {
            WordAudioContext(
                storyId = storyId,
                sentenceIndex = sentenceIdx,
                wordIndex = wordIdx
            )
        } else {
            null
        }
        speakWord(word, ctx)
    }

    fun speakDictationTargetWord(target: DictationTargetWord) {
        val storyId = _uiState.value.story?.id ?: textId
        val ctx = if (storyId.isNotBlank() && target.sentenceIndex >= 0 && target.wordIndex >= 0) {
            WordAudioContext(
                storyId = storyId,
                sentenceIndex = target.sentenceIndex,
                wordIndex = target.wordIndex,
                isDictation = hasExplicitDictationSentences
            )
        } else {
            null
        }
        speakWord(target.rawWord, ctx)
    }

    // --- Human Listener Mode ("مستمع بجانبي") ---
    fun selectListenerMode(mode: ReadingListenerMode) {
        onSessionUserActivity()
        stopPlayback()
        readingCoordinator.cancelCapture()
        if (mode == ReadingListenerMode.HUMAN) {
            humanSentenceStartedAtMs = System.currentTimeMillis()
        }
        val curSentence = _uiState.value.roundSentences.getOrNull(_uiState.value.readSentenceIdx)
        val existingFlags = if (mode == ReadingListenerMode.HUMAN && curSentence != null) {
            _uiState.value.sentenceAttempts
                .firstOrNull { it.sentenceId == curSentence.id }
                ?.words
                ?.filter { it.status.isFlaggedForPractice }
                ?.map { it.position }
                ?.toSet()
                .orEmpty()
        } else {
            emptySet()
        }
        _uiState.update {
            it.copy(
                activeListenerMode = mode,
                hasResolvedInitialListenerMode = true,
                listenerModePreselectedDueToMic = false,
                humanFlaggedPositions = existingFlags,
                humanMaxFlaggedNotice = false,
                humanRetrySentenceNotice = false,
                humanTapToHearWord = false,
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isTranscribing = false,
                livePartialText = "",
                listenError = null,
                listenParentTip = null
            )
        }
        viewModelScope.launch {
            settingsDataStore.setLastReadingListenerMode(mode)
        }
    }

    fun openListenerModeChooser() {
        _uiState.update { it.copy(showListenerModeChooser = true) }
    }

    fun toggleHumanWordFlag(wordPosition: Int) {
        onSessionUserActivity()
        _uiState.update { cur ->
            val toggled = toggleHumanFlaggedPosition(
                currentFlagged = cur.humanFlaggedPositions,
                position = wordPosition,
                maxFlaggedWords = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
            )
            cur.copy(
                humanFlaggedPositions = toggled.flaggedPositions,
                humanMaxFlaggedNotice = toggled.hitMaxLimit,
                humanRetrySentenceNotice = false
            )
        }
    }

    fun toggleHumanTapToHearWord() {
        onSessionUserActivity()
        _uiState.update { it.copy(humanTapToHearWord = !it.humanTapToHearWord) }
    }

    fun playCurrentReadSentenceOffline() {
        onSessionUserActivity()
        val state = _uiState.value
        if (state.isPlayingReadSentence) {
            stopPlayback()
            return
        }
        val story = state.story ?: return
        val localIdx = state.readSentenceIdx
        val sentence = state.roundSentences.getOrNull(localIdx) ?: return
        val startOffset = state.activeRound?.sentenceStartIndex ?: 0

        stopPlayback()
        _uiState.update { it.copy(isPlayingReadSentence = true) }

        readSentencePlaybackJob = viewModelScope.launch {
            try {
                val bundledPath = bundledContent.sentenceAudio(story.id, startOffset + localIdx)
                val playedBundled = if (bundledPath != null) {
                    val speed = if (_uiState.value.slowMode) GEMINI_SLOW_SPEED else 1.0f
                    awaitAudioPlayback { onCompletion, onError ->
                        audioPlayer.playAsset(
                            context = appContext,
                            assetPath = bundledPath,
                            speed = speed,
                            onCompletion = onCompletion,
                            onError = onError
                        )
                    }.isSuccess
                } else {
                    false
                }
                if (!playedBundled) {
                    speakSingleSentenceViaTts(sentence.text)
                }
            } finally {
                _uiState.update { it.copy(isPlayingReadSentence = false) }
            }
        }
    }

    fun confirmHumanSentence() {
        onSessionUserActivity()
        stopPlayback()
        val state = _uiState.value
        val story = state.story ?: return
        val idx = state.readSentenceIdx
        val sentence = state.roundSentences.getOrNull(idx) ?: return

        val wordResults = buildHumanGradedWordResults(
            expectedSentence = sentence.text,
            flaggedPositions = state.humanFlaggedPositions,
            maxFlaggedWords = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
        )
        val elapsedMs = (System.currentTimeMillis() - humanSentenceStartedAtMs).coerceIn(1_000L, 180_000L)

        viewModelScope.launch {
            val attemptId = repository.logHumanReadingAttempt(
                textId = story.id,
                sentenceId = sentence.id,
                expectedSentence = sentence.text,
                wordResults = wordResults,
                durationMs = elapsedMs,
                engineNote = HUMAN_EVALUATION_LABEL_AR
            )

            val record = SentenceAttemptRecord(
                attemptId = attemptId,
                sentenceId = sentence.id,
                expectedSentence = sentence.text,
                transcriptUsed = "",
                words = wordResults,
                extraWords = emptyList(),
                durationMs = elapsedMs,
                isHumanGraded = true,
                isLoadingAiFeedback = false,
                aiFeedback = null
            )

            val updatedAttempts = _uiState.value.sentenceAttempts
                .filterNot { it.sentenceId == sentence.id } + record

            val roundSentences = _uiState.value.roundSentences
            val nextUnattemptedIdx = findNextUnattemptedSentenceIndex(
                roundSentenceIds = roundSentences.map { it.id },
                attemptedSentenceIds = updatedAttempts.map { it.sentenceId }.toSet(),
                currentSentenceIdx = idx
            )
            if (nextUnattemptedIdx != null) {
                val nextSentence = roundSentences[nextUnattemptedIdx]
                val nextFlags = updatedAttempts
                    .firstOrNull { it.sentenceId == nextSentence.id }
                    ?.words
                    ?.filter { it.status.isFlaggedForPractice }
                    ?.map { it.position }
                    ?.toSet()
                    .orEmpty()
                humanSentenceStartedAtMs = System.currentTimeMillis()
                _uiState.update {
                    it.copy(
                        sentenceAttempts = updatedAttempts,
                        readSentenceIdx = nextUnattemptedIdx,
                        humanFlaggedPositions = nextFlags,
                        humanMaxFlaggedNotice = false,
                        humanRetrySentenceNotice = false
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        sentenceAttempts = updatedAttempts,
                        humanFlaggedPositions = emptySet(),
                        humanMaxFlaggedNotice = false,
                        humanRetrySentenceNotice = false
                    )
                }
                val hasFlagged = updatedAttempts.any { rec ->
                    rec.words.any { it.status.isFlaggedForPractice }
                }
                transitionToStep(
                    step = if (hasFlagged) ReadingStep.CORRECT else ReadingStep.DICTATION,
                    raiseMaxReached = true
                )
            }
        }
    }

    fun retryHumanSentence() {
        onSessionUserActivity()
        stopPlayback()
        humanSentenceStartedAtMs = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                humanFlaggedPositions = emptySet(),
                humanMaxFlaggedNotice = false,
                humanRetrySentenceNotice = true
            )
        }
    }

    fun markHumanRetryWordCorrect(sentenceId: String, wordPosition: Int) {
        onSessionUserActivity()
        val story = _uiState.value.story ?: return
        val currentAttempts = _uiState.value.sentenceAttempts
        val target = currentAttempts.firstOrNull { it.sentenceId == sentenceId } ?: return
        var practicedWord: WordResult? = null
        val updatedWords = target.words.map { w ->
            if (w.position == wordPosition && w.status.isFlaggedForPractice) {
                val fixed = w.copy(status = WordStatus.CORRECT, heardWord = w.expectedWord)
                practicedWord = fixed
                fixed
            } else w
        }
        val fixedWord = practicedWord ?: return
        val newAttempts = currentAttempts.map { rec ->
            if (rec.sentenceId == sentenceId) rec.copy(words = updatedWords) else rec
        }
        _uiState.update {
            it.copy(
                sentenceAttempts = newAttempts,
                retryMessage = "أحسنت! أتقنتَ قراءة «${fixedWord.expectedWord}» بنجاح."
            )
        }
        viewModelScope.launch {
            repository.logHumanReadingAttempt(
                textId = story.id,
                sentenceId = "retry_wrong_words",
                expectedSentence = fixedWord.expectedWord,
                wordResults = listOf(fixedWord.copy(position = 0)),
                durationMs = 2_000L,
                engineNote = HUMAN_EVALUATION_LABEL_AR
            )
        }
    }

    private fun hasHeardAnySpeech(capture: ReadingCaptureResult): Boolean {
        if (ArabicTextUtils.normalizeForReading(capture.primaryTranscript).isNotBlank()) return true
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
            errorMessage = null,
            lowConfidence = true
        )
    }

    /**
     * P0-4 Privacy: deletes raw WAV immediately after grading unless parent explicitly turned on
     * "الاحتفاظ بالتسجيلات للتشخيص" (7-day retention). Returns the wavFileName to persist (or null).
     */
    private fun applyAudioPrivacyAfterGrading(wavFileName: String?): String? {
        if (wavFileName.isNullOrBlank()) return null
        val keep = _uiState.value.settings.keepDiagnosticRecordings
        return if (keep) {
            wavFileName
        } else {
            deleteWavFile(wavFileName)
            null
        }
    }

    private fun deleteWavFile(wavFileName: String?) {
        if (!wavFileName.isNullOrBlank()) {
            runCatching { WavRecorder.getRecordingFile(appContext, wavFileName).delete() }
        }
    }

    private suspend fun handleEmptySpeechOrLogDiagnostic(
        textId: String,
        sentenceId: String,
        expectedSentence: String,
        capture: ReadingCaptureResult
    ) {
        // Privacy: always delete failed/empty recording unless diagnostic retention is on
        val persistedWav = applyAudioPrivacyAfterGrading(capture.wavFileName)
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
                wavFileName = persistedWav,
                engineNote = capture.engineNote
            )
        }
    }

    // --- Step 2: Read one sentence at a time ---
    fun startSentenceRecording() {
        stopPlayback()
        val curState = _uiState.value
        val settings = curState.settings
        val expectedSentence = curState.roundSentences.getOrNull(curState.readSentenceIdx)?.text.orEmpty()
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
            onLivePartial = { partial -> _uiState.update { it.copy(livePartialText = partial) } },
            onMicReady = { _uiState.update { it.copy(isMicReady = true) } },
            onRmsLevel = { rms -> _uiState.update { it.copy(micRmsLevel = rms) } },
            expectedText = expectedSentence
        )
    }

    fun finishSentenceRecording() {
        val state = _uiState.value
        val story = state.story ?: return
        val idx = state.readSentenceIdx
        val sentence = state.roundSentences.getOrNull(idx) ?: return
        val lastPartial = state.livePartialText

        _uiState.update {
            it.copy(
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                isTranscribing = true
            )
        }

        viewModelScope.launch {
            val rawCapture = if (captureOverrideForTest != null) {
                readingCoordinator.cancelCapture()
                captureOverrideForTest.invoke()
            } else {
                readingCoordinator.stopAndTranscribe()
            }
            val capture = applyDevicePartialFallbackIfNeeded(rawCapture, lastPartial)
            if (!hasHeardAnySpeech(capture)) {
                handleEmptySpeechOrLogDiagnostic(story.id, sentence.id, sentence.text, capture)
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        livePartialText = "",
                        listenError = EMPTY_SPEECH_RETRY_MESSAGE,
                        listenParentTip = null
                    )
                }
                return@launch
            }

            val allHeard = (listOf(capture.primaryTranscript) + capture.alternatives)
                .filter { it.isNotBlank() }
            val aligned = alignReadingDetailed(
                expected = sentence.text,
                heard = allHeard,
                lowConfidence = capture.lowConfidence,
                maxFlaggedWords = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
            )

            val persistedWav = applyAudioPrivacyAfterGrading(capture.wavFileName)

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
                wavFileName = persistedWav,
                engineNote = capture.engineNote
            )

            feedbackJobs.remove(sentence.id)?.cancel()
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
                isLoadingAiFeedback = false,
                aiFeedback = null,
                aiFeedbackError = null
            )

            val updatedAttempts = _uiState.value.sentenceAttempts
                .filterNot { it.sentenceId == sentence.id } + record

            val allRoundSentencesAttempted = _uiState.value.roundSentences.all { s ->
                updatedAttempts.any { it.sentenceId == s.id }
            }

            if (allRoundSentencesAttempted && _uiState.value.runSummaries.none { it.readingNumber == 1 }) {
                val allWords = updatedAttempts.flatMap { it.words }
                val totalMs = updatedAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
                val metrics = computeReadingMetrics(allWords, totalMs)
                val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
                repository.recordReadingSessionSummary(
                    textId = story.id,
                    readingNumber = 1,
                    accuracy = metrics.accuracy,
                    wcpm = metrics.wcpm
                )
                val pbMsg = formatPersonalBestMessageAr(
                    currentWcpm = metrics.wcpm,
                    previousBestWcpm = previousBest
                )
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        sentenceAttempts = updatedAttempts,
                        runSummaries = listOf(ReadingRunSummary(1, metrics.accuracy, metrics.wcpm)),
                        personalBestMessageAr = pbMsg,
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
                        resolvedErrorAr = err.message?.takeIf { it.isNotBlank() }
                            ?: "تعذّر إعداد ملاحظة المعلّم الذكي حاليًا."
                        engineNoteFailure = formatGeminiFailureForEngineNote("teacher_note", err)
                    }
                )
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                resolvedErrorAr = "انتهت مهلة إعداد ملاحظة المعلّم الذكي."
                engineNoteFailure = "Gemini[teacher_note]: timeout (${elapsed}ms)"
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                resolvedErrorAr = "تعذّر إعداد ملاحظة المعلّم الذكي حاليًا."
                engineNoteFailure = "Gemini[teacher_note]: error ${t.javaClass.simpleName} (${elapsed}ms)"
            } finally {
                val fallbackErr = resolvedErrorAr ?: "تعذّر إعداد ملاحظة المعلّم الذكي حاليًا."
                _uiState.update { state ->
                    val updated = state.sentenceAttempts.map { rec ->
                        if (rec.sentenceId == sentenceId && rec.attemptId == attemptId) {
                            rec.copy(
                                isLoadingAiFeedback = false,
                                aiFeedback = resolvedFeedback ?: rec.aiFeedback,
                                aiFeedbackError = if (resolvedFeedback != null || rec.aiFeedback != null) null else fallbackErr
                            )
                        } else rec
                    }
                    state.copy(sentenceAttempts = updated)
                }
            }

            if (!engineNoteFailure.isNullOrBlank()) {
                runCatching { repository.appendAttemptEngineNote(attemptId, engineNoteFailure!!) }
            }
        }
    }

    fun requestSentenceTeacherNote(
        sentenceId: String = _uiState.value.roundSentences.getOrNull(_uiState.value.readSentenceIdx)?.id.orEmpty()
    ) {
        onSessionUserActivity()
        val state = _uiState.value
        val settings = state.settings
        if (!settings.aiEnabled || !settings.hasApiKey) return
        val rec = state.sentenceAttempts.firstOrNull { it.sentenceId == sentenceId } ?: return
        if (rec.isHumanGraded || rec.isLoadingAiFeedback) return
        _uiState.update { cur ->
            cur.copy(
                sentenceAttempts = cur.sentenceAttempts.map { item ->
                    if (item.sentenceId == sentenceId && item.attemptId == rec.attemptId) {
                        item.copy(isLoadingAiFeedback = true, aiFeedback = null, aiFeedbackError = null)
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

    fun retrySentenceAiFeedback(sentenceId: String) {
        requestSentenceTeacherNote(sentenceId)
    }

    fun advanceFromCurrentReadSentence() {
        val state = _uiState.value
        val nextUnattemptedIdx = findNextUnattemptedSentenceIndex(
            roundSentenceIds = state.roundSentences.map { it.id },
            attemptedSentenceIds = state.sentenceAttempts.map { it.sentenceId }.toSet(),
            currentSentenceIdx = state.readSentenceIdx
        )
        if (nextUnattemptedIdx == null) {
            val hasFlagged = state.sentenceAttempts.any { rec ->
                rec.words.any { it.status.isFlaggedForPractice }
            }
            transitionToStep(
                step = if (hasFlagged) ReadingStep.CORRECT else ReadingStep.DICTATION,
                raiseMaxReached = true
            )
        } else {
            selectSentenceToRead(nextUnattemptedIdx)
        }
    }

    fun selectSentenceToRead(index: Int) {
        stopPlayback()
        readingCoordinator.cancelCapture()
        humanSentenceStartedAtMs = System.currentTimeMillis()
        val sentence = _uiState.value.roundSentences.getOrNull(index)
        val restoredFlags = if (sentence != null) {
            _uiState.value.sentenceAttempts
                .firstOrNull { it.sentenceId == sentence.id }
                ?.words
                ?.filter { it.status.isFlaggedForPractice }
                ?.map { it.position }
                ?.toSet()
                .orEmpty()
        } else {
            emptySet()
        }
        _uiState.update {
            it.copy(
                readSentenceIdx = index,
                isPlayingReadSentence = false,
                humanFlaggedPositions = restoredFlags,
                humanMaxFlaggedNotice = false,
                humanRetrySentenceNotice = false,
                isListening = false,
                isMicReady = false,
                micRmsLevel = 0f,
                livePartialText = "",
                listenError = null,
                listenParentTip = null
            )
        }
    }

    // --- Step 3: Practice flagged words (only flagged words, capped <= 2 per sentence) ---
    fun overrideWordAsCorrect(sentenceId: String, wordPosition: Int) {
        val currentAttempts = _uiState.value.sentenceAttempts
        val target = currentAttempts.firstOrNull { it.sentenceId == sentenceId } ?: return
        var overriddenWord = ""
        val updatedWords = target.words.map { w ->
            if (w.position == wordPosition && w.status.isFlaggedForPractice) {
                overriddenWord = w.expectedWord
                w.copy(status = WordStatus.CORRECT, wasOverridden = true)
            } else w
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
            if (_uiState.value.roundSentences.all { s -> newAttempts.any { it.sentenceId == s.id } }) {
                val allWords = newAttempts.flatMap { it.words }
                val totalMs = newAttempts.sumOf { it.durationMs }.coerceAtLeast(1000L)
                val metrics = computeReadingMetrics(allWords, totalMs)
                val previousBest = captureBaselineBestWcpmIfNeeded(story.id)
                repository.recordReadingSessionSummary(story.id, 1, metrics.accuracy, metrics.wcpm)
                val pbMsg = formatPersonalBestMessageAr(
                    currentWcpm = metrics.wcpm,
                    previousBestWcpm = previousBest
                )
                _uiState.update { state ->
                    val updatedSummaries = if (state.runSummaries.any { it.readingNumber == 1 }) {
                        state.runSummaries.map {
                            if (it.readingNumber == 1) ReadingRunSummary(1, metrics.accuracy, metrics.wcpm) else it
                        }
                    } else {
                        listOf(ReadingRunSummary(1, metrics.accuracy, metrics.wcpm)) + state.runSummaries
                    }
                    state.copy(
                        runSummaries = updatedSummaries,
                        personalBestMessageAr = pbMsg
                    )
                }
            }
        }
    }

    fun startRetryWrongWords() {
        val flaggedWords = _uiState.value.sentenceAttempts
            .flatMap { it.words }
            .filter { it.status.isFlaggedForPractice }
        if (flaggedWords.isEmpty()) return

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
        val expectedJoined = flaggedWords.joinToString(" ") { it.expectedWord }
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
        val flaggedItems = _uiState.value.sentenceAttempts.flatMap { rec ->
            rec.words.filter { it.status.isFlaggedForPractice }.map { rec.sentenceId to it }
        }
        val expectedJoined = flaggedItems.joinToString(" ") { it.second.expectedWord }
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
            val rawCapture = if (captureOverrideForTest != null) {
                readingCoordinator.cancelCapture()
                captureOverrideForTest.invoke()
            } else {
                readingCoordinator.stopAndTranscribe()
            }
            val capture = applyDevicePartialFallbackIfNeeded(rawCapture, lastPartial)
            if (!hasHeardAnySpeech(capture)) {
                handleEmptySpeechOrLogDiagnostic(story.id, "retry_wrong_words", expectedJoined, capture)
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        livePartialText = "",
                        retryMessage = EMPTY_SPEECH_RETRY_MESSAGE,
                        listenParentTip = null
                    )
                }
                return@launch
            }

            val allHeard = (listOf(capture.primaryTranscript) + capture.alternatives)
                .filter { it.isNotBlank() }
            val aligned = alignReadingDetailed(
                expected = expectedJoined,
                heard = allHeard,
                lowConfidence = capture.lowConfidence,
                maxFlaggedWords = flaggedItems.size.coerceAtLeast(2)
            )
            val persistedWav = applyAudioPrivacyAfterGrading(capture.wavFileName)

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
                wavFileName = persistedWav,
                engineNote = capture.engineNote
            )

            val fixedPairs = flaggedItems.zip(aligned.wordResults)
                .filter { (_, result) -> result.status.isAccepted }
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
                "أحسنت! أتقنتَ $fixedCount من الكلمات بنجاح."
            } else {
                "يمكنك الاستماع للكلمة أو الضغط على «قرأتُها صحيحة» ثم المتابعة."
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

    // --- Step 4: Round staged dictation (2 target words) ---
    fun speakDictationSentence(target: DictationTargetWord) {
        stopPlayback()
        val slowActive = _uiState.value.slowMode
        val ttsRate = if (slowActive) 0.72f else 1.0f
        val bundledPath = if (hasExplicitDictationSentences) {
            bundledContent.dictationAudio(textId, target.sentenceIndex)
        } else {
            bundledContent.sentenceAudio(textId, target.sentenceIndex)
        }
        if (bundledPath != null) {
            audioPlayer.playAsset(
                context = appContext,
                assetPath = bundledPath,
                speed = if (slowActive) GEMINI_SLOW_SPEED else 1.0f,
                onError = { ttsEngine.speakSentence(target.sentenceText, speechRate = ttsRate) }
            )
        } else {
            ttsEngine.speakSentence(target.sentenceText, speechRate = ttsRate)
        }
    }

    fun onDictationStage1Pick(option: String) {
        onSessionUserActivity()
        val dState = _uiState.value.dictationState
        val target = dState.currentTarget ?: return
        val correct = option == target.correctSegment
        evaluateDictationStageAttempt(target, correct, typedValue = option)
    }

    fun onDictationStage2PickTile(tileIndex: Int) {
        onSessionUserActivity()
        _uiState.update { st ->
            val ds = st.dictationState
            if (tileIndex in ds.stage2PickedIndices) st
            else st.copy(dictationState = ds.copy(stage2PickedIndices = ds.stage2PickedIndices + tileIndex))
        }
    }

    fun onDictationStage2RemovePicked(position: Int) {
        onSessionUserActivity()
        _uiState.update { st ->
            val ds = st.dictationState
            if (position !in ds.stage2PickedIndices.indices) st
            else st.copy(
                dictationState = ds.copy(
                    stage2PickedIndices = ds.stage2PickedIndices.toMutableList().apply { removeAt(position) }
                )
            )
        }
    }

    fun onDictationStage2Submit() {
        onSessionUserActivity()
        val ds = _uiState.value.dictationState
        val target = ds.currentTarget ?: return
        val assembled = ds.stage2PickedIndices.joinToString("") { idx ->
            target.stage2ShuffledTiles.getOrElse(idx) { "" }
        }
        val correct = StagedDictationEngine.checkTargetWordSpelling(target.cleanWord, assembled)
        evaluateDictationStageAttempt(target, correct, typedValue = assembled)
    }

    fun onDictationStage3Key(ch: String) {
        onSessionUserActivity()
        _uiState.update { st ->
            val ds = st.dictationState
            if (ds.stage3Typed.length >= 24) st
            else st.copy(dictationState = ds.copy(stage3Typed = ds.stage3Typed + ch))
        }
    }

    fun onDictationStage3Backspace() {
        onSessionUserActivity()
        _uiState.update { st ->
            val ds = st.dictationState
            if (ds.stage3Typed.isEmpty()) st
            else st.copy(dictationState = ds.copy(stage3Typed = ds.stage3Typed.dropLast(1)))
        }
    }

    fun onDictationStage3Clear() {
        onSessionUserActivity()
        _uiState.update { st ->
            st.copy(dictationState = st.dictationState.copy(stage3Typed = ""))
        }
    }

    fun onDictationStage3Submit() {
        onSessionUserActivity()
        val ds = _uiState.value.dictationState
        val target = ds.currentTarget ?: return
        val correct = StagedDictationEngine.checkTargetWordSpelling(target.cleanWord, ds.stage3Typed)
        evaluateDictationStageAttempt(target, correct, typedValue = ds.stage3Typed)
    }

    private fun evaluateDictationStageAttempt(
        target: DictationTargetWord,
        isCorrect: Boolean,
        typedValue: String
    ) {
        val ds = _uiState.value.dictationState
        if (isCorrect) {
            _uiState.update {
                it.copy(
                    dictationState = ds.copy(
                        feedback = StagedFeedback.Correct(target.cleanWord),
                        correctCount = ds.correctCount + 1
                    )
                )
            }
        } else {
            viewModelScope.launch {
                repository.logDictationMistake(
                    textId = textId,
                    mode = DictationMode.AUDIO,
                    inputMethod = DictationInputMethod.STAGED,
                    expectedWord = target.cleanWord,
                    typedWord = typedValue.ifBlank { "—" },
                    category = target.category
                )
            }
            val nextFeedback = if (!ds.retryUsedForCurrentStage) {
                StagedFeedback.RetryOnce(target.cleanWord, target.category.ruleAr)
            } else {
                StagedFeedback.MoveOnAfterRetry(target.cleanWord, target.category.ruleAr)
            }
            _uiState.update {
                it.copy(dictationState = ds.copy(feedback = nextFeedback))
            }
        }
    }

    fun onDictationRetryStage() {
        _uiState.update { st ->
            val ds = st.dictationState
            st.copy(
                dictationState = ds.copy(
                    stage2PickedIndices = emptyList(),
                    stage3Typed = "",
                    retryUsedForCurrentStage = true,
                    feedback = null
                )
            )
        }
    }

    fun onDictationAdvance() {
        val ds = _uiState.value.dictationState
        val nextStage = ds.currentStage.nextStage()
        if (nextStage != null) {
            _uiState.update {
                it.copy(
                    dictationState = ds.copy(
                        currentStage = nextStage,
                        stage2PickedIndices = emptyList(),
                        stage3Typed = "",
                        retryUsedForCurrentStage = false,
                        feedback = null
                    )
                )
            }
        } else {
            val nextWordIdx = ds.currentTargetIndex + 1
            if (nextWordIdx < ds.targets.size) {
                _uiState.update {
                    it.copy(
                        dictationState = ds.copy(
                            currentTargetIndex = nextWordIdx,
                            currentStage = DictationStage.CHOOSE_LETTER,
                            stage2PickedIndices = emptyList(),
                            stage3Typed = "",
                            retryUsedForCurrentStage = false,
                            feedback = null
                        )
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        dictationState = ds.copy(
                            isFinished = true,
                            feedback = null
                        )
                    )
                }
                transitionToStep(step = ReadingStep.FINISH, raiseMaxReached = true)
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
            _uiState.update {
                it.copy(
                    selectedOptionByQ = newSelected,
                    questionSolved = newSolved,
                    wrongAnswerHint = null
                )
            }
            viewModelScope.launch {
                repository.recordQuestionsAnswered(story.id, newSolved.size)
            }
        } else {
            _uiState.update {
                it.copy(
                    selectedOptionByQ = newSelected,
                    wrongAnswerHint = "إجابة قريبة — جرّب خيارًا آخر بهدوء."
                )
            }
        }
    }

    fun retryCoachFeedback() {
        val state = _uiState.value
        val story = state.story ?: return
        val settings = state.settings
        if (!settings.aiEnabled || !settings.hasApiKey || state.isLoadingCoach) return
        val flaggedWords = state.sentenceAttempts
            .flatMap { it.words }
            .filter { it.status.isFlaggedForPractice && !it.wasOverridden }
        viewModelScope.launch {
            requestCoachFeedbackInternal(story, flaggedWords, settings.modelsConfig.coachModel)
        }
    }

    private suspend fun requestCoachFeedbackInternal(
        story: StoryText,
        flaggedWords: List<WordResult>,
        modelId: String
    ) {
        _uiState.update { it.copy(isLoadingCoach = true, coachFeedbackError = null) }
        val summary = if (flaggedWords.isEmpty()) {
            "النص: ${story.title}. قرأ الطالب الجولة بثقة ودقة."
        } else {
            "النص: ${story.title}. الكلمات للتدريب: " +
                flaggedWords.joinToString("، ") { it.expectedWord }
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
                    if (clean.isNotEmpty()) resolvedMsg = clean
                    else resolvedErr = "لم تصل توصية واضحة من المدرّب الذكي."
                },
                onFailure = { err ->
                    resolvedErr = err.message?.takeIf { it.isNotBlank() }
                        ?: "تعذّر تحميل توصية المدرّب الذكي حاليًا."
                }
            )
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            resolvedErr = "انتهت مهلة تحميل توصية المدرّب الذكي."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            resolvedErr = "تعذّر تحميل توصية المدرّب الذكي حاليًا."
        } finally {
            _uiState.update { cur ->
                cur.copy(
                    coachFeedback = resolvedMsg ?: cur.coachFeedback,
                    coachFeedbackError = if (resolvedMsg != null || cur.coachFeedback != null) null else resolvedErr,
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
        const val KARAOKE_POLL_MS = 50L
        const val EMPTY_SPEECH_RETRY_MESSAGE = "لم أسمعك جيدًا، أعِد المحاولة"

        fun canChildSelectStep(target: ReadingStep, maxReached: ReadingStep): Boolean =
            com.example.domain.reading.canChildSelectStep(target.index, maxReached.index)

        fun canChildSelectStep(target: ReadingStep, maxReachedStepIndex: Int): Boolean =
            com.example.domain.reading.canChildSelectStep(target.index, maxReachedStepIndex)

        internal fun isStateRoundCompletable(state: ReadingUiState): Boolean = isRoundCompletable(
            roundSentenceIds = state.roundSentences.map { it.id },
            attemptedSentenceIds = state.sentenceAttempts.map { it.sentenceId }.toSet(),
            hasDictationTargets = state.dictationState.targets.isNotEmpty(),
            isDictationFinished = state.dictationState.isFinished,
            parentSkipped = state.parentSkipped
        )

        internal fun findActiveWordIndexForPosition(
            timings: List<Pair<Long, Long>>,
            positionMs: Long
        ): Int {
            if (timings.isEmpty() || positionMs < timings.first().first) return -1
            if (positionMs > timings.last().second + 150L) return -1
            var active = -1
            for (i in timings.indices) {
                if (positionMs >= timings[i].first) {
                    active = i
                } else {
                    break
                }
            }
            return active
        }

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
                        if (playedBundled) continue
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
                            if (playedGemini) continue
                        }
                    }

                    try {
                        speakAndroidTts(sentenceTexts[idx])
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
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
        private val roundIndex: Int = 0,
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
                initialRoundIndex = roundIndex,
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
