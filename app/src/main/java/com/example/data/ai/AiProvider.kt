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
    val errorAr: String? = null
)

data class SentenceAiFeedback(
    val noteAr: String,
    val likelyCorrectWordPositions: Set<Int> = emptySet()
)

interface AiProvider {
    val lastError: StateFlow<GeminiDiagnosticError?>
        get() = MutableStateFlow(null)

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
}
