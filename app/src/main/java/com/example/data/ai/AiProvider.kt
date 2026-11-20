package com.example.data.ai

import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.WordResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException

data class GeminiDiagnosticError(
    val operation: String,
    val modelId: String,
    val code: String,
    val latencyMs: Long,
    val messageAr: String,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toEngineNoteEntry(): String =
        "Gemini[$operation/${GeminiRequestBuilder.cleanModelId(modelId)}]: $code (${latencyMs}ms)"

    fun toDisplaySummary(): String =
        "$operation (${GeminiRequestBuilder.cleanModelId(modelId)}): $code · ${latencyMs}ms — $messageAr"
}

class GeminiCallException(
    val diagnostic: GeminiDiagnosticError,
    cause: Throwable? = null
) : IOException(diagnostic.messageAr, cause)

data class PaperMistakeSuggestion(
    val expectedWord: String,
    val observedWord: String,
    val reasonAr: String
)

data class PaperAnalysisResult(
    val rawTranscription: String,
    val suggestions: List<PaperMistakeSuggestion>
)

data class ModelConnectionResult(
    val modelId: String,
    val isWorking: Boolean,
    val errorAr: String? = null,
    val actualModelId: String = modelId,
    val didFallback: Boolean = false
)

data class ResolvedModelUsage(
    val roleKey: String,
    val roleLabelAr: String,
    val configuredModel: String,
    val actualModel: String,
    val didFallback: Boolean = !GeminiModelsConfig.isAutoFastFlash(configuredModel) &&
        GeminiRequestBuilder.cleanModelId(configuredModel) !=
        GeminiRequestBuilder.cleanModelId(actualModel)
)

data class GeminiTtsQuotaState(
    val isQuotaExhausted: Boolean = false,
    val exhaustedUntilMs: Long = 0L,
    val noteAr: String? = null
) {
    fun isActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        isQuotaExhausted && nowMs < exhaustedUntilMs

    fun activeNoteAr(nowMs: Long = System.currentTimeMillis()): String? =
        if (isActive(nowMs)) noteAr else null
}

data class GeminiDiagStepResult(
    val stepNumber: Int,
    val titleAr: String,
    val code: String,
    val elapsedMs: Long,
    val isSuccess: Boolean,
    val detailAr: String,
    val actualModelId: String? = null
)

data class GeminiFullDiagnosticsReport(
    val steps: List<GeminiDiagStepResult>,
    val resolvedModels: List<ResolvedModelUsage> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis()
)

data class SentenceAiFeedback(
    val noteAr: String,
    val likelyCorrectWordPositions: Set<Int> = emptySet()
)

interface AiProvider {
    val lastError: StateFlow<GeminiDiagnosticError?>
        get() = MutableStateFlow(null)

    val resolvedModels: StateFlow<Map<String, ResolvedModelUsage>>
        get() = MutableStateFlow(emptyMap())

    val ttsQuotaState: StateFlow<GeminiTtsQuotaState>
        get() = MutableStateFlow(GeminiTtsQuotaState())

    fun isGeminiTtsInCooldown(): Boolean = ttsQuotaState.value.isActive()

    fun resetTtsQuotaCooldown() {}

    suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String>
    suspend fun generateCoachFeedback(mistakesSummary: String, modelId: String): Result<String>
    suspend fun generateSentenceReadingFeedback(
        expectedSentence: String,
        verbatimTranscript: String,
        wordResults: List<WordResult>,
        modelId: String
    ): Result<SentenceAiFeedback>
    suspend fun generateParentSmartSummary(
        aggregatedReport: String,
        modelId: String
    ): Result<String>
    suspend fun suggestPaperMistakes(
        imageFile: File,
        expectedText: String,
        modelId: String
    ): Result<PaperAnalysisResult>
    suspend fun generateStoryIllustration(
        textId: String,
        title: String,
        storyText: String,
        modelId: String
    ): Result<File>
    suspend fun generateTtsAudio(
        textId: String,
        sentenceIndex: Int,
        text: String,
        modelId: String,
        voiceName: String = GeminiModelsConfig().ttsVoice
    ): Result<File>
    suspend fun generateWordTtsAudio(
        word: String,
        modelId: String,
        voiceName: String = GeminiModelsConfig().ttsVoice
    ): Result<File>
    suspend fun testModelsConnection(config: GeminiModelsConfig): List<ModelConnectionResult>
    suspend fun runGeminiDiagnostics(config: GeminiModelsConfig = GeminiModelsConfig()): GeminiFullDiagnosticsReport =
        GeminiFullDiagnosticsReport(emptyList())
}
