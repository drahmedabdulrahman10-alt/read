package com.example.domain.reading

import com.example.domain.model.MasteryConfig
import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus

const val ENGINE_MODE_HUMAN = "HUMAN"
const val HUMAN_EVALUATION_LABEL_AR = "تقييم مستمع"

data class ReadingModeResolution(
    val selectedMode: ReadingListenerMode,
    val showChooser: Boolean,
    val preselectedHumanBecauseMicUnavailable: Boolean
)

data class ToggleHumanFlagResult(
    val flaggedPositions: Set<Int>,
    val hitMaxLimit: Boolean
)

/**
 * Resolves which reading listener mode should be preselected at the start of the Read step.
 * - If microphone permission is missing or speech recognition is unavailable, listener mode
 *   ("مستمع بجانبي") is always preselected.
 * - Otherwise follows the parent's default preference, remembering the device's last choice
 *   when the preference is "اسأل في كل مرة".
 */
fun resolveInitialReadingListenerMode(
    defaultPreference: ReadingListenerDefaultPreference,
    lastChoice: ReadingListenerMode?,
    hasMicPermission: Boolean,
    isRecognitionAvailable: Boolean
): ReadingModeResolution {
    val micOrRecognitionUnavailable = !hasMicPermission || !isRecognitionAvailable
    return when (defaultPreference) {
        ReadingListenerDefaultPreference.HUMAN -> ReadingModeResolution(
            selectedMode = ReadingListenerMode.HUMAN,
            showChooser = false,
            preselectedHumanBecauseMicUnavailable = false
        )
        ReadingListenerDefaultPreference.APP -> {
            if (micOrRecognitionUnavailable) {
                ReadingModeResolution(
                    selectedMode = ReadingListenerMode.HUMAN,
                    showChooser = true,
                    preselectedHumanBecauseMicUnavailable = true
                )
            } else {
                ReadingModeResolution(
                    selectedMode = ReadingListenerMode.APP,
                    showChooser = false,
                    preselectedHumanBecauseMicUnavailable = false
                )
            }
        }
        ReadingListenerDefaultPreference.ASK_EVERY_TIME -> {
            val preselected = when {
                micOrRecognitionUnavailable -> ReadingListenerMode.HUMAN
                lastChoice != null -> lastChoice
                else -> ReadingListenerMode.APP
            }
            ReadingModeResolution(
                selectedMode = preselected,
                showChooser = true,
                preselectedHumanBecauseMicUnavailable = micOrRecognitionUnavailable
            )
        }
    }
}

/**
 * Tokenizes a sentence into the exact word list used for both human-listener tap targets
 * and [WordResult] indices, ignoring stray punctuation or standalone diacritic tokens.
 */
fun tokenizeSentenceForHumanGrading(expectedSentence: String): List<String> {
    return ArabicTextUtils.tokenizeRawWords(expectedSentence)
        .filter { ArabicTextUtils.normalizeForReading(it).isNotEmpty() }
}

/**
 * Toggles a word position in or out of the human listener's practice-words selection,
 * enforcing the calm tolerant cap of at most [maxFlaggedWords] (default 2) per sentence.
 */
fun toggleHumanFlaggedPosition(
    currentFlagged: Set<Int>,
    position: Int,
    maxFlaggedWords: Int = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
): ToggleHumanFlagResult {
    if (position < 0) return ToggleHumanFlagResult(currentFlagged, hitMaxLimit = false)
    if (position in currentFlagged) {
        return ToggleHumanFlagResult(
            flaggedPositions = currentFlagged - position,
            hitMaxLimit = false
        )
    }
    val limit = maxFlaggedWords.coerceAtLeast(0)
    if (currentFlagged.size >= limit) {
        return ToggleHumanFlagResult(
            flaggedPositions = currentFlagged,
            hitMaxLimit = true
        )
    }
    return ToggleHumanFlagResult(
        flaggedPositions = currentFlagged + position,
        hitMaxLimit = false
    )
}

/**
 * Builds per-word [WordResult] entries from a human listener's sentence decision.
 * Unflagged words are marked [WordStatus.CORRECT]; listener-toggled practice words
 * (capped to [maxFlaggedWords]) are marked [WordStatus.WRONG] so they feed into
 * the calm amber "لنتدرّب عليها" retry step and error-pattern summaries.
 */
fun buildHumanGradedWordResults(
    expectedSentence: String,
    flaggedPositions: Set<Int>,
    maxFlaggedWords: Int = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
): List<WordResult> {
    val words = tokenizeSentenceForHumanGrading(expectedSentence)
    if (words.isEmpty()) return emptyList()
    val validFlagged = flaggedPositions
        .filter { it in words.indices }
        .sorted()
        .take(maxFlaggedWords.coerceAtLeast(0))
        .toSet()

    return words.mapIndexed { idx, expectedWord ->
        val isFlagged = idx in validFlagged
        WordResult(
            position = idx,
            expectedWord = expectedWord,
            heardWord = if (isFlagged) null else expectedWord,
            status = if (isFlagged) WordStatus.WRONG else WordStatus.CORRECT,
            wasOverridden = false
        )
    }
}
