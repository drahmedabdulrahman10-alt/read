package com.example.data.ai

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.KeystoreCrypto
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.AudioSpeechGate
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class GeminiCapability {
    TEXT,
    AUDIO_TRANSCRIPTION,
    VISION,
    TTS,
    IMAGE_GENERATION
}

data class GeminiModelInfo(
    val id: String,
    val supportedMethods: Set<String> = emptySet(),
    val displayName: String = ""
)

/**
 * Central, side-effect-free access rules for Gemini calls.
 * - Every call needs AI enabled (and a key, checked by the provider).
 * - Calls that upload child-generated audio/images additionally need the parent's explicit consent.
 */
internal object GeminiAccessGuard {
    const val AI_DISABLED_MESSAGE_AR = "ميزات الذكاء الاصطناعي متوقفة حاليًا في الإعدادات."
    const val MISSING_KEY_MESSAGE_AR = "لم يُدخَل مفتاح Gemini في إعدادات وليّ الأمر."
    const val CHILD_DATA_CONSENT_MESSAGE_AR =
        "لم يوافق وليّ الأمر على إرسال صوت الطفل أو صوره إلى Gemini؛ يعمل التطبيق على الجهاز فقط."

    enum class Denial(val logCode: String, val messageAr: String) {
        AI_DISABLED("ai_disabled", AI_DISABLED_MESSAGE_AR),
        CHILD_DATA_CONSENT_MISSING("child_data_consent_missing", CHILD_DATA_CONSENT_MESSAGE_AR),
        MISSING_KEY("missing_key", MISSING_KEY_MESSAGE_AR)
    }

    /** Returns null when the call may proceed (key presence is checked separately), else the reason. */
    fun checkSettings(settings: AppSettings, requiresChildDataConsent: Boolean): Denial? = when {
        !settings.aiEnabled -> Denial.AI_DISABLED
        requiresChildDataConsent && !settings.childDataAiConsent -> Denial.CHILD_DATA_CONSENT_MISSING
        else -> null
    }
}

internal object PreferIpv4Dns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        if (addresses.size <= 1) return addresses
        // OkHttp 4.10.0 lacks Happy Eyeballs (fastFallback) and connects serially per address.
        // Putting IPv4 ahead of IPv6 prevents dead/blackholed AAAA routes from exhausting callTimeout
        // while keeping IPv6 addresses at the tail for IPv6-only / NAT64 networks.
        return addresses.sortedBy { it is Inet6Address }
    }
}

object GeminiRequestBuilder {
    const val BASE_MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    const val API_KEY_HEADER = "x-goog-api-key"
    const val DEFAULT_TTS_STYLE = "calm, clear, and steady"
    const val CONNECTION_TEST_TEXT_PROMPT = "أجب بكلمة نعم"
    const val CONNECTION_TEST_TTS_WORD = "مَرْحَبًا"
    const val DIAG_TEXT_PROMPT = "قل: مرحبا"
    const val DIAG_MAX_BODY_CHARS = 300
    const val TRANSCRIPTION_PROMPT =
        "Transcribe exactly what the speaker said in Arabic, word for word, including mistakes, repetitions and wrong words. Do not correct anything. Do not add words. If there is no clear human speech (silence or only background noise), return an empty transcript. Never invent or guess words. Output only the transcript."
    const val DIAG_SILENT_WAV_PROMPT =
        "Transcribe any Arabic speech in this audio. If there is no clear human speech (silence or only background noise), return an empty transcript and never invent words."

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val invisibleModelCharsRegex =
        Regex("[\\s\\u200B-\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF]+")
    private val safeFileIdRegex = Regex("[^A-Za-z0-9_-]")
    private val legacyUnhashedTtsRegex = Regex("^.+_\\d+\\.wav$")
    private val secretQueryOrKeyRegex =
        Regex("(AIza[0-9A-Za-z_-]{8,}|key=[^&\\s\"']+)", RegexOption.IGNORE_CASE)
    private val versionRegex = Regex("^gemini-(\\d+)(?:\\.(\\d+))?")

    fun cleanModelId(modelId: String): String =
        modelId.replace(invisibleModelCharsRegex, "").removePrefix("models/")

    fun modelsListUrl(pageToken: String? = null): String =
        if (pageToken.isNullOrBlank()) {
            "$BASE_MODELS_URL?pageSize=100"
        } else {
            "$BASE_MODELS_URL?pageSize=100&pageToken=$pageToken"
        }

    fun generateContentUrl(modelId: String): String =
        "$BASE_MODELS_URL/${cleanModelId(modelId)}:generateContent"

    fun imagenPredictUrl(modelId: String): String =
        "$BASE_MODELS_URL/${cleanModelId(modelId)}:predict"

    fun modelGetUrl(modelId: String): String =
        "$BASE_MODELS_URL/${cleanModelId(modelId)}"

    fun buildPostRequest(url: String, apiKey: String, body: JSONObject): Request =
        Request.Builder()
            .url(url)
            .header(API_KEY_HEADER, KeystoreCrypto.sanitizeToken(apiKey))
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

    fun buildGetRequest(url: String, apiKey: String): Request =
        Request.Builder()
            .url(url)
            .header(API_KEY_HEADER, KeystoreCrypto.sanitizeToken(apiKey))
            .get()
            .build()

    fun sanitizeForDiagLog(raw: String, maxChars: Int = DIAG_MAX_BODY_CHARS): String {
        if (raw.isBlank()) return ""
        val collapsed = raw
            .replace(secretQueryOrKeyRegex, "[REDACTED]")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (collapsed.length <= maxChars) {
            collapsed
        } else {
            collapsed.take(maxChars) + "…"
        }
    }

