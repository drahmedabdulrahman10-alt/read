package com.example.data.speech

import android.app.Application
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiProvider
import com.example.data.ai.ModelConnectionResult
import com.example.data.ai.PaperAnalysisResult
import com.example.data.ai.SentenceAiFeedback
import com.example.data.content.BundledContent
import com.example.data.local.prefs.AppSettings
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.WordResult
import com.example.ui.components.openTtsVoiceDownloadSettings
import com.example.ui.reading.ReadingViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WordSpeakerAndTtsConfigTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `decideArabicConfig stays usable when all Arabic voices are not installed but locale is supported`() {
        val uninstalledArSa = Voice(
            "ar-xa-x-arz-local",
            Locale("ar", "SA"),
            Voice.QUALITY_HIGH,
            Voice.LATENCY_LOW,
            false,
            setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        )
        val uninstalledArNet = Voice(
            "ar-xa-x-arz-network",
            Locale("ar", "SA"),
            Voice.QUALITY_VERY_HIGH,
            Voice.LATENCY_NORMAL,
            true,
            setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        )

        val supportedProbes = listOf(
            Triple("ar", Locale("ar"), TextToSpeech.LANG_AVAILABLE),
            Triple("ar-SA", Locale("ar", "SA"), TextToSpeech.LANG_MISSING_DATA),
            Triple("ar-EG", Locale("ar", "EG"), TextToSpeech.LANG_MISSING_DATA)
        )

        val decision = TtsEngine.decideArabicConfig(
            availabilityByTag = supportedProbes,
            allVoices = listOf(uninstalledArSa, uninstalledArNet)
        )

        assertTrue("Expected usable=true when firstSupportedLocale != null", decision.usable)
        assertFalse(decision.arabicMissingOrUnsupported)
        assertEquals(Locale("ar"), decision.targetLocale)
        assertNull("Uninstalled voice must not be selected directly", decision.chosenVoice)
    }

    @Test
    fun `decideArabicConfig marks Arabic unavailable when no locale is supported and no installed voice exists`() {
        val uninstalledVoice = Voice(
            "ar-xa-x-arz-local",
            Locale("ar", "SA"),
            Voice.QUALITY_HIGH,
            Voice.LATENCY_LOW,
            false,
            setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        )
        val unsupportedProbes = listOf(
            Triple("ar", Locale("ar"), TextToSpeech.LANG_MISSING_DATA),
            Triple("ar-SA", Locale("ar", "SA"), TextToSpeech.LANG_NOT_SUPPORTED),
            Triple("ar-EG", Locale("ar", "EG"), TextToSpeech.LANG_NOT_SUPPORTED)
        )

        val withUninstalled = TtsEngine.decideArabicConfig(
            availabilityByTag = unsupportedProbes,
            allVoices = listOf(uninstalledVoice)
        )
        assertFalse(withUninstalled.usable)
        assertTrue(withUninstalled.arabicMissingOrUnsupported)
        assertNull(withUninstalled.targetLocale)
        assertNull(withUninstalled.chosenVoice)

        val withNoVoices = TtsEngine.decideArabicConfig(
            availabilityByTag = unsupportedProbes,
            allVoices = emptyList()
        )
        assertFalse(withNoVoices.usable)
        assertTrue(withNoVoices.arabicMissingOrUnsupported)
    }

    @Test
    fun `WordSpeaker ignores repeat tap while LOADING and stops on repeat tap while PLAYING`() = runTest(StandardTestDispatcher()) {
        val geminiGate = CompletableDeferred<Result<File>>()
        val wavFile = tempFolder.newFile("word.wav").apply { writeBytes(ByteArray(64)) }

        var geminiCalls = 0
        val fakeAi = FakeWordAiProvider {
            geminiCalls++
            geminiGate.await()
        }
        val fakePlayer = FakeWordAudioPlayer(holdWavCompletion = true)
        val fakeTts = FakeWordTtsDriver(ready = false)

        val noVoiceReceived = mutableListOf<Unit>()
        val speaker = WordSpeaker(
            ttsEngine = fakeTts,
            audioPlayer = fakePlayer,
            aiProvider = fakeAi,
            settingsProvider = { AppSettings(aiEnabled = true, hasApiKey = true) },
            nowMsProvider = { testScheduler.currentTime }
        )
        val collectorJob = backgroundScope.launch {
            speaker.noVoiceEvents.collect { noVoiceReceived.add(it) }
        }
        runCurrent()

        // First tap enters LOADING while awaiting Gemini
        speaker.speak(rawWord = "المَلْعَبِ.", scope = this)
        runCurrent()
        assertEquals("المَلْعَبِ", speaker.speakingWord.value)
        assertEquals(WordPlaybackPhase.LOADING, speaker.phase.value)
        assertEquals(1, geminiCalls)

        // Second tap on the SAME word while LOADING must be ignored (no cancel, no second request)
        speaker.speak(rawWord = "المَلْعَبِ.", scope = this)
        runCurrent()
        assertEquals(1, geminiCalls)
        assertEquals("المَلْعَبِ", speaker.speakingWord.value)
        assertEquals(WordPlaybackPhase.LOADING, speaker.phase.value)

        // Complete Gemini -> transitions to PLAYING
        geminiGate.complete(Result.success(wavFile))
        runCurrent()
        assertEquals(WordPlaybackPhase.PLAYING, speaker.phase.value)
        assertEquals(1, fakePlayer.playedWavFiles.size)

        // Tap on the SAME word while PLAYING stops it cleanly without emitting noVoiceEvents
        val stopCallsBefore = fakePlayer.stopCalls
        speaker.speak(rawWord = "المَلْعَبِ.", scope = this)
        runCurrent()
        assertTrue(fakePlayer.stopCalls > stopCallsBefore)
        assertNull(speaker.speakingWord.value)
        assertEquals(WordPlaybackPhase.IDLE, speaker.phase.value)
        assertTrue(noVoiceReceived.isEmpty())

        collectorJob.cancel()
    }

    @Test
    fun `WordSpeaker plays bundled word segment before Gemini without network`() = runTest(StandardTestDispatcher()) {
        val manifestJson = """
            {
              "version": 1,
              "texts": {
                "level1_goal": {
                  "sentences": { "0": "s0.m4a" },
                  "words": { "0": [[100, 420], [450, 880], [900, 1200], [1230, 1750]] }
                }
              }
            }
        """.trimIndent()
        val bundled = BundledContent(manifestJson)

        var geminiCalls = 0
        val fakeAi = FakeWordAiProvider {
            geminiCalls++
            Result.failure(AssertionError("Gemini should not be called when bundled word segment exists"))
        }
        val fakePlayer = FakeWordAudioPlayer(holdWavCompletion = false)
        val fakeTts = FakeWordTtsDriver(ready = true)

        val speaker = WordSpeaker(
            ttsEngine = fakeTts,
            audioPlayer = fakePlayer,
            aiProvider = fakeAi,
            settingsProvider = { AppSettings(aiEnabled = true, hasApiKey = true) },
            bundledContent = bundled,
            nowMsProvider = { testScheduler.currentTime }
        )

        speaker.speak(
            rawWord = "سَامِي",
            scope = this,
            allowAi = true,
            wordContext = WordAudioContext(storyId = "level1_goal", sentenceIndex = 0, wordIndex = 1)
        )
        advanceUntilIdle()

        assertEquals(1, fakePlayer.playedSegments.size)
        assertEquals(Triple("content/level1_goal/s0.m4a", 450L, 880L), fakePlayer.playedSegments.single())
        assertEquals(0, geminiCalls)
        assertEquals(0, fakeTts.spokenWords.size)
        assertNull(speaker.speakingWord.value)
        assertEquals(WordPlaybackPhase.IDLE, speaker.phase.value)
    }

    @Test
    fun `WordSpeaker emits noVoiceEvents when bundled Gemini and Android TTS all fail`() = runTest(StandardTestDispatcher()) {
        val fakeAi = FakeWordAiProvider {
            Result.failure(IllegalStateException("offline"))
        }
        val fakePlayer = FakeWordAudioPlayer(holdWavCompletion = false)
        val fakeTtsNotReady = FakeWordTtsDriver(ready = false)

        val events = mutableListOf<Unit>()
        val speaker = WordSpeaker(
            ttsEngine = fakeTtsNotReady,
            audioPlayer = fakePlayer,
            aiProvider = fakeAi,
            settingsProvider = { AppSettings(aiEnabled = true, hasApiKey = true) },
            bundledContent = BundledContent("""{"version":1,"texts":{}}"""),
            nowMsProvider = { testScheduler.currentTime }
        )
        val collectJob = backgroundScope.launch {
            speaker.noVoiceEvents.collect { events.add(it) }
        }
        runCurrent()

        speaker.speak(
            rawWord = "ذَهَبَ",
            scope = this,
            wordContext = WordAudioContext("level1_goal", 0, 0)
        )
        advanceUntilIdle()
        runCurrent() // backgroundScope collectors are not part of idleness

        assertEquals(1, events.size)
        assertNull(speaker.speakingWord.value)
        assertEquals(WordPlaybackPhase.IDLE, speaker.phase.value)

        // Also test when Android TTS reports ready=true, starts speakWord, and fires Utterance onError
        val fakeTtsUtteranceError = FakeWordTtsDriver(ready = true, failViaUtteranceOnError = true)
        val speaker2 = WordSpeaker(
            ttsEngine = fakeTtsUtteranceError,
            audioPlayer = fakePlayer,
            aiProvider = fakeAi,
            settingsProvider = { AppSettings(aiEnabled = false, hasApiKey = false) },
            nowMsProvider = { testScheduler.currentTime }
        )
        val events2 = mutableListOf<Unit>()
        val collectJob2 = backgroundScope.launch {
            speaker2.noVoiceEvents.collect { events2.add(it) }
        }
        runCurrent()

        speaker2.speak(rawWord = "المَلْعَبِ", scope = this)
        advanceTimeBy(100L)
        advanceUntilIdle()
        runCurrent()

        assertEquals(1, events2.size)

        collectJob.cancel()
        collectJob2.cancel()
    }

    @Test
    fun `findActiveWordIndexForPosition highlights active word smoothly and openTtsVoiceDownloadSettings launches TTS settings`() {
        val timings = listOf(120L to 450L, 480L to 820L, 860L to 1300L)
        assertEquals(-1, ReadingViewModel.findActiveWordIndexForPosition(timings, 50L))
        assertEquals(0, ReadingViewModel.findActiveWordIndexForPosition(timings, 120L))
        assertEquals(0, ReadingViewModel.findActiveWordIndexForPosition(timings, 465L))
        assertEquals(1, ReadingViewModel.findActiveWordIndexForPosition(timings, 480L))
        assertEquals(2, ReadingViewModel.findActiveWordIndexForPosition(timings, 1200L))
        assertEquals(-1, ReadingViewModel.findActiveWordIndexForPosition(timings, 1500L))

        val app = ApplicationProvider.getApplicationContext<Application>()
        openTtsVoiceDownloadSettings(app as Context)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertEquals("com.android.settings.TTS_SETTINGS", started?.action)
        assertTrue((started?.flags ?: 0) and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    private class FakeWordTtsDriver(
        private val ready: Boolean,
        private val failViaUtteranceOnError: Boolean = false
    ) : WordTtsDriver {
        val spokenWords = mutableListOf<String>()

        override suspend fun awaitReady(timeoutMs: Long): Boolean = ready

        override fun speakWord(
            word: String,
            speechRate: Float,
            onError: () -> Unit,
            onDone: () -> Unit
        ): Boolean {
            if (!ready) {
                onError()
                onDone()
                return false
            }
            spokenWords.add(word)
            if (failViaUtteranceOnError) {
                onError()
            } else {
                onDone()
            }
            return true
        }

        override fun stop() {}
    }

    private class FakeWordAudioPlayer(
        private val holdWavCompletion: Boolean
    ) : WordAudioPlayer {
        val playedWavFiles = mutableListOf<File>()
        val playedSegments = mutableListOf<Triple<String, Long, Long>>()
        var stopCalls = 0
        var pendingWavCompletion: (() -> Unit)? = null

        override fun play(
            file: File,
            speed: Float,
            toggleIfSameFile: Boolean,
            onCompletion: () -> Unit,
            onError: (String) -> Unit
        ) {
            playedWavFiles.add(file)
            if (holdWavCompletion) {
                pendingWavCompletion = onCompletion
            } else {
                onCompletion()
            }
        }

        override fun playAssetSegment(
            assetPath: String,
            startMs: Long,
            endMs: Long,
            context: Context?,
            speed: Float,
            paddingMs: Long,
            onCompletion: () -> Unit,
            onError: (String) -> Unit
        ) {
            playedSegments.add(Triple(assetPath, startMs, endMs))
            onCompletion()
        }

        override fun stop() {
            stopCalls++
            pendingWavCompletion = null
        }
    }

    private class FakeWordAiProvider(
        private val onWordTts: suspend (String) -> Result<File>
    ) : AiProvider {
        override suspend fun generateWordTtsAudio(
            word: String,
            modelId: String,
            voiceName: String
        ): Result<File> = onWordTts(word)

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

        override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> =
            emptyList()
    }
}
