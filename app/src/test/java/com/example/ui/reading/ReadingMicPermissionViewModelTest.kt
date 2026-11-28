package com.example.ui.reading

import android.content.Context
import android.os.Looper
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
import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.WordResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadingMicPermissionViewModelTest {

    @get:Rule
    val tempFolder = org.junit.rules.TemporaryFolder()

    @After
    fun tearDownDispatcher() {
        Dispatchers.resetMain()
    }

    private class Harness(
        val db: AppDatabase,
        val tts: TtsEngine,
        val vmStore: ViewModelStore,
        val settingsStore: SettingsDataStore,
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
        hasMicPermission: Boolean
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
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    ReadingViewModel(
                        textId = "level1_goal",
                        appContext = context,
                        repository = repo,
                        settingsDataStore = settingsStore,
                        bundledContent = bundled,
                        ttsEngine = tts,
                        audioPlayer = player,
                        wordSpeaker = speaker,
                        readingCoordinator = coordinator,
                        aiProvider = ai,
                        isMicPermissionGranted = { hasMicPermission },
                        isSpeechRecognitionAvailable = { true }
                    ) as T
            }
        )[ReadingViewModel::class.java]
        return Harness(db, tts, vmStore, settingsStore, vm)
    }

    @Test
    fun `mic grant returns auto-preselected HUMAN mode to APP`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val h = createHarness(backgroundScope, "mic_permission_auto.preferences_pb", hasMicPermission = false)
        try {
            h.settingsStore.setReadingListenerDefault(ReadingListenerDefaultPreference.APP)
            advanceUntilIdle()

            assertEquals(ReadingListenerMode.HUMAN, h.vm.uiState.value.activeListenerMode)
            assertTrue(h.vm.uiState.value.listenerModePreselectedDueToMic)

            h.vm.onMicPermissionChanged(granted = false)
            assertEquals(ReadingListenerMode.HUMAN, h.vm.uiState.value.activeListenerMode)

            h.vm.onMicPermissionChanged(granted = true)
            advanceUntilIdle()

            assertEquals(ReadingListenerMode.APP, h.vm.uiState.value.activeListenerMode)
            assertFalse(h.vm.uiState.value.listenerModePreselectedDueToMic)
        } finally {
            h.close()
        }
    }

    @Test
    fun `mic grant preserves HUMAN mode when it was selected manually`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val h = createHarness(backgroundScope, "mic_permission_manual.preferences_pb", hasMicPermission = true)
        try {
            advanceUntilIdle()
            h.vm.selectListenerMode(ReadingListenerMode.HUMAN)
            advanceUntilIdle()

            assertFalse(h.vm.uiState.value.listenerModePreselectedDueToMic)
            h.vm.onMicPermissionChanged(granted = true)

            assertEquals(ReadingListenerMode.HUMAN, h.vm.uiState.value.activeListenerMode)
        } finally {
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

        override suspend fun generateWordTtsAudio(word: String, modelId: String, voiceName: String): Result<File> =
            Result.failure(UnsupportedOperationException())

        override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> = emptyList()
    }
}

