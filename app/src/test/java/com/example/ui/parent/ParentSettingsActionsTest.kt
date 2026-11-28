package com.example.ui.parent

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiProvider
import com.example.data.ai.ModelConnectionResult
import com.example.data.ai.SentenceAiFeedback
import com.example.data.local.AppRepository
import com.example.data.local.db.AppDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.seed.SeedRepository
import com.example.data.speech.AudioPlayer
import com.example.data.speech.TtsEngine
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.WordResult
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

import com.example.domain.model.SpeechEngineMode
import com.example.data.local.prefs.KeystoreCrypto
import kotlinx.coroutines.flow.first
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ParentSettingsActionsTest.ShadowKeyCrypto::class],
    instrumentedPackages = ["com.example.data.local.prefs"])
class ParentSettingsActionsTest {
    @get:Rule val tempFolder = org.junit.rules.TemporaryFolder()
    @After fun resetDispatcher() { Dispatchers.resetMain() }

    // Substitute only platform encryption; persistence and ViewModel actions are real.
    @Implements(value = KeystoreCrypto::class, isInAndroidSdk = false)
    class ShadowKeyCrypto {
        @Implementation fun encrypt(value: String): String = "test:$value"
        @Implementation fun decrypt(value: String): String = value.removePrefix("test:")
    }

    private suspend fun kotlinx.coroutines.test.TestScope.awaitCondition(check: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (true) {
            advanceUntilIdle()
            runCurrent() // the DataStore actor lives in backgroundScope
            if (check()) return
            if (System.currentTimeMillis() > deadline) throw AssertionError("timed out: " + debugState())
            Thread.sleep(20)
        }
    }

    private var debugState: suspend () -> String = { "" }

    @Test fun saveAndEnablePreservesExplicitEngineChoices() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run).build()
        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("parent.preferences_pb")
        })
        val vmStore = ViewModelStore()
        val ai = WorkingAiProvider()
        val vm = ViewModelProvider(vmStore, ParentViewModel.Factory(
            context, AppRepository(context, db, SeedRepository(context)), store, ai
        ))[ParentViewModel::class.java]
        debugState = { "probes=${ai.probeCount} key=${store.getDecryptedApiKey()} ai=${store.settingsFlow.first().aiEnabled} hasKey=${store.settingsFlow.first().hasApiKey}" }
        try {
            // With no persisted choice or explicit-choice flag, DEVICE also stays DEVICE.
            vm.activateAiOnboarding("initial-key")
            awaitCondition { ai.probeCount >= 1 && store.settingsFlow.first().aiEnabled }
            assertEquals(SpeechEngineMode.DEVICE, store.settingsFlow.first().engineMode)
            for (mode in SpeechEngineMode.entries) {
                store.setEngineMode(mode)
                store.setAiEnabled(false)
                vm.activateAiOnboarding("  key-" + mode.name + "  ")
                // DataStore writes finish on a real IO thread: wait for the save and activation.
                awaitCondition { store.getDecryptedApiKey() == "key-" + mode.name && store.settingsFlow.first().aiEnabled }
                val saved = store.settingsFlow.first()
                assertEquals("key-" + mode.name, store.getDecryptedApiKey())
                assertTrue(saved.aiEnabled)
                assertEquals(mode, saved.engineMode)
                assertFalse(saved.childDataAiConsent)
            }
            assertEquals(1 + SpeechEngineMode.entries.size, ai.probeCount)
        } finally { vmStore.clear(); db.close() }
    }

    @Test fun labModelSavePersistsAllSixValues() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run).build()
        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("lab.preferences_pb")
        })
        val tts = TtsEngine(context)
        val vmStore = ViewModelStore()
        val vm = ViewModelProvider(vmStore, LabViewModel.Factory(
            context, AppRepository(context, db, SeedRepository(context)), AudioPlayer(context),
            store, tts, WorkingAiProvider()
        ))[LabViewModel::class.java]
        val config = GeminiModelsConfig("transcription", "coach", "vision", "image", "tts", "voice")
        try {
            vm.saveModelsConfig(config)
            advanceUntilIdle()
            assertEquals(config, store.settingsFlow.first().modelsConfig)
        } finally { vmStore.clear(); tts.shutdown(); db.close() }
    }
    private class WorkingAiProvider : AiProvider {
        var probeCount = 0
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

        override suspend fun generateTtsAudio(
            textId: String,
            sentenceIndex: Int,
            text: String,
            modelId: String,
            voiceName: String
        ): Result<File> = Result.failure(UnsupportedOperationException())

        override suspend fun generateWordTtsAudio(word: String, modelId: String, voiceName: String): Result<File> =
            Result.failure(UnsupportedOperationException())

        override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> {
            probeCount++
            return listOf(ModelConnectionResult(config.transcriptionModel, true))
        }
    }
}
