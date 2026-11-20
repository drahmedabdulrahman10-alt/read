package com.example.domain.reading

import com.example.domain.model.MasteryConfig
import com.example.domain.model.ReadingAlignmentResult
import com.example.domain.model.ReadingMetrics
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus

fun alignReading(
    expected: String,
    heard: List<String>,
    lowConfidence: Boolean = false,
    maxFlaggedWords: Int = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
): List<WordResult> {
    return alignReadingDetailed(
        expected = expected,
        heard = heard,
        lowConfidence = lowConfidence,
        maxFlaggedWords = maxFlaggedWords
    ).wordResults
}

private fun tokenizeExpectedDisplayAndNormPairs(text: String): List<Pair<String, String>> {
    return ArabicTextUtils.tokenizeRawWords(text)
        .map { display -> display to ArabicTextUtils.normalizeForReading(display) }
        .filter { (_, norm) -> norm.isNotEmpty() }
}

private fun tokenizeHeardDisplayAndNormPairs(text: String): List<Pair<String, String>> {
    val rawPairs = ArabicTextUtils.tokenizeRawWords(text)
        .map { display -> display to ArabicTextUtils.normalizeForReading(display) }
        .filter { (_, norm) -> norm.isNotEmpty() }
    if (rawPairs.size <= 1) return rawPairs

    val merged = ArrayList<Pair<String, String>>(rawPairs.size)
    var pendingDisplay = ""
    var pendingNorm = ""

    for ((display, norm) in rawPairs) {
        when {
            pendingNorm.isEmpty() && norm in ArabicTextUtils.SPLIT_PREFIX_TOKENS -> {
                pendingDisplay = display
                pendingNorm = norm
            }
            (pendingNorm == "و" || pendingNorm == "ف") && norm == "ال" -> {
                pendingDisplay = "$pendingDisplay $display"
                pendingNorm += "ال"
            }
            pendingNorm.isNotEmpty() && norm in ArabicTextUtils.SPLIT_PREFIX_TOKENS -> {
                merged.add(pendingDisplay to pendingNorm)
                pendingDisplay = display
                pendingNorm = norm
            }
            pendingNorm.isNotEmpty() -> {
                merged.add("$pendingDisplay $display" to (pendingNorm + norm))
                pendingDisplay = ""
                pendingNorm = ""
            }
            else -> {
                merged.add(display to norm)
            }
        }
    }
    if (pendingNorm.isNotEmpty()) {
        merged.add(pendingDisplay to pendingNorm)
    }
    return merged
}

private sealed interface AlignedStep {
    data class OneToOne(val expIdx: Int, val heardIdx: Int) : AlignedStep
    data class MergedExpectedToHeard(val expIndices: List<Int>, val heardIdx: Int) : AlignedStep
    data class MergedHeardToExpected(val expIdx: Int, val heardIndices: List<Int>) : AlignedStep
    data class SkippedExpected(val expIdx: Int) : AlignedStep
    data class ExtraHeard(val heardIdx: Int) : AlignedStep
}

private fun canMergeTwoExpected(firstNorm: String, secondNorm: String): Boolean {
    return firstNorm in ArabicTextUtils.SPLIT_PREFIX_TOKENS && secondNorm.isNotEmpty()
}

private fun canMergeThreeExpected(firstNorm: String, secondNorm: String, thirdNorm: String): Boolean {
    return (firstNorm == "و" || firstNorm == "ف") && secondNorm == "ال" && thirdNorm.isNotEmpty()
}

private const val MAX_SYLLABLE_MERGE_TOKENS = 4

