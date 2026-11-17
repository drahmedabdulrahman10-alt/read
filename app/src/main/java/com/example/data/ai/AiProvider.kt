package com.example.data.ai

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

interface AiProvider {
    suspend fun transcribeAudio(wavFile: File, modelId: String): Result<String>
    suspend fun generateCoachFeedback(mistakesSummary: String, modelId: String): Result<String>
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
        text: String,
        modelId: String
    ): Result<File>
}
