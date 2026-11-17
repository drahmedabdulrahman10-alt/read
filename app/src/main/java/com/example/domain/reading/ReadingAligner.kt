package com.example.domain.reading

import com.example.domain.model.MasteryConfig
import com.example.domain.model.ReadingAlignmentResult
import com.example.domain.model.ReadingMetrics
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus

fun alignReading(expected: String, heard: List<String>): List<WordResult> {
    return alignReadingDetailed(expected, heard).wordResults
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
    data class SkippedExpected(val expIdx: Int) : AlignedStep
    data class ExtraHeard(val heardIdx: Int) : AlignedStep
}

private fun canMergeTwoExpected(firstNorm: String, secondNorm: String): Boolean {
    return firstNorm in ArabicTextUtils.SPLIT_PREFIX_TOKENS && secondNorm.isNotEmpty()
}

private fun canMergeThreeExpected(firstNorm: String, secondNorm: String, thirdNorm: String): Boolean {
    return (firstNorm == "و" || firstNorm == "ف") && secondNorm == "ال" && thirdNorm.isNotEmpty()
}

fun alignReadingDetailed(expected: String, heard: List<String>): ReadingAlignmentResult {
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
        for (j in 1..m) {
            val matchCost = if (wordsMatchForReading(expectedWords[i - 1].second, primaryHeardWords[j - 1].second)) 0 else 1
            var best = minOf(
                dp[i - 1][j - 1] + matchCost,
                dp[i - 1][j] + 1,
                dp[i][j - 1] + 1
            )
            if (i >= 2 && canMergeTwoExpected(expectedWords[i - 2].second, expectedWords[i - 1].second)) {
                val combined = expectedWords[i - 2].second + expectedWords[i - 1].second
                if (wordsMatchForReading(combined, primaryHeardWords[j - 1].second)) {
                    best = minOf(best, dp[i - 2][j - 1])
                }
            }
            if (i >= 3 && canMergeThreeExpected(
                    expectedWords[i - 3].second,
                    expectedWords[i - 2].second,
                    expectedWords[i - 1].second
                )
            ) {
                val combined = expectedWords[i - 3].second + expectedWords[i - 2].second + expectedWords[i - 1].second
                if (wordsMatchForReading(combined, primaryHeardWords[j - 1].second)) {
                    best = minOf(best, dp[i - 3][j - 1])
                }
            }
            dp[i][j] = best
        }
    }

    val steps = ArrayList<AlignedStep>()
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        when {
            i >= 3 && j >= 1 &&
                canMergeThreeExpected(
                    expectedWords[i - 3].second,
                    expectedWords[i - 2].second,
                    expectedWords[i - 1].second
                ) &&
                wordsMatchForReading(
                    expectedWords[i - 3].second + expectedWords[i - 2].second + expectedWords[i - 1].second,
                    primaryHeardWords[j - 1].second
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
                    primaryHeardWords[j - 1].second
                ) &&
                dp[i][j] == dp[i - 2][j - 1] -> {
                steps.add(AlignedStep.MergedExpectedToHeard(listOf(i - 2, i - 1), j - 1))
                i -= 2
                j -= 1
            }
            i > 0 && j > 0 -> {
                val matchCost = if (wordsMatchForReading(expectedWords[i - 1].second, primaryHeardWords[j - 1].second)) 0 else 1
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

    val results = ArrayList<WordResult>(n)
    val extraWords = ArrayList<String>()

    for (step in steps) {
        when (step) {
            is AlignedStep.MergedExpectedToHeard -> {
                for (expIdx in step.expIndices) {
                    val (expectedWord, _) = expectedWords[expIdx]
                    results.add(
                        WordResult(
                            position = expIdx,
                            expectedWord = expectedWord,
                            heardWord = expectedWord,
                            status = WordStatus.CORRECT
                        )
                    )
                }
            }
            is AlignedStep.OneToOne -> {
                val expIdx = step.expIdx
                val heardIdx = step.heardIdx
                val (expectedWord, expNorm) = expectedWords[expIdx]
                val (heardDisplay, heardNorm) = primaryHeardWords[heardIdx]
                val matchedPrimary = wordsMatchForReading(expNorm, heardNorm)
                val matchedAlt = !matchedPrimary && matchesExpectedInAlternatives(
                    expectedWords = expectedWords,
                    expectedIndex = expIdx,
                    alternatives = alternativeTokensList
                )

                val status = if (matchedPrimary || matchedAlt) WordStatus.CORRECT else WordStatus.WRONG
                results.add(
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
                results.add(
                    WordResult(
                        position = expIdx,
                        expectedWord = expectedWord,
                        heardWord = if (matchedAlt) expectedWord else null,
                        status = if (matchedAlt) WordStatus.CORRECT else WordStatus.SKIPPED
                    )
                )
            }
            is AlignedStep.ExtraHeard -> {
                extraWords.add(primaryHeardWords[step.heardIdx].first)
            }
        }
    }

    return ReadingAlignmentResult(
        wordResults = results,
        extraWords = extraWords
    )
}

private fun wordsMatchForReading(expectedNorm: String, heardNorm: String): Boolean {
    if (expectedNorm == heardNorm) return true
    if (MasteryConfig.readingFuzzyMaxDistance > 0 &&
        expectedNorm.length >= MasteryConfig.readingFuzzyMinLength &&
        ArabicTextUtils.charEditDistance(expectedNorm, heardNorm) <= MasteryConfig.readingFuzzyMaxDistance
    ) {
        return true
    }
    // Lenient on trailing silent/tanween alif when pausing with sukoon (e.g., "هدفا" vs "هدف")
    if (expectedNorm.endsWith("ا") && expectedNorm.dropLast(1) == heardNorm && heardNorm.length >= 2) {
        return true
    }
    return false
}

private fun matchesExpectedInAlternatives(
    expectedWords: List<Pair<String, String>>,
    expectedIndex: Int,
    alternatives: List<List<String>>
): Boolean {
    val expNorm = expectedWords[expectedIndex].second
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
            if (candidateNorms.any { cand -> wordsMatchForReading(cand, altTokens[k]) }) {
                return true
            }
        }
    }
    return false
}

fun computeReadingMetrics(wordResults: List<WordResult>, durationMillis: Long): ReadingMetrics {
    val expectedCount = wordResults.size
    if (expectedCount == 0) {
        return ReadingMetrics(0, 0, 0f, 0f)
    }
    val correctCount = wordResults.count { it.status == WordStatus.CORRECT }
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
