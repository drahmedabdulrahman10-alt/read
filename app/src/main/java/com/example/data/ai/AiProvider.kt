package com.example.data.ai

import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.WordResult
import java.io.File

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
