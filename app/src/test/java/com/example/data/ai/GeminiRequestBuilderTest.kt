package com.example.data.ai

import com.example.data.speech.AudioPlayer
import com.example.domain.model.GeminiModelsConfig
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiRequestBuilderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `urls never embed key query parameter and requests use x-goog-api-key header`() {
        val genUrl = GeminiRequestBuilder.generateContentUrl("gemini-4-hydrogen")
        val imgUrl = GeminiRequestBuilder.imagenPredictUrl("imagen-3.0-generate-002")
        val getUrl = GeminiRequestBuilder.modelGetUrl("models/gemini-nano-banana-2.1")

        assertFalse(genUrl.contains("key="))
        assertFalse(imgUrl.contains("key="))
        assertFalse(getUrl.contains("key="))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-nano-banana-2.1",
            getUrl
        )

        val placeholderHeaderValue = "header-token-for-unit-test"
        val postReq = GeminiRequestBuilder.buildPostRequest(
            url = genUrl,
            apiKey = placeholderHeaderValue,
            body = JSONObject().put("test", true)
        )
        val getReq = GeminiRequestBuilder.buildGetRequest(
            url = getUrl,
            apiKey = placeholderHeaderValue
        )

        assertNull(postReq.url.query)
        assertNull(getReq.url.query)
        assertEquals(placeholderHeaderValue, postReq.header("x-goog-api-key"))
        assertEquals(placeholderHeaderValue, getReq.header("x-goog-api-key"))
    }

    @Test
    fun `default model config uses auto fast flash for text roles and keeps TTS and image defaults`() {
        val defaults = GeminiModelsConfig()
        assertEquals(GeminiModelsConfig.AUTO_FAST_FLASH, defaults.transcriptionModel)
        assertEquals(GeminiModelsConfig.AUTO_FAST_FLASH, defaults.coachModel)
        assertEquals(GeminiModelsConfig.AUTO_FAST_FLASH, defaults.visionModel)
        assertTrue(GeminiModelsConfig.isAutoFastFlash(defaults.transcriptionModel))
        assertTrue(GeminiModelsConfig.isAutoFastFlash(defaults.coachModel))
        assertFalse(GeminiModelsConfig.isAutoFastFlash("gemini-4-hydrogen"))
        assertEquals("gemini-nano-banana-2.1", defaults.imageModel)
        assertEquals("gemini-3.8-flash-tts", defaults.ttsModel)
        assertEquals("Vindemiatrix", defaults.ttsVoice)
    }

    @Test
    fun `transcription prompt instructs empty output on silence and forbids inventing words`() {
        val prompt = GeminiRequestBuilder.TRANSCRIPTION_PROMPT.lowercase()
        assertTrue(prompt.contains("empty"))
        assertTrue(prompt.contains("never invent"))
        assertTrue(GeminiRequestBuilder.DIAG_SILENT_WAV_PROMPT.lowercase().contains("never invent"))
    }

    @Test
    fun `image generateContent body requests TEXT and IMAGE modalities`() {
        val body = GeminiRequestBuilder.buildImageGenerateContentBody("Calm story illustration")
        val modalities = body.getJSONObject("generationConfig").getJSONArray("responseModalities")

        assertEquals(2, modalities.length())
        assertEquals("TEXT", modalities.getString(0))
        assertEquals("IMAGE", modalities.getString(1))
        assertEquals(
            "16:9",
            body.getJSONObject("generationConfig")
                .getJSONObject("imageConfig")
                .getString("aspectRatio")
        )
    }

    @Test
    fun `tts request body sends only spoken Arabic text in text part and separates style metadata`() {
        val arabicSentence = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        val body = GeminiRequestBuilder.buildTtsRequestBody(
            text = arabicSentence,
            modelId = "gemini-3.8-flash-tts",
            voiceName = "Vindemiatrix"
        )

        val firstContent = body.getJSONArray("contents").getJSONObject(0)
        val firstPart = firstContent.getJSONArray("parts").getJSONObject(0)
        assertEquals(arabicSentence, firstPart.getString("text"))
        assertFalse(firstPart.getString("text").contains("اقرأ"))
        assertTrue(firstPart.getJSONObject("speechMetadata").getString("style").isNotBlank())

        val genConfig = body.getJSONObject("generationConfig")
        assertEquals("AUDIO", genConfig.getJSONArray("responseModalities").getString(0))
        assertEquals(
            "Vindemiatrix",
            genConfig.getJSONObject("speechConfig")
                .getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName")
        )
    }

    @Test
    fun `connection test prompts stay minimal`() {
        val words = GeminiRequestBuilder.CONNECTION_TEST_TEXT_PROMPT.trim().split(Regex("\\s+"))
        val ttsWords = GeminiRequestBuilder.CONNECTION_TEST_TTS_WORD.trim().split(Regex("\\s+"))
        assertEquals(3, words.size)
        assertEquals(1, ttsWords.size)
    }

    @Test
    fun `isRiffWav distinguishes wav header from raw pcm`() {
        val wavBytes = "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.US_ASCII)
        val pcmBytes = ByteArray(32) { 0x10 }
        assertTrue(GeminiRequestBuilder.isRiffWav(wavBytes))
        assertFalse(GeminiRequestBuilder.isRiffWav(pcmBytes))
    }

    @Test
    fun `parseSentenceAiFeedback parses json and filters likelyCorrectPositions to non-correct words`() {
        val json = """
            ```json
            {"noteAr": "نطقتَ كلمة الملعب بفتح الميم، وربما كان المحرّك متشددًا في كلمة سامي.", "likelyCorrectPositions": [0, 1, 3]}
            ```
        """.trimIndent()
        val parsed = GeminiRequestBuilder.parseSentenceAiFeedback(
            rawResponse = json,
            validNonCorrectPositions = setOf(1, 3)
        )
        assertTrue(parsed.noteAr.contains("الملعب"))
        assertEquals(setOf(1, 3), parsed.likelyCorrectWordPositions)

        val plainFallback = GeminiRequestBuilder.parseSentenceAiFeedback(
            rawResponse = "أحسنت القراءة، انتبه فقط لكسر اللام.",
            validNonCorrectPositions = setOf(2)
        )
        assertEquals("أحسنت القراءة، انتبه فقط لكسر اللام.", plainFallback.noteAr)
        assertTrue(plainFallback.likelyCorrectWordPositions.isEmpty())
    }

    @Test
    fun `wordCacheKey distinguishes diacritics and voice`() {
        val k1 = GeminiRequestBuilder.wordCacheKey("المَلْعَبِ", "gemini-3.8-flash-tts", "Vindemiatrix")
        val k2 = GeminiRequestBuilder.wordCacheKey("المَلْعَبُ", "gemini-3.8-flash-tts", "Vindemiatrix")
        val k3 = GeminiRequestBuilder.wordCacheKey("المَلْعَبِ", "gemini-3.8-flash-tts", "Aoede")
        assertFalse(k1 == k2)
        assertFalse(k1 == k3)
    }

    @Test
    fun `per-call timeout constants match field-test specification`() {
        assertEquals(45_000L, GeminiProvider.TIMEOUT_TRANSCRIPTION_MS)
        assertEquals(30_000L, GeminiProvider.TIMEOUT_TEACHER_NOTE_MS)
        assertEquals(40_000L, GeminiProvider.TIMEOUT_SENTENCE_TTS_MS)
        assertEquals(20_000L, GeminiProvider.TIMEOUT_WORD_TTS_MS)
        assertEquals(60_000L, GeminiProvider.TIMEOUT_PARENT_SUMMARY_MS)
        assertEquals(20_000L, GeminiProvider.TIMEOUT_CONNECTION_TEST_MS)
    }

    @Test
    fun `lowestThinkingConfigForModel selects lowest valid setting per model family and omits when unsure`() {
        val g4 = GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-4-hydrogen")
        assertEquals("low", g4?.getString("thinkingLevel"))
        assertFalse(g4?.has("thinkingBudget") == true)

        val g3Flash = GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-3-flash-preview")
        assertEquals("minimal", g3Flash?.getString("thinkingLevel"))

        val g3Pro = GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-3.1-pro-preview")
        assertEquals("low", g3Pro?.getString("thinkingLevel"))

        val g25Flash = GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-2.5-flash")
        assertEquals(0, g25Flash?.getInt("thinkingBudget"))

        val g25Pro = GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-2.5-pro")
        assertEquals(128, g25Pro?.getInt("thinkingBudget"))

        assertNull(GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-3.8-flash-tts"))
        assertNull(GeminiRequestBuilder.lowestThinkingConfigForModel("gemini-nano-banana-2.1"))
        assertNull(GeminiRequestBuilder.lowestThinkingConfigForModel("unknown-custom-model"))

        val teacherBody = GeminiRequestBuilder.buildTextBody(
            prompt = "اختبار",
            responseMimeType = "application/json",
            modelId = "gemini-4-hydrogen"
        )
        val genCfg = teacherBody.getJSONObject("generationConfig")
        assertEquals("application/json", genCfg.getString("responseMimeType"))
        assertEquals("low", genCfg.getJSONObject("thinkingConfig").getString("thinkingLevel"))

        val transcribeBody = GeminiRequestBuilder.buildInlineMediaBody(
            prompt = "Transcribe",
            mimeType = "audio/wav",
            base64Data = "UklGRg==",
            modelId = "gemini-4-hydrogen"
        )
        assertEquals(
            "low",
            transcribeBody.getJSONObject("generationConfig")
                .getJSONObject("thinkingConfig")
                .getString("thinkingLevel")
        )
    }

    @Test
    fun `sentence TTS illustration and bundled caches change key on text voice or model edit and delete stale entries`() {
        val oldWorkshopText = "دَخَلَ خَالِدٌ مَرْسَمَ المَدْرَسَةِ."
        val newWorkshopText = "دَخَلَ خَالِدٌ غُرْفَةَ الرَّسْمِ."

        val keyOldText = GeminiRequestBuilder.sentenceTtsCacheKey(
            textId = "level1_workshop",
            sentenceIndex = 0,
            text = oldWorkshopText,
            modelId = "gemini-3.8-flash-tts",
            voiceName = "Vindemiatrix"
        )
        val keyNewText = GeminiRequestBuilder.sentenceTtsCacheKey(
            textId = "level1_workshop",
            sentenceIndex = 0,
            text = newWorkshopText,
            modelId = "gemini-3.8-flash-tts",
            voiceName = "Vindemiatrix"
        )
        val keyDifferentVoice = GeminiRequestBuilder.sentenceTtsCacheKey(
            textId = "level1_workshop",
            sentenceIndex = 0,
            text = newWorkshopText,
            modelId = "gemini-3.8-flash-tts",
            voiceName = "Aoede"
        )
        val keyDifferentModel = GeminiRequestBuilder.sentenceTtsCacheKey(
            textId = "level1_workshop",
            sentenceIndex = 0,
            text = newWorkshopText,
            modelId = "gemini-2.5-flash-preview-tts",
            voiceName = "Vindemiatrix"
        )

        assertNotEquals(keyOldText, keyNewText)
        assertNotEquals(keyNewText, keyDifferentVoice)
        assertNotEquals(keyNewText, keyDifferentModel)

        val ttsCacheDir = tempFolder.newFolder("tts_cache")
        val legacyFile = File(ttsCacheDir, "level1_workshop_0.wav").apply { writeBytes(ByteArray(128) { 1 }) }
        val staleHashedFile = File(ttsCacheDir, "$keyOldText.wav").apply { writeBytes(ByteArray(128) { 2 }) }
        val otherStoryKey = GeminiRequestBuilder.sentenceTtsCacheKey(
            textId = "level1_goal",
            sentenceIndex = 0,
            text = "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
            modelId = "gemini-3.8-flash-tts",
            voiceName = "Vindemiatrix"
        )
        val otherStoryFile = File(ttsCacheDir, "$otherStoryKey.wav").apply { writeBytes(ByteArray(128) { 3 }) }

        val resolvedNew = GeminiRequestBuilder.resolveSentenceTtsCacheFile(
            cacheDir = ttsCacheDir,
            textId = "level1_workshop",
            sentenceIndex = 0,
            text = newWorkshopText,
            modelId = "gemini-3.8-flash-tts",
            voiceName = "Vindemiatrix",
            evictStale = true
        )

        assertEquals("$keyNewText.wav", resolvedNew.name)
        assertFalse("Legacy unhashed WAV must be deleted", legacyFile.exists())
        assertFalse("Old-text hashed WAV must be deleted", staleHashedFile.exists())
        assertTrue("Other story hashed WAV must remain untouched", otherStoryFile.exists())

        // Illustration cache also hashes title + storyText + model and evicts legacy <id>.png
        val illustDir = tempFolder.newFolder("illustrations")
        val legacyIllust = File(illustDir, "level1_workshop.png").apply { writeBytes(ByteArray(64) { 7 }) }
        val resolvedIllust = GeminiRequestBuilder.resolveIllustrationCacheFile(
            cacheDir = illustDir,
            textId = "level1_workshop",
            title = "فِي غُرْفَةِ الرَّسْمِ",
            storyText = newWorkshopText,
            modelId = "gemini-nano-banana-2.1",
            evictStale = true
        )
        assertFalse("Legacy unhashed illustration PNG must be deleted", legacyIllust.exists())
        assertNotEquals("level1_workshop.png", resolvedIllust.name)

        // Bundled compressed-asset fallback cache also hashes content bytes and evicts stale files
        val bundledDir = tempFolder.newFolder("bundled_audio")
        val legacyBundled = File(bundledDir, "content_level1_workshop_s0.m4a").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val v1Bundled = AudioPlayer.resolveBundledAudioCacheFile(
            cacheDir = bundledDir,
            assetPath = "content/level1_workshop/s0.m4a",
            bytes = byteArrayOf(10, 20, 30, 40)
        )
        assertFalse(legacyBundled.exists())
        assertTrue(v1Bundled.exists())
        val v2Bundled = AudioPlayer.resolveBundledAudioCacheFile(
            cacheDir = bundledDir,
            assetPath = "content/level1_workshop/s0.m4a",
            bytes = byteArrayOf(50, 60, 70, 80)
        )
        assertFalse(v1Bundled.exists())
        assertTrue(v2Bundled.exists())
        assertNotEquals(v1Bundled.name, v2Bundled.name)
    }

    @Test
    fun `model fallback selection picks best available flash model when configured model is absent or 404`() {
        val modelsPayload = JSONObject().put(
            "models",
            JSONArray()
                .put(
                    JSONObject()
                        .put("name", "models/text-embedding-004")
                        .put("supportedGenerationMethods", JSONArray().put("embedContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-flash-native-audio-dialog")
                        .put("supportedGenerationMethods", JSONArray().put("bidiGenerateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.0-flash")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-flash-lite")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-flash-exp")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-flash")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-pro")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-flash-preview-tts")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
                .put(
                    JSONObject()
                        .put("name", "models/gemini-2.5-flash-image-preview")
                        .put("supportedGenerationMethods", JSONArray().put("generateContent"))
                )
        )

        val catalog = GeminiRequestBuilder.parseModelsListJson(modelsPayload)
        assertEquals(9, catalog.size)
        assertFalse(GeminiRequestBuilder.isModelInCatalog("gemini-4-hydrogen", catalog, "generateContent"))
        assertTrue(GeminiRequestBuilder.isModelInCatalog("gemini-2.5-flash", catalog, "generateContent"))

        // Absent configured model -> picks best stable flash generateContent model (gemini-2.5-flash)
        val fallbackText = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.TEXT
        )
        assertEquals("gemini-2.5-flash", fallbackText)

        val fallbackTranscribe = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.AUDIO_TRANSCRIPTION
        )
        assertEquals("gemini-2.5-flash", fallbackTranscribe)

        // If configured model IS present in catalog, keep it as-is
        val keptPresent = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "models/gemini-2.5-pro",
            availableModels = catalog,
            capability = GeminiCapability.TEXT
        )
        assertEquals("gemini-2.5-pro", keptPresent)

        // If gemini-2.5-flash returned 404 (excluded), falls back to next best non-exp flash (gemini-2.0-flash)
        val after404 = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "gemini-2.5-flash",
            availableModels = catalog,
            capability = GeminiCapability.TEXT,
            excludedModels = setOf("gemini-2.5-flash")
        )
        assertEquals("gemini-2.0-flash", after404)

        // TTS fallback picks flash TTS model
        val fallbackTts = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "gemini-3.8-flash-tts",
            availableModels = catalog,
            capability = GeminiCapability.TTS
        )
        assertEquals("gemini-2.5-flash-preview-tts", fallbackTts)

        // Image fallback picks available image model
        val fallbackImage = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "gemini-nano-banana-2.1",
            availableModels = catalog,
            capability = GeminiCapability.IMAGE_GENERATION
        )
        assertEquals("gemini-2.5-flash-image-preview", fallbackImage)

        // Diagnostic log sanitizer truncates to 300 chars
        val longBody = "x".repeat(450)
        val truncated = GeminiRequestBuilder.sanitizeForDiagLog(longBody)
        assertTrue(truncated.length <= 301)

        // Step-1 flash models formatting lists only models containing "flash" in one comma-separated line
        val flashCsv = GeminiRequestBuilder.formatFlashModelsForDiag(catalog)
        assertTrue(flashCsv.contains("gemini-2.5-flash"))
        assertTrue(flashCsv.contains("gemini-2.0-flash"))
        assertTrue(flashCsv.contains("gemini-2.5-flash-lite"))
        assertFalse(flashCsv.contains("gemini-2.5-pro"))
        assertFalse(flashCsv.contains("text-embedding-004"))
        assertFalse(flashCsv.contains("\n"))
    }

    @Test
    fun `auto fast flash prefers newest stable non-lite flash over preview and lite and never returns auto when catalog empty`() {
        val catalog = listOf(
            GeminiModelInfo("gemini-4-hydrogen", setOf("generateContent")),
            GeminiModelInfo("gemini-3-flash-preview", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash-lite", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash", setOf("generateContent")),
            GeminiModelInfo("gemini-2.0-flash", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash-preview-tts", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash-image", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash-live", setOf("bidiGenerateContent"))
        )

        val autoSelected = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = GeminiModelsConfig.AUTO_FAST_FLASH,
            availableModels = catalog,
            capability = GeminiCapability.AUDIO_TRANSCRIPTION
        )
        assertEquals("gemini-2.5-flash", autoSelected)

        // Explicit parent choice of gemini-4-hydrogen is preserved when in catalog and not excluded
        val explicitSelected = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.AUDIO_TRANSCRIPTION
        )
        assertEquals("gemini-4-hydrogen", explicitSelected)

        // Empty catalog with "auto" falls back to concrete static flash model, never "auto"
        val emptyCatalogSelected = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = GeminiModelsConfig.AUTO_FAST_FLASH,
            availableModels = emptyList(),
            capability = GeminiCapability.TEXT
        )
        assertNotEquals(GeminiModelsConfig.AUTO_FAST_FLASH, emptyCatalogSelected)
        assertTrue(emptyCatalogSelected.contains("flash"))
    }

    @Test
    fun `fast fallback retries once on 503 UNAVAILABLE 429 500 and timeout within overall budget and remembers busy model for 10 minutes`() = runTest {
        val catalog = listOf(
            GeminiModelInfo("gemini-4-hydrogen", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash", setOf("generateContent")),
            GeminiModelInfo("gemini-2.0-flash", setOf("generateContent")),
            GeminiModelInfo("gemini-2.5-flash-lite", setOf("generateContent")),
            GeminiModelInfo("gemini-3.8-flash-tts", setOf("generateContent"))
        )

        fun httpFail(model: String, code: String, latencyMs: Long = 500L): Result<String> =
            Result.failure(
                GeminiCallException(
                    GeminiDiagnosticError(
                        operation = "transcribe",
                        modelId = model,
                        code = code,
                        latencyMs = latencyMs,
                        messageAr = "err"
                    )
                )
            )

        // 1) HTTP 503 UNAVAILABLE -> retries ONCE with best fast flash, marks model busy for 10 min
        var nowMs = 1_000_000L
        val logs503 = mutableListOf<String>()
        val coord503 = GeminiFallbackCoordinator(clockMs = { nowMs }, onDiagLog = { logs503.add(it) })
        val called503 = mutableListOf<Pair<String, Long>>()

        val res503 = coord503.executeWithFastFallback(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.AUDIO_TRANSCRIPTION,
            operation = "transcribe",
            overallTimeoutMs = GeminiProvider.TIMEOUT_TRANSCRIPTION_MS,
            firstAttemptBudgetMs = GeminiProvider.FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS
        ) { model, timeoutMs ->
            called503.add(model to timeoutMs)
            nowMs += 4_000L
            if (model == "gemini-4-hydrogen") {
                httpFail(model, "HTTP 503 (UNAVAILABLE)", 4_000L)
            } else {
                Result.success("مرحبا")
            }
        }

        assertTrue(res503.result.isSuccess)
        assertEquals("gemini-2.5-flash", res503.actualModelId)
        assertEquals(2, res503.attempts)
        assertEquals(listOf("gemini-4-hydrogen" to 12_000L, "gemini-2.5-flash" to 41_000L), called503)
        assertTrue(coord503.isModelBusy("gemini-4-hydrogen"))
        assertTrue(logs503.any { it.contains("SWITCH") && it.contains("http_503") })

        // Within 10-minute busy window -> starts directly with fallback without calling gemini-4-hydrogen
        nowMs += 5 * 60 * 1000L
        val calledDuringBusy = mutableListOf<String>()
        val resDuringBusy = coord503.executeWithFastFallback(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.AUDIO_TRANSCRIPTION,
            operation = "transcribe",
            overallTimeoutMs = GeminiProvider.TIMEOUT_TRANSCRIPTION_MS,
            firstAttemptBudgetMs = GeminiProvider.FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS
        ) { model, _ ->
            calledDuringBusy.add(model)
            Result.success("أهلا")
        }
        assertTrue(resDuringBusy.result.isSuccess)
        assertEquals(listOf("gemini-2.5-flash"), calledDuringBusy)
        assertEquals(1, resDuringBusy.attempts)
        assertTrue(logs503.any { it.contains("busy_memory") })

        // After 10-minute busy window expires -> tries gemini-4-hydrogen again
        nowMs += 6 * 60 * 1000L
        assertFalse(coord503.isModelBusy("gemini-4-hydrogen"))
        val calledAfterExpiry = mutableListOf<String>()
        coord503.executeWithFastFallback(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.AUDIO_TRANSCRIPTION,
            operation = "transcribe",
            overallTimeoutMs = GeminiProvider.TIMEOUT_TRANSCRIPTION_MS,
            firstAttemptBudgetMs = GeminiProvider.FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS
        ) { model, _ ->
            calledAfterExpiry.add(model)
            Result.success("عاد للعمل")
        }
        assertEquals(listOf("gemini-4-hydrogen"), calledAfterExpiry)

        // 2) HTTP 429 and HTTP 500 on text -> retries ONCE with best fast flash
        for (statusCode in listOf("HTTP 429 (RESOURCE_EXHAUSTED)", "HTTP 500 (INTERNAL)")) {
            var clk = 5_000_000L
            val coord = GeminiFallbackCoordinator(clockMs = { clk })
            val calls = mutableListOf<String>()
            val r = coord.executeWithFastFallback(
                configuredModel = "gemini-4-hydrogen",
                availableModels = catalog,
                capability = GeminiCapability.TEXT,
                operation = "teacher_note",
                overallTimeoutMs = GeminiProvider.TIMEOUT_TEACHER_NOTE_MS,
                firstAttemptBudgetMs = GeminiProvider.FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS
            ) { model, _ ->
                calls.add(model)
                clk += 2_000L
                if (calls.size == 1) httpFail(model, statusCode, 2_000L) else Result.success("ممتاز")
            }
            assertTrue("Expected fallback success for $statusCode", r.result.isSuccess)
            assertEquals(listOf("gemini-4-hydrogen", "gemini-2.5-flash"), calls)
            assertEquals(2, r.attempts)
        }

        // 3) First-attempt timeout -> cancels at 10s teacher-note budget, retries ONCE within 30s overall, marks busy
        var timeoutClk = 9_000_000L
        val coordTimeout = GeminiFallbackCoordinator(clockMs = { timeoutClk })
        val timeoutCalls = mutableListOf<Pair<String, Long>>()
        val resTimeout = coordTimeout.executeWithFastFallback(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.TEXT,
            operation = "teacher_note",
            overallTimeoutMs = GeminiProvider.TIMEOUT_TEACHER_NOTE_MS,
            firstAttemptBudgetMs = GeminiProvider.FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS
        ) { model, budgetMs ->
            timeoutCalls.add(model to budgetMs)
            if (timeoutCalls.size == 1) {
                timeoutClk += budgetMs
                httpFail(model, "timeout", budgetMs)
            } else {
                timeoutClk += 1_500L
                Result.success("أحسنت")
            }
        }
        assertTrue(resTimeout.result.isSuccess)
        assertEquals("gemini-2.5-flash", resTimeout.actualModelId)
        assertEquals(listOf("gemini-4-hydrogen" to 10_000L, "gemini-2.5-flash" to 20_000L), timeoutCalls)
        assertTrue(coordTimeout.isModelBusy("gemini-4-hydrogen"))

        // 4) Never retries more than ONCE even if fallback also fails
        var failBothClk = 12_000_000L
        val coordFailBoth = GeminiFallbackCoordinator(clockMs = { failBothClk })
        val failCalls = mutableListOf<String>()
        val resFailBoth = coordFailBoth.executeWithFastFallback(
            configuredModel = "gemini-4-hydrogen",
            availableModels = catalog,
            capability = GeminiCapability.TEXT,
            operation = "teacher_note",
            overallTimeoutMs = GeminiProvider.TIMEOUT_TEACHER_NOTE_MS,
            firstAttemptBudgetMs = GeminiProvider.FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS
        ) { model, _ ->
            failCalls.add(model)
            failBothClk += 1_000L
            httpFail(model, "HTTP 503 (UNAVAILABLE)", 1_000L)
        }
        assertTrue(resFailBoth.result.isFailure)
        assertEquals(2, resFailBoth.attempts)
        assertEquals(listOf("gemini-4-hydrogen", "gemini-2.5-flash"), failCalls)
    }

    @Test
    fun `tts 429 arms 1-hour cooldown with Arabic parent note and clears on expiry or reset`() {
        var nowMs = 50_000_000L
        val logs = mutableListOf<String>()
        val coord = GeminiFallbackCoordinator(clockMs = { nowMs }, onDiagLog = { logs.add(it) })

        assertFalse(coord.isTtsInCooldown())
        assertNull(coord.ttsQuotaState.value.activeNoteAr(nowMs))

        coord.markTtsQuotaExhausted("word_tts", "gemini-3.8-flash-tts")
        assertTrue(coord.isTtsInCooldown())
        val note = coord.ttsQuotaState.value.activeNoteAr(nowMs)
        assertNotNull(note)
        assertTrue(note!!.contains("429"))
        assertTrue(note.contains("الفوترة") || note.contains("Billing"))
        assertTrue(note.contains("التسجيلات المدمجة"))
        assertTrue(logs.any { it.contains("TTS_QUOTA_429") })

        // Still in cooldown at 59 minutes
        nowMs += 59 * 60 * 1000L
        assertTrue(coord.isTtsInCooldown())

        // Expires after 1 hour
        nowMs += 2 * 60 * 1000L
        assertFalse(coord.isTtsInCooldown())
        assertNull(coord.ttsQuotaState.value.activeNoteAr(nowMs))

        // Reset clears immediately
        coord.markTtsQuotaExhausted("sentence_tts", "gemini-3.8-flash-tts")
        assertTrue(coord.isTtsInCooldown())
        coord.resetTtsQuotaCooldown()
        assertFalse(coord.isTtsInCooldown())
    }
}
