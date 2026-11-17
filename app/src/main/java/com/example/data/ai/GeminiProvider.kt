package com.example.data.ai

import android.content.Context
import android.util.Base64
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.EngineTranscript
import com.example.data.speech.SpeechListener
import com.example.data.speech.WavRecorder
import com.example.domain.dictation.checkDictation
import com.example.domain.model.GeminiModelsConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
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

    fun buildInlineMediaBody(prompt: String, mimeType: String, base64Data: String): JSONObject =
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
        }

    fun buildTextBody(prompt: String): JSONObject =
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

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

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

    override suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String> =
        withContext(Dispatchers.IO) {
            val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
            if (!wavFile.exists()) {
                return@withContext Result.failure(IllegalStateException("ملف الصوت غير موجود."))
            }

            val base64Wav = Base64.encodeToString(wavFile.readBytes(), Base64.NO_WRAP)
            val prompt = "Transcribe exactly what the speaker said in Arabic, word for word, including mistakes, repetitions and wrong words. Do not correct anything. Do not add words. Output only the transcript."
            val body = GeminiRequestBuilder.buildInlineMediaBody(prompt, "audio/wav", base64Wav)

            postGenerateContent(modelId, apiKey, body).map { json ->
                extractText(json).trim()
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

        val body = GeminiRequestBuilder.buildTextBody(prompt)

        postGenerateContent(modelId, apiKey, body).map { json ->
            extractText(json).trim()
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

        val body = GeminiRequestBuilder.buildInlineMediaBody(prompt, mime, base64Img)

        postGenerateContent(modelId, apiKey, body).map { json ->
            val rawTranscript = extractText(json).trim()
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
            val result = executeJsonRequest(GeminiRequestBuilder.buildPostRequest(url, apiKey, body))
            return@withContext result.mapCatching { json ->
                val predictions = json.optJSONArray("predictions")
                val b64 = predictions?.optJSONObject(0)?.optString("bytesBase64Encoded").orEmpty()
                if (b64.isBlank()) throw IllegalStateException("لم تُعد الخدمة صورة صالحة.")
                cachedFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                cachedFile
            }
        } else {
            val body = GeminiRequestBuilder.buildImageGenerateContentBody(prompt)
            return@withContext postGenerateContent(cleanModel, apiKey, body).mapCatching { json ->
                val b64 = extractInlineBytes(json, mimePrefix = "image/")
                    ?: throw IllegalStateException("لم تُعد الخدمة صورة صالحة.")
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

        postGenerateContent(modelId, apiKey, body).mapCatching { json ->
            val part = findInlineDataPart(json, mimePrefix = "audio/")
                ?: throw IllegalStateException("الصوت غير متاح من النموذج المحدد.")
            val b64 = part.optString("data")
            if (b64.isBlank()) throw IllegalStateException("الصوت غير متاح من النموذج المحدد.")
            val mime = part.optString("mimeType").lowercase()
            val bytes = Base64.decode(b64, Base64.DEFAULT)

            val tempFile = File(cacheDir, "${textId}_${sentenceIndex}_${System.nanoTime()}.wav.tmp")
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
            cachedFile
        }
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
                        GeminiRequestBuilder.CONNECTION_TEST_TEXT_PROMPT
                    )
                    postGenerateContent(probe.modelId, apiKey, body).fold(
                        onSuccess = { json ->
                            val hasCandidates = (json.optJSONArray("candidates")?.length() ?: 0) > 0
                            if (hasCandidates) {
                                ModelConnectionResult(modelId = probe.modelId, isWorking = true)
                            } else {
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
                    executeJsonRequest(req).fold(
                        onSuccess = { json ->
                            if (json.optString("name").isNotBlank()) {
                                ModelConnectionResult(modelId = probe.modelId, isWorking = true)
                            } else {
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
                    postGenerateContent(probe.modelId, apiKey, body).fold(
                        onSuccess = { json ->
                            val audioPart = findInlineDataPart(json, mimePrefix = "audio/")
                            if (audioPart != null && audioPart.optString("data").isNotBlank()) {
                                ModelConnectionResult(modelId = probe.modelId, isWorking = true)
                            } else {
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
        } catch (t: Throwable) {
            ModelConnectionResult(
                modelId = probe.modelId,
                isWorking = false,
                errorAr = "حدث خطأ غير متوقع: ${t.localizedMessage ?: "تعذّر الاختبار"}"
            )
        }
    }

    private fun postGenerateContent(modelId: String, apiKey: String, body: JSONObject): Result<JSONObject> {
        val url = GeminiRequestBuilder.generateContentUrl(modelId)
        val req = GeminiRequestBuilder.buildPostRequest(url, apiKey, body)
        return executeJsonRequest(req)
    }

    private fun executeJsonRequest(req: Request): Result<JSONObject> {
        return try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val friendly = when (resp.code) {
                        400, 404 -> "تعذّر الوصول للنموذج المحدد، تأكد من اسم النموذج في الإعدادات."
                        401, 403 -> "مفتاح Gemini غير صالح أو تنقصه الصلاحية."
                        429 -> "تم تجاوز حد الاستخدام (Quota)، سنواصل بالوضع المحلي دون انقطاع."
                        else -> "تعذّر الاتصال بخدمة Gemini (${resp.code})، سنكمل بالوضع المحلي."
                    }
                    return Result.failure(IllegalStateException(friendly))
                }
                Result.success(JSONObject(raw))
            }
        } catch (_: IOException) {
            Result.failure(IllegalStateException("لا يوجد اتصال بالإنترنت، سنكمل بالوضع المحلي."))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("حدث خطأ غير متوقع مع Gemini: ${e.localizedMessage}"))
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
                EngineTranscript(
                    primary = "",
                    errorMessage = err.message ?: "تعذّر التفريغ عبر Gemini."
                )
            }
        )
    }
}
