package com.example.data.speech

import android.content.Context
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.GeminiCallException
import com.example.data.ai.GeminiDiagnosticError
import com.example.data.ai.GeminiFallbackCoordinator
import com.example.data.ai.GeminiTtsQuotaState
import com.example.data.ai.ResolvedModelUsage
import com.example.data.local.prefs.AppSettings
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.SpeechEngineMode
import com.example.domain.model.WordStatus
import com.example.domain.reading.alignReadingDetailed
import com.example.ui.parent.LabViewModel
import com.example.ui.reading.ReadingViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeechAndNarrationResilienceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun writeSineWav(
        file: File,
        durationMs: Int = 1_000,
        amplitude: Double = 0.20,
        freqHz: Double = 320.0,
        sampleRate: Int = WavRecorder.SAMPLE_RATE
    ): File {
        val sampleCount = (sampleRate * durationMs) / 1_000
        val pcm = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val v = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * 32767.0).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (v and 0xFF).toByte()
            pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        WavRecorder.writePcmAsWav(pcm, file, sampleRate = sampleRate)
        return file
    }

    private fun writeSilentWav(
        file: File,
        durationMs: Int = 1_000,
        sampleRate: Int = WavRecorder.SAMPLE_RATE
    ): File {
        val sampleCount = (sampleRate * durationMs) / 1_000
        WavRecorder.writePcmAsWav(ByteArray(sampleCount * 2), file, sampleRate = sampleRate)
        return file
    }

    private fun writeLowNoiseWav(
        file: File,
        durationMs: Int = 1_000,
        maxAmpShort: Int = 120,
        sampleRate: Int = WavRecorder.SAMPLE_RATE
    ): File {
        val sampleCount = (sampleRate * durationMs) / 1_000
        val pcm = ByteArray(sampleCount * 2)
        var seed = 1337L
        for (i in 0 until sampleCount) {
            seed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
            val norm = ((seed % 2001L) - 1000L) / 1000.0
            val v = (norm * maxAmpShort).toInt()
            pcm[i * 2] = (v and 0xFF).toByte()
            pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        WavRecorder.writePcmAsWav(pcm, file, sampleRate = sampleRate)
        return file
    }

    @Test
    fun `BOTH mode waits for Gemini verbatim transcript when device transcript is empty and grades repetitions and errors`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wavFile = writeSineWav(tempFolder.newFile("hesitant.wav"), durationMs = 1_000)

        val silentDevice = object : DeviceListener(context) {
            override suspend fun transcribe(wavFile: File?): EngineTranscript {
                return EngineTranscript(primary = "", alternatives = emptyList())
            }
        }
        val verbatimGemini = object : SpeechListener {
            override suspend fun transcribe(wavFile: File?): EngineTranscript {
                delay(50L)
                return EngineTranscript(
                    primary = "ذهب ذهب سامي الى البيت",
                    alternatives = listOf("ذهب ذهب سامي الى البيت")
                )
            }
        }

        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = silentDevice,
            geminiListener = verbatimGemini
        )

        val capture = coordinator.transcribeRecordedWav(
            mode = SpeechEngineMode.BOTH,
            wavFile = wavFile,
            durationMs = 5_000L
        )

        assertEquals("ذهب ذهب سامي الى البيت", capture.primaryTranscript)
        assertEquals("ذهب ذهب سامي الى البيت", capture.geminiTranscript)
        assertEquals(null, capture.deviceTranscript)

        val aligned = alignReadingDetailed(
            "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
            listOf(capture.primaryTranscript) + capture.alternatives
        )
        assertEquals(WordStatus.CORRECT, aligned.wordResults[0].status)
        assertEquals(WordStatus.CORRECT, aligned.wordResults[1].status)
        assertEquals(WordStatus.CORRECT, aligned.wordResults[2].status)
        assertEquals(WordStatus.WRONG, aligned.wordResults[3].status)
        assertEquals("البيت", aligned.wordResults[3].heardWord)
        assertEquals(listOf("ذهب"), aligned.extraWords)
    }

    @Test
    fun `BOTH mode writes Gemini failure code and latency into engineNote`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wavFile = writeSineWav(tempFolder.newFile("timeout_case.wav"), durationMs = 1_000)

        val silentDevice = object : DeviceListener(context) {
            override suspend fun transcribe(wavFile: File?): EngineTranscript {
                return EngineTranscript(primary = "")
            }
        }
        val failingGemini = object : SpeechListener {
            override suspend fun transcribe(wavFile: File?): EngineTranscript {
                val diag = GeminiDiagnosticError(
                    operation = "transcribe",
                    modelId = "gemini-4-hydrogen",
                    code = "HTTP 429 (RESOURCE_EXHAUSTED)",
                    latencyMs = 842L,
                    messageAr = "تم تجاوز حد الاستخدام المؤقت (429)."
                )
                val err = GeminiCallException(diag)
                return EngineTranscript(
                    primary = "",
                    errorMessage = "${err.diagnostic.code} (${err.diagnostic.latencyMs}ms) — ${err.diagnostic.messageAr}"
                )
            }
        }

        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = silentDevice,
            geminiListener = failingGemini
        )

        val capture = coordinator.transcribeRecordedWav(
            mode = SpeechEngineMode.BOTH,
            wavFile = wavFile,
            durationMs = 4_000L
        )

        assertTrue(capture.engineNote.orEmpty().contains("HTTP 429"))
        assertTrue(capture.engineNote.orEmpty().contains("842ms"))
    }

    @Test
    fun `DEVICE mode uses unstable partial and fallback partial when final result is empty`() {
        val bundle = Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(""))
            putStringArrayList(DeviceListener.EXTRA_UNSTABLE_TEXT, arrayListOf("ذهب سامي"))
        }
        assertEquals("ذهب سامي", DeviceListener.extractPartialText(bundle))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = DeviceListener(context),
            geminiListener = object : SpeechListener {
                override suspend fun transcribe(wavFile: File?): EngineTranscript = EngineTranscript("")
            }
        )

        val res = coordinator.buildDeviceCaptureResult(
            dev = EngineTranscript(primary = ""),
            fallbackPartial = "ذهب سامي",
            wavName = null,
            durationMs = 3_000L
        )
        assertEquals("ذهب سامي", res.primaryTranscript)
        assertEquals("ذهب سامي", res.deviceTranscript)
    }

    @Test
    fun `sentence narration continues via Android TTS when Gemini TTS fails and prefetches next sentence`() = runTest {
        val sentences = listOf("الجملة الأولى.", "الجملة الثانية.", "الجملة الثالثة.")
        val events = mutableListOf<String>()
        val wav0 = tempFolder.newFile("s0.wav").apply { writeBytes(ByteArray(64)) }
        val wav2 = tempFolder.newFile("s2.wav").apply { writeBytes(ByteArray(64)) }

        ReadingViewModel.runSentenceNarrationSequence(
            sentenceTexts = sentences,
            aiReady = true,
            bundledAssetForIndex = { null },
            fetchGeminiWav = { idx, _ ->
                events.add("fetch_$idx")
                delay(20L)
                when (idx) {
                    0 -> Result.success(wav0)
                    1 -> Result.failure(IllegalStateException("timeout"))
                    else -> Result.success(wav2)
                }
            },
            onSentenceStarting = { idx -> events.add("start_$idx") },
            playBundledAsset = { false },
            playWavFile = { file ->
                events.add("playWav_${file.name}")
                true
            },
            speakAndroidTts = { text ->
                // By the time sentence 1 speaks on Android TTS, sentence 2 should already be prefetching
                events.add("androidTts_$text")
                delay(30L)
            }
        )

        assertTrue(events.contains("playWav_s0.wav"))
        assertTrue(events.contains("androidTts_الجملة الثانية."))
        assertTrue(events.contains("playWav_s2.wav"))
        val fetch2Pos = events.indexOf("fetch_2")
        val start2Pos = events.indexOf("start_2")
        assertTrue("Expected sentence 2 prefetch before sentence 2 starts: $events", fetch2Pos in 0 until start2Pos)
    }

    @Test
    fun `TtsEngine picks offline installed Arabic voice over network voice`() {
        val netVoice = Voice(
            "ar-xa-x-arz-network",
            Locale("ar", "SA"),
            Voice.QUALITY_VERY_HIGH,
            Voice.LATENCY_NORMAL,
            true,
            emptySet()
        )
        val localVoice = Voice(
            "ar-xa-x-arz-local",
            Locale("ar", "SA"),
            Voice.QUALITY_HIGH,
            Voice.LATENCY_LOW,
            false,
            emptySet()
        )
        val chosen = TtsEngine.pickBestArabicVoice(listOf(netVoice, localVoice))
        assertEquals("ar-xa-x-arz-local", chosen?.name)
        assertFalse(TtsEngine.isPositiveAvailability(TextToSpeech.LANG_MISSING_DATA))
        assertFalse(TtsEngine.isPositiveAvailability(TextToSpeech.LANG_NOT_SUPPORTED))
        assertTrue(TtsEngine.isPositiveAvailability(TextToSpeech.LANG_AVAILABLE))
    }

    @Test
    fun `Lab diagnostics builds summary with TTS voice recognizer sticky flag models and Gemini latency`() {
        val settings = AppSettings(
            aiEnabled = true,
            hasApiKey = true,
            offlineArabicUnsupported = true,
            engineMode = SpeechEngineMode.BOTH,
            modelsConfig = GeminiModelsConfig()
        )
        val ttsDiag = TtsDiagnostics(
            enginePackage = "com.google.android.tts",
            arabicAvailability = "ar=LANG_AVAILABLE(0), ar-SA=LANG_COUNTRY_AVAILABLE(1)",
            chosenVoiceName = "ar-xa-x-arz-local",
            isReady = true,
            arabicMissingOrUnsupported = false
        )
        val lastErr = GeminiDiagnosticError(
            operation = "transcribe",
            modelId = "gemini-4-hydrogen",
            code = "timeout",
            latencyMs = 45010L,
            messageAr = "انتهت مهلة الاتصال بالخدمة الذكية."
        )

        val diagUi = LabViewModel.buildDiagnosticsUi(
            settings = settings,
            ttsDiag = ttsDiag,
            lastErr = lastErr,
            rows = emptyList()
        )

        assertEquals("com.google.android.tts", diagUi.ttsEnginePackage)
        assertEquals("ar-xa-x-arz-local", diagUi.ttsChosenVoiceName)
        assertTrue(diagUi.recognizerModeSummary.contains("Online"))
        assertTrue(diagUi.aiEnabledSummary.contains("مفعّل"))
        assertTrue(diagUi.configuredModelsSummary.contains("تلقائي"))
        assertTrue(diagUi.lastGeminiErrorSummary.contains("45010ms"))
        assertTrue(diagUi.lastGeminiErrorSummary.contains("timeout"))
    }

    @Test
    fun `hesitant reading intent scales minimum length to sentence and preserves richest partial and falls back to Gemini when WAV exists`() = runTest {
        val shortSentence = "دَخَلَ خَالِدٌ غُرْفَةَ الرَّسْمِ."
        val longSentence = "وَضَعَ زِيَادٌ مِنْظَارًا صَغِيرًا فَوْقَ سَطْحِ المَنْزِلِ وَانْتَظَرَ مَعَ أُخْتِهِ هُدُوءَ اللَّيْلِ الصَّافِي."

        val shortIntent = DeviceListener.buildBaseRecognitionIntent(
            preferOffline = false,
            expectedText = shortSentence
        )
        val longIntent = DeviceListener.buildBaseRecognitionIntent(
            preferOffline = false,
            expectedText = longSentence
        )

        val completeSilence = shortIntent.getLongExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
            0L
        )
        val possiblyCompleteSilence = shortIntent.getLongExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
            0L
        )
        val shortMinLen = shortIntent.getLongExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
            0L
        )
        val longMinLen = longIntent.getLongExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
            0L
        )

        assertTrue("Complete silence should be 3000-3500ms: $completeSilence", completeSilence in 3_000L..3_500L)
        assertTrue("Possibly complete silence should be 3000-3500ms: $possiblyCompleteSilence", possiblyCompleteSilence in 3_000L..3_500L)
        assertTrue("Longer sentence must get longer minimum speech length ($shortMinLen vs $longMinLen)", longMinLen > shortMinLen)

        // Rich partial is preserved even if trailing glitch shrinks to 1 word before speech timeout
        var bestPartial = ""
        bestPartial = DeviceListener.chooseBetterPartial(bestPartial, "دخل خالد")
        bestPartial = DeviceListener.chooseBetterPartial(bestPartial, "دخل خالد غرفة الرسم")
        bestPartial = DeviceListener.chooseBetterPartial(bestPartial, "الرسم")
        assertEquals("دخل خالد غرفة الرسم", bestPartial)

        // DEVICE mode must NEVER send the recorded WAV to Gemini, even when the device result is blank
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wavFile = writeSineWav(tempFolder.newFile("device_hesitant.wav"), durationMs = 1_000)
        val emptyDevice = object : DeviceListener(context) {
            override suspend fun transcribe(wavFile: File?): EngineTranscript = EngineTranscript(primary = "")
        }
        var deviceModeGeminiCalls = 0
        val reachableGemini = object : SpeechListener {
            override suspend fun transcribe(wavFile: File?): EngineTranscript {
                deviceModeGeminiCalls++
                return EngineTranscript(
                    primary = "دخل خالد غرفة الرسم",
                    alternatives = listOf("دخل خالد غرفة الرسم")
                )
            }
        }
        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = emptyDevice,
            geminiListener = reachableGemini
        )
        val capture = coordinator.transcribeRecordedWav(
            mode = SpeechEngineMode.DEVICE,
            wavFile = wavFile,
            durationMs = 6_000L,
            expectedText = shortSentence
        )
        assertEquals(0, deviceModeGeminiCalls)
        assertEquals("", capture.primaryTranscript)
        assertEquals(null, capture.geminiTranscript)
        assertEquals(ReadingCoordinator.SILENCE_RETRY_MESSAGE_AR, capture.errorMessage)

        // Lab diagnostics shows actual fallback model used and TTS 429 quota note
        val diagWithFallback = LabViewModel.buildDiagnosticsUi(
            settings = AppSettings(aiEnabled = true, hasApiKey = true),
            ttsDiag = TtsDiagnostics(enginePackage = "com.google.android.tts", isReady = true),
            lastErr = null,
            rows = emptyList(),
            resolvedModels = mapOf(
                "transcription" to ResolvedModelUsage(
                    roleKey = "transcription",
                    roleLabelAr = "تفريغ الصوت",
                    configuredModel = "gemini-4-hydrogen",
                    actualModel = "gemini-2.5-flash"
                )
            ),
            ttsQuotaState = GeminiTtsQuotaState(
                isQuotaExhausted = true,
                exhaustedUntilMs = System.currentTimeMillis() + 60_000L,
                noteAr = GeminiFallbackCoordinator.TTS_QUOTA_EXHAUSTED_NOTE_AR
            )
        )
        assertTrue(diagWithFallback.actualModelsSummary.orEmpty().contains("gemini-2.5-flash"))
        assertTrue(diagWithFallback.actualModelsSummary.orEmpty().contains("gemini-4-hydrogen"))
        assertNotNull(diagWithFallback.ttsQuotaNoteAr)
        assertTrue(diagWithFallback.ttsQuotaNoteAr!!.contains("429"))
    }

    @Test
    fun `energy gate rejects silence and low background noise and brief click while accepting synthetic tone`() = runTest {
        val silentFile = writeSilentWav(tempFolder.newFile("silent_1s.wav"), durationMs = 1_000)
        val lowNoiseFile = writeLowNoiseWav(tempFolder.newFile("low_noise_1s.wav"), durationMs = 1_000, maxAmpShort = 120)
        val toneFile = writeSineWav(tempFolder.newFile("tone_1s.wav"), durationMs = 1_000, amplitude = 0.15)
        val softShortWordFile = writeSineWav(tempFolder.newFile("soft_word.wav"), durationMs = 300, amplitude = 0.06)

        // Single 40ms click inside 1s of silence should also be rejected
        val clickSamples = ShortArray(WavRecorder.SAMPLE_RATE)
        for (i in 0 until (WavRecorder.SAMPLE_RATE * 40 / 1000)) {
            clickSamples[i] = (sin(2.0 * PI * 400.0 * i / WavRecorder.SAMPLE_RATE) * 0.4 * 32767.0).toInt().toShort()
        }
        val clickMetrics = AudioSpeechGate.analyzePcm16(clickSamples, WavRecorder.SAMPLE_RATE)

        val silentMetrics = AudioSpeechGate.analyzeWav(silentFile)
        val lowNoiseMetrics = AudioSpeechGate.analyzeWav(lowNoiseFile)
        val toneMetrics = AudioSpeechGate.analyzeWav(toneFile)
        val softWordMetrics = AudioSpeechGate.analyzeWav(softShortWordFile)

        assertFalse("Pure silence must fail energy gate: $silentMetrics", silentMetrics.hasSpeech)
        assertEquals(0L, silentMetrics.voicedDurationMs)
        assertFalse("Low ambient noise must fail energy gate: $lowNoiseMetrics", lowNoiseMetrics.hasSpeech)
        assertFalse("Brief 40ms click must fail energy gate: $clickMetrics", clickMetrics.hasSpeech)

        assertTrue("Synthetic tone must pass energy gate: $toneMetrics", toneMetrics.hasSpeech)
        assertTrue(toneMetrics.voicedDurationMs >= 900L)
        assertTrue(toneMetrics.voicedFrameRatio >= 0.9f)
        assertTrue("Short soft voiced tone must pass energy gate: $softWordMetrics", softWordMetrics.hasSpeech)

        // ReadingCoordinator must NOT call Gemini when WAV is silent and must return لم أسمعك
        val context = ApplicationProvider.getApplicationContext<Context>()
        var geminiCalls = 0
        val countingGemini = object : SpeechListener {
            override suspend fun transcribe(wavFile: File?): EngineTranscript {
                geminiCalls++
                return EngineTranscript(primary = "نلتقي عند تقاطع الشوارع")
            }
        }
        val silentDevice = object : DeviceListener(context) {
            override suspend fun transcribe(wavFile: File?): EngineTranscript = EngineTranscript(primary = "")
        }
        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = silentDevice,
            geminiListener = countingGemini
        )

        val bothRes = coordinator.transcribeRecordedWav(
            mode = SpeechEngineMode.BOTH,
            wavFile = silentFile,
            durationMs = 1_500L,
            expectedText = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        )
        assertEquals(0, geminiCalls)
        assertEquals("", bothRes.primaryTranscript)
        assertTrue(bothRes.errorMessage.orEmpty().contains("لم أسمعك"))

        val geminiOnlyRes = coordinator.transcribeRecordedWav(
            mode = SpeechEngineMode.GEMINI,
            wavFile = lowNoiseFile,
            durationMs = 1_500L,
            expectedText = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        )
        assertEquals(0, geminiCalls)
        assertEquals("", geminiOnlyRes.primaryTranscript)
        assertTrue(geminiOnlyRes.errorMessage.orEmpty().contains("لم أسمعك"))
    }

    @Test
    fun `unreliable transcript guard rejects zero-overlap Gemini hallucination when device heard nothing and voiced duration is very short`() = runTest {
        val expected = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        val hallucination = "نلتقي عند تقاطع الشوارع"

        // All 3 conditions met -> unreliable (true)
        assertTrue(
            AudioSpeechGate.isUnreliableGeminiTranscript(
                expectedSentence = expected,
                geminiTranscript = hallucination,
                deviceTranscript = null,
                voicedDurationMs = 260L
            )
        )
        assertTrue(
            AudioSpeechGate.isUnreliableGeminiTranscript(
                expectedSentence = expected,
                geminiTranscript = hallucination,
                deviceTranscript = "   ",
                voicedDurationMs = 400L
            )
        )

        // Any single condition missing -> NOT rejected (false)
        // 1) Has overlap with expected sentence
        assertFalse(
            AudioSpeechGate.isUnreliableGeminiTranscript(
                expectedSentence = expected,
                geminiTranscript = "ذهب احمد",
                deviceTranscript = null,
                voicedDurationMs = 300L
            )
        )
        // 2) Device recognizer heard something
        assertFalse(
            AudioSpeechGate.isUnreliableGeminiTranscript(
                expectedSentence = expected,
                geminiTranscript = hallucination,
                deviceTranscript = "تقاطع",
                voicedDurationMs = 300L
            )
        )
        // 3) Voiced duration is not short (>= 600ms)
        assertFalse(
            AudioSpeechGate.isUnreliableGeminiTranscript(
                expectedSentence = expected,
                geminiTranscript = hallucination,
                deviceTranscript = null,
                voicedDurationMs = 1_200L
            )
        )

        // End-to-end through ReadingCoordinator in BOTH mode with a short 260ms burst that passes energy gate
        // but triggers hallucination guard so words are NOT marked wrong and retry is requested.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shortBurstWav = writeSineWav(tempFolder.newFile("short_burst.wav"), durationMs = 260, amplitude = 0.12)
        val silentDevice = object : DeviceListener(context) {
            override suspend fun transcribe(wavFile: File?): EngineTranscript = EngineTranscript(primary = "")
        }
        val hallucinatingGemini = object : SpeechListener {
            override suspend fun transcribe(wavFile: File?): EngineTranscript =
                EngineTranscript(primary = hallucination, alternatives = listOf(hallucination))
        }
        val coordinator = ReadingCoordinator(
            context = context,
            wavRecorder = WavRecorder(context),
            deviceListener = silentDevice,
            geminiListener = hallucinatingGemini
        )

        val capture = coordinator.transcribeRecordedWav(
            mode = SpeechEngineMode.BOTH,
            wavFile = shortBurstWav,
            durationMs = 1_200L,
            expectedText = expected
        )

        assertEquals("", capture.primaryTranscript)
        assertTrue(capture.alternatives.isEmpty())
        assertTrue(capture.errorMessage.orEmpty().contains("أعِد المحاولة"))
        assertTrue(capture.engineNote.orEmpty().contains("تفريغ غير موثوق"))
    }
}
