package com.example.ui.reading

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiProvider
import com.example.data.ai.ModelConnectionResult
import com.example.data.ai.SentenceAiFeedback
import com.example.data.content.BundledContent
import com.example.data.local.AppRepository
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.TextProgressEntity
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.seed.SeedRepository
import com.example.data.speech.AudioPlayer
import com.example.data.speech.DeviceListener
import com.example.data.speech.EngineTranscript
import com.example.data.speech.ReadingCaptureResult
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.SpeechListener
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.data.speech.WordSpeaker
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.SpeechEngineMode
import com.example.domain.model.WordResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
class ReadingAdhdImprovementsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val encryptedKeyPref = stringPreferencesKey("encrypted_api_key")

    @After
    fun tearDownDispatcher() {
        Dispatchers.resetMain()
    }

    private class RecordingAiProvider(
        var feedbackResponse: Result<SentenceAiFeedback> = Result.success(
            SentenceAiFeedback(noteAr = "قراءة هادئة وواضحة، أحسنت!")
        ),
        var coachFeedbackResponse: Result<String> = Result.success("تشجيع لطيف"),
        var ttsDelayMs: Long = 0L,
        var ttsFile: File? = null
    ) : AiProvider {
        var teacherNoteCalls: Int = 0
        var coachFeedbackCalls: Int = 0
        var lastTeacherNoteSentence: String? = null
        val ttsRequests = mutableListOf<Triple<String, Int, String>>()

        override suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String> =
            Result.failure(UnsupportedOperationException())

        override suspend fun generateCoachFeedback(mistakesSummary: String, modelId: String): Result<String> {
            coachFeedbackCalls += 1
            return coachFeedbackResponse
        }

        override suspend fun generateSentenceReadingFeedback(
            expectedSentence: String,
            verbatimTranscript: String,
            wordResults: List<WordResult>,
            modelId: String
        ): Result<SentenceAiFeedback> {
            teacherNoteCalls += 1
            lastTeacherNoteSentence = expectedSentence
            return feedbackResponse
        }

        override suspend fun generateParentSmartSummary(aggregatedReport: String, modelId: String): Result<String> =
            Result.failure(UnsupportedOperationException())

        override suspend fun generateTtsAudio(
            textId: String,
            sentenceIndex: Int,
            text: String,
            modelId: String,
            voiceName: String
        ): Result<File> {
            ttsRequests.add(Triple(textId, sentenceIndex, text))
            if (ttsDelayMs > 0L) delay(ttsDelayMs)
            val f = ttsFile
            return if (f != null) Result.success(f) else Result.failure(UnsupportedOperationException())
        }

        override suspend fun generateWordTtsAudio(
            word: String,
            modelId: String,
            voiceName: String
        ): Result<File> = Result.failure(UnsupportedOperationException())

        override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> =
            emptyList()
    }

    private class Harness(
        val db: AppDatabase,
        val settingsStore: SettingsDataStore,
        val repo: AppRepository,
        val tts: TtsEngine,
        val ai: RecordingAiProvider,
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

    private suspend fun createHarness(
        dataStoreScope: CoroutineScope,
        prefsFileName: String,
        textId: String = "level1_cycling",
        initialRoundIndex: Int = 0,
        enableAiWithKey: Boolean = false,
        ai: RecordingAiProvider = RecordingAiProvider(),
        captureProvider: (suspend () -> ReadingCaptureResult)? = null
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
        if (enableAiWithKey) {
            dataStore.edit { prefs ->
                prefs[encryptedKeyPref] = "fake-usable-ciphertext"
            }
        }
        val settingsStore = SettingsDataStore(
            dataStore = dataStore,
            apiKeyUsable = { enableAiWithKey && it.isNotBlank() }
        )
        if (enableAiWithKey) {
            settingsStore.setAiEnabled(true)
        }
        val repo = AppRepository(context, db, SeedRepository(context))
        val tts = TtsEngine(context)
        val player = AudioPlayer(context)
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
                        captureOverrideForTest = captureProvider
                    ) as T
                }
            }
        )[ReadingViewModel::class.java]
        return Harness(db, settingsStore, repo, tts, ai, vmStore, vm)
    }

    // --- 1. Personal-best pure function tests ---

    @Test
    fun `formatPersonalBestMessageAr handles first time faster equal and slower`() {
        // First time (null or 0f previous best)
        assertEquals(
            "ده أول رقم ليك في القصة دي: 28 كلمة في الدقيقة",
            formatPersonalBestMessageAr(currentWcpm = 28.2f, previousBestWcpm = null)
        )
        assertEquals(
            "ده أول رقم ليك في القصة دي: 30 كلمة في الدقيقة",
            formatPersonalBestMessageAr(currentWcpm = 29.7f, previousBestWcpm = 0f)
        )

        // Faster by >= 1 WCPM
        assertEquals(
            "أسرع من المرة اللي فاتت بـ 5 كلمة في الدقيقة 🎉",
            formatPersonalBestMessageAr(currentWcpm = 35f, previousBestWcpm = 30f)
        )
        assertEquals(
            "أسرع من المرة اللي فاتت بـ 1 كلمة في الدقيقة 🎉",
            formatPersonalBestMessageAr(currentWcpm = 31f, previousBestWcpm = 30f)
        )

        // Equal or < 1 WCPM faster -> null
        assertNull(formatPersonalBestMessageAr(currentWcpm = 30f, previousBestWcpm = 30f))
        assertNull(formatPersonalBestMessageAr(currentWcpm = 30.6f, previousBestWcpm = 30f))

        // Slower -> never show negative comparison
        assertNull(formatPersonalBestMessageAr(currentWcpm = 24f, previousBestWcpm = 30f))

        // Zero / missing current WCPM -> null
        assertNull(formatPersonalBestMessageAr(currentWcpm = 0f, previousBestWcpm = null))
        assertNull(formatPersonalBestMessageAr(currentWcpm = null, previousBestWcpm = 25f))
    }

    // --- 2. SettingsDataStore readingRulerEnabled persistence ---

    @Test
    fun `readingRulerEnabled defaults to true and persists across SettingsDataStore instances`() = runTest {
        val file = tempFolder.newFile("ruler_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        val store1 = SettingsDataStore(dataStore)

        // Default is ON (true)
        assertTrue(store1.settingsFlow.first().readingRulerEnabled)

        // Turning off persists false
        store1.setReadingRulerEnabled(false)
        assertFalse(store1.settingsFlow.first().readingRulerEnabled)

        val store2 = SettingsDataStore(dataStore)
        assertFalse(store2.settingsFlow.first().readingRulerEnabled)

        // Turning back on persists true
        store2.setReadingRulerEnabled(true)
        assertTrue(store1.settingsFlow.first().readingRulerEnabled)
    }

    // --- 3. On-demand teacher note in ReadingViewModel ---

    @Test
    fun `teacher note is NOT requested automatically after sentence attempt and IS requested on demand`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var nextTranscript = ""
        val h = createHarness(
            dataStoreScope = backgroundScope,
            prefsFileName = "teacher_note_on_demand.preferences_pb",
            enableAiWithKey = true,
            captureProvider = {
                ReadingCaptureResult(
                    effectiveMode = SpeechEngineMode.DEVICE,
                    primaryTranscript = nextTranscript,
                    alternatives = listOf(nextTranscript),
                    deviceTranscript = nextTranscript,
                    geminiTranscript = null,
                    wavFileName = null,
                    durationMs = 4_000L,
                    engineNote = null,
                    errorMessage = null
                )
            }
        )
        try {
            advanceUntilIdle()
            runCurrent()
            assertTrue(h.vm.uiState.value.settings.aiEnabled)
            assertTrue(h.vm.uiState.value.settings.hasApiKey)

            h.vm.advanceFromListenToRead()
            h.vm.selectListenerMode(ReadingListenerMode.APP)
            advanceUntilIdle()
            runCurrent()

            val firstSentence = h.vm.uiState.value.roundSentences.first()
            nextTranscript = firstSentence.text

            // Child records and finishes the first sentence
            h.vm.startSentenceRecording()
            h.vm.finishSentenceRecording()
            advanceUntilIdle()
            runCurrent()

            // Verify attempt was graded, but teacher note was NOT auto-requested
            assertEquals(0, h.ai.teacherNoteCalls)
            val attemptAfterRead = h.vm.uiState.value.sentenceAttempts.firstOrNull { it.sentenceId == firstSentence.id }
            assertNotNull(attemptAfterRead)
            assertFalse(attemptAfterRead!!.isLoadingAiFeedback)
            assertNull(attemptAfterRead.aiFeedback)

            // Child taps "ملاحظة المعلّم 💡" -> requests and populates the note
            h.vm.requestSentenceTeacherNote(firstSentence.id)
            advanceUntilIdle()
            runCurrent()

            assertEquals(1, h.ai.teacherNoteCalls)
            assertEquals(firstSentence.text, h.ai.lastTeacherNoteSentence)
            val attemptAfterRequest = h.vm.uiState.value.sentenceAttempts.first { it.sentenceId == firstSentence.id }
            assertFalse(attemptAfterRequest.isLoadingAiFeedback)
            assertEquals("قراءة هادئة وواضحة، أحسنت!", attemptAfterRequest.aiFeedback?.noteAr)
        } finally {
            h.close()
        }
    }

    @Test
    fun `requestCoachFeedback shows a child friendly error when provider returns raw server error`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ai = RecordingAiProvider(
            coachFeedbackResponse = Result.failure(Exception("HTTP 503 service unavailable"))
        )
        val h = createHarness(
            dataStoreScope = backgroundScope,
            prefsFileName = "round_coach_note_error.preferences_pb",
            enableAiWithKey = true,
            ai = ai
        )
        try {
            advanceUntilIdle()
            runCurrent()
            assertTrue(h.vm.uiState.value.settings.aiEnabled)
            assertTrue(h.vm.uiState.value.settings.hasApiKey)

            h.vm.requestCoachFeedback()
            advanceUntilIdle()
            runCurrent()

            val error = h.vm.uiState.value.coachFeedbackError
            assertEquals(COACH_NOTE_BUSY_AR, error)
            assertFalse(error.orEmpty().contains("503"))
            assertFalse(error.orEmpty().any { it.isDigit() })
            assertEquals(1, ai.coachFeedbackCalls)
        } finally {
            h.close()
        }
    }

    // --- 4. Round completion and personal-best baseline ---

    @Test
    fun `round completion compares previous best without automatically requesting a coach note`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var nextTranscript = ""
        var nextDurationMs = 4_000L
        val ai = RecordingAiProvider()
        val h = createHarness(
            dataStoreScope = backgroundScope,
            prefsFileName = "personal_best_vm.preferences_pb",
            textId = "level1_cycling",
            initialRoundIndex = 0,
            enableAiWithKey = true,
            ai = ai,
            captureProvider = {
                ReadingCaptureResult(
                    effectiveMode = SpeechEngineMode.DEVICE,
                    primaryTranscript = nextTranscript,
                    alternatives = listOf(nextTranscript),
                    deviceTranscript = nextTranscript,
                    geminiTranscript = null,
                    wavFileName = null,
                    durationMs = nextDurationMs,
                    engineNote = null,
                    errorMessage = null
                )
            }
        )
        try {
            advanceUntilIdle()
            runCurrent()
            assertTrue(h.vm.uiState.value.settings.aiEnabled)
            assertTrue(h.vm.uiState.value.settings.hasApiKey)

            // Seed previous best WCPM = 20.0 BEFORE reading sentences in this round
            h.db.textProgressDao().upsert(
                TextProgressEntity(
                    textId = "level1_cycling",
                    bestAccuracy = 0.9f,
                    bestWcpm = 20f
                )
            )

            h.vm.advanceFromListenToRead()
            h.vm.selectListenerMode(ReadingListenerMode.APP)
            advanceUntilIdle()

            // Read every sentence in the round quickly (~2s per sentence -> well above 20 WCPM)
            nextDurationMs = 2_000L
            val sentences = h.vm.uiState.value.roundSentences
            sentences.forEachIndexed { idx, s ->
                h.vm.selectSentenceToRead(idx)
                nextTranscript = s.text
                h.vm.startSentenceRecording()
                h.vm.finishSentenceRecording()
                advanceUntilIdle()
                runCurrent()
            }

            // Advance naturally from READ -> (CORRECT if any) -> DICTATION -> FINISH
            h.vm.advanceFromCurrentReadSentence()
            if (h.vm.uiState.value.currentStep == ReadingStep.CORRECT) {
                h.vm.advanceFromCorrectToDictation()
            }
            while (h.vm.uiState.value.currentStep == ReadingStep.DICTATION) {
                h.vm.onDictationAdvance()
                advanceUntilIdle()
                runCurrent()
            }

            assertEquals(ReadingStep.FINISH, h.vm.uiState.value.currentStep)
            assertEquals(0, ai.coachFeedbackCalls)
            val pbMessage = h.vm.uiState.value.personalBestMessageAr
            assertNotNull(pbMessage)
            assertTrue(
                "Expected celebratory faster-than-previous message, got: $pbMessage",
                pbMessage!!.startsWith("أسرع من المرة اللي فاتت بـ ") && pbMessage.endsWith(" كلمة في الدقيقة 🎉")
            )
            val savedBest = h.db.textProgressDao().getById("level1_cycling")?.bestWcpm ?: 0f
            assertTrue("Expected new bestWcpm > 20f to be saved, got $savedBest", savedBest > 20f)
        } finally {
            h.close()
        }
    }

    // --- 5. Listen focus selection & comprehension speaker toggle ---

    @Test
    fun `selectListenSentence moves focus and toggleSpeakComprehension stops on second tap`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ai = RecordingAiProvider(ttsDelayMs = 2_000L)
        val h = createHarness(
            dataStoreScope = backgroundScope,
            prefsFileName = "listen_and_comp_tts.preferences_pb",
            enableAiWithKey = true,
            ai = ai
        )
        try {
            advanceUntilIdle()
            runCurrent()

            assertEquals(0, h.vm.uiState.value.listenSentenceIdx)
            if (h.vm.uiState.value.roundSentences.size > 1) {
                h.vm.selectListenSentence(1)
                assertEquals(1, h.vm.uiState.value.listenSentenceIdx)
            }

            // Start speaking comprehension question 0
            h.vm.toggleSpeakComprehension("comp_q_0", "أين ذهب سامي؟", slotIndex = 0)
            runCurrent()
            assertEquals("comp_q_0", h.vm.uiState.value.speakingComprehensionKey)
            assertEquals(1, ai.ttsRequests.size)
            assertEquals("أين ذهب سامي؟", ai.ttsRequests.first().third)

            // Tapping the same speaker button again stops playback immediately
            h.vm.toggleSpeakComprehension("comp_q_0", "أين ذهب سامي؟", slotIndex = 0)
            runCurrent()
            assertNull(h.vm.uiState.value.speakingComprehensionKey)
        } finally {
            h.close()
        }
    }
}