fun alignReadingDetailed(
    expected: String,
    heard: List<String>,
    lowConfidence: Boolean = false,
    maxFlaggedWords: Int = MasteryConfig.MAX_FLAGGED_WORDS_PER_SENTENCE
): ReadingAlignmentResult {
    val expectedWords = tokenizeExpectedDisplayAndNormPairs(expected)
    val primaryHeardWords = tokenizeHeardDisplayAndNormPairs(heard.firstOrNull().orEmpty())

    if (expectedWords.isEmpty()) {
        return ReadingAlignmentResult(emptyList(), primaryHeardWords.map { it.first })
    }

    val alternativeTokensList = heard.drop(1).map { alt ->
        tokenizeHeardDisplayAndNormPairs(alt).map { (_, norm) -> norm }
    }

    val n = expectedWords.size
    val m = primaryHeardWords.size
    val dp = Array(n + 1) { IntArray(m + 1) }

    for (i in 0..n) dp[i][0] = i
    for (j in 0..m) dp[0][j] = j

    for (i in 1..n) {
        val (expRaw, expNorm) = expectedWords[i - 1]
        for (j in 1..m) {
            val matchCost = if (wordsMatchForReading(expNorm, primaryHeardWords[j - 1].second, expRaw)) 0 else 1
            var best = minOf(
                dp[i - 1][j - 1] + matchCost,
                dp[i - 1][j] + 1,
                dp[i][j - 1] + 1
            )
            // Glued ASR token matching split expected prefix+word
            if (i >= 2 && canMergeTwoExpected(expectedWords[i - 2].second, expNorm)) {
                val combined = expectedWords[i - 2].second + expNorm
                if (wordsMatchForReading(combined, primaryHeardWords[j - 1].second, expRaw)) {
                    best = minOf(best, dp[i - 2][j - 1])
                }
            }
            if (i >= 3 && canMergeThreeExpected(
                    expectedWords[i - 3].second,
                    expectedWords[i - 2].second,
                    expNorm
                )
            ) {
                val combined = expectedWords[i - 3].second + expectedWords[i - 2].second + expNorm
                if (wordsMatchForReading(combined, primaryHeardWords[j - 1].second, expRaw)) {
                    best = minOf(best, dp[i - 3][j - 1])
                }
            }
            // Syllable-by-syllable sounding out: 2..4 consecutive heard fragments spelling the expected word
            val maxK = minOf(MAX_SYLLABLE_MERGE_TOKENS, j)
            for (k in 2..maxK) {
                val combinedHeard = buildString {
                    for (idx in (j - k) until j) append(primaryHeardWords[idx].second)
                }
                if (wordsMatchForReading(expNorm, combinedHeard, expRaw)) {
                    best = minOf(best, dp[i - 1][j - k])
                }
            }
            dp[i][j] = best
        }
    }

    val steps = ArrayList<AlignedStep>()
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        var matchedMultiHeard = false
        if (i > 0 && j >= 2) {
            val (expRaw, expNorm) = expectedWords[i - 1]
            // Prefer exact single-word match at the end (e.g. "مل عب الملعب" matches last "الملعب")
            val singleMatchesHere = wordsMatchForReading(expNorm, primaryHeardWords[j - 1].second, expRaw)
            if (!singleMatchesHere) {
                val maxK = minOf(MAX_SYLLABLE_MERGE_TOKENS, j)
                for (k in 2..maxK) {
                    val combinedHeard = buildString {
                        for (idx in (j - k) until j) append(primaryHeardWords[idx].second)
                    }
                    if (wordsMatchForReading(expNorm, combinedHeard, expRaw) && dp[i][j] == dp[i - 1][j - k]) {
                        steps.add(AlignedStep.MergedHeardToExpected(i - 1, ((j - k) until j).toList()))
                        i -= 1
                        j -= k
                        matchedMultiHeard = true
                        break
                    }
                }
            }
        }
        if (matchedMultiHeard) continue

        when {
            i >= 3 && j >= 1 &&
                canMergeThreeExpected(
                    expectedWords[i - 3].second,
                    expectedWords[i - 2].second,
                    expectedWords[i - 1].second
                ) &&
                wordsMatchForReading(
                    expectedWords[i - 3].second + expectedWords[i - 2].second + expectedWords[i - 1].second,
                    primaryHeardWords[j - 1].second,
                    expectedWords[i - 1].first
                ) &&
                dp[i][j] == dp[i - 3][j - 1] -> {
                steps.add(AlignedStep.MergedExpectedToHeard(listOf(i - 3, i - 2, i - 1), j - 1))
                i -= 3
                j -= 1
            }
            i >= 2 && j >= 1 &&
                canMergeTwoExpected(expectedWords[i - 2].second, expectedWords[i - 1].second) &&
                wordsMatchForReading(
                    expectedWords[i - 2].second + expectedWords[i - 1].second,
                    primaryHeardWords[j - 1].second,
                    expectedWords[i - 1].first
                ) &&
                dp[i][j] == dp[i - 2][j - 1] -> {
                steps.add(AlignedStep.MergedExpectedToHeard(listOf(i - 2, i - 1), j - 1))
                i -= 2
                j -= 1
            }
            i > 0 && j > 0 -> {
                val (expRaw, expNorm) = expectedWords[i - 1]
                val matchCost = if (wordsMatchForReading(expNorm, primaryHeardWords[j - 1].second, expRaw)) 0 else 1
                if (dp[i][j] == dp[i - 1][j - 1] + matchCost) {
                    steps.add(AlignedStep.OneToOne(i - 1, j - 1))
                    i--
                    j--
                } else if (dp[i][j] == dp[i - 1][j] + 1) {
                    steps.add(AlignedStep.SkippedExpected(i - 1))
                    i--
                } else {
                    steps.add(AlignedStep.ExtraHeard(j - 1))
                    j--
                }
            }
            i > 0 -> {
                steps.add(AlignedStep.SkippedExpected(i - 1))
                i--
            }
            else -> {
                steps.add(AlignedStep.ExtraHeard(j - 1))
                j--
            }
        }
    }
    steps.reverse()

    val rawResults = ArrayList<WordResult>(n)
    val extraWords = ArrayList<String>()

    for (step in steps) {
        when (step) {
            is AlignedStep.MergedExpectedToHeard -> {
                for (expIdx in step.expIndices) {
                    val (expectedWord, _) = expectedWords[expIdx]
                    rawResults.add(
                        WordResult(
                            position = expIdx,
                            expectedWord = expectedWord,
                            heardWord = expectedWord,
                            status = WordStatus.CORRECT
                        )
                    )
                }
            }
            is AlignedStep.MergedHeardToExpected -> {
                val (expectedWord, _) = expectedWords[step.expIdx]
                rawResults.add(
                    WordResult(
                        position = step.expIdx,
                        expectedWord = expectedWord,
                        heardWord = expectedWord,
                        status = WordStatus.CORRECT
                    )
                )
            }
            is AlignedStep.OneToOne -> {
                val expIdx = step.expIdx
                val heardIdx = step.heardIdx
                val (expectedWord, expNorm) = expectedWords[expIdx]
                val (heardDisplay, heardNorm) = primaryHeardWords[heardIdx]
                val matchedPrimary = wordsMatchForReading(expNorm, heardNorm, expectedWord)
                val matchedAlt = !matchedPrimary && matchesExpectedInAlternatives(
                    expectedWords = expectedWords,
                    expectedIndex = expIdx,
                    alternatives = alternativeTokensList
                )
                val altsDisagree = !matchedPrimary && !matchedAlt && alternativesDisagreeAtPosition(
                    heardIndex = heardIdx,
                    expectedIndex = expIdx,
                    expectedTotal = n,
                    primaryTokens = primaryHeardWords.map { it.second },
                    primaryHeardNorm = heardNorm,
                    alternatives = alternativeTokensList
                )

                val status = when {
                    matchedPrimary || matchedAlt -> WordStatus.CORRECT
                    lowConfidence || altsDisagree -> WordStatus.UNCERTAIN
                    else -> WordStatus.WRONG
                }
                rawResults.add(
                    WordResult(
                        position = expIdx,
                        expectedWord = expectedWord,
                        heardWord = if (status == WordStatus.CORRECT) expectedWord else heardDisplay,
                        status = status
                    )
                )
            }
            is AlignedStep.SkippedExpected -> {
                val expIdx = step.expIdx
                val (expectedWord, _) = expectedWords[expIdx]
                val matchedAlt = matchesExpectedInAlternatives(
                    expectedWords = expectedWords,
                    expectedIndex = expIdx,
                    alternatives = alternativeTokensList
                )
                val status = when {
                    matchedAlt -> WordStatus.CORRECT
                    lowConfidence -> WordStatus.UNCERTAIN
                    else -> WordStatus.SKIPPED
                }
                rawResults.add(
                    WordResult(
                        position = expIdx,
                        expectedWord = expectedWord,
                        heardWord = if (status == WordStatus.CORRECT) expectedWord else null,
                        status = status
                    )
                )
            }
            is AlignedStep.ExtraHeard -> {
                extraWords.add(primaryHeardWords[step.heardIdx].first)
            }
        }
    }

    val cappedResults = applyMaxFlaggedCap(rawResults, maxFlaggedWords)

    return ReadingAlignmentResult(
        wordResults = cappedResults,
        extraWords = extraWords
    )
}

