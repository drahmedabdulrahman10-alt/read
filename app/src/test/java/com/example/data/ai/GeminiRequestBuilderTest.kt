package com.example.data.ai

import com.example.domain.model.GeminiModelsConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiRequestBuilderTest {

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
    fun `default model config uses current Gemini model IDs and calm voice`() {
        val defaults = GeminiModelsConfig()
        assertEquals("gemini-4-hydrogen", defaults.transcriptionModel)
        assertEquals("gemini-4-hydrogen", defaults.coachModel)
        assertEquals("gemini-4-hydrogen", defaults.visionModel)
        assertEquals("gemini-nano-banana-2.1", defaults.imageModel)
        assertEquals("gemini-3.8-flash-tts", defaults.ttsModel)
        assertEquals("Vindemiatrix", defaults.ttsVoice)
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
}
