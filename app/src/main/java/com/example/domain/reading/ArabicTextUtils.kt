package com.example.domain.reading

object ArabicTextUtils {
    private val TASHKEEL_REGEX = Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")
    private val TRAILING_CASE_VOWEL_REGEX = Regex("[\\u064B-\\u0652\\u0670]+$")
    private val TANWEEN_CHARS = setOf('\u064B', '\u064C', '\u064D')
    private val TATWEEL_REGEX = Regex("\\u0640")
    private val PUNCTUATION_REGEX = Regex("[\\p{Punct}،؛؟«»…“”‘’—–\\-]")
    private val WHITESPACE_REGEX = Regex("\\s+")

    internal val SPLIT_PREFIX_TOKENS = setOf("و", "ف", "ال", "وال", "فال")
    private val CONJUNCTION_PREFIXES = setOf("و", "ف")

    fun stripFinalShortVowelAndTanween(word: String): String {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) return trimmed
        return trimmed.replace(TRAILING_CASE_VOWEL_REGEX, "")
    }

    fun hasTanween(rawWord: String): Boolean = rawWord.any { it in TANWEEN_CHARS }

    /**
     * Error-tolerant Arabic dialect comparison for reading feedback.
     * Accepts common non-meaning-changing dialect variations:
     * - ث ~ ت / س
     * - ذ ~ د / ز
     * - ظ ~ ض / ز (and ض ~ ظ)
     * - ق ~ ء / ك / ج (including Levantine/Egyptian glottal stop where ق is dropped or written as أ/ا)
     * - ة ~ ه, final ى ~ ي, hamza seat variants (already folded in [normalizeWordCharsForReading])
     * - final short-vowel / case-ending / pausal sukun / tanween trailing alif or nun
     */
    fun matchesWithDialectTolerance(
        expectedNorm: String,
        heardNorm: String,
        expectedRaw: String = ""
    ): Boolean {
        if (expectedNorm.isEmpty() || heardNorm.isEmpty()) return false
        if (expectedNorm == heardNorm) return true
        if (dialectDpMatch(expectedNorm, heardNorm)) return true

        // Trailing silent/tanween alif tolerance in both directions (e.g. "كثيرا" ~ "كتير", "هدفا" ~ "هدف")
        if (expectedNorm.endsWith("ا") && expectedNorm.length >= 3) {
            val expNoAlif = expectedNorm.dropLast(1)
            if (dialectDpMatch(expNoAlif, heardNorm)) return true
        }
        if (heardNorm.endsWith("ا") && heardNorm.length >= 3) {
            val heardNoAlif = heardNorm.dropLast(1)
            if (dialectDpMatch(expectedNorm, heardNoAlif)) return true
        }

        // Tanween pronounced/transcribed with trailing ن (e.g. "هَدَفًا" ~ "هدفن", "سُؤَالًا" ~ "سوالن")
        if (hasTanween(expectedRaw) && heardNorm.endsWith("ن") && !expectedNorm.endsWith("ن") && heardNorm.length >= 3) {
            val heardNoNun = heardNorm.dropLast(1)
            val expBase = if (expectedNorm.endsWith("ا")) expectedNorm.dropLast(1) else expectedNorm
            if (dialectDpMatch(expBase, heardNoNun)) return true
        }

        return false
    }

    private fun charsDialectEquivalent(expChar: Char, heardChar: Char): Boolean {
        if (expChar == heardChar) return true
        return when (expChar) {
            'ث' -> heardChar == 'ت' || heardChar == 'س'
            'ذ' -> heardChar == 'د' || heardChar == 'ز'
            'ظ' -> heardChar == 'ض' || heardChar == 'ز'
            'ض' -> heardChar == 'ظ'
            'ق' -> heardChar == 'ك' || heardChar == 'ج' || heardChar == 'ا' || heardChar == 'ء'
            'ت' -> heardChar == 'ث'
            'س' -> heardChar == 'ث'
            'د' -> heardChar == 'ذ'
            'ز' -> heardChar == 'ذ' || heardChar == 'ظ'
            'ك' -> heardChar == 'ق'
            'ج' -> heardChar == 'ق'
            'ه' -> heardChar == 'ة'
            'ة' -> heardChar == 'ه'
            'ى' -> heardChar == 'ي'
            'ي' -> heardChar == 'ى'
            else -> false
        }
    }

    private fun dialectDpMatch(exp: String, heard: String): Boolean {
        if (exp == heard) return true
        val n = exp.length
        val m = heard.length
        // Allow at most 1 glottal-stop drop of 'ق' (Levantine/Egyptian ء -> stripped) when heard has >= 2 chars
        if (kotlin.math.abs(n - m) > 1) return false

        fun matchFrom(i: Int, j: Int, qDropsLeft: Int): Boolean {
            if (i == n && j == m) return true
            if (i == n || j == m) {
                // Allow trailing 'ق' realized as glottal stop (dropped in normalization) if heard.length >= 2
                if (i < n && j == m && exp[i] == 'ق' && qDropsLeft > 0 && m >= 2) {
                    return matchFrom(i + 1, j, qDropsLeft - 1)
                }
                return false
            }
            if (charsDialectEquivalent(exp[i], heard[j]) && matchFrom(i + 1, j + 1, qDropsLeft)) {
                return true
            }
            if (exp[i] == 'ق' && qDropsLeft > 0 && m >= 2 && matchFrom(i + 1, j, qDropsLeft - 1)) {
                return true
            }
            return false
        }

        return matchFrom(0, 0, qDropsLeft = 1)
    }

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

    /**
     * Splits a sentence into tappable word chips using the exact whitespace rule
     * used by the reading UI (`split(Regex("\\s+")).filter { it.isNotBlank() }`).
     */
    fun tokenizeSentenceChips(input: String): List<String> {
        return input.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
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