/**
 * Caps flagged practice words (WRONG / SKIPPED) to at most [maxFlaggedWords] per sentence
 * to prevent error flooding. Prioritizes content words (>= 3 normalized chars) and misread
 * words over skipped short words, accepting any remaining doubtful words.
 */
private fun applyMaxFlaggedCap(
    results: List<WordResult>,
    maxFlaggedWords: Int
): List<WordResult> {
    if (maxFlaggedWords < 0) return results
    val flagged = results.filter { it.status.isFlaggedForPractice }
    if (flagged.size <= maxFlaggedWords) return results

    val keepPositions = flagged
        .sortedWith(
            compareByDescending<WordResult> {
                ArabicTextUtils.normalizeForReading(it.expectedWord).length >= 3
            }.thenByDescending {
                it.status == WordStatus.WRONG
            }.thenBy {
                it.position
            }
        )
        .take(maxFlaggedWords)
        .map { it.position }
        .toSet()

    return results.map { word ->
        if (word.status.isFlaggedForPractice && word.position !in keepPositions) {
            word.copy(
                status = WordStatus.CORRECT,
                heardWord = word.expectedWord
            )
        } else {
            word
        }
    }
}

internal fun wordsMatchForReading(
    expectedNorm: String,
    heardNorm: String,
    expectedRaw: String = ""
): Boolean {
    if (expectedNorm == heardNorm) return true
    if (ArabicTextUtils.matchesWithDialectTolerance(expectedNorm, heardNorm, expectedRaw)) {
        return true
    }
    if (MasteryConfig.readingFuzzyMaxDistance > 0 &&
        expectedNorm.length >= MasteryConfig.readingFuzzyMinLength &&
        ArabicTextUtils.charEditDistance(expectedNorm, heardNorm) <= MasteryConfig.readingFuzzyMaxDistance
    ) {
        return true
    }
    return false
}

