package com.example.data.ai

import android.content.Context
import android.util.Base64
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.EngineTranscript
import com.example.data.speech.SpeechListener
import com.example.data.speech.WavRecorder
import com.example.domain.dictation.checkDictation
import kotlinx.coroutines.Dispatchers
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

class GeminiProvider(
    private val context: Context,
    private val settingsDataStore: SettingsDataStore
) : AiProvider {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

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

            val body = JSONObject().apply {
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
                                            .put("mimeType", "audio/wav")
                                            .put("data", base64Wav)
                                    )
                                )
                        )
                    )
                )
                put("generationConfig", JSONObject().put("temperature", 0.0))
            }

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

        val body = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put("generationConfig", JSONObject().put("temperature", 0.4))
        }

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

        val body = JSONObject().apply {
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
                                        .put("mimeType", mime)
                                        .put("data", base64Img)
                                )
                            )
                    )
                )
            )
            put("generationConfig", JSONObject().put("temperature", 0.0))
        }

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

        if (modelId.startsWith("imagen", ignoreCase = true)) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:predict?key=$apiKey"
            val body = JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                put("parameters", JSONObject().put("sampleCount", 1).put("aspectRatio", "16:9"))
            }
            val result = executeJsonRequest(url, body)
            return@withContext result.mapCatching { json ->
                val predictions = json.optJSONArray("predictions")
                val b64 = predictions?.optJSONObject(0)?.optString("bytesBase64Encoded").orEmpty()
                if (b64.isBlank()) throw IllegalStateException("لم تُعد الخدمة صورة صالحة.")
                cachedFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                cachedFile
            }
        } else {
            val body = JSONObject().apply {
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
                    JSONObject().put("responseModalities", JSONArray().put("IMAGE"))
                )
            }
            return@withContext postGenerateContent(modelId, apiKey, body).mapCatching { json ->
                val b64 = extractInlineBytes(json, mimePrefix = "image/")
                    ?: throw IllegalStateException("لم تُعد الخدمة صورة صالحة.")
                cachedFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                cachedFile
            }
        }
    }

    override suspend fun generateTtsAudio(
        textId: String,
        text: String,
        modelId: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.filesDir, "tts_cache").apply { mkdirs() }
        val cachedFile = File(cacheDir, "${textId}.wav")
        if (cachedFile.exists() && cachedFile.length() > 44L) {
            return@withContext Result.success(cachedFile)
        }

        val apiKey = requireKeyAndEnabled().getOrElse { return@withContext Result.failure(it) }
        val body = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "اقرأ النص العربي التالي قراءة واضحة ومتأنية بالتشكيل الكامل:\n$text"))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", "Aoede")
                            )
                        )
                    )
            )
        }

        postGenerateContent(modelId, apiKey, body).mapCatching { json ->
            val part = findInlineDataPart(json, mimePrefix = "audio/")
                ?: throw IllegalStateException("الصوت غير متاح من النموذج المحدد.")
            val b64 = part.optString("data")
            val mime = part.optString("mimeType").lowercase()
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            if (mime.contains("wav")) {
                cachedFile.writeBytes(bytes)
            } else {
                // Gemini TTS returns raw PCM (24 kHz mono 16-bit LE) -> wrap with WAV header
                WavRecorder.writePcmAsWav(bytes, cachedFile, sampleRate = 24_000)
            }
            cachedFile
        }
    }

    private fun postGenerateContent(modelId: String, apiKey: String, body: JSONObject): Result<JSONObject> {
        val cleanModel = modelId.trim()
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$apiKey"
        return executeJsonRequest(url, body)
    }

    private fun executeJsonRequest(url: String, body: JSONObject): Result<JSONObject> {
        return try {
            val req = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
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
            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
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
