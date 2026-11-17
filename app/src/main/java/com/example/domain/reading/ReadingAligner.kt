package com.example.domain.reading

import com.example.domain.model.ReadingAlignmentResult
import com.example.domain.model.ReadingMetrics
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import kotlin.math.abs

fun alignReading(expected: String, heard: List<String>): List<WordResult> {
    return alignReadingDetailed(expected, heard).wordResults
}

fun alignReadingDetailed(expected: String, heard: List<String>): ReadingAlignmentResult {
    val expectedDisplayWords = ArabicTextUtils.tokenizeRawWords(expected)
    val expectedNorms = expectedDisplayWords.map { ArabicTextUtils.normalizeForReading(it) }
        .filter { it.isNotEmpty() }

    if (expectedDisplayWords.isEmpty()) {
        val extras = heard.firstOrNull()?.let { ArabicTextUtils.tokenizeRawWords(it) }.orEmpty()
        return ReadingAlignmentResult(emptyList(), extras)
    }

    val primaryTranscript = heard.firstOrNull().orEmpty()
    val primaryHeardDisplay = ArabicTextUtils.tokenizeRawWords(primaryTranscript)
    val primaryHeardNorms = primaryHeardDisplay.map { ArabicTextUtils.normalizeForReading(it) }

    val alternativeTokensList = heard.drop(1).map { alt ->
        ArabicTextUtils.tokenizeRawWords(alt).map { ArabicTextUtils.normalizeForReading(it) }
    }

    // Dynamic programming word alignment between expectedNorms and primaryHeardNorms
    val n = expectedNorms.size
    val m = primaryHeardNorms.size
    val dp = Array(n + 1) { IntArray(m + 1) }

    for (i in 0..n) dp[i][0] = i
    for (j in 0..m) dp[0][j] = j

    for (i in 1..n) {
        for (j in 1..m) {
            val matchCost = if (wordsMatchForReading(expectedNorms[i - 1], primaryHeardNorms[j - 1])) 0 else 1
            dp[i][j] = minOf(
                dp[i - 1][j - 1] + matchCost, // match or substitute
                dp[i - 1][j] + 1,             // delete expected (SKIPPED)
                dp[i][j - 1] + 1              // insert heard (EXTRA)
            )
        }
    }

    // Backtrack alignment
    val alignedPairs = ArrayList<Pair<Int?, Int?>>()
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        when {
            i > 0 && j > 0 -> {
                val matchCost = if (wordsMatchForReading(expectedNorms[i - 1], primaryHeardNorms[j - 1])) 0 else 1
                if (dp[i][j] == dp[i - 1][j - 1] + matchCost) {
                    alignedPairs.add((i - 1) to (j - 1))
                    i--
                    j--
                } else if (dp[i][j] == dp[i - 1][j] + 1) {
                    alignedPairs.add((i - 1) to null)
                    i--
                } else {
                    alignedPairs.add(null to (j - 1))
                    j--
                }
            }
            i > 0 -> {
                alignedPairs.add((i - 1) to null)
                i--
            }
            else -> {
                alignedPairs.add(null to (j - 1))
                j--
            }
        }
    }
    alignedPairs.reverse()

    val results = ArrayList<WordResult>()
    val extraWords = ArrayList<String>()

    for ((expIdx, heardIdx) in alignedPairs) {
        if (expIdx != null) {
            val expectedWord = expectedDisplayWords[expIdx]
            val expNorm = expectedNorms[expIdx]

            if (heardIdx != null) {
                val heardDisplay = primaryHeardDisplay[heardIdx]
                val heardNorm = primaryHeardNorms[heardIdx]
                val matchedPrimary = wordsMatchForReading(expNorm, heardNorm)
                val matchedAlt = !matchedPrimary && matchesAnyAlternative(
                    expNorm = expNorm,
                    expectedIndex = expIdx,
                    expectedTotal = n,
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
            } else {
                // Skipped in primary transcript; check if any alternative actually heard this word
                val matchedAlt = matchesAnyAlternative(
                    expNorm = expNorm,
                    expectedIndex = expIdx,
                    expectedTotal = n,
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
        } else if (heardIdx != null) {
            extraWords.add(primaryHeardDisplay[heardIdx])
        }
    }

    return ReadingAlignmentResult(
        wordResults = results,
        extraWords = extraWords
    )
}

private fun wordsMatchForReading(expectedNorm: String, heardNorm: String): Boolean {
    if (expectedNorm == heardNorm) return true
    if (expectedNorm.length >= 4 && ArabicTextUtils.charEditDistance(expectedNorm, heardNorm) <= 1) {
        return true
    }
    // Lenient on trailing silent/tanween alif when pausing with sukoon (e.g., "هدفا" vs "هدف")
    if (expectedNorm.endsWith("ا") && expectedNorm.dropLast(1) == heardNorm && heardNorm.length >= 2) {
        return true
    }
    return false
}

private fun matchesAnyAlternative(
    expNorm: String,
    expectedIndex: Int,
    expectedTotal: Int,
    alternatives: List<List<String>>
): Boolean {
    for (altTokens in alternatives) {
        if (altTokens.isEmpty()) continue
        // Allow slight shift when words were inserted/skipped
        val estimatedPos = if (expectedTotal > 0) {
            (expectedIndex * altTokens.size) / expectedTotal
        } else {
            expectedIndex
        }
        val windowStart = (minOf(expectedIndex, estimatedPos) - 2).coerceAtLeast(0)
        val windowEnd = (maxOf(expectedIndex, estimatedPos) + 2).coerceAtMost(altTokens.lastIndex)
        for (k in windowStart..windowEnd) {
            if (wordsMatchForReading(expNorm, altTokens[k])) {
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
