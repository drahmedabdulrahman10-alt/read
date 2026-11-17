package com.example.domain.reading

object ArabicTextUtils {
    private val TASHKEEL_REGEX = Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")
    private val TATWEEL_REGEX = Regex("\\u0640")
    private val PUNCTUATION_REGEX = Regex("[\\p{Punct}،؛؟«»…“”‘’—–\\-]")
    private val WHITESPACE_REGEX = Regex("\\s+")

    internal val SPLIT_PREFIX_TOKENS = setOf("و", "ف", "ال", "وال", "فال")
    private val CONJUNCTION_PREFIXES = setOf("و", "ف")

    fun stripTashkeelAndPunctuation(input: String): String {
        return input
            .replace(TASHKEEL_REGEX, "")
            .replace(TATWEEL_REGEX, "")
            .replace(PUNCTUATION_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    fun stripTashkeelKeepSpaces(word: String): String {
        return word
            .replace(TASHKEEL_REGEX, "")
            .replace(TATWEEL_REGEX, "")
            .replace(PUNCTUATION_REGEX, "")
            .trim()
    }

    fun cleanWordForSpeech(word: String): String {
        return word
            .replace(TATWEEL_REGEX, "")
            .replace(PUNCTUATION_REGEX, "")
            .trim()
    }

    internal fun normalizeWordCharsForReading(input: String): String {
        return stripTashkeelAndPunctuation(input)
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ؤ', 'و')
            .replace('ئ', 'ي')
            .replace("ء", "")
            .replace('ى', 'ي')
            .replace('ة', 'ه')
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    fun normalizeForReading(input: String): String {
        val base = normalizeWordCharsForReading(input)
        if (base.isEmpty() || !base.contains(' ')) return base
        val rawTokens = base.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        return mergeSplitPrefixTokens(rawTokens).joinToString(" ")
    }

    internal fun mergeSplitPrefixTokens(tokens: List<String>): List<String> {
        if (tokens.size <= 1) return tokens
        val merged = ArrayList<String>(tokens.size)
        var pendingPrefix = ""

        for (token in tokens) {
            when {
                pendingPrefix.isEmpty() && token in SPLIT_PREFIX_TOKENS -> {
                    pendingPrefix = token
                }
                pendingPrefix in CONJUNCTION_PREFIXES && token == "ال" -> {
                    pendingPrefix += "ال"
                }
                pendingPrefix.isNotEmpty() && token in SPLIT_PREFIX_TOKENS -> {
                    merged.add(pendingPrefix)
                    pendingPrefix = token
                }
                pendingPrefix.isNotEmpty() -> {
                    merged.add(pendingPrefix + token)
                    pendingPrefix = ""
                }
                else -> {
                    merged.add(token)
                }
            }
        }
        if (pendingPrefix.isNotEmpty()) {
            merged.add(pendingPrefix)
        }
        return merged
    }

    fun tokenizeRawWords(input: String): List<String> {
        return input
            .trim()
            .split(WHITESPACE_REGEX)
            .map { it.replace(PUNCTUATION_REGEX, "").trim() }
            .filter { it.isNotEmpty() }
    }

    fun charEditDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            System.arraycopy(curr, 0, prev, 0, b.length + 1)
        }
        return prev[b.length]
    }
}
