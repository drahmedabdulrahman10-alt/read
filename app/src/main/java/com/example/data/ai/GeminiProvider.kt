package com.example.data.ai

import android.content.Context
import android.util.Base64
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.EngineTranscript
import com.example.data.speech.SpeechListener
import com.example.data.speech.WavRecorder
import com.example.domain.dictation.checkDictation
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object GeminiRequestBuilder {
    const val BASE_MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    const val API_KEY_HEADER = "x-goog-api-key"
    const val DEFAULT_TTS_STYLE = "calm, clear, and steady"
    const val CONNECTION_TEST_TEXT_PROMPT = "أجب بكلمة نعم"
    const val CONNECTION_TEST_TTS_WORD = "مَرْحَبًا"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun cleanModelId(modelId: String): String =
        modelId.trim().removePrefix("models/")

    fun generateContentUrl(modelId: String): String =
        "$BASE_MODELS_URL/${cleanModelId(modelId)}:generateContent"

    fun imagenPredictUrl(modelId: String): String =
        "$BASE_MODELS_URL/${cleanModelId(modelId)}:predict"

    fun modelGetUrl(modelId: String): String =
        "$BASE_MODELS_URL/${cleanModelId(modelId)}"

    fun buildPostRequest(url: String, apiKey: String, body: JSONObject): Request =
        Request.Builder()
            .url(url)
            .header(API_KEY_HEADER, apiKey)
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

    fun buildGetRequest(url: String, apiKey: String): Request =
        Request.Builder()
            .url(url)
            .header(API_KEY_HEADER, apiKey)
            .get()
            .build()

    fun lowestThinkingConfigForModel(modelId: String?): JSONObject? {
        if (modelId.isNullOrBlank()) return null
        val clean = cleanModelId(modelId).lowercase()
        if (clean.isBlank() ||
            clean.contains("tts") ||
            clean.contains("image") ||
            clean.contains("imagen") ||
            clean.contains("banana")
        ) {
            return null
        }
        return when {
            // Gemini 4 family (e.g. gemini-4-hydrogen, gemini-4-carbon, gemini-4-argon):
            // API docs: supports "low", "medium", "high", "xhigh"; rejects "minimal" and thinkingBudget.
            clean.startsWith("gemini-4-") || clean == "gemini-4" -> {
                JSONObject().put("thinkingLevel", "low")
            }
            // Gemini 3 Flash / Flash-Lite variants documented to support "minimal"
            clean == "gemini-3-flash-preview" ||
                clean.startsWith("gemini-3-flash") ||
                clean.startsWith("gemini-3.1-flash-lite") ||
                clean.startsWith("gemini-3.5-flash-lite") ||
                clean.startsWith("gemini-3.6-flash") -> {
                JSONObject().put("thinkingLevel", "minimal")
            }
            // Gemini 3 Pro variants: lowest supported thinkingLevel is "low"
            clean.startsWith("gemini-3-pro") || clean.startsWith("gemini-3.1-pro") -> {
                JSONObject().put("thinkingLevel", "low")
            }
            // Gemini 2.5 Flash / Flash-Lite: thinkingBudget = 0 turns off thinking
            clean.startsWith("gemini-2.5-flash") -> {
                JSONObject().put("thinkingBudget", 0)
            }
            // Gemini 2.5 Pro: minimum allowed thinkingBudget is 128
            clean.startsWith("gemini-2.5-pro") -> {
                JSONObject().put("thinkingBudget", 128)
            }
            // Unknown / non-thinking models: omit rather than risk breaking the request
            else -> null
        }
    }

    fun buildInlineMediaBody(
        prompt: String,
        mimeType: String,
        base64Data: String,
        modelId: String? = null
    ): JSONObject =
        JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("text", prompt))
                            .put(
                                JSONObject().put(
                                    "inlineData",
                                    JSONObject()
                                        .put("mimeType", mimeType)
                                        .put("data", base64Data)
                                )
                            )
                    )
                )
            )
            lowestThinkingConfigForModel(modelId)?.let { thinkingCfg ->
                put("generationConfig", JSONObject().put("thinkingConfig", thinkingCfg))
            }
        }

    fun buildTextBody(
        prompt: String,
        responseMimeType: String? = null,
        modelId: String? = null
    ): JSONObject =
        JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            val thinkingCfg = lowestThinkingConfigForModel(modelId)
            if (!responseMimeType.isNullOrBlank() || thinkingCfg != null) {
                val genConfig = JSONObject()
                if (!responseMimeType.isNullOrBlank()) {
                    genConfig.put("responseMimeType", responseMimeType)
                }
                if (thinkingCfg != null) {
                    genConfig.put("thinkingConfig", thinkingCfg)
                }
                put("generationConfig", genConfig)
            }
        }

    fun wordCacheKey(word: String, modelId: String, voiceName: String): String {
        val raw = "${cleanModelId(modelId)}|${voiceName.trim()}|${word.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun parseSentenceAiFeedback(
        rawResponse: String,
        validNonCorrectPositions: Set<Int>
    ): SentenceAiFeedback {
        val trimmed = rawResponse.trim()
        if (trimmed.isEmpty()) {
            return SentenceAiFeedback(noteAr = "")
        }
        val unwrapped = trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        return runCatching {
            val obj = JSONObject(unwrapped)
            val note = obj.optString("noteAr").trim()
                .ifBlank { obj.optString("note").trim() }
            val arr = obj.optJSONArray("likelyCorrectPositions")
            val positions = mutableSetOf<Int>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pos = arr.optInt(i, -1)
                    if (pos in validNonCorrectPositions) {
                        positions.add(pos)
                    }
                }
            }
            SentenceAiFeedback(
                noteAr = note,
                likelyCorrectWordPositions = positions
            )
        }.getOrElse {
            SentenceAiFeedback(
                noteAr = unwrapped,
                likelyCorrectWordPositions = emptySet()
            )
        }
    }

    fun buildImageGenerateContentBody(prompt: String): JSONObject =
        JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                    .put("imageConfig", JSONObject().put("aspectRatio", "16:9"))
            )
        }

    fun supportsSpeechMetadata(modelId: String): Boolean {
        val clean = cleanModelId(modelId).lowercase()
        return !clean.startsWith("gemini-2.") && !clean.startsWith("gemini-3.1-")
    }

    fun buildTtsRequestBody(
        text: String,
        modelId: String,
        voiceName: String,
        style: String = DEFAULT_TTS_STYLE
    ): JSONObject {
        val defaults = GeminiModelsConfig()
        val effectiveVoice = voiceName.trim().ifBlank { defaults.ttsVoice }

        val textPart = JSONObject().put("text", text)
        if (supportsSpeechMetadata(modelId) && style.isNotBlank()) {
            textPart.put("speechMetadata", JSONObject().put("style", style))
        }

        val voiceConfig = if (
            effectiveVoice.startsWith("voice_") || effectiveVoice.startsWith("voicekey_")
        ) {
            JSONObject().put("voice", effectiveVoice)
        } else {
            JSONObject().put(
                "prebuiltVoiceConfig",
                JSONObject().put("voiceName", effectiveVoice)
            )
        }

        return JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(textPart))
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put("voiceConfig", voiceConfig)
                    )
            )
        }
    }

    fun isRiffWav(bytes: ByteArray): Boolean {
        return bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
    }
}