    fun parseModelsListJson(json: JSONObject): List<GeminiModelInfo> {
        val arr = json.optJSONArray("models") ?: return emptyList()
        val result = ArrayList<GeminiModelInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val rawName = item.optString("name")
            val id = cleanModelId(rawName)
            if (id.isBlank()) continue
            val methodsArr = item.optJSONArray("supportedGenerationMethods")
            val methods = mutableSetOf<String>()
            if (methodsArr != null) {
                for (m in 0 until methodsArr.length()) {
                    val method = methodsArr.optString(m).trim()
                    if (method.isNotEmpty()) methods.add(method)
                }
            }
            result.add(
                GeminiModelInfo(
                    id = id,
                    supportedMethods = methods,
                    displayName = item.optString("displayName").trim()
                )
            )
        }
        return result
    }

    fun isModelInCatalog(
        modelId: String,
        availableModels: List<GeminiModelInfo>,
        requiredMethod: String? = null
    ): Boolean {
        val clean = cleanModelId(modelId)
        if (clean.isBlank()) return false
        return availableModels.any { info ->
            info.id.equals(clean, ignoreCase = true) &&
                (requiredMethod == null ||
                    info.supportedMethods.isEmpty() ||
                    requiredMethod in info.supportedMethods)
        }
    }

    fun formatFlashModelsForDiag(availableModels: List<GeminiModelInfo>): String =
        availableModels
            .map { cleanModelId(it.id) }
            .filter { it.isNotBlank() && it.contains("flash", ignoreCase = true) }
            .distinct()
            .joinToString(", ")

    fun selectBestFastFlashModel(
        availableModels: List<GeminiModelInfo>,
        excludedModels: Set<String> = emptySet()
    ): String = selectBestModelForCapability(
        configuredModel = GeminiModelsConfig.AUTO_FAST_FLASH,
        availableModels = availableModels,
        capability = GeminiCapability.AUDIO_TRANSCRIPTION,
        excludedModels = excludedModels
    )

    fun selectBestModelForCapability(
        configuredModel: String,
        availableModels: List<GeminiModelInfo>,
        capability: GeminiCapability,
        excludedModels: Set<String> = emptySet()
    ): String {
        val cleanConfigured = cleanModelId(configuredModel)
        val isAutoDefault = (capability == GeminiCapability.TEXT ||
            capability == GeminiCapability.AUDIO_TRANSCRIPTION ||
            capability == GeminiCapability.VISION) &&
            GeminiModelsConfig.isAutoFastFlash(cleanConfigured)
        val excludedLower = excludedModels.map { cleanModelId(it).lowercase() }.toSet()

        val requiredMethod = if (
            capability == GeminiCapability.IMAGE_GENERATION &&
            cleanConfigured.startsWith("imagen", ignoreCase = true)
        ) {
            "predict"
        } else {
            "generateContent"
        }

        if (!isAutoDefault) {
            val matchingConfigured = availableModels.firstOrNull { info ->
                info.id.equals(cleanConfigured, ignoreCase = true) &&
                    info.id.lowercase() !in excludedLower &&
                    (info.supportedMethods.isEmpty() || requiredMethod in info.supportedMethods)
            }
            if (matchingConfigured != null) {
                return matchingConfigured.id
            }

            if (availableModels.isEmpty() &&
                cleanConfigured.isNotBlank() &&
                cleanConfigured.lowercase() !in excludedLower
            ) {
                return cleanConfigured
            }
        }

        val candidates = availableModels.filter { info ->
            info.id.lowercase() !in excludedLower
        }

        return when (capability) {
            GeminiCapability.TEXT,
            GeminiCapability.AUDIO_TRANSCRIPTION,
            GeminiCapability.VISION -> {
                val valid = candidates.filter { info ->
                    val lower = info.id.lowercase()
                    val supportsGen = info.supportedMethods.isEmpty() ||
                        "generateContent" in info.supportedMethods
                    supportsGen &&
                        lower.startsWith("gemini") &&
                        !lower.contains("tts") &&
                        !lower.contains("image") &&
                        !lower.contains("imagen") &&
                        !lower.contains("banana") &&
                        !lower.contains("veo") &&
                        !lower.contains("embedding") &&
                        !lower.contains("aqa") &&
                        !lower.contains("learnlm") &&
                        !lower.contains("robotics") &&
                        !lower.contains("computer-use") &&
                        !lower.contains("native-audio") &&
                        !lower.contains("live") &&
                        !lower.contains("customtools") &&
                        !lower.contains("bisheng")
                }
                valid.sortedWith(flashModelComparator).firstOrNull()?.id
                    ?: staticFallbackFor(
                        capability = capability,
                        excludedLower = excludedLower,
                        cleanConfigured = if (isAutoDefault) "" else cleanConfigured
                    )
            }

            GeminiCapability.TTS -> {
                val valid = candidates.filter { info ->
                    val lower = info.id.lowercase()
                    val supportsGen = info.supportedMethods.isEmpty() ||
                        "generateContent" in info.supportedMethods
                    supportsGen && lower.startsWith("gemini") && lower.contains("tts")
                }
                valid.sortedWith(ttsModelComparator).firstOrNull()?.id
                    ?: staticFallbackFor(capability, excludedLower, cleanConfigured)
            }

            GeminiCapability.IMAGE_GENERATION -> {
                val valid = candidates.filter { info ->
                    val lower = info.id.lowercase()
                    val isGenImage = (lower.contains("image") || lower.contains("banana")) &&
                        (info.supportedMethods.isEmpty() || "generateContent" in info.supportedMethods)
                    val isImagen = lower.startsWith("imagen") &&
                        (info.supportedMethods.isEmpty() || "predict" in info.supportedMethods)
                    isGenImage || isImagen
                }
                valid.sortedWith(imageModelComparator).firstOrNull()?.id
                    ?: staticFallbackFor(capability, excludedLower, cleanConfigured)
            }
        }
    }

    private fun parseGeminiVersion(lowerId: String): Pair<Int, Int> {
        val m = versionRegex.find(lowerId)
        if (m != null) {
            val major = m.groupValues[1].toIntOrNull() ?: 0
            val minor = m.groupValues[2].toIntOrNull() ?: 0
            return major to minor
        }
        return if (lowerId.contains("latest")) 2 to 4 else 0 to 0
    }

    private val flashModelComparator = Comparator<GeminiModelInfo> { a, b ->
        val la = a.id.lowercase()
        val lb = b.id.lowercase()

        fun flashTier(id: String): Int = when {
            id.contains("flash") && !id.contains("lite") && !id.contains("8b") -> 0
            id.contains("flash") -> 1
            else -> 2
        }

        // Prefer stable models over preview, and preview over exp/thinking/alpha/beta
        fun releaseTier(id: String): Int = when {
            id.contains("exp") || id.contains("thinking") || id.contains("alpha") || id.contains("beta") -> 2
            id.contains("preview") -> 1
            else -> 0
        }

        fun stabilityRank(id: String): Int = when {
            !id.contains("preview") && !id.contains("exp") && !id.contains("latest") &&
                !Regex("-\\d{2}-\\d{2}$").containsMatchIn(id) &&
                !Regex("-00\\d$").containsMatchIn(id) -> 0
            !id.contains("preview") && !id.contains("exp") && !id.contains("latest") -> 1
            id.contains("latest") -> 2
            else -> 3
        }

        val tierCmp = flashTier(la).compareTo(flashTier(lb))
        if (tierCmp != 0) return@Comparator tierCmp

        val releaseCmp = releaseTier(la).compareTo(releaseTier(lb))
        if (releaseCmp != 0) return@Comparator releaseCmp

        val (majA, minA) = parseGeminiVersion(la)
        val (majB, minB) = parseGeminiVersion(lb)
        if (majA != majB) return@Comparator majB.compareTo(majA)
        if (minA != minB) return@Comparator minB.compareTo(minA)

        val stabCmp = stabilityRank(la).compareTo(stabilityRank(lb))
        if (stabCmp != 0) return@Comparator stabCmp

        la.compareTo(lb)
    }

    private val ttsModelComparator = Comparator<GeminiModelInfo> { a, b ->
        val la = a.id.lowercase()
        val lb = b.id.lowercase()
        val flashCmp = (if (la.contains("flash")) 0 else 1).compareTo(if (lb.contains("flash")) 0 else 1)
        if (flashCmp != 0) return@Comparator flashCmp
        val (majA, minA) = parseGeminiVersion(la)
        val (majB, minB) = parseGeminiVersion(lb)
        if (majA != majB) return@Comparator majB.compareTo(majA)
        if (minA != minB) return@Comparator minB.compareTo(minA)
        la.compareTo(lb)
    }

    private val imageModelComparator = Comparator<GeminiModelInfo> { a, b ->
        val la = a.id.lowercase()
        val lb = b.id.lowercase()
        val genCmp = (if (la.startsWith("gemini")) 0 else 1).compareTo(if (lb.startsWith("gemini")) 0 else 1)
        if (genCmp != 0) return@Comparator genCmp
        val flashCmp = (if (la.contains("flash")) 0 else 1).compareTo(if (lb.contains("flash")) 0 else 1)
        if (flashCmp != 0) return@Comparator flashCmp
        val (majA, minA) = parseGeminiVersion(la)
        val (majB, minB) = parseGeminiVersion(lb)
        if (majA != majB) return@Comparator majB.compareTo(majA)
        if (minA != minB) return@Comparator minB.compareTo(minA)
        la.compareTo(lb)
    }

    private fun staticFallbackFor(
        capability: GeminiCapability,
        excludedLower: Set<String>,
        cleanConfigured: String
    ): String {
        val candidates = when (capability) {
            GeminiCapability.TEXT,
            GeminiCapability.AUDIO_TRANSCRIPTION,
            GeminiCapability.VISION -> listOf(
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-flash-latest"
            )
            GeminiCapability.TTS -> listOf(
                "gemini-2.5-flash-preview-tts"
            )
            GeminiCapability.IMAGE_GENERATION -> listOf(
                "gemini-2.5-flash-image",
                "imagen-3.0-generate-002"
            )
        }
        return candidates.firstOrNull { it.lowercase() !in excludedLower }
            ?: cleanConfigured.ifBlank { "gemini-2.5-flash" }
    }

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
                (clean.startsWith("gemini-3.") && clean.contains("flash")) -> {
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

    fun stripThinkingConfig(body: JSONObject): JSONObject? {
        val genCfg = body.optJSONObject("generationConfig") ?: return null
        if (!genCfg.has("thinkingConfig")) return null
        val cloned = JSONObject(body.toString())
        val clonedGen = cloned.optJSONObject("generationConfig") ?: return null
        clonedGen.remove("thinkingConfig")
        if (clonedGen.length() == 0) {
            cloned.remove("generationConfig")
        }
        return cloned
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

    private fun sha256Hex12(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun wordCacheKey(word: String, modelId: String, voiceName: String): String {
        val effectiveVoice = voiceName.trim().ifBlank { GeminiModelsConfig().ttsVoice }
        val raw = "${cleanModelId(modelId)}|$effectiveVoice|${word.trim()}"
        return sha256Hex12(raw)
    }

    fun sentenceTtsCacheKey(
        textId: String,
        sentenceIndex: Int,
        text: String,
        modelId: String,
        voiceName: String
    ): String {
        val safeId = textId.trim().replace(safeFileIdRegex, "_")
        val effectiveVoice = voiceName.trim().ifBlank { GeminiModelsConfig().ttsVoice }
        val hash = sha256Hex12("${cleanModelId(modelId)}|$effectiveVoice|$text")
        return "${safeId}_${sentenceIndex}_${hash}"
    }

    fun resolveSentenceTtsCacheFile(
        cacheDir: File,
        textId: String,
        sentenceIndex: Int,
        text: String,
        modelId: String,
        voiceName: String,
        evictStale: Boolean = true
    ): File {
        val safeId = textId.trim().replace(safeFileIdRegex, "_")
        val key = sentenceTtsCacheKey(textId, sentenceIndex, text, modelId, voiceName)
        val keepName = "$key.wav"
        val target = File(cacheDir, keepName)
        if (evictStale && cacheDir.exists()) {
            val legacyName = "${safeId}_${sentenceIndex}.wav"
            val slotPrefix = "${safeId}_${sentenceIndex}_"
            cacheDir.listFiles()?.forEach { file ->
                val name = file.name
                val isStaleForSlot = (name == legacyName ||
                    (name.startsWith(slotPrefix) && name.endsWith(".wav"))) && name != keepName
                val isAnyLegacyUnhashed = legacyUnhashedTtsRegex.matches(name)
                if (isStaleForSlot || isAnyLegacyUnhashed) {
                    runCatching { file.delete() }
                }
            }
        }
        return target
    }

    fun illustrationCacheKey(
        textId: String,
        title: String,
        storyText: String,
        modelId: String
    ): String {
        val safeId = textId.trim().replace(safeFileIdRegex, "_")
        val hash = sha256Hex12("${cleanModelId(modelId)}|$title|$storyText")
        return "${safeId}_${hash}"
    }

    fun resolveIllustrationCacheFile(
        cacheDir: File,
        textId: String,
        title: String,
        storyText: String,
        modelId: String,
        evictStale: Boolean = true
    ): File {
        val safeId = textId.trim().replace(safeFileIdRegex, "_")
        val key = illustrationCacheKey(textId, title, storyText, modelId)
        val keepName = "$key.png"
        val target = File(cacheDir, keepName)
        if (evictStale && cacheDir.exists()) {
            val legacyName = "$safeId.png"
            val slotPrefix = "${safeId}_"
            cacheDir.listFiles()?.forEach { file ->
                val name = file.name
                val isStale = (name == legacyName ||
                    (name.startsWith(slotPrefix) && name.endsWith(".png"))) && name != keepName
                if (isStale) {
                    runCatching { file.delete() }
                }
            }
        }
        return target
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

internal data class FallbackExecutionResult<T>(
    val result: Result<T>,
    val actualModelId: String,
    val attempts: Int,
    val switchedFromModel: String? = null,
    val switchReason: String? = null
)

/**
 * Manages fast fallback selection for text/transcription/vision calls, 10-minute busy-model memory,
 * and 1-hour TTS HTTP 429 quota cooldown. Designed with an injectable clock for deterministic unit tests.
 */
internal class GeminiFallbackCoordinator(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val busyTtlMs: Long = DEFAULT_BUSY_TTL_MS,
    private val ttsQuotaCooldownMs: Long = DEFAULT_TTS_QUOTA_COOLDOWN_MS,
    private val onDiagLog: (String) -> Unit = {}
) {
    private val busyUntilByModel = ConcurrentHashMap<String, Long>()
    private val notFoundModels: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val _ttsQuotaState = MutableStateFlow(GeminiTtsQuotaState())
    val ttsQuotaState: StateFlow<GeminiTtsQuotaState> = _ttsQuotaState.asStateFlow()

    fun clearNotFoundModels() {
        notFoundModels.clear()
    }

    fun markNotFound(modelId: String) {
        val clean = GeminiRequestBuilder.cleanModelId(modelId).lowercase()
        if (clean.isNotBlank()) {
            notFoundModels.add(clean)
        }
    }

    fun notFoundSnapshot(): Set<String> = notFoundModels.toSet()

    fun markBusy(modelId: String, reason: String, operation: String = "") {
        val clean = GeminiRequestBuilder.cleanModelId(modelId).lowercase()
        if (clean.isBlank()) return
        val until = clockMs() + busyTtlMs
        busyUntilByModel[clean] = until
        val stagePart = if (operation.isNotBlank()) " stage=$operation" else ""
        onDiagLog("BUSY_MARK$stagePart model=$clean reason=$reason ttlMin=${busyTtlMs / 60_000L}")
    }

    fun isModelBusy(modelId: String): Boolean {
        val clean = GeminiRequestBuilder.cleanModelId(modelId).lowercase()
        if (clean.isBlank()) return false
        val until = busyUntilByModel[clean] ?: return false
        return if (clockMs() < until) {
            true
        } else {
            busyUntilByModel.remove(clean, until)
            false
        }
    }

    fun activeBusyModels(): Set<String> {
        val now = clockMs()
        val active = HashSet<String>()
        val iter = busyUntilByModel.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now < entry.value) {
                active.add(entry.key)
            } else {
                iter.remove()
            }
        }
        return active
    }

    fun isTtsInCooldown(): Boolean = _ttsQuotaState.value.isActive(clockMs())

    fun markTtsQuotaExhausted(operation: String, modelId: String) {
        val now = clockMs()
        val until = now + ttsQuotaCooldownMs
        _ttsQuotaState.value = GeminiTtsQuotaState(
            isQuotaExhausted = true,
            exhaustedUntilMs = until,
            noteAr = TTS_QUOTA_EXHAUSTED_NOTE_AR
        )
        onDiagLog(
            "TTS_QUOTA_429 stage=$operation model=${GeminiRequestBuilder.cleanModelId(modelId)} cooldownMin=${ttsQuotaCooldownMs / 60_000L} action=android_tts_fallback"
        )
    }

    fun resetTtsQuotaCooldown() {
        _ttsQuotaState.value = GeminiTtsQuotaState()
    }

    fun selectInitialModel(
        configuredModel: String,
        availableModels: List<GeminiModelInfo>,
        capability: GeminiCapability,
        operation: String
    ): Pair<String, String?> {
        val cleanConfigured = GeminiRequestBuilder.cleanModelId(configuredModel)
        val isTextFamily = capability == GeminiCapability.TEXT ||
            capability == GeminiCapability.AUDIO_TRANSCRIPTION ||
            capability == GeminiCapability.VISION
        val isAutoDefault = isTextFamily && GeminiModelsConfig.isAutoFastFlash(cleanConfigured)
        val busySet = if (isTextFamily) activeBusyModels() else emptySet()
        val notFoundSet = notFoundSnapshot()

        if (isAutoDefault) {
            val chosen = GeminiRequestBuilder.selectBestModelForCapability(
                configuredModel = GeminiModelsConfig.AUTO_FAST_FLASH,
                availableModels = availableModels,
                capability = capability,
                excludedModels = notFoundSet + busySet
            )
            return chosen to null
        }

        if (isTextFamily && isModelBusy(cleanConfigured)) {
            val fallback = GeminiRequestBuilder.selectBestModelForCapability(
                configuredModel = GeminiModelsConfig.AUTO_FAST_FLASH,
                availableModels = availableModels,
                capability = capability,
                excludedModels = notFoundSet + busySet + cleanConfigured.lowercase()
            )
            if (fallback.isNotBlank() && !fallback.equals(cleanConfigured, ignoreCase = true)) {
                onDiagLog(
                    "SWITCH stage=$operation from=$cleanConfigured to=$fallback reason=busy_memory"
                )
                return fallback to "busy_memory"
            }
        }

        val chosen = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = cleanConfigured,
            availableModels = availableModels,
            capability = capability,
            excludedModels = notFoundSet
        )
        if (!chosen.equals(cleanConfigured, ignoreCase = true)) {
            onDiagLog(
                "SWITCH stage=$operation from=$cleanConfigured to=$chosen reason=absent_from_models_list"
            )
            return chosen to "absent_from_models_list"
        }
        return chosen to null
    }

    suspend fun <T> executeWithFastFallback(
        configuredModel: String,
        availableModels: List<GeminiModelInfo>,
        capability: GeminiCapability,
        operation: String,
        overallTimeoutMs: Long,
        firstAttemptBudgetMs: Long?,
        onModelSelected: (String) -> Unit = {},
        executeAttempt: suspend (modelId: String, attemptTimeoutMs: Long) -> Result<T>
    ): FallbackExecutionResult<T> {
        val startMs = clockMs()
        val isTextFamily = capability == GeminiCapability.TEXT ||
            capability == GeminiCapability.AUDIO_TRANSCRIPTION ||
            capability == GeminiCapability.VISION

        val (initialModel, initialReason) = selectInitialModel(
            configuredModel = configuredModel,
            availableModels = availableModels,
            capability = capability,
            operation = operation
        )
        var activeModel = initialModel
        onModelSelected(activeModel)

        val candidateFallback = if (isTextFamily) {
            val excluded = notFoundSnapshot() + activeBusyModels() + activeModel.lowercase()
            GeminiRequestBuilder.selectBestModelForCapability(
                configuredModel = GeminiModelsConfig.AUTO_FAST_FLASH,
                availableModels = availableModels,
                capability = capability,
                excludedModels = excluded
            ).takeIf { it.isNotBlank() && !it.equals(activeModel, ignoreCase = true) }
        } else {
            null
        }

        val firstTimeoutMs = if (isTextFamily && firstAttemptBudgetMs != null && candidateFallback != null) {
            minOf(firstAttemptBudgetMs, overallTimeoutMs).coerceAtLeast(1_000L)
        } else {
            overallTimeoutMs.coerceAtLeast(1_000L)
        }

        var result = executeAttempt(activeModel, firstTimeoutMs)
        var attempts = 1
        var switchedFrom: String? = if (initialReason != null) {
            GeminiRequestBuilder.cleanModelId(configuredModel)
        } else null
        var switchReason: String? = initialReason

        if (result.isFailure) {
            val err = result.exceptionOrNull()
            val failureKind = classifyFailure(err)

            if (failureKind == FailureKind.HTTP_404) {
                markNotFound(activeModel)
            } else if (isTextFamily && (failureKind == FailureKind.HTTP_503 || failureKind == FailureKind.TIMEOUT)) {
                markBusy(activeModel, failureKind.logTag, operation)
            }

            val shouldRetryFallback = when {
                failureKind == FailureKind.HTTP_404 -> true
                isTextFamily && failureKind in TEXT_FALLBACK_FAILURE_KINDS -> true
                else -> false
            }

            if (shouldRetryFallback) {
                val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
                val remainingMs = overallTimeoutMs - elapsedMs
                val retryExcluded = notFoundSnapshot() +
                    (if (isTextFamily) activeBusyModels() else emptySet()) +
                    activeModel.lowercase()

                val fallbackModel = GeminiRequestBuilder.selectBestModelForCapability(
                    configuredModel = if (isTextFamily) GeminiModelsConfig.AUTO_FAST_FLASH else configuredModel,
                    availableModels = availableModels,
                    capability = capability,
                    excludedModels = retryExcluded
                )

                if (remainingMs >= MIN_RETRY_REMAINING_MS &&
                    fallbackModel.isNotBlank() &&
                    !fallbackModel.equals(activeModel, ignoreCase = true)
                ) {
                    val prevModel = activeModel
                    onDiagLog(
                        "SWITCH stage=$operation from=$prevModel to=$fallbackModel reason=${failureKind.logTag} elapsedMs=${elapsedMs}ms remainingMs=${remainingMs}ms"
                    )
                    activeModel = fallbackModel
                    switchedFrom = prevModel
                    switchReason = failureKind.logTag
                    onModelSelected(activeModel)
                    result = executeAttempt(activeModel, remainingMs)
                    attempts++

                    if (result.isFailure && isTextFamily) {
                        val retryKind = classifyFailure(result.exceptionOrNull())
                        if (retryKind == FailureKind.HTTP_503 || retryKind == FailureKind.TIMEOUT) {
                            markBusy(activeModel, retryKind.logTag, operation)
                        } else if (retryKind == FailureKind.HTTP_404) {
                            markNotFound(activeModel)
                        }
                    }
                }
            }
        }

        return FallbackExecutionResult(
            result = result,
            actualModelId = activeModel,
            attempts = attempts,
            switchedFromModel = switchedFrom,
            switchReason = switchReason
        )
    }

    internal enum class FailureKind(val logTag: String) {
        HTTP_404("http_404"),
        HTTP_503("http_503"),
        HTTP_429("http_429"),
        HTTP_500("http_500"),
        TIMEOUT("timeout"),
        OTHER("other")
    }

    companion object {
        const val DEFAULT_BUSY_TTL_MS = 10 * 60 * 1000L
        const val DEFAULT_TTS_QUOTA_COOLDOWN_MS = 60 * 60 * 1000L
        const val MIN_RETRY_REMAINING_MS = 2_000L
        const val TTS_QUOTA_EXHAUSTED_NOTE_AR =
            "نفدت الحصّة المجانية لصوت Gemini مؤقتًا (HTTP 429). تفعيل الفوترة (Billing) على المفتاح يزيل هذا الحدّ. التسجيلات المدمجة وصوت الجهاز يعملان بشكل طبيعي."

        private val TEXT_FALLBACK_FAILURE_KINDS = setOf(
            FailureKind.HTTP_503,
            FailureKind.HTTP_429,
            FailureKind.HTTP_500,
            FailureKind.TIMEOUT
        )

        internal fun classifyFailure(err: Throwable?): FailureKind {
            val code = (err as? GeminiCallException)?.diagnostic?.code.orEmpty()
            val upper = code.uppercase()
            return when {
                upper.startsWith("HTTP 404") -> FailureKind.HTTP_404
                upper.startsWith("HTTP 503") || upper.contains("UNAVAILABLE") -> FailureKind.HTTP_503
                upper.startsWith("HTTP 429") || upper.contains("RESOURCE_EXHAUSTED") -> FailureKind.HTTP_429
                upper.startsWith("HTTP 500") || upper.contains("INTERNAL") -> FailureKind.HTTP_500
                upper.startsWith("TIMEOUT") ||
                    err is SocketTimeoutException ||
                    err is InterruptedIOException -> FailureKind.TIMEOUT
                else -> FailureKind.OTHER
            }
        }
    }
}

class GeminiProvider(
    private val context: Context,
    private val settingsDataStore: SettingsDataStore
) : AiProvider {

    private val _lastError = MutableStateFlow<GeminiDiagnosticError?>(null)
    override val lastError: StateFlow<GeminiDiagnosticError?> = _lastError.asStateFlow()

    private val _resolvedModels = MutableStateFlow<Map<String, ResolvedModelUsage>>(emptyMap())
    override val resolvedModels: StateFlow<Map<String, ResolvedModelUsage>> = _resolvedModels.asStateFlow()

    private val fallbackCoordinator = GeminiFallbackCoordinator(
        onDiagLog = { msg -> logDiagInfo(msg) }
    )

    override val ttsQuotaState: StateFlow<GeminiTtsQuotaState> = fallbackCoordinator.ttsQuotaState

    override fun isGeminiTtsInCooldown(): Boolean = fallbackCoordinator.isTtsInCooldown()

    override fun resetTtsQuotaCooldown() {
        fallbackCoordinator.resetTtsQuotaCooldown()
    }

    private val catalogMutex = Mutex()
    @Volatile private var cachedCatalog: List<GeminiModelInfo> = emptyList()

    private val baseClient = OkHttpClient.Builder()
        .dns(PreferIpv4Dns)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            }
        )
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

    private fun logDiagInfo(message: String, maxChars: Int = 450) {
        runCatching { Log.i(DIAG_LOG_TAG, GeminiRequestBuilder.sanitizeForDiagLog(message, maxChars)) }
    }

    private fun logDiagWarn(message: String, maxChars: Int = 450) {
        runCatching { Log.w(DIAG_LOG_TAG, GeminiRequestBuilder.sanitizeForDiagLog(message, maxChars)) }
    }

    private fun recordFailure(
        operation: String,
        modelId: String,
        code: String,
        latencyMs: Long,
        messageAr: String,
        rawDetailForLog: String? = null,
        cause: Throwable? = null
    ): GeminiCallException {
        val cleanModel = GeminiRequestBuilder.cleanModelId(modelId).ifBlank { "unknown" }
        val safeLatency = latencyMs.coerceAtLeast(1L)
        val diag = GeminiDiagnosticError(
            operation = operation,
            modelId = cleanModel,
            code = code,
            latencyMs = safeLatency,
            messageAr = messageAr
        )
        _lastError.value = diag
        val errClass = cause?.javaClass?.simpleName
        val statusSummary = if (errClass != null && !code.contains(errClass)) "$code/$errClass" else code
        val snippet = GeminiRequestBuilder.sanitizeForDiagLog(
            rawDetailForLog ?: cause?.message ?: messageAr
        )
        logDiagWarn(
            "FAIL stage=$operation model=$cleanModel status=$statusSummary elapsedMs=${safeLatency}ms detail=$snippet"
        )
        return GeminiCallException(diag, cause)
    }

    private fun recordModelUsage(
        roleKey: String,
        roleLabelAr: String,
        configuredModel: String,
        actualModel: String
    ) {
        val cleanConfigured = GeminiRequestBuilder.cleanModelId(configuredModel)
        val cleanActual = GeminiRequestBuilder.cleanModelId(actualModel)
        if (cleanActual.isBlank()) return
        val isAuto = GeminiModelsConfig.isAutoFastFlash(cleanConfigured)
        val usage = ResolvedModelUsage(
            roleKey = roleKey,
            roleLabelAr = roleLabelAr,
            configuredModel = if (isAuto) GeminiModelsConfig.AUTO_FAST_FLASH else cleanConfigured,
            actualModel = cleanActual,
            didFallback = !isAuto && !cleanConfigured.equals(cleanActual, ignoreCase = true)
        )
        _resolvedModels.update { prev -> prev + (roleKey to usage) }
    }

    private data class RawHttpResponse(
        val code: Int,
        val isSuccessful: Boolean,
        val body: String
    )

    private data class TimedJsonResponse(
        val json: JSONObject,
        val latencyMs: Long,
        val httpCode: Int = 200,
        val rawBody: String = "",
        val actualModelId: String = ""
    )

    private suspend fun requireKeyAndEnabled(operation: String, modelId: String): Result<String> =
        requireAccess(operation, modelId, requiresChildDataConsent = false)

    /**
     * For every call that uploads child-generated audio or images. Fails fast (no key read, no network)
     * unless AI is enabled AND the parent consented to sending the child's data to Gemini.
     */
    private suspend fun requireKeyEnabledAndChildConsent(operation: String, modelId: String): Result<String> =
        requireAccess(operation, modelId, requiresChildDataConsent = true)

    private suspend fun requireAccess(
        operation: String,
        modelId: String,
        requiresChildDataConsent: Boolean
    ): Result<String> {
        val settings = settingsDataStore.settingsFlow.first()
        val denial = GeminiAccessGuard.checkSettings(settings, requiresChildDataConsent)
        if (denial != null) {
            logDiagWarn("FAIL stage=$operation model=${GeminiRequestBuilder.cleanModelId(modelId)} status=${denial.logCode} elapsedMs=0ms")
            return Result.failure(IllegalStateException(denial.messageAr))
        }
        val key = settingsDataStore.getDecryptedApiKey()
        if (key.isBlank()) {
            val missing = GeminiAccessGuard.Denial.MISSING_KEY
            logDiagWarn("FAIL stage=$operation model=${GeminiRequestBuilder.cleanModelId(modelId)} status=${missing.logCode} elapsedMs=0ms")
            return Result.failure(IllegalStateException(missing.messageAr))
        }
        return Result.success(key)
    }

    private suspend fun ensureModelsCatalog(
        apiKey: String,
        forceRefresh: Boolean = false
    ): List<GeminiModelInfo> {
        // Cache the models list for the entire session unless explicitly refreshed.
        if (!forceRefresh && cachedCatalog.isNotEmpty()) {
            return cachedCatalog
        }
        return catalogMutex.withLock {
            if (!forceRefresh && cachedCatalog.isNotEmpty()) {
                return@withLock cachedCatalog
            }
            val req = GeminiRequestBuilder.buildGetRequest(GeminiRequestBuilder.modelsListUrl(), apiKey)
            executeJsonRequest(
                req = req,
                callTimeoutMs = TIMEOUT_MODELS_LIST_MS,
                operation = "models_list",
                modelId = "models",
                updateGlobalLastError = false
            ).fold(
                onSuccess = { timed ->
                    val parsed = GeminiRequestBuilder.parseModelsListJson(timed.json)
                    if (parsed.isNotEmpty()) {
                        cachedCatalog = parsed
                    }
                    cachedCatalog
                },
                onFailure = {
                    cachedCatalog
                }
            )
        }
    }

    private fun isHttpBadRequest(err: Throwable?): Boolean {
        val code = (err as? GeminiCallException)?.diagnostic?.code.orEmpty()
        return code.startsWith("HTTP 400")
    }

    private fun isHttpRateLimited(err: Throwable?): Boolean {
        return GeminiFallbackCoordinator.classifyFailure(err) == GeminiFallbackCoordinator.FailureKind.HTTP_429
    }

    private suspend fun executeGenerateContentWithFallback(
        roleKey: String,
        roleLabelAr: String,
        configuredModel: String,
        capability: GeminiCapability,
        apiKey: String,
        callTimeoutMs: Long,
        operation: String,
        firstAttemptBudgetMs: Long? = null,
        bypassTtsCooldown: Boolean = false,
        buildBodyForModel: (String) -> JSONObject
    ): Result<TimedJsonResponse> {
        if (capability == GeminiCapability.TTS && !bypassTtsCooldown && fallbackCoordinator.isTtsInCooldown()) {
            val remainingSec = ((fallbackCoordinator.ttsQuotaState.value.exhaustedUntilMs - System.currentTimeMillis()) / 1000L)
                .coerceAtLeast(1L)
            logDiagInfo("TTS_SKIP_COOLDOWN stage=$operation remainingSec=${remainingSec}s action=android_tts_fallback")
            val diag = GeminiDiagnosticError(
                operation = operation,
                modelId = GeminiRequestBuilder.cleanModelId(configuredModel).ifBlank { "tts" },
                code = "HTTP 429 (COOLDOWN)",
                latencyMs = 1L,
                messageAr = GeminiFallbackCoordinator.TTS_QUOTA_EXHAUSTED_NOTE_AR
            )
            return Result.failure(GeminiCallException(diag))
        }

        val cleanConfigured = GeminiRequestBuilder.cleanModelId(configuredModel)
        val catalog = ensureModelsCatalog(apiKey, forceRefresh = false)

        val execRes = fallbackCoordinator.executeWithFastFallback(
            configuredModel = cleanConfigured,
            availableModels = catalog,
            capability = capability,
            operation = operation,
            overallTimeoutMs = callTimeoutMs,
            firstAttemptBudgetMs = firstAttemptBudgetMs,
            onModelSelected = { activeModel ->
                recordModelUsage(roleKey, roleLabelAr, cleanConfigured, activeModel)
            },
            executeAttempt = { activeModel, attemptTimeoutMs ->
                val attemptStartMs = System.currentTimeMillis()
                val body = buildBodyForModel(activeModel)
                var res = postGenerateContent(
                    modelId = activeModel,
                    apiKey = apiKey,
                    body = body,
                    callTimeoutMs = attemptTimeoutMs,
                    operation = operation
                )
                // If a model rejects thinkingConfig with HTTP 400, retry once without thinkingConfig
                if (res.isFailure && isHttpBadRequest(res.exceptionOrNull())) {
                    val strippedBody = GeminiRequestBuilder.stripThinkingConfig(body)
                    val remaining = attemptTimeoutMs - (System.currentTimeMillis() - attemptStartMs)
                    if (strippedBody != null && remaining >= GeminiFallbackCoordinator.MIN_RETRY_REMAINING_MS) {
                        logDiagInfo("RETRY stage=$operation model=$activeModel reason=strip_thinking_config_after_400")
                        res = postGenerateContent(
                            modelId = activeModel,
                            apiKey = apiKey,
                            body = strippedBody,
                            callTimeoutMs = remaining,
                            operation = operation
                        )
                    }
                }
                res
            }
        )

        if (capability == GeminiCapability.TTS) {
            if (execRes.result.isFailure && isHttpRateLimited(execRes.result.exceptionOrNull())) {
                fallbackCoordinator.markTtsQuotaExhausted(operation, execRes.actualModelId)
            } else if (execRes.result.isSuccess && bypassTtsCooldown) {
                fallbackCoordinator.resetTtsQuotaCooldown()
            }
        }

        return execRes.result.map { it.copy(actualModelId = execRes.actualModelId) }
    }

    override suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String> =
        withContext(Dispatchers.IO) {
            val apiKey = requireKeyEnabledAndChildConsent("transcribe", modelId).getOrElse {
                return@withContext Result.failure(it)
            }
            if (!wavFile.exists()) {
                return@withContext Result.failure(IllegalStateException("ملف الصوت غير موجود."))
            }

            val speechMetrics = AudioSpeechGate.analyzeWav(wavFile)
            if (!speechMetrics.hasSpeech) {
                logDiagInfo(
                    "ENERGY_GATE stage=transcribe action=skip_gemini rms=${speechMetrics.overallRms} peak=${speechMetrics.peakFrameRms} voicedRatio=${speechMetrics.voicedFrameRatio} voicedMs=${speechMetrics.voicedDurationMs}"
                )
                return@withContext Result.success("")
            }

            val base64Wav = Base64.encodeToString(wavFile.readBytes(), Base64.NO_WRAP)
            val prompt = GeminiRequestBuilder.TRANSCRIPTION_PROMPT

            executeGenerateContentWithFallback(
                roleKey = ROLE_TRANSCRIPTION,
                roleLabelAr = "تفريغ الصوت",
                configuredModel = modelId,
                capability = GeminiCapability.AUDIO_TRANSCRIPTION,
                apiKey = apiKey,
                callTimeoutMs = TIMEOUT_TRANSCRIPTION_MS,
                firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS,
                operation = "transcribe",
                buildBodyForModel = { activeModel ->
                    GeminiRequestBuilder.buildInlineMediaBody(
                        prompt = prompt,
                        mimeType = "audio/wav",
                        base64Data = base64Wav,
                        modelId = activeModel
                    )
                }
            ).mapCatching { timed ->
                ensureValidTextResponse(
                    timed = timed,
                    operation = "transcribe",
                    modelId = timed.actualModelId.ifBlank { modelId },
                    allowEmptySpeech = true
                )
            }
        }

    override suspend fun generateCoachFeedback(
        mistakesSummary: String,
        modelId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyAndEnabled("coach", modelId).getOrElse {
            return@withContext Result.failure(it)
        }
        val prompt = """
أنت مدرّب قراءة وإملاء هادئ ومشجّع لليافعين (10-16 سنة).
بناءً على سجل الأخطاء النصي التالي فقط، اكتب جملتين أو ثلاث جمل قصيرة ومحددة باللغة العربية الفصحى المبسّطة:
- اشرح النمط المتكرر بلطف ودون أحكام قاسية.
- اقترح تدريبًا عمليًا واحدًا واضحًا.
السجل:
$mistakesSummary
        """.trimIndent()

        executeGenerateContentWithFallback(
            roleKey = ROLE_COACH,
            roleLabelAr = "المعلّم الذكي",
            configuredModel = modelId,
            capability = GeminiCapability.TEXT,
            apiKey = apiKey,
            callTimeoutMs = TIMEOUT_TEACHER_NOTE_MS,
            firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS,
            operation = "coach",
            buildBodyForModel = { activeModel ->
                GeminiRequestBuilder.buildTextBody(prompt, modelId = activeModel)
            }
        ).mapCatching { timed ->
            ensureValidTextResponse(
                timed = timed,
                operation = "coach",
                modelId = timed.actualModelId.ifBlank { modelId }
            )
        }
    }

    override suspend fun generateSentenceReadingFeedback(
        expectedSentence: String,
        verbatimTranscript: String,
        wordResults: List<WordResult>,
        modelId: String
    ): Result<SentenceAiFeedback> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyAndEnabled("teacher_note", modelId).getOrElse {
            return@withContext Result.failure(it)
        }
        val nonCorrectPositions = wordResults
            .filter { it.status.isFlaggedForPractice }
            .map { it.position }
            .toSet()

        val perWordLines = wordResults.joinToString("\n") { w ->
            val statusAr = when (w.status) {
                WordStatus.CORRECT -> "صحيحة"
                WordStatus.WRONG -> "تحتاج تدريبًا"
                WordStatus.SKIPPED -> "ناقصة"
                WordStatus.UNCERTAIN -> "غير مؤكدة (لم أتأكد)"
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

        executeGenerateContentWithFallback(
            roleKey = ROLE_COACH,
            roleLabelAr = "المعلّم الذكي",
            configuredModel = modelId,
            capability = GeminiCapability.TEXT,
            apiKey = apiKey,
            callTimeoutMs = TIMEOUT_TEACHER_NOTE_MS,
            firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS,
            operation = "teacher_note",
            buildBodyForModel = { activeModel ->
                GeminiRequestBuilder.buildTextBody(
                    prompt = prompt,
                    responseMimeType = "application/json",
                    modelId = activeModel
                )
            }
        ).mapCatching { timed ->
            val usedModel = timed.actualModelId.ifBlank { modelId }
            val raw = ensureValidTextResponse(timed, operation = "teacher_note", modelId = usedModel)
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
                        modelId = usedModel,
                        code = "parse_error (malformed_json)",
                        latencyMs = timed.latencyMs,
                        messageAr = "تعذّر قراءة ملاحظة المعلّم الذكي.",
                        rawDetailForLog = unwrapped,
                        cause = je
                    )
                }
            }
            val parsed = GeminiRequestBuilder.parseSentenceAiFeedback(raw, nonCorrectPositions)
            if (parsed.noteAr.isBlank()) {
                throw recordFailure(
                    operation = "teacher_note",
                    modelId = usedModel,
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
        val apiKey = requireKeyAndEnabled("parent_summary", modelId).getOrElse {
            return@withContext Result.failure(it)
        }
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

        executeGenerateContentWithFallback(
            roleKey = ROLE_COACH,
            roleLabelAr = "المعلّم الذكي",
            configuredModel = modelId,
            capability = GeminiCapability.TEXT,
            apiKey = apiKey,
            callTimeoutMs = TIMEOUT_PARENT_SUMMARY_MS,
            firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS,
            operation = "parent_summary",
            buildBodyForModel = { activeModel ->
                GeminiRequestBuilder.buildTextBody(prompt, modelId = activeModel)
            }
        ).mapCatching { timed ->
            ensureValidTextResponse(
                timed = timed,
                operation = "parent_summary",
                modelId = timed.actualModelId.ifBlank { modelId }
            )
        }
    }

    override suspend fun suggestPaperMistakes(
        imageFile: File,
        expectedText: String,
        modelId: String
    ): Result<PaperAnalysisResult> = withContext(Dispatchers.IO) {
        val apiKey = requireKeyEnabledAndChildConsent("paper_vision", modelId).getOrElse {
            return@withContext Result.failure(it)
        }
        if (!imageFile.exists()) {
            return@withContext Result.failure(IllegalStateException("ملف الصورة غير موجود."))
        }

        val mime = if (imageFile.extension.lowercase() == "png") "image/png" else "image/jpeg"
        val base64Img = Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP)
        val prompt = """
Transcribe exactly what is written in Arabic in this handwritten photo, letter by letter, keeping spelling mistakes; do not correct anything. Output only the exact Arabic words written by the student, separated by spaces.
        """.trimIndent()

        executeGenerateContentWithFallback(
            roleKey = ROLE_VISION,
            roleLabelAr = "قراءة الورق",
            configuredModel = modelId,
            capability = GeminiCapability.VISION,
            apiKey = apiKey,
            callTimeoutMs = TIMEOUT_TRANSCRIPTION_MS,
            firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS,
            operation = "paper_vision",
            buildBodyForModel = { activeModel ->
                GeminiRequestBuilder.buildInlineMediaBody(
                    prompt = prompt,
                    mimeType = mime,
                    base64Data = base64Img,
                    modelId = activeModel
                )
            }
        ).mapCatching { timed ->
            val usedModel = timed.actualModelId.ifBlank { modelId }
            val rawTranscript = ensureValidTextResponse(
                timed,
                operation = "paper_vision",
                modelId = usedModel,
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
        val cleanConfigured = GeminiRequestBuilder.cleanModelId(modelId)

        val cachedFile = GeminiRequestBuilder.resolveIllustrationCacheFile(
            cacheDir = cacheDir,
            textId = textId,
            title = title,
            storyText = storyText,
            modelId = cleanConfigured,
            evictStale = true
        )
        if (cachedFile.exists() && cachedFile.length() > 0L) {
            return@withContext Result.success(cachedFile)
        }

        val apiKey = requireKeyAndEnabled("illustration", modelId).getOrElse {
            return@withContext Result.failure(it)
        }
        val catalog = ensureModelsCatalog(apiKey, forceRefresh = false)
        val activeModel = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = cleanConfigured,
            availableModels = catalog,
            capability = GeminiCapability.IMAGE_GENERATION,
            excludedModels = fallbackCoordinator.notFoundSnapshot()
        )
        recordModelUsage(ROLE_IMAGE, "رسومات القصص", cleanConfigured, activeModel)

        val prompt = "Flat, calm, modern editorial illustration suitable for teenagers depicting the Arabic story \"$title\": $storyText. Warm cream, cobalt blue, and muted terracotta palette. Strictly no text, no letters, no Arabic or English words inside the image."

        if (activeModel.startsWith("imagen", ignoreCase = true)) {
            val url = GeminiRequestBuilder.imagenPredictUrl(activeModel)
            val body = JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                put("parameters", JSONObject().put("sampleCount", 1).put("aspectRatio", "16:9"))
            }
            val result = executeJsonRequest(
                req = GeminiRequestBuilder.buildPostRequest(url, apiKey, body),
                callTimeoutMs = TIMEOUT_ILLUSTRATION_MS,
                operation = "illustration",
                modelId = activeModel
            )
            return@withContext result.mapCatching { timed ->
                val predictions = timed.json.optJSONArray("predictions")
                val b64 = predictions?.optJSONObject(0)?.optString("bytesBase64Encoded").orEmpty()
                if (b64.isBlank()) {
                    throw recordFailure(
                        operation = "illustration",
                        modelId = activeModel,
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
            return@withContext executeGenerateContentWithFallback(
                roleKey = ROLE_IMAGE,
                roleLabelAr = "رسومات القصص",
                configuredModel = cleanConfigured,
                capability = GeminiCapability.IMAGE_GENERATION,
                apiKey = apiKey,
                callTimeoutMs = TIMEOUT_ILLUSTRATION_MS,
                operation = "illustration",
                buildBodyForModel = { body }
            ).mapCatching { timed ->
                val usedModel = timed.actualModelId.ifBlank { activeModel }
                val b64 = extractInlineBytes(timed.json, mimePrefix = "image/")
                    ?: throw recordFailure(
                        operation = "illustration",
                        modelId = usedModel,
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
        val cleanConfigured = GeminiRequestBuilder.cleanModelId(modelId)
        val resolvedEntry = _resolvedModels.value[ROLE_TTS]
        val knownModel = resolvedEntry?.actualModel ?: cleanConfigured
        // Always delete legacy unhashed <id>_<i>.wav immediately; only evict other hashed variants once actual model is known
        if (resolvedEntry == null) {
            cacheDir.listFiles()?.forEach { f ->
                if (f.name == "${textId.trim()}_${sentenceIndex}.wav") {
                    runCatching { f.delete() }
                }
            }
        }
        val initialCacheFile = GeminiRequestBuilder.resolveSentenceTtsCacheFile(
            cacheDir = cacheDir,
            textId = textId,
            sentenceIndex = sentenceIndex,
            text = text,
            modelId = knownModel,
            voiceName = voiceName,
            evictStale = resolvedEntry != null
        )
        if (initialCacheFile.exists() && initialCacheFile.length() > 44L) {
            return@withContext Result.success(initialCacheFile)
        }

        if (fallbackCoordinator.isTtsInCooldown()) {
            logDiagInfo("TTS_SKIP_COOLDOWN stage=sentence_tts action=android_tts_fallback")
            val diag = GeminiDiagnosticError(
                operation = "sentence_tts",
                modelId = knownModel.ifBlank { "tts" },
                code = "HTTP 429 (COOLDOWN)",
                latencyMs = 1L,
                messageAr = GeminiFallbackCoordinator.TTS_QUOTA_EXHAUSTED_NOTE_AR
            )
            return@withContext Result.failure(GeminiCallException(diag))
        }

        val apiKey = requireKeyAndEnabled("sentence_tts", modelId).getOrElse {
            return@withContext Result.failure(it)
        }

        val catalog = ensureModelsCatalog(apiKey, forceRefresh = false)
        val preResolvedModel = GeminiRequestBuilder.selectBestModelForCapability(
            configuredModel = cleanConfigured,
            availableModels = catalog,
            capability = GeminiCapability.TTS,
            excludedModels = fallbackCoordinator.notFoundSnapshot()
        )
        recordModelUsage(ROLE_TTS, "النطق الصوتي", cleanConfigured, preResolvedModel)
        val preResolvedCacheFile = GeminiRequestBuilder.resolveSentenceTtsCacheFile(
            cacheDir = cacheDir,
            textId = textId,
            sentenceIndex = sentenceIndex,
            text = text,
            modelId = preResolvedModel,
            voiceName = voiceName,
            evictStale = true
        )
        if (preResolvedCacheFile.exists() && preResolvedCacheFile.length() > 44L) {
            return@withContext Result.success(preResolvedCacheFile)
        }

        executeGenerateContentWithFallback(
            roleKey = ROLE_TTS,
            roleLabelAr = "النطق الصوتي",
            configuredModel = modelId,
            capability = GeminiCapability.TTS,
            apiKey = apiKey,
            callTimeoutMs = TIMEOUT_SENTENCE_TTS_MS,
            operation = "sentence_tts",
            buildBodyForModel = { activeModel ->
                GeminiRequestBuilder.buildTtsRequestBody(
                    text = text,
                    modelId = activeModel,
                    voiceName = voiceName
                )
            }
        ).mapCatching { timed ->
            val usedModel = timed.actualModelId.ifBlank { cleanConfigured }
            val finalCacheFile = GeminiRequestBuilder.resolveSentenceTtsCacheFile(
                cacheDir = cacheDir,
                textId = textId,
                sentenceIndex = sentenceIndex,
                text = text,
                modelId = usedModel,
                voiceName = voiceName,
                evictStale = true
            )
            saveAudioResponseToWav(
                timed = timed,
                operation = "sentence_tts",
                modelId = usedModel,
                cacheDir = cacheDir,
                prefix = finalCacheFile.nameWithoutExtension,
                cachedFile = finalCacheFile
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
        // Clean up any leftover temp or corrupt 0-byte files
        cacheDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".tmp") || (f.name.endsWith(".wav") && f.length() <= 44L)) {
                runCatching { f.delete() }
            }
        }

        val cleanConfigured = GeminiRequestBuilder.cleanModelId(modelId)
        val knownModel = _resolvedModels.value[ROLE_TTS]?.actualModel ?: cleanConfigured
        val initialHash = GeminiRequestBuilder.wordCacheKey(clean, knownModel, voiceName)
        val initialCached = File(cacheDir, "w_${initialHash}.wav")
        if (initialCached.exists() && initialCached.length() > 44L) {
            return@withContext Result.success(initialCached)
        }

        if (fallbackCoordinator.isTtsInCooldown()) {
            logDiagInfo("TTS_SKIP_COOLDOWN stage=word_tts action=android_tts_fallback")
            val diag = GeminiDiagnosticError(
                operation = "word_tts",
                modelId = knownModel.ifBlank { "tts" },
                code = "HTTP 429 (COOLDOWN)",
                latencyMs = 1L,
                messageAr = GeminiFallbackCoordinator.TTS_QUOTA_EXHAUSTED_NOTE_AR
            )
            return@withContext Result.failure(GeminiCallException(diag))
        }

        val apiKey = requireKeyAndEnabled("word_tts", modelId).getOrElse {
            return@withContext Result.failure(it)
        }

        executeGenerateContentWithFallback(
            roleKey = ROLE_TTS,
            roleLabelAr = "النطق الصوتي",
            configuredModel = modelId,
            capability = GeminiCapability.TTS,
            apiKey = apiKey,
            callTimeoutMs = TIMEOUT_WORD_TTS_MS,
            operation = "word_tts",
            buildBodyForModel = { activeModel ->
                GeminiRequestBuilder.buildTtsRequestBody(
                    text = clean,
                    modelId = activeModel,
                    voiceName = voiceName
                )
            }
        ).mapCatching { timed ->
            val usedModel = timed.actualModelId.ifBlank { cleanConfigured }
            val finalHash = GeminiRequestBuilder.wordCacheKey(clean, usedModel, voiceName)
            val finalCached = File(cacheDir, "w_${finalHash}.wav")
            saveAudioResponseToWav(
                timed = timed,
                operation = "word_tts",
                modelId = usedModel,
                cacheDir = cacheDir,
                prefix = "w_$finalHash",
                cachedFile = finalCached
            )
        }
    }

    override suspend fun runGeminiDiagnostics(config: GeminiModelsConfig): GeminiFullDiagnosticsReport =
        withContext(Dispatchers.IO) {
            val defaults = GeminiModelsConfig()
            val textModelCfg = GeminiRequestBuilder.cleanModelId(
                config.coachModel.trim().ifBlank { defaults.coachModel }
            )
            val transModelCfg = GeminiRequestBuilder.cleanModelId(
                config.transcriptionModel.trim().ifBlank { defaults.transcriptionModel }
            )
            val visionModelCfg = GeminiRequestBuilder.cleanModelId(
                config.visionModel.trim().ifBlank { defaults.visionModel }
            )
            val ttsModelCfg = GeminiRequestBuilder.cleanModelId(
                config.ttsModel.trim().ifBlank { defaults.ttsModel }
            )
            val imageModelCfg = GeminiRequestBuilder.cleanModelId(
                config.imageModel.trim().ifBlank { defaults.imageModel }
            )

            val apiKey = try {
                settingsDataStore.getDecryptedApiKey()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                ""
            }

            if (apiKey.isBlank()) {
                logDiagWarn("DIAG step=1 stage=models_list status=missing_key elapsedMs=0ms detail=no_saved_key")
                return@withContext GeminiFullDiagnosticsReport(
                    steps = listOf(
                        GeminiDiagStepResult(
                            stepNumber = 1,
                            titleAr = "التحقّق من المفتاح المحفوظ",
                            code = "missing_key",
                            elapsedMs = 0L,
                            isSuccess = false,
                            detailAr = "لم يُحفظ مفتاح Gemini في إعدادات وليّ الأمر بعد."
                        )
                    )
                )
            }

            val steps = mutableListOf<GeminiDiagStepResult>()

            // Step 1: GET v1beta/models
            fallbackCoordinator.clearNotFoundModels()
            val listReq = GeminiRequestBuilder.buildGetRequest(GeminiRequestBuilder.modelsListUrl(), apiKey)
            val listRes = executeJsonRequest(
                req = listReq,
                callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                operation = "diag_models_list",
                modelId = "v1beta/models",
                updateGlobalLastError = false
            )

            var catalog: List<GeminiModelInfo> = emptyList()
            listRes.fold(
                onSuccess = { timed ->
                    catalog = GeminiRequestBuilder.parseModelsListJson(timed.json)
                    if (catalog.isNotEmpty()) {
                        cachedCatalog = catalog
                    }
                    val flashModelsCsv = GeminiRequestBuilder.formatFlashModelsForDiag(catalog)
                    logDiagInfo("DIAG step=1 flash_models=$flashModelsCsv", maxChars = 2_000)

                    val textAuto = GeminiModelsConfig.isAutoFastFlash(textModelCfg)
                    val transAuto = GeminiModelsConfig.isAutoFastFlash(transModelCfg)
                    val textExists = !textAuto && GeminiRequestBuilder.isModelInCatalog(textModelCfg, catalog, "generateContent")
                    val transExists = !transAuto && GeminiRequestBuilder.isModelInCatalog(transModelCfg, catalog, "generateContent")
                    val ttsExists = GeminiRequestBuilder.isModelInCatalog(ttsModelCfg, catalog, "generateContent")
                    val imageExists = GeminiRequestBuilder.isModelInCatalog(imageModelCfg, catalog)

                    val resolvedText = GeminiRequestBuilder.selectBestModelForCapability(
                        textModelCfg, catalog, GeminiCapability.TEXT
                    )
                    val resolvedTrans = GeminiRequestBuilder.selectBestModelForCapability(
                        transModelCfg, catalog, GeminiCapability.AUDIO_TRANSCRIPTION
                    )
                    val resolvedVision = GeminiRequestBuilder.selectBestModelForCapability(
                        visionModelCfg, catalog, GeminiCapability.VISION
                    )
                    val resolvedTts = GeminiRequestBuilder.selectBestModelForCapability(
                        ttsModelCfg, catalog, GeminiCapability.TTS
                    )
                    val resolvedImage = GeminiRequestBuilder.selectBestModelForCapability(
                        imageModelCfg, catalog, GeminiCapability.IMAGE_GENERATION
                    )

                    recordModelUsage(ROLE_COACH, "المعلّم الذكي", textModelCfg, resolvedText)
                    recordModelUsage(ROLE_TRANSCRIPTION, "تفريغ الصوت", transModelCfg, resolvedTrans)
                    recordModelUsage(ROLE_VISION, "قراءة الورق", visionModelCfg, resolvedVision)
                    recordModelUsage(ROLE_TTS, "النطق الصوتي", ttsModelCfg, resolvedTts)
                    recordModelUsage(ROLE_IMAGE, "رسومات القصص", imageModelCfg, resolvedImage)

                    val detail = buildString {
                        append("إجمالي النماذج=${catalog.size} · ")
                        append(
                            if (textAuto) {
                                "النص=تلقائي←$resolvedText · "
                            } else {
                                "$textModelCfg=${if (textExists) "موجود" else "غائب←$resolvedText"} · "
                            }
                        )
                        if (transModelCfg != textModelCfg) {
                            append(
                                if (transAuto) {
                                    "التفريغ=تلقائي←$resolvedTrans · "
                                } else {
                                    "$transModelCfg=${if (transExists) "موجود" else "غائب←$resolvedTrans"} · "
                                }
                            )
                        }
                        append("$ttsModelCfg=${if (ttsExists) "موجود" else "غائب←$resolvedTts"} · ")
                        append("$imageModelCfg=${if (imageExists) "موجود" else "غائب←$resolvedImage"}")
                    }
                    logDiagInfo(
                        "DIAG step=1 stage=models_list code=HTTP_${timed.httpCode} elapsedMs=${timed.latencyMs}ms count=${catalog.size} resolvedText=$resolvedText resolvedTrans=$resolvedTrans textExists=$textExists transExists=$transExists ttsExists=$ttsExists imageExists=$imageExists"
                    )
                    steps.add(
                        GeminiDiagStepResult(
                            stepNumber = 1,
                            titleAr = "1) GET v1beta/models",
                            code = "HTTP ${timed.httpCode}",
                            elapsedMs = timed.latencyMs,
                            isSuccess = true,
                            detailAr = detail
                        )
                    )
                },
                onFailure = { err ->
                    val diag = (err as? GeminiCallException)?.diagnostic
                    val code = diag?.code ?: err.javaClass.simpleName
                    val ms = diag?.latencyMs ?: 1L
                    val shortErr = diag?.messageAr ?: (err.message ?: "فشل الجلب")
                    logDiagWarn(
                        "DIAG step=1 stage=models_list code=$code elapsedMs=${ms}ms error=$shortErr"
                    )
                    steps.add(
                        GeminiDiagStepResult(
                            stepNumber = 1,
                            titleAr = "1) GET v1beta/models",
                            code = code,
                            elapsedMs = ms,
                            isSuccess = false,
                            detailAr = shortErr
                        )
                    )
                }
            )

            // Step 2: Minimal text generateContent "قل: مرحبا"
            val textDiagRes = executeGenerateContentWithFallback(
                roleKey = ROLE_COACH,
                roleLabelAr = "المعلّم الذكي",
                configuredModel = textModelCfg,
                capability = GeminiCapability.TEXT,
                apiKey = apiKey,
                callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS,
                operation = "diag_text",
                buildBodyForModel = { activeModel ->
                    GeminiRequestBuilder.buildTextBody(
                        prompt = GeminiRequestBuilder.DIAG_TEXT_PROMPT,
                        modelId = activeModel
                    )
                }
            )

            textDiagRes.fold(
                onSuccess = { timed ->
                    val usedModel = timed.actualModelId.ifBlank { textModelCfg }
                    val reply = runCatching {
                        ensureValidTextResponse(timed, operation = "diag_text", modelId = usedModel)
                    }.getOrElse { e ->
                        val diag = (e as? GeminiCallException)?.diagnostic
                        logDiagWarn(
                            "DIAG step=2 stage=diag_text configured=$textModelCfg actual=$usedModel code=${diag?.code ?: "parse_error"} elapsedMs=${timed.latencyMs}ms body=${GeminiRequestBuilder.sanitizeForDiagLog(timed.rawBody)}"
                        )
                        steps.add(
                            GeminiDiagStepResult(
                                stepNumber = 2,
                                titleAr = "2) توليد نص «قل: مرحبا»",
                                code = diag?.code ?: "parse_error",
                                elapsedMs = timed.latencyMs,
                                isSuccess = false,
                                detailAr = diag?.messageAr ?: "استجابة فارغة",
                                actualModelId = usedModel
                            )
                        )
                        null
                    }
                    if (reply != null) {
                        val modelNote = when {
                            GeminiModelsConfig.isAutoFastFlash(textModelCfg) ->
                                "النموذج الفعلي: $usedModel (تلقائي من القائمة) · الرد: «${reply.take(60)}»"
                            !usedModel.equals(textModelCfg, ignoreCase = true) ->
                                "النموذج الفعلي: $usedModel (بديل عن $textModelCfg) · الرد: «${reply.take(60)}»"
                            else ->
                                "النموذج: $usedModel · الرد: «${reply.take(60)}»"
                        }
                        logDiagInfo(
                            "DIAG step=2 stage=diag_text configured=$textModelCfg actual=$usedModel code=HTTP_${timed.httpCode} elapsedMs=${timed.latencyMs}ms body=${GeminiRequestBuilder.sanitizeForDiagLog(timed.rawBody)}"
                        )
                        steps.add(
                            GeminiDiagStepResult(
                                stepNumber = 2,
                                titleAr = "2) توليد نص «قل: مرحبا»",
                                code = "HTTP ${timed.httpCode}",
                                elapsedMs = timed.latencyMs,
                                isSuccess = true,
                                detailAr = modelNote,
                                actualModelId = usedModel
                            )
                        )
                    }
                },
                onFailure = { err ->
                    val diag = (err as? GeminiCallException)?.diagnostic
                    val code = diag?.code ?: err.javaClass.simpleName
                    val ms = diag?.latencyMs ?: 1L
                    val usedModel = diag?.modelId ?: textModelCfg
                    val shortErr = diag?.messageAr ?: (err.message ?: "فشل توليد النص")
                    logDiagWarn(
                        "DIAG step=2 stage=diag_text configured=$textModelCfg actual=$usedModel code=$code elapsedMs=${ms}ms error=$shortErr"
                    )
                    steps.add(
                        GeminiDiagStepResult(
                            stepNumber = 2,
                            titleAr = "2) توليد نص «قل: مرحبا»",
                            code = code,
                            elapsedMs = ms,
                            isSuccess = false,
                            detailAr = "$usedModel — $shortErr",
                            actualModelId = usedModel
                        )
                    )
                }
            )

            // Step 3: 1-second silent WAV transcription (16 kHz, 16-bit mono = 32,000 zero PCM bytes)
            val tempWav = File(context.cacheDir, "diag_silent_${System.nanoTime()}.wav")
            try {
                WavRecorder.writePcmAsWav(
                    pcmBytes = ByteArray(WavRecorder.SAMPLE_RATE * 2),
                    outFile = tempWav,
                    sampleRate = WavRecorder.SAMPLE_RATE
                )
                val b64Silent = Base64.encodeToString(tempWav.readBytes(), Base64.NO_WRAP)
                val wavPrompt = GeminiRequestBuilder.DIAG_SILENT_WAV_PROMPT

                val wavDiagRes = executeGenerateContentWithFallback(
                    roleKey = ROLE_TRANSCRIPTION,
                    roleLabelAr = "تفريغ الصوت",
                    configuredModel = transModelCfg,
                    capability = GeminiCapability.AUDIO_TRANSCRIPTION,
                    apiKey = apiKey,
                    callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                    firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS,
                    operation = "diag_silent_wav",
                    buildBodyForModel = { activeModel ->
                        GeminiRequestBuilder.buildInlineMediaBody(
                            prompt = wavPrompt,
                            mimeType = "audio/wav",
                            base64Data = b64Silent,
                            modelId = activeModel
                        )
                    }
                )

                wavDiagRes.fold(
                    onSuccess = { timed ->
                        val usedModel = timed.actualModelId.ifBlank { transModelCfg }
                        val check = runCatching {
                            ensureValidTextResponse(
                                timed = timed,
                                operation = "diag_silent_wav",
                                modelId = usedModel,
                                allowEmptySpeech = true
                            )
                        }
                        check.fold(
                            onSuccess = { text ->
                                val modelNote = when {
                                    GeminiModelsConfig.isAutoFastFlash(transModelCfg) ->
                                        "النموذج الفعلي: $usedModel (تلقائي من القائمة) · نجح رفع وقراءة WAV صامت (${text.take(40).ifBlank { "صمت" }})"
                                    !usedModel.equals(transModelCfg, ignoreCase = true) ->
                                        "النموذج الفعلي: $usedModel (بديل عن $transModelCfg) · نجح رفع وقراءة WAV صامت (${text.take(40).ifBlank { "صمت" }})"
                                    else ->
                                        "النموذج: $usedModel · نجح رفع وقراءة WAV صامت (${text.take(40).ifBlank { "صمت" }})"
                                }
                                logDiagInfo(
                                    "DIAG step=3 stage=diag_silent_wav configured=$transModelCfg actual=$usedModel code=HTTP_${timed.httpCode} elapsedMs=${timed.latencyMs}ms body=${GeminiRequestBuilder.sanitizeForDiagLog(timed.rawBody)}"
                                )
                                steps.add(
                                    GeminiDiagStepResult(
                                        stepNumber = 3,
                                        titleAr = "3) تفريغ WAV صامت (1 ثانية)",
                                        code = "HTTP ${timed.httpCode}",
                                        elapsedMs = timed.latencyMs,
                                        isSuccess = true,
                                        detailAr = modelNote,
                                        actualModelId = usedModel
                                    )
                                )
                            },
                            onFailure = { e ->
                                val diag = (e as? GeminiCallException)?.diagnostic
                                logDiagWarn(
                                    "DIAG step=3 stage=diag_silent_wav configured=$transModelCfg actual=$usedModel code=${diag?.code ?: "parse_error"} elapsedMs=${timed.latencyMs}ms body=${GeminiRequestBuilder.sanitizeForDiagLog(timed.rawBody)}"
                                )
                                steps.add(
                                    GeminiDiagStepResult(
                                        stepNumber = 3,
                                        titleAr = "3) تفريغ WAV صامت (1 ثانية)",
                                        code = diag?.code ?: "parse_error",
                                        elapsedMs = timed.latencyMs,
                                        isSuccess = false,
                                        detailAr = diag?.messageAr ?: "استجابة غير صالحة",
                                        actualModelId = usedModel
                                    )
                                )
                            }
                        )
                    },
                    onFailure = { err ->
                        val diag = (err as? GeminiCallException)?.diagnostic
                        val code = diag?.code ?: err.javaClass.simpleName
                        val ms = diag?.latencyMs ?: 1L
                        val usedModel = diag?.modelId ?: transModelCfg
                        val shortErr = diag?.messageAr ?: (err.message ?: "فشل تفريغ WAV")
                        logDiagWarn(
                            "DIAG step=3 stage=diag_silent_wav configured=$transModelCfg actual=$usedModel code=$code elapsedMs=${ms}ms error=$shortErr"
                        )
                        steps.add(
                            GeminiDiagStepResult(
                                stepNumber = 3,
                                titleAr = "3) تفريغ WAV صامت (1 ثانية)",
                                code = code,
                                elapsedMs = ms,
                                isSuccess = false,
                                detailAr = "$usedModel — $shortErr",
                                actualModelId = usedModel
                            )
                        )
                    }
                )
            } finally {
                runCatching { tempWav.delete() }
            }

            GeminiFullDiagnosticsReport(
                steps = steps,
                resolvedModels = _resolvedModels.value.values.toList()
            )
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
                messageAr = "لم يُرجع النموذج استجابة صالحة.",
                rawDetailForLog = timed.rawBody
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
                messageAr = "لم يُرجع النموذج نصًا.",
                rawDetailForLog = timed.rawBody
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
                messageAr = "الصوت غير متاح من النموذج المحدد.",
                rawDetailForLog = timed.rawBody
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

    private data class ModelProbe(
        val kind: ProbeKind,
        val modelId: String,
        val roleKey: String,
        val roleLabelAr: String
    )

    override suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult> =
        withContext(Dispatchers.IO) {
            val defaults = GeminiModelsConfig()
            val transId = GeminiRequestBuilder.cleanModelId(
                config.transcriptionModel.trim().ifBlank { defaults.transcriptionModel }
            )
            val coachId = GeminiRequestBuilder.cleanModelId(
                config.coachModel.trim().ifBlank { defaults.coachModel }
            )
            val visionId = GeminiRequestBuilder.cleanModelId(
                config.visionModel.trim().ifBlank { defaults.visionModel }
            )
            val imageModel = GeminiRequestBuilder.cleanModelId(
                config.imageModel.trim().ifBlank { defaults.imageModel }
            )
            val ttsModel = GeminiRequestBuilder.cleanModelId(
                config.ttsModel.trim().ifBlank { defaults.ttsModel }
            )
            val voice = config.ttsVoice.trim().ifBlank { defaults.ttsVoice }

            val probes = buildList {
                add(ModelProbe(ProbeKind.TEXT, transId, ROLE_TRANSCRIPTION, "تفريغ الصوت"))
                if (coachId != transId) {
                    add(ModelProbe(ProbeKind.TEXT, coachId, ROLE_COACH, "المعلّم الذكي"))
                }
                if (visionId != transId && visionId != coachId) {
                    add(ModelProbe(ProbeKind.TEXT, visionId, ROLE_VISION, "قراءة الورق"))
                }
                add(ModelProbe(ProbeKind.IMAGE_META, imageModel, ROLE_IMAGE, "رسومات القصص"))
                add(ModelProbe(ProbeKind.TTS, ttsModel, ROLE_TTS, "النطق الصوتي"))
            }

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

            fallbackCoordinator.clearNotFoundModels()
            val catalog = ensureModelsCatalog(apiKey, forceRefresh = true)
            // Also keep coach/vision mappings updated when they share the same configured ID as transcription
            val resolvedTrans = GeminiRequestBuilder.selectBestModelForCapability(
                transId, catalog, GeminiCapability.AUDIO_TRANSCRIPTION
            )
            recordModelUsage(ROLE_TRANSCRIPTION, "تفريغ الصوت", transId, resolvedTrans)
            recordModelUsage(
                ROLE_COACH,
                "المعلّم الذكي",
                coachId,
                GeminiRequestBuilder.selectBestModelForCapability(coachId, catalog, GeminiCapability.TEXT)
            )
            recordModelUsage(
                ROLE_VISION,
                "قراءة الورق",
                visionId,
                GeminiRequestBuilder.selectBestModelForCapability(visionId, catalog, GeminiCapability.VISION)
            )

            coroutineScope {
                probes.map { probe ->
                    async {
                        runSingleProbe(probe, apiKey, voice, catalog)
                    }
                }.awaitAll()
            }
        }

    private suspend fun runSingleProbe(
        probe: ModelProbe,
        apiKey: String,
        voiceName: String,
        catalog: List<GeminiModelInfo>
    ): ModelConnectionResult {
        return try {
            when (probe.kind) {
                ProbeKind.TEXT -> {
                    executeGenerateContentWithFallback(
                        roleKey = probe.roleKey,
                        roleLabelAr = probe.roleLabelAr,
                        configuredModel = probe.modelId,
                        capability = GeminiCapability.TEXT,
                        apiKey = apiKey,
                        callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                        firstAttemptBudgetMs = FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS,
                        operation = "probe_text",
                        buildBodyForModel = { activeModel ->
                            GeminiRequestBuilder.buildTextBody(
                                prompt = GeminiRequestBuilder.CONNECTION_TEST_TEXT_PROMPT,
                                modelId = activeModel
                            )
                        }
                    ).fold(
                        onSuccess = { timed ->
                            val actual = timed.actualModelId.ifBlank { probe.modelId }
                            val hasCandidates = (timed.json.optJSONArray("candidates")?.length() ?: 0) > 0
                            if (hasCandidates) {
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = true,
                                    actualModelId = actual,
                                    didFallback = !GeminiModelsConfig.isAutoFastFlash(probe.modelId) &&
                                        !actual.equals(probe.modelId, ignoreCase = true)
                                )
                            } else {
                                recordFailure(
                                    operation = "probe_text",
                                    modelId = actual,
                                    code = "parse_error (no_candidates)",
                                    latencyMs = timed.latencyMs,
                                    messageAr = "لم يُرجع النموذج استجابة صالحة."
                                )
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = false,
                                    errorAr = "لم يُرجع النموذج استجابة صالحة.",
                                    actualModelId = actual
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
                    val targetModel = GeminiRequestBuilder.selectBestModelForCapability(
                        configuredModel = probe.modelId,
                        availableModels = catalog,
                        capability = GeminiCapability.IMAGE_GENERATION,
                        excludedModels = fallbackCoordinator.notFoundSnapshot()
                    )
                    recordModelUsage(probe.roleKey, probe.roleLabelAr, probe.modelId, targetModel)
                    val url = GeminiRequestBuilder.modelGetUrl(targetModel)
                    val req = GeminiRequestBuilder.buildGetRequest(url, apiKey)
                    executeJsonRequest(
                        req = req,
                        callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                        operation = "probe_image",
                        modelId = targetModel
                    ).fold(
                        onSuccess = { timed ->
                            if (timed.json.optString("name").isNotBlank()) {
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = true,
                                    actualModelId = targetModel,
                                    didFallback = !targetModel.equals(probe.modelId, ignoreCase = true)
                                )
                            } else {
                                recordFailure(
                                    operation = "probe_image",
                                    modelId = targetModel,
                                    code = "parse_error (missing_model_name)",
                                    latencyMs = timed.latencyMs,
                                    messageAr = "تعذّر التحقق من بيانات النموذج."
                                )
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = false,
                                    errorAr = "تعذّر التحقق من بيانات النموذج.",
                                    actualModelId = targetModel
                                )
                            }
                        },
                        onFailure = { err ->
                            ModelConnectionResult(
                                modelId = probe.modelId,
                                isWorking = false,
                                errorAr = err.message ?: "تعذّر الوصول للنموذج المحدد.",
                                actualModelId = targetModel
                            )
                        }
                    )
                }

                ProbeKind.TTS -> {
                    executeGenerateContentWithFallback(
                        roleKey = probe.roleKey,
                        roleLabelAr = probe.roleLabelAr,
                        configuredModel = probe.modelId,
                        capability = GeminiCapability.TTS,
                        apiKey = apiKey,
                        callTimeoutMs = TIMEOUT_CONNECTION_TEST_MS,
                        bypassTtsCooldown = true,
                        operation = "probe_tts",
                        buildBodyForModel = { activeModel ->
                            GeminiRequestBuilder.buildTtsRequestBody(
                                text = GeminiRequestBuilder.CONNECTION_TEST_TTS_WORD,
                                modelId = activeModel,
                                voiceName = voiceName
                            )
                        }
                    ).fold(
                        onSuccess = { timed ->
                            val actual = timed.actualModelId.ifBlank { probe.modelId }
                            val audioPart = findInlineDataPart(timed.json, mimePrefix = "audio/")
                            if (audioPart != null && audioPart.optString("data").isNotBlank()) {
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = true,
                                    actualModelId = actual,
                                    didFallback = !actual.equals(probe.modelId, ignoreCase = true)
                                )
                            } else {
                                recordFailure(
                                    operation = "probe_tts",
                                    modelId = actual,
                                    code = "parse_error (missing_audio_part)",
                                    latencyMs = timed.latencyMs,
                                    messageAr = "الصوت غير متاح من النموذج المحدد."
                                )
                                ModelConnectionResult(
                                    modelId = probe.modelId,
                                    isWorking = false,
                                    errorAr = "الصوت غير متاح من النموذج المحدد.",
                                    actualModelId = actual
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
            logDiagWarn("FAIL stage=probe model=${probe.modelId} status=${t.javaClass.simpleName} elapsedMs=1ms detail=${t.message}")
            ModelConnectionResult(
                modelId = probe.modelId,
                isWorking = false,
                errorAr = "تعذّر إتمام اختبار الاتصال حاليًا."
            )
        }
    }

    private suspend fun postGenerateContent(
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

    private suspend fun awaitRawHttpResponse(call: Call): RawHttpResponse =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isActive) return
                    cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val raw = try {
                        response.use { resp ->
                            RawHttpResponse(
                                code = resp.code,
                                isSuccessful = resp.isSuccessful,
                                body = resp.body?.string().orEmpty()
                            )
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                        return
                    }
                    if (cont.isActive) {
                        cont.resume(raw)
                    }
                }
            })
        }

    private suspend fun executeJsonRequest(
        req: Request,
        callTimeoutMs: Long,
        operation: String,
        modelId: String,
        updateGlobalLastError: Boolean = true
    ): Result<TimedJsonResponse> {
        val startNs = System.nanoTime()
        fun elapsedMs(): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        fun fail(
            code: String,
            latency: Long,
            messageAr: String,
            rawDetail: String? = null,
            cause: Throwable? = null
        ): Result<TimedJsonResponse> {
            return if (updateGlobalLastError) {
                Result.failure(
                    recordFailure(
                        operation = operation,
                        modelId = modelId,
                        code = code,
                        latencyMs = latency,
                        messageAr = messageAr,
                        rawDetailForLog = rawDetail,
                        cause = cause
                    )
                )
            } else {
                val cleanModel = GeminiRequestBuilder.cleanModelId(modelId).ifBlank { "models" }
                val errClass = cause?.javaClass?.simpleName
                val statusSummary = if (errClass != null && !code.contains(errClass)) "$code/$errClass" else code
                logDiagWarn(
                    "FAIL stage=$operation model=$cleanModel status=$statusSummary elapsedMs=${latency}ms detail=${GeminiRequestBuilder.sanitizeForDiagLog(rawDetail ?: cause?.message ?: messageAr)}"
                )
                val diag = GeminiDiagnosticError(
                    operation = operation,
                    modelId = cleanModel,
                    code = code,
                    latencyMs = latency,
                    messageAr = messageAr
                )
                Result.failure(GeminiCallException(diag, cause))
            }
        }

        return try {
            val callClient = clientForTimeout(callTimeoutMs)
            val rawResp = awaitRawHttpResponse(callClient.newCall(req))
            val latency = elapsedMs()
            if (!rawResp.isSuccessful) {
                val apiStatus = runCatching {
                    JSONObject(rawResp.body).optJSONObject("error")?.optString("status")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                val code = if (apiStatus != null) "HTTP ${rawResp.code} ($apiStatus)" else "HTTP ${rawResp.code}"
                val friendly = when (rawResp.code) {
                    400, 404 -> "تعذّر الوصول للنموذج المحدد (${rawResp.code})."
                    401, 403 -> "مفتاح Gemini غير صالح أو تنقصه الصلاحية (${rawResp.code})."
                    429 -> "تم تجاوز حد الاستخدام المؤقت (429)."
                    else -> "الخدمة الذكية مشغولة حاليًا (${rawResp.code})."
                }
                return fail(code, latency, friendly, rawDetail = rawResp.body)
            }
            val parsedJson = try {
                JSONObject(rawResp.body)
            } catch (je: JSONException) {
                return fail(
                    code = "parse_error (invalid_json)",
                    latency = latency,
                    messageAr = "تعذّر قراءة استجابة الخدمة الذكية.",
                    rawDetail = rawResp.body,
                    cause = je
                )
            }
            Result.success(
                TimedJsonResponse(
                    json = parsedJson,
                    latencyMs = latency,
                    httpCode = rawResp.code,
                    rawBody = rawResp.body,
                    actualModelId = GeminiRequestBuilder.cleanModelId(modelId)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            fail(
                code = "timeout",
                latency = elapsedMs(),
                messageAr = "انتهت مهلة الاتصال بالخدمة الذكية.",
                rawDetail = "SocketTimeoutException: ${e.message}",
                cause = e
            )
        } catch (e: InterruptedIOException) {
            fail(
                code = "timeout",
                latency = elapsedMs(),
                messageAr = "انتهت مهلة الاتصال بالخدمة الذكية.",
                rawDetail = "InterruptedIOException: ${e.message ?: "callTimeout"} (cause=${e.cause?.message})",
                cause = e
            )
        } catch (e: IOException) {
            fail(
                code = "network (${e.javaClass.simpleName})",
                latency = elapsedMs(),
                messageAr = "لا يتوفر اتصال بالإنترنت.",
                rawDetail = "${e.javaClass.simpleName}: ${e.message}",
                cause = e
            )
        } catch (e: Exception) {
            fail(
                code = "error (${e.javaClass.simpleName})",
                latency = elapsedMs(),
                messageAr = "تعذّر الاتصال بالخدمة الذكية حاليًا.",
                rawDetail = "${e.javaClass.simpleName}: ${e.message}",
                cause = e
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
        const val DIAG_LOG_TAG = "QiraaDiag"
        const val ROLE_TRANSCRIPTION = "transcription"
        const val ROLE_COACH = "coach"
        const val ROLE_VISION = "vision"
        const val ROLE_IMAGE = "image"
        const val ROLE_TTS = "tts"

        const val CONNECT_TIMEOUT_MS = 6_000L
        const val TIMEOUT_MODELS_LIST_MS = 12_000L
        const val TIMEOUT_TRANSCRIPTION_MS = 45_000L
        const val TIMEOUT_TEACHER_NOTE_MS = 30_000L
        const val FIRST_ATTEMPT_TIMEOUT_TRANSCRIPTION_MS = 12_000L
        const val FIRST_ATTEMPT_TIMEOUT_TEACHER_NOTE_MS = 10_000L
        const val TIMEOUT_SENTENCE_TTS_MS = 40_000L
        const val TIMEOUT_WORD_TTS_MS = 20_000L
        const val TIMEOUT_PARENT_SUMMARY_MS = 60_000L
        const val TIMEOUT_CONNECTION_TEST_MS = 20_000L
        const val TIMEOUT_ILLUSTRATION_MS = 60_000L
        const val BUSY_MODEL_TTL_MS = GeminiFallbackCoordinator.DEFAULT_BUSY_TTL_MS
        const val TTS_QUOTA_COOLDOWN_MS = GeminiFallbackCoordinator.DEFAULT_TTS_QUOTA_COOLDOWN_MS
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
