package com.example.ui.reading

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiProvider
import com.example.data.ai.ModelConnectionResult
import com.example.data.ai.PaperAnalysisResult
import com.example.data.ai.SentenceAiFeedback
import com.example.data.content.BundledContent
import com.example.data.local.AppRepository
import com.example.data.local.db.AppDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.seed.SeedRepository
import com.example.data.speech.AudioPlayer
import com.example.data.speech.DeviceListener
import com.example.data.speech.EngineTranscript
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.SpeechListener
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.data.speech.WordSpeaker
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.WordResult
import com.example.domain.reading.LOCKED_STEP_HINT_AR
import com.example.domain.reading.NO_PIN_CONFIGURED_MESSAGE_AR
import com.example.domain.reading.PARENT_SKIP_DIALOG_TITLE_AR
import com.example.ui.theme.QiraaWaImlaaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadingViewModelStepLockTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDownDispatcher() {
        Dispatchers.resetMain()
    }

    private class Harness(
        val db: AppDatabase,
        val settingsStore: SettingsDataStore,
        val repo: AppRepository,
        val tts: TtsEngine,
        val vmStore: ViewModelStore,
        val vm: ReadingViewModel
    ) {
        fun close() {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            tts.shutdown()
            db.close()
        }
    }

    private fun createHarness(
        dataStoreScope: CoroutineScope,
        prefsFileName: String,
        textId: String = "level1_goal",
        initialRoundIndex: Int = 0,
        clockMs: () -> Long = { 1_000L }
    ): Harness {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) {
            tempFolder.newFile(prefsFileName)
        }
        val settingsStore = SettingsDataStore(dataStore)
        val repo = AppRepository(context, db, SeedRepository(context))
        val tts = TtsEngine(context)
        val player = AudioPlayer(context)
        val ai = NoOpAiProvider()
        val bundled = BundledContent("""{"version":1,"texts":{}}""")
        val speaker = WordSpeaker(tts, player, ai, settingsStore, bundled)
        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = DeviceListener(context),
            geminiListener = object : SpeechListener {
                override suspend fun transcribe(wavFile: File?): EngineTranscript = EngineTranscript("")
            }
        )
        val vmStore = ViewModelStore()
        val vm = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    return ReadingViewModel(
                        textId = textId,
                        initialRoundIndex = initialRoundIndex,
                        appContext = context,
                        repository = repo,
                        settingsDataStore = settingsStore,
                        bundledContent = bundled,
                        ttsEngine = tts,
                        audioPlayer = player,
                        wordSpeaker = speaker,
                        readingCoordinator = coordinator,
                        aiProvider = ai,
                        isMicPermissionGranted = { true },
                        isSpeechRecognitionAvailable = { true },
                        clockMs = clockMs
                    ) as T
                }
            }
        )[ReadingViewModel::class.java]
        return Harness(db, settingsStore, repo, tts, vmStore, vm)
    }

    @Test
    fun `selectStep FINISH from LISTEN is blocked shows calm hint and does not record round`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val h = createHarness(backgroundScope, "vm_step_lock_1.preferences_pb")
        try {
            advanceUntilIdle()
            runCurrent()

            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)
            assertEquals(ReadingStep.LISTEN.index, h.vm.uiState.value.maxReachedStepIndex)

            // Child attempts to jump straight to FINISH (and READ/DICTATION) via stepper
            h.vm.selectStep(ReadingStep.FINISH)
            advanceUntilIdle()
            runCurrent()

            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)
            assertEquals(LOCKED_STEP_HINT_AR, h.vm.uiState.value.stepGateHintAr)
            assertFalse(h.vm.uiState.value.roundCompletedSaved)
            assertNull(h.db.textProgressDao().getById("level1_goal"))
            assertEquals(0, h.repo.getTodayRoundsSnapshot())
        } finally {
            h.close()
        }
    }

    @Test
    fun `natural progress unlocks steps in order allows going back including skipped CORRECT and guards FINISH until dictation completes`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val h = createHarness(backgroundScope, "vm_step_lock_2.preferences_pb", textId = "level1_cycling", initialRoundIndex = 0)
        try {
            advanceUntilIdle()
            runCurrent()

            // Natural advance LISTEN -> READ raises maxReachedStepIndex to READ (1)
            h.vm.advanceFromListenToRead()
            advanceUntilIdle()
            assertEquals(ReadingStep.READ, h.vm.uiState.value.currentStep)
            assertEquals(ReadingStep.READ.index, h.vm.uiState.value.maxReachedStepIndex)

            // Going back to LISTEN is allowed and keeps maxReachedStepIndex = 1
            h.vm.selectStep(ReadingStep.LISTEN)
            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)
            assertEquals(ReadingStep.READ.index, h.vm.uiState.value.maxReachedStepIndex)
            h.vm.selectStep(ReadingStep.READ)
            assertEquals(ReadingStep.READ, h.vm.uiState.value.currentStep)

            // Switch to HUMAN mode on non-final round (round 0 of 2) and confirm every sentence cleanly (no flagged words)
            h.vm.selectListenerMode(ReadingListenerMode.HUMAN)
            advanceUntilIdle()
            val sentenceCount = h.vm.uiState.value.roundSentences.size
            assertTrue(sentenceCount > 0)
            repeat(sentenceCount) {
                h.vm.confirmHumanSentence()
                advanceUntilIdle()
            }

            // Nothing was flagged -> skips CORRECT (2) and lands on DICTATION (3)
            assertEquals(ReadingStep.DICTATION, h.vm.uiState.value.currentStep)
            assertEquals(ReadingStep.DICTATION.index, h.vm.uiState.value.maxReachedStepIndex)

            // Going back to skipped CORRECT (2 <= 3) and back to DICTATION (3 <= 3) is allowed
            h.vm.selectStep(ReadingStep.CORRECT)
            assertEquals(ReadingStep.CORRECT, h.vm.uiState.value.currentStep)
            h.vm.selectStep(ReadingStep.DICTATION)
            assertEquals(ReadingStep.DICTATION, h.vm.uiState.value.currentStep)

            // Tapping FINISH before finishing dictation is still blocked
            assertTrue(h.vm.uiState.value.dictationState.targets.isNotEmpty())
            assertFalse(h.vm.uiState.value.dictationState.isFinished)
            h.vm.selectStep(ReadingStep.FINISH)
            advanceUntilIdle()
            assertEquals(ReadingStep.DICTATION, h.vm.uiState.value.currentStep)
            assertNull(h.db.textProgressDao().getById("level1_cycling"))

            // Finish all dictation stages -> auto-advances to FINISH and records round 0
            while (h.vm.uiState.value.currentStep == ReadingStep.DICTATION) {
                h.vm.onDictationAdvance()
                advanceUntilIdle()
                runCurrent()
            }

            assertEquals(ReadingStep.FINISH, h.vm.uiState.value.currentStep)
            assertEquals(ReadingStep.FINISH.index, h.vm.uiState.value.maxReachedStepIndex)
            assertTrue(h.vm.uiState.value.roundCompletedSaved)
            val progress = h.db.textProgressDao().getById("level1_cycling")
            assertNotNull(progress)
            assertEquals("0", progress!!.completedRoundsCsv)
        } finally {
            h.close()
        }
    }

    @Test
    fun `parent skip without configured PIN shows setup message and does nothing`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val h = createHarness(backgroundScope, "vm_step_lock_3.preferences_pb")
        try {
            advanceUntilIdle()
            runCurrent()

            h.vm.requestParentSkip(ReadingStep.FINISH)
            advanceUntilIdle()
            runCurrent()

            val dialog = h.vm.uiState.value.parentSkipDialog
            assertNotNull(dialog)
            assertFalse(dialog!!.isPinConfigured)
            assertEquals(NO_PIN_CONFIGURED_MESSAGE_AR, dialog.errorOrInfoMessageAr)
            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)
            assertFalse(h.vm.uiState.value.parentSkipped)
            assertNull(h.db.textProgressDao().getById("level1_goal"))
        } finally {
            h.close()
        }
    }

    @Test
    fun `parent skip locks out for 30s after 5 wrong PINs then jumps to FINISH and marks parentSkipped on valid PIN`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var nowMs = 5_000L
        val h = createHarness(
            dataStoreScope = backgroundScope,
            prefsFileName = "vm_step_lock_4.preferences_pb",
            textId = "level1_cycling",
            initialRoundIndex = 0,
            clockMs = { nowMs }
        )
        try {
            h.settingsStore.setParentPin("2468")
            advanceUntilIdle()
            runCurrent()

            h.vm.requestParentSkip(ReadingStep.FINISH)
            advanceUntilIdle()
            runCurrent()

            assertNotNull(h.vm.uiState.value.parentSkipDialog)
            assertTrue(h.vm.uiState.value.parentSkipDialog!!.isPinConfigured)

            // 5 wrong PIN attempts -> locked out for 30 seconds
            repeat(5) {
                h.vm.submitParentSkipPin("0000")
                advanceUntilIdle()
                runCurrent()
            }

            val lockedDialog = h.vm.uiState.value.parentSkipDialog
            assertNotNull(lockedDialog)
            assertTrue(lockedDialog!!.isLockedOut)
            assertEquals(30, lockedDialog.remainingLockoutSeconds)
            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)
            assertFalse(h.vm.uiState.value.parentSkipped)

            // Even the correct PIN is rejected while locked out (10s elapsed < 30s)
            nowMs = 15_000L
            h.vm.submitParentSkipPin("2468")
            advanceUntilIdle()
            runCurrent()
            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)
            assertNull(h.db.textProgressDao().getById("level1_cycling"))

            // After 30s elapsed, correct PIN unlocks FINISH, sets parentSkipped = true, and records the round
            nowMs = 35_000L
            h.vm.refreshParentSkipLockout()
            assertFalse(h.vm.uiState.value.parentSkipDialog!!.isLockedOut)

            h.vm.submitParentSkipPin("2468")
            advanceUntilIdle()
            runCurrent()

            assertNull(h.vm.uiState.value.parentSkipDialog)
            assertEquals(ReadingStep.FINISH, h.vm.uiState.value.currentStep)
            assertTrue(h.vm.uiState.value.parentSkipped)
            assertTrue(h.vm.uiState.value.roundCompletedSaved)
            val progress = h.db.textProgressDao().getById("level1_cycling")
            assertNotNull(progress)
            assertEquals("0", progress!!.completedRoundsCsv)
        } finally {
            h.close()
        }
    }

    @Test
    fun `human listener final round keeps explicit pass or defer decision flow intact`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        // level1_cycling has 2 rounds (0 and 1); start on final round 1
        val h = createHarness(
            dataStoreScope = backgroundScope,
            prefsFileName = "vm_step_lock_5.preferences_pb",
            textId = "level1_cycling",
            initialRoundIndex = 1
        )
        try {
            advanceUntilIdle()
            runCurrent()

            h.vm.advanceFromListenToRead()
            h.vm.selectListenerMode(ReadingListenerMode.HUMAN)
            advanceUntilIdle()

            repeat(h.vm.uiState.value.roundSentences.size) {
                h.vm.confirmHumanSentence()
                advanceUntilIdle()
            }
            while (h.vm.uiState.value.currentStep == ReadingStep.DICTATION) {
                h.vm.onDictationAdvance()
                advanceUntilIdle()
                runCurrent()
            }

            // Reached FINISH on final round in human-listener mode: waits for explicit decision!
            assertEquals(ReadingStep.FINISH, h.vm.uiState.value.currentStep)
            assertEquals(HumanLessonDecision.PENDING, h.vm.uiState.value.humanLessonDecision)
            assertFalse(h.vm.uiState.value.roundCompletedSaved)
            assertNull(h.db.textProgressDao().getById("level1_cycling"))

            // Listener chooses "يجتاز الدرس"
            h.vm.confirmHumanLessonPass()
            advanceUntilIdle()
            runCurrent()

            assertEquals(HumanLessonDecision.PASSED, h.vm.uiState.value.humanLessonDecision)
            assertTrue(h.vm.uiState.value.roundCompletedSaved)
            val progress = h.db.textProgressDao().getById("level1_cycling")
            assertNotNull(progress)
            assertTrue(progress!!.passedReading)
            assertTrue(progress.passedByHuman)
        } finally {
            h.close()
        }
    }

    @Test
    fun `ReadingSessionScreen shows lock icon calm hint on tap and parent skip dialog on long press`() = runTest {
        val h = createHarness(backgroundScope, "vm_step_lock_ui.preferences_pb")
        var showScreen by mutableStateOf(true)
        try {
            composeRule.setContent {
                if (showScreen) {
                    QiraaWaImlaaTheme {
                        ReadingSessionScreen(viewModel = h.vm, onBack = {})
                    }
                }
            }
            composeRule.waitForIdle()

            // FINISH chip shows lock icon while LISTEN does not
            composeRule.onNodeWithTag("reading_step_lock_FINISH", useUnmergedTree = true).assertIsDisplayed()

            // Tapping locked FINISH chip shows calm hint and keeps step on LISTEN
            composeRule.onNodeWithTag("reading_step_FINISH").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(LOCKED_STEP_HINT_AR).assertIsDisplayed()
            assertEquals(ReadingStep.LISTEN, h.vm.uiState.value.currentStep)

            // Long-pressing locked FINISH chip opens parent skip dialog
            composeRule.onNodeWithTag("reading_step_FINISH").performTouchInput { longClick() }
            advanceUntilIdle()
            runCurrent()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(PARENT_SKIP_DIALOG_TITLE_AR).assertIsDisplayed()
            composeRule.onNodeWithText(NO_PIN_CONFIGURED_MESSAGE_AR).assertIsDisplayed()
        } finally {
            showScreen = false
            composeRule.waitForIdle()
            h.close()
        }
    }

    private class NoOpAiProvider : AiProvider {
        override suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String> =
            Result.failure(UnsupportedOperationException())

        override suspend fun generateCoachFeedback(mistakesSummary: String, modelId: String): Result<String> =
            Result.failure(UnsupportedOperationException())

        override suspend fun generateSentenceReadingFeedback(
            expectedSentence: String,
            verbatimTranscript: String,
            wordResults: List<WordResult>,
            modelId: String
        ): Result<SentenceAiFeedback> = Result.failure(UnsupportedOperationException())

        override suspend fun generateParentSmartSummary(aggregatedReport: String, modelId: String): Result<String> =
            Result.failure(UnsupportedOperationException())

        override suspend fun suggestPaperMistakes(
            imageFile: File,
            expectedText: String,
            modelId: String
        ): Result<PaperAnalysisResult> = Result.failure(UnsupportedOperationException())

        override suspend fun generateStoryIllustration(
            textId: String,
            title: String,
            storyText: String,
            modelId: String
        ): Result<File> = Result.failure(UnsupportedOperationException())

        override suspend fun generateTtsAudio(
            textId: String,
            sentenceIndex: Int,
            text: String,
            modelId: String,
            voiceName: String
        ): Result<File> = Result.failure(UnsupportedOperationException())

        override suspend fun generateWordTtsAudio(
            word: String,
            modelId: String,
            voiceName: String
        ): Result<File> = Result.failure(UnsupportedOperationException())

        override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> =
            emptyList()
    }
}