private fun matchesExpectedInAlternatives(
    expectedWords: List<Pair<String, String>>,
    expectedIndex: Int,
    alternatives: List<List<String>>
): Boolean {
    val (expRaw, expNorm) = expectedWords[expectedIndex]
    val expectedTotal = expectedWords.size

    val candidateNorms = buildList {
        add(expNorm)
        if (expNorm in ArabicTextUtils.SPLIT_PREFIX_TOKENS && expectedIndex + 1 < expectedTotal) {
            add(expNorm + expectedWords[expectedIndex + 1].second)
        }
        if (expectedIndex >= 1 && expectedWords[expectedIndex - 1].second in ArabicTextUtils.SPLIT_PREFIX_TOKENS) {
            add(expectedWords[expectedIndex - 1].second + expNorm)
        }
    }

    for (altTokens in alternatives) {
        if (altTokens.isEmpty()) continue
        val estimatedPos = if (expectedTotal > 0) {
            (expectedIndex * altTokens.size) / expectedTotal
        } else {
            expectedIndex
        }
        val windowStart = (minOf(expectedIndex, estimatedPos) - 2).coerceAtLeast(0)
        val windowEnd = (maxOf(expectedIndex, estimatedPos) + 2).coerceAtMost(altTokens.lastIndex)
        for (k in windowStart..windowEnd) {
            if (candidateNorms.any { cand -> wordsMatchForReading(cand, altTokens[k], expRaw) }) {
                return true
            }
            // Also accept syllable-split fragments inside alternatives
            if (k + 1 <= windowEnd) {
                val mergedTwo = altTokens[k] + altTokens[k + 1]
                if (candidateNorms.any { cand -> wordsMatchForReading(cand, mergedTwo, expRaw) }) {
                    return true
                }
            }
        }
    }
    return false
}

private fun alternativesDisagreeAtPosition(
    heardIndex: Int,
    expectedIndex: Int,
    expectedTotal: Int,
    primaryTokens: List<String>,
    primaryHeardNorm: String,
    alternatives: List<List<String>>
): Boolean {
    if (alternatives.isEmpty()) return false
    for (altTokens in alternatives) {
        if (altTokens.isEmpty() || altTokens == primaryTokens) continue
        val estimatedPos = if (expectedTotal > 0) {
            ((expectedIndex * altTokens.size) / expectedTotal).coerceIn(0, altTokens.lastIndex)
        } else {
            heardIndex.coerceIn(0, altTokens.lastIndex)
        }
        val windowStart = (minOf(heardIndex, estimatedPos) - 1).coerceAtLeast(0)
        val windowEnd = (maxOf(heardIndex, estimatedPos) + 1).coerceAtMost(altTokens.lastIndex)
        val windowTokens = (windowStart..windowEnd).map { altTokens[it] }
        val agreesWithPrimary = windowTokens.any { tok ->
            ArabicTextUtils.matchesWithDialectTolerance(primaryHeardNorm, tok)
        }
        if (!agreesWithPrimary && windowTokens.any { it.isNotBlank() }) {
            return true
        }
    }
    return false
}

fun computeReadingMetrics(wordResults: List<WordResult>, durationMillis: Long): ReadingMetrics {
    val expectedCount = wordResults.size
    if (expectedCount == 0) {
        return ReadingMetrics(0, 0, 0f, 0f)
    }
    val correctCount = wordResults.count { it.status.isAccepted }
    val accuracy = correctCount.toFloat() / expectedCount.toFloat()
    val minutes = (durationMillis.coerceAtLeast(1000L) / 60_000f)
    val wcpm = correctCount.toFloat() / minutes
    return ReadingMetrics(
        correctCount = correctCount,
        expectedCount = expectedCount,
        accuracy = accuracy,
        wcpm = wcpm
    )
}