class GeminiProvider(
    private val context: Context,
    private val settingsDataStore: SettingsDataStore
) : AiProvider {

    private val _lastError = MutableStateFlow<GeminiDiagnosticError?>(null)
    override val lastError: StateFlow<GeminiDiagnosticError?> = _lastError.asStateFlow()

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(TIMEOUT_TRANSCRIPTION_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(TIMEOUT_TRANSCRIPTION_MS, TimeUnit.MILLISECONDS)
        .callTimeout(TIMEOUT_TRANSCRIPTION_MS, TimeUnit.MILLISECONDS)
        .build()

    private fun clientForTimeout(timeoutMs: Long): OkHttpClient {
        val connectMs = minOf(CONNECT_TIMEOUT_MS, timeoutMs)
        return baseClient.newBuilder()
            .connectTimeout(connectMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun recordFailure(
        operation: String,
        modelId: String,
        code: String,
        latencyMs: Long,
        messageAr: String,
        cause: Throwable? = null
    ): GeminiCallException {
        val diag = GeminiDiagnosticError(
            operation = operation,
            modelId = GeminiRequestBuilder.cleanModelId(modelId),
            code = code,
            latencyMs = latencyMs.coerceAtLeast(1L),
            messageAr = messageAr
        )
        _lastError.value = diag
        return GeminiCallException(diag, cause)
    }

    private data class TimedJsonResponse(
        val json: JSONObject,
        val latencyMs: Long
    )

    private suspend fun requireKeyAndEnabled(): Result<String> {
        val settings = settingsDataStore.settingsFlow.first()
        if (!settings.aiEnabled) {
            return Result.failure(IllegalStateException("ميزات الذكاء الاصطناعي متوقفة حاليًا في الإعدادات."))
        }
        val key = settingsDataStore.getDecryptedApiKey()
        if (key.isBlank()) {
            return Result.failure(IllegalStateException("لم يُدخَل مفتاح Gemini في إعدادات وليّ الأمر."))
        }
        return Result.success(key)
    }

    private suspend fun requireKeyOnly(): Result<String> {
        val key = settingsDataStore.getDecryptedApiKey()
        if (key.isBlank()) {
            return Result.failure(IllegalStateException("لم يُدخَل مفتاح Gemini في إعدادات وليّ الأمر."))
        }
        return Result.success(key)
    }

    override suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String> =
        withContext(Dispatchers.IO) {
            val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
            if (!wavFile.exists()) {
                return@withContext Result.failure(IllegalStateException("ملف الصوت غير موجود."))
            }

            val base64Wav = Base64.encodeToString(wavFile.readBytes(), Base64.NO_WRAP)
            val prompt = "Transcribe exactly what the speaker said in Arabic, word for word, including mistakes, repetitions and wrong words. Do not correct anything. Do not add words. Output only the transcript."
            val body = GeminiRequestBuilder.buildInlineMediaBody(
                prompt = prompt,
                mimeType = "audio/wav",
                base64Data = base64Wav,
                modelId = modelId
            )

            postGenerateContent(
                modelId = modelId,
                apiKey = apiKey,
                body = body,
                callTimeoutMs = TIMEOUT_TRANSCRIPTION_MS,
                operation = "transcribe"
            ).mapCatching { timed ->
                ensureValidTextResponse(timed, operation = "transcribe", modelId = modelId, allowEmptySpeech = true)
            }
        }

    override suspend fun generateCoachFeedback(
        mistakesSummary: String,
        modelId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        val prompt = """
أنت مدرّب قراءة وإملاء هادئ ومشجّع لليافعين (10-16 سنة).
بناءً على سجل الأخطاء النصي التالي فقط، اكتب جملتين أو ثلاث جمل قصيرة ومحددة باللغة العربية الفصحى المبسّطة:
- اشرح النمط المتكرر بلطف ودون أحكام قاسية.
- اقترح تدريبًا عمليًا واحدًا واضحًا.
السجل:
$mistakesSummary
        """.trimIndent()

        val body = GeminiRequestBuilder.buildTextBody(prompt, modelId = modelId)

        postGenerateContent(
            modelId = modelId,
            apiKey = apiKey,
            body = body,
            callTimeoutMs = TIMEOUT_TEACHER_NOTE_MS,
            operation = "coach"
        ).mapCatching { timed ->
            ensureValidTextResponse(timed, operation = "coach", modelId = modelId)
        }
    }

    override suspend fun generateSentenceReadingFeedback(
        expectedSentence: String,
        verbatimTranscript: String,
        wordResults: List<WordResult>,
        modelId: String
    ): Result<SentenceAiFeedback> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        val nonCorrectPositions = wordResults
            .filter { it.status != WordStatus.CORRECT }
            .map { it.position }
            .toSet()

        val perWordLines = wordResults.joinToString("\n") { w ->
            val statusAr = when (w.status) {
                WordStatus.CORRECT -> "صحيحة"
                WordStatus.WRONG -> "خطأ"
                WordStatus.SKIPPED -> "ناقصة"
            }
            "[${w.position}] الكلمة المطلوبة: ${w.expectedWord} | حكم الكود: $statusAr | ما سُمع: ${w.heardWord ?: "—"}"
        }

        val prompt = """
أنت معلّم قراءة عربي لطيف ودقيق تخاطب ناشئًا (10-16 سنة) بالعربية الفصحى المبسّطة.
أمامك الجملة المطلوبة بالتشكيل، والتفريغ الحرفي لما سُمع، وحكم الكود على كل كلمة:
الجملة المطلوبة: $expectedSentence
ما سُمع حرفيًا: $verbatimTranscript
نتيجة الكلمات:
$perWordLines

أجب بكائن JSON فقط بالشكل التالي:
{"noteAr": "...", "likelyCorrectPositions": []}
القواعد:
- في "noteAr": اكتب جملة واحدة أو جملتين قصيرتين فقط بالعربية البسيطة: وضّح ما الكلمة التي أخطأ في قراءتها وكيف ينطقها نطقًا سليمًا (مثل الحركة الصحيحة)، وإن لاحظت أن الكود ربما كان متشددًا بسبب قصور محرّك التعرّف على الكلام فأشر إلى ذلك بلطف بوصفه اقتراحًا فقط. إن كانت القراءة سليمة فاكتب جملة تشجيعية هادئة قصيرة.
- في "likelyCorrectPositions": ضع أرقام المواضع (position) من الكلمات غير الصحيحة فقط إذا رجّحت من النص المسموع أن المتعلّم قرأها صحيحة لكن محرّك الاستماع أساء كتابتها؛ وإلا اتركها مصفوفة فارغة [].
        """.trimIndent()

        val body = GeminiRequestBuilder.buildTextBody(
            prompt = prompt,
            responseMimeType = "application/json",
            modelId = modelId
        )
        postGenerateContent(
            modelId = modelId,
            apiKey = apiKey,
            body = body,
            callTimeoutMs = TIMEOUT_TEACHER_NOTE_MS,
            operation = "teacher_note"
        ).mapCatching { timed ->
            val raw = ensureValidTextResponse(timed, operation = "teacher_note", modelId = modelId)
            val unwrapped = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            if (unwrapped.startsWith("{")) {
                try {
                    JSONObject(unwrapped)
                } catch (je: JSONException) {
                    throw recordFailure(
                        operation = "teacher_note",
                        modelId = modelId,
                        code = "parse_error (malformed_json)",
                        latencyMs = timed.latencyMs,
                        messageAr = "تعذّر قراءة ملاحظة المعلّم الذكي.",
                        cause = je
                    )
                }
            }
            val parsed = GeminiRequestBuilder.parseSentenceAiFeedback(raw, nonCorrectPositions)
            if (parsed.noteAr.isBlank()) {
                throw recordFailure(
                    operation = "teacher_note",
                    modelId = modelId,
                    code = "parse_error (empty_note)",
                    latencyMs = timed.latencyMs,
                    messageAr = "لم يُرجع المعلّم الذكي ملاحظة واضحة."
                )
            }
            parsed
        }
    }

    override suspend fun generateParentSmartSummary(
        aggregatedReport: String,
        modelId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyOnly().getOrElse { return@withContext Result.failure(it) }
        val prompt = """
أنت مستشار تربوي لتعليم القراءة والإملاء بالعربية لليافعين، تخاطب وليّ الأمر بعربية واضحة وموجزة ومطمئنة.
بناءً على بيانات آخر 14 يومًا التالية فقط (نصوص وأرقام دون صوت)، اكتب ملخّصًا قصيرًا منظمًا يشمل:
1) نقاط القوة: ما يُجيده المتعلّم أو يظهر فيه التزام وتحسّن.
2) أهم 3 أنماط تحتاج تركيزًا: أبرز 3 أنماط أخطاء متكررة في القراءة أو الإملاء (أو ما يتوفر منها).
3) اقتراحان عمليّان للتدريب: خطوتان بسيطتان ومحددتان للتدريب اليومي في البيت.
تجنّب رموز الماركداون مثل ** أو ###، واجعل النص مريحًا للقراءة المباشرة.
بيانات آخر 14 يومًا:
$aggregatedReport
        """.trimIndent()

        val body = GeminiRequestBuilder.buildTextBody(prompt, modelId = modelId)
        postGenerateContent(
            modelId = modelId,
            apiKey = apiKey,
            body = body,
            callTimeoutMs = TIMEOUT_PARENT_SUMMARY_MS,
            operation = "parent_summary"
        ).mapCatching { timed ->
            ensureValidTextResponse(timed, operation = "parent_summary", modelId = modelId)
        }
    }

    override suspend fun suggestPaperMistakes(
        imageFile: File,
        expectedText: String,
        modelId: String
    ): Result<PaperAnalysisResult> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        if (!imageFile.exists()) {
            return@withContext Result.failure(IllegalStateException("ملف الصورة غير موجود."))
        }

        val mime = if (imageFile.extension.lowercase() == "png") "image/png" else "image/jpeg"
        val base64Img = Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP)
        val prompt = """
Transcribe exactly what is written in Arabic in this handwritten photo, letter by letter, keeping spelling mistakes; do not correct anything. Output only the exact Arabic words written by the student, separated by spaces.
        """.trimIndent()

        val body = GeminiRequestBuilder.buildInlineMediaBody(
            prompt = prompt,
            mimeType = mime,
            base64Data = base64Img,
            modelId = modelId
        )

        postGenerateContent(
            modelId = modelId,
            apiKey = apiKey,
            body = body,
            callTimeoutMs = TIMEOUT_TRANSCRIPTION_MS,
            operation = "paper_vision"
        ).mapCatching { timed ->
            val rawTranscript = ensureValidTextResponse(
                timed,
                operation = "paper_vision",
                modelId = modelId,
                allowEmptySpeech = true
            )
            val dictationCheck = checkDictation(expectedText, rawTranscript)
            val suggestions = dictationCheck
                .filter { !it.isCorrect }
                .map { res ->
                    PaperMistakeSuggestion(
                        expectedWord = res.expectedWord,
                        observedWord = res.typedWord ?: "—",
                        reasonAr = res.category?.labelAr ?: "مراجعة إملائية"
                    )
                }
            PaperAnalysisResult(
                rawTranscription = rawTranscript,
                suggestions = suggestions
            )
        }
    }

    override suspend fun generateStoryIllustration(
        textId: String,
        title: String,
        storyText: String,
        modelId: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.filesDir, "illustrations").apply { mkdirs() }
        val cachedFile = File(cacheDir, "${textId}.png")
        if (cachedFile.exists() && cachedFile.length() > 0L) {
            return@withContext Result.success(cachedFile)
        }

        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        val prompt = "Flat, calm, modern editorial illustration suitable for teenagers depicting the Arabic story \"$title\": $storyText. Warm cream, cobalt blue, and muted terracotta palette. Strictly no text, no letters, no Arabic or English words inside the image."
        val cleanModel = GeminiRequestBuilder.cleanModelId(modelId)

        if (cleanModel.startsWith("imagen", ignoreCase = true)) {
            val url = GeminiRequestBuilder.imagenPredictUrl(cleanModel)
            val body = JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                put("parameters", JSONObject().put("sampleCount", 1).put("aspectRatio", "16:9"))
            }
            val result = executeJsonRequest(
                req = GeminiRequestBuilder.buildPostRequest(url, apiKey, body),
                callTimeoutMs = TIMEOUT_ILLUSTRATION_MS,
                operation = "illustration",
                modelId = cleanModel
            )
            return@withContext result.mapCatching { timed ->
                val predictions = timed.json.optJSONArray("predictions")
                val b64 = predictions?.optJSONObject(0)?.optString("bytesBase64Encoded").orEmpty()
                if (b64.isBlank()) {
                    throw recordFailure(
                        operation = "illustration",
                        modelId = cleanModel,
                        code = "parse_error (empty_image)",
                        latencyMs = timed.latencyMs,
                        messageAr = "لم تُعد الخدمة صورة صالحة."
                    )
                }
                cachedFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                cachedFile
            }
        } else {
            val body = GeminiRequestBuilder.buildImageGenerateContentBody(prompt)
            return@withContext postGenerateContent(
                modelId = cleanModel,
                apiKey = apiKey,
                body = body,
                callTimeoutMs = TIMEOUT_ILLUSTRATION_MS,
                operation = "illustration"
            ).mapCatching { timed ->
                val b64 = extractInlineBytes(timed.json, mimePrefix = "image/")
                    ?: throw recordFailure(
                        operation = "illustration",
                        modelId = cleanModel,
                        code = "parse_error (missing_image_part)",
                        latencyMs = timed.latencyMs,
                        messageAr = "لم تُعد الخدمة صورة صالحة."
                    )
                cachedFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                cachedFile
            }
        }
    }

    override suspend fun generateTtsAudio(
        textId: String,
        sentenceIndex: Int,
        text: String,
        modelId: String,
        voiceName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.filesDir, "tts_cache").apply { mkdirs() }
        val cachedFile = File(cacheDir, "${textId}_${sentenceIndex}.wav")
        if (cachedFile.exists() && cachedFile.length() > 44L) {
            return@withContext Result.success(cachedFile)
        }

        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        val body = GeminiRequestBuilder.buildTtsRequestBody(
            text = text,
            modelId = modelId,
            voiceName = voiceName
        )

        postGenerateContent(
            modelId = modelId,
            apiKey = apiKey,
            body = body,
            callTimeoutMs = TIMEOUT_SENTENCE_TTS_MS,
            operation = "sentence_tts"
        ).mapCatching { timed ->
            saveAudioResponseToWav(
                timed = timed,
                operation = "sentence_tts",
                modelId = modelId,
                cacheDir = cacheDir,
                prefix = "${textId}_${sentenceIndex}",
                cachedFile = cachedFile
            )
        }
    }

    override suspend fun generateWordTtsAudio(
        word: String,
        modelId: String,
        voiceName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val clean = word.trim()
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("الكلمة فارغة."))
        }
        val cacheDir = File(context.filesDir, "tts_words").apply { mkdirs() }
        val hash = GeminiRequestBuilder.wordCacheKey(clean, modelId, voiceName)
        val cachedFile = File(cacheDir, "w_${hash}.wav")
        if (cachedFile.exists() && cachedFile.length() > 44L) {
            return@withContext Result.success(cachedFile)
        }

        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        val body = GeminiRequestBuilder.buildTtsRequestBody(
            text = clean,
            modelId = modelId,
            voiceName = voiceName
        )

        postGenerateContent(
            modelId = modelId,
            apiKey = apiKey,
            body = body,
            callTimeoutMs = TIMEOUT_WORD_TTS_MS,
            operation = "word_tts"
        ).mapCatching { timed ->
            saveAudioResponseToWav(
                timed = timed,
                operation = "word_tts",
                modelId = modelId,
                cacheDir = cacheDir,
                prefix = "w_$hash",
                cachedFile = cachedFile
            )
        }
    }

    private fun ensureValidTextResponse(
        timed: TimedJsonResponse,
        operation: String,
        modelId: String,
        allowEmptySpeech: Boolean = false
    ): String {
        val candidates = timed.json.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blockReason = timed.json.optJSONObject("promptFeedback")
                ?.optString("blockReason")
                ?.takeIf { it.isNotBlank() }
            val detail = if (blockReason != null) "no_candidates:$blockReason" else "no_candidates"
            throw recordFailure(
                operation = operation,
                modelId = modelId,
                code = "parse_error ($detail)",
                latencyMs = timed.latencyMs,
                messageAr = "لم يُرجع النموذج استجابة صالحة."
            )
        }
        val text = extractText(timed.json).trim()
        if (text.isEmpty() && !allowEmptySpeech) {
            val finishReason = candidates.optJSONObject(0)?.optString("finishReason").orEmpty()
            val detail = if (finishReason.isNotBlank()) "empty_text:$finishReason" else "empty_text"
            throw recordFailure(
                operation = operation,
                modelId = modelId,
                code = "parse_error ($detail)",
                latencyMs = timed.latencyMs,
                messageAr = "لم يُرجع النموذج نصًا."
            )
        }
        return text
    }

    private fun saveAudioResponseToWav(
        timed: TimedJsonResponse,
        operation: String,
        modelId: String,
        cacheDir: File,
        prefix: String,
        cachedFile: File
    ): File {
        val part = findInlineDataPart(timed.json, mimePrefix = "audio/")
            ?: throw recordFailure(
                operation = operation,
                modelId = modelId,
                code = "parse_error (missing_audio_part)",
                latencyMs = timed.latencyMs,
                messageAr = "الصوت غير متاح من النموذج المحدد."
            )
        val b64 = part.optString("data")
        if (b64.isBlank()) {
            throw recordFailure(
                operation = operation,
                modelId = modelId,
                code = "parse_error (empty_audio_data)",
                latencyMs = timed.latencyMs,
                messageAr = "الصوت غير متاح من النموذج المحدد."
            )
        }
        val mime = part.optString("mimeType").lowercase()
        val bytes = try {
            Base64.decode(b64, Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            throw recordFailure(
                operation = operation,
                modelId = modelId,
                code = "parse_error (invalid_base64_audio)",
                latencyMs = timed.latencyMs,
                messageAr = "تعذّر فك ترميز الملف الصوتي.",
                cause = e
            )
        }

        val tempFile = File(cacheDir, "${prefix}_${System.nanoTime()}.wav.tmp")
        try {
            if (mime.contains("wav") || GeminiRequestBuilder.isRiffWav(bytes)) {
                tempFile.writeBytes(bytes)
            } else {
                // Raw 24 kHz 16-bit mono PCM -> wrap with WAV header
                WavRecorder.writePcmAsWav(bytes, tempFile, sampleRate = 24_000)
            }
            if (!tempFile.renameTo(cachedFile)) {
                tempFile.copyTo(cachedFile, overwrite = true)
                tempFile.delete()
            }
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
        return cachedFile
    }

    private enum class ProbeKind { TEXT, IMAGE_META, TTS }

    private data class ModelProbe(val kind: ProbeKind, val modelId: String)

    override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> =
        withContext(Dispatchers.IO) {
            val defaults = GeminiModelsConfig()
            val textModels = listOf(
                config.transcriptionModel.trim().ifBlank { defaults.transcriptionModel },
                config.coachModel.trim().ifBlank { defaults.coachModel },
                config.visionModel.trim().ifBlank { defaults.visionModel }
            ).map { GeminiRequestBuilder.cleanModelId(it) }.distinct()

            val imageModel = GeminiRequestBuilder.cleanModelId(
                config.imageModel.trim().ifBlank { defaults.imageModel }
            )
            val ttsModel = GeminiRequestBuilder.cleanModelId(
                config.ttsModel.trim().ifBlank { defaults.ttsModel }
            )
            val voice = config.ttsVoice.trim().ifBlank { defaults.ttsVoice }

            val probes = buildList {
                textModels.forEach { add(ModelProbe(ProbeKind.TEXT, it)) }
                add(ModelProbe(ProbeKind.IMAGE_META, imageModel))
                add(ModelProbe(ProbeKind.TTS, ttsModel))
            }.distinct()

            val apiKey = try {
                settingsDataStore.getDecryptedApiKey()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                ""
            }

            if (apiKey.isBlank()) {
                val missingKeyMsg = "لم يُدخَل مفتاح Gemini في إعدادات وليّ الأمر."
                return@withContext probes.map { probe ->
                    ModelConnectionResult(
                        modelId = probe.modelId,
                        isWorking = false,
                        errorAr = missingKeyMsg
                    )
                }
            }

            coroutineScope {
                probes.map { probe ->
                    async {
                        runSingleProbe(probe, apiKey, voice)
                    }
                }.awaitAll()
            }
        }

    private fun runSingleProbe(
        probe: ModelProbe,
        apiKey: String,
        voiceName: String
    ): ModelConnectionResult {
        return try {
            when (probe.kind) {
                ProbeKind.TEXT -> {
                    val body = GeminiRequestBuilder.buildTextBody(
                        prompt = GeminiRequestBuilder.CONNECTION_TEST_TEXT_PROMPT,
                        modelId = probe.modelId
                    )
                    postGenerateContent(
                        modelId = probe.modelId,
                        apiKey = apiKey,
                        body = body,
                        callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                        operation = "probe_text"
                    ).fold(
                        onSuccess = { timed ->
                            val hasCandidates = (timed.json.optJSONArray("candidates")?.length() ?: 0) > 0
                            if (hasCandidates) {
                                ModelConnectionResult(modelId = probe.modelId, isWorking = true)
                            } else {
                                recordFailure(
                                    operation = "probe_text",
                                    modelId = probe.modelId,
                                    code = "parse_error (no_candidates)",
                                    latencyMs = timed.latencyMs,
                                    messageAr = "لم يُرجع النموذج استجابة صالحة."
                                )
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = false,
                                    errorAr = "لم يُرجع النموذج استجابة صالحة."
                                )
                            }
                        },
                        onFailure = { err ->
                            ModelConnectionResult(
                                modelId = probe.modelId,
                                isWorking = false,
                                errorAr = err.message ?: "تعذّر الاتصال بالنموذج."
                            )
                        }
                    )
                }

                ProbeKind.IMAGE_META -> {
                    val url = GeminiRequestBuilder.modelGetUrl(probe.modelId)
                    val req = GeminiRequestBuilder.buildGetRequest(url, apiKey)
                    executeJsonRequest(
                        req = req,
                        callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                        operation = "probe_image",
                        modelId = probe.modelId
                    ).fold(
                        onSuccess = { timed ->
                            if (timed.json.optString("name").isNotBlank()) {
                                ModelConnectionResult(modelId = probe.modelId, isWorking = true)
                            } else {
                                recordFailure(
                                    operation = "probe_image",
                                    modelId = probe.modelId,
                                    code = "parse_error (missing_model_name)",
                                    latencyMs = timed.latencyMs,
                                    messageAr = "تعذّر التحقق من بيانات النموذج."
                                )
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = false,
                                    errorAr = "تعذّر التحقق من بيانات النموذج."
                                )
                            }
                        },
                        onFailure = { err ->
                            ModelConnectionResult(
                                modelId = probe.modelId,
                                isWorking = false,
                                errorAr = err.message ?: "تعذّر الوصول للنموذج المحدد."
                            )
                        }
                    )
                }

                ProbeKind.TTS -> {
                    val body = GeminiRequestBuilder.buildTtsRequestBody(
                        text = GeminiRequestBuilder.CONNECTION_TEST_TTS_WORD,
                        modelId = probe.modelId,
                        voiceName = voiceName
                    )
                    postGenerateContent(
                        modelId = probe.modelId,
                        apiKey = apiKey,
                        body = body,
                        callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                        operation = "probe_tts"
                    ).fold(
                        onSuccess = { timed ->
                            val audioPart = findInlineDataPart(timed.json, mimePrefix = "audio/")
                            if (audioPart != null && audioPart.optString("data").isNotBlank()) {
                                ModelConnectionResult(modelId = probe.modelId, isWorking = true)
                            } else {
                                recordFailure(
                                    operation = "probe_tts",
                                    modelId = probe.modelId,
                                    code = "parse_error (missing_audio_part)",
                                    latencyMs = timed.latencyMs,
                                    messageAr = "الصوت غير متاح من النموذج المحدد."
                                )
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = false,
                                    errorAr = "الصوت غير متاح من النموذج المحدد."
                                )
                            }
                        },
                        onFailure = { err ->
                            ModelConnectionResult(
                                modelId = probe.modelId,
                                isWorking = false,
                                errorAr = err.message ?: "تعذّر الاتصال بنموذج الصوت."
                            )
                        }
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ModelConnectionResult(
                modelId = probe.modelId,
                isWorking = false,
                errorAr = "تعذّر إتمام اختبار الاتصال حاليًا."
            )
        }
    }

    private fun postGenerateContent(
        modelId: String,
        apiKey: String,
        body: JSONObject,
        callTimeoutMs: Long = TIMEOUT_TRANSCRIPTION_MS,
        operation: String = "generateContent"
    ): Result<TimedJsonResponse> {
        val url = GeminiRequestBuilder.generateContentUrl(modelId)
        val req = GeminiRequestBuilder.buildPostRequest(url, apiKey, body)
        return executeJsonRequest(req, callTimeoutMs, operation, modelId)
    }

    private fun executeJsonRequest(
        req: Request,
        callTimeoutMs: Long,
        operation: String,
        modelId: String
    ): Result<TimedJsonResponse> {
        val startNs = System.nanoTime()
        fun elapsedMs(): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        return try {
            val callClient = clientForTimeout(callTimeoutMs)
            callClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val latency = elapsedMs()
                if (!resp.isSuccessful) {
                    val apiStatus = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("status")
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    val code = if (apiStatus != null) "HTTP ${resp.code} ($apiStatus)" else "HTTP ${resp.code}"
                    val friendly = when (resp.code) {
                        400, 404 -> "تعذّر الوصول للنموذج المحدد (${resp.code})."
                        401, 403 -> "مفتاح Gemini غير صالح أو تنقصه الصلاحية (${resp.code})."
                        429 -> "تم تجاوز حد الاستخدام المؤقت (429)."
                        else -> "الخدمة الذكية مشغولة حاليًا (${resp.code})."
                    }
                    return Result.failure(
                        recordFailure(operation, modelId, code, latency, friendly)
                    )
                }
                val parsedJson = try {
                    JSONObject(raw)
                } catch (je: JSONException) {
                    return Result.failure(
                        recordFailure(
                            operation = operation,
                            modelId = modelId,
                            code = "parse_error (invalid_json)",
                            latencyMs = latency,
                            messageAr = "تعذّر قراءة استجابة الخدمة الذكية.",
                            cause = je
                        )
                    )
                }
                Result.success(TimedJsonResponse(parsedJson, latency))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            Result.failure(
                recordFailure(
                    operation = operation,
                    modelId = modelId,
                    code = "timeout",
                    latencyMs = elapsedMs(),
                    messageAr = "انتهت مهلة الاتصال بالخدمة الذكية.",
                    cause = e
                )
            )
        } catch (e: InterruptedIOException) {
            Result.failure(
                recordFailure(
                    operation = operation,
                    modelId = modelId,
                    code = "timeout",
                    latencyMs = elapsedMs(),
                    messageAr = "انتهت مهلة الاتصال بالخدمة الذكية.",
                    cause = e
                )
            )
        } catch (e: IOException) {
            Result.failure(
                recordFailure(
                    operation = operation,
                    modelId = modelId,
                    code = "network (${e.javaClass.simpleName})",
                    latencyMs = elapsedMs(),
                    messageAr = "لا يتوفر اتصال بالإنترنت.",
                    cause = e
                )
            )
        } catch (e: Exception) {
            Result.failure(
                recordFailure(
                    operation = operation,
                    modelId = modelId,
                    code = "error (${e.javaClass.simpleName})",
                    latencyMs = elapsedMs(),
                    messageAr = "تعذّر الاتصال بالخدمة الذكية حاليًا.",
                    cause = e
                )
            )
        }
    }

    private fun extractText(json: JSONObject): String {
        val candidates = json.optJSONArray("candidates") ?: return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val t = part.optString("text")
            if (t.isNotBlank()) sb.append(t)
        }
        return sb.toString()
    }

    private fun extractInlineBytes(json: JSONObject, mimePrefix: String): String? {
        return findInlineDataPart(json, mimePrefix)?.optString("data")?.takeIf { it.isNotBlank() }
    }

    private fun findInlineDataPart(json: JSONObject, mimePrefix: String): JSONObject? {
        val candidates = json.optJSONArray("candidates") ?: return null
        val first = candidates.optJSONObject(0) ?: return null
        val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            val mime = inline.optString("mimeType").lowercase()
            if (mime.startsWith(mimePrefix)) {
                return inline
            }
        }
        return null
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val TIMEOUT_TRANSCRIPTION_MS = 45_000L
        const val TIMEOUT_TEACHER_NOTE_MS = 30_000L
        const val TIMEOUT_SENTENCE_TTS_MS = 40_000L
        const val TIMEOUT_WORD_TTS_MS = 20_000L
        const val TIMEOUT_PARENT_SUMMARY_MS = 60_000L
        const val TIMEOUT_CONNECTION_TEST_MS = 20_000L
        const val TIMEOUT_ILLUSTRATION_MS = 60_000L
    }
}

class GeminiListener(
    private val aiProvider: AiProvider,
    private val settingsDataStore: SettingsDataStore
) : SpeechListener {
    override suspend fun transcribe(wavFile: File?): EngineTranscript {
        if (wavFile == null || !wavFile.exists()) {
            return EngineTranscript(primary = "", errorMessage = "ملف WAV غير متوفر لإرساله إلى Gemini.")
        }
        val models = settingsDataStore.settingsFlow.first().modelsConfig
        return aiProvider.transcribeAudio(wavFile, models.transcriptionModel).fold(
            onSuccess = { text ->
                EngineTranscript(
                    primary = text,
                    alternatives = if (text.isNotBlank()) listOf(text) else emptyList()
                )
            },
            onFailure = { err ->
                val detailedMsg = (err as? GeminiCallException)?.diagnostic?.let { diag ->
                    "${diag.code} (${diag.latencyMs}ms) — ${diag.messageAr}"
                } ?: (err.message ?: "تعذّر التفريغ عبر Gemini.")
                EngineTranscript(
                    primary = "",
                    errorMessage = detailedMsg
                )
            }
        )
    }
}
