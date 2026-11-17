package com.example.domain.dictation

import com.example.domain.model.CharDiffPart
import com.example.domain.model.DictationCategory
import com.example.domain.model.DictationResult
import com.example.domain.reading.ArabicTextUtils

private val HAMZA_CHARS = setOf('أ', 'إ', 'ء', 'ؤ', 'ئ', 'ا', 'آ', 'ٱ')
private val MADD_CHARS = setOf('ا', 'و', 'ي')
private val SUN_LETTERS = setOf('ت', 'ث', 'د', 'ذ', 'ر', 'ز', 'س', 'ش', 'ص', 'ض', 'ط', 'ظ', 'ل', 'ن')
private val SIMILAR_SOUND_GROUPS = listOf(
    setOf('س', 'ص'),
    setOf('ت', 'ط'),
    setOf('ذ', 'ز', 'ظ'),
    setOf('د', 'ض'),
    setOf('ق', 'ك')
)

fun checkDictation(expected: String, typed: String): List<DictationResult> {
    val expectedRawWords = ArabicTextUtils.tokenizeRawWords(expected)
    val typedRawWords = ArabicTextUtils.tokenizeRawWords(typed)

    val expectedStripped = expectedRawWords.map { ArabicTextUtils.stripTashkeelKeepSpaces(it) }
    val typedStripped = typedRawWords.map { ArabicTextUtils.stripTashkeelKeepSpaces(it) }

    val n = expectedStripped.size
    val m = typedStripped.size
    if (n == 0) return emptyList()

    // Word-level DP alignment using strict stripped words (keeping hamza, ta marbuta, alif maqsura)
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in 0..n) dp[i][0] = i
    for (j in 0..m) dp[0][j] = j

    for (i in 1..n) {
        for (j in 1..m) {
            val cost = if (expectedStripped[i - 1] == typedStripped[j - 1]) 0 else 1
            dp[i][j] = minOf(
                dp[i - 1][j - 1] + cost,
                dp[i - 1][j] + 1,
                dp[i][j - 1] + 1
            )
        }
    }

    val aligned = ArrayList<Pair<Int?, Int?>>()
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        when {
            i > 0 && j > 0 -> {
                val cost = if (expectedStripped[i - 1] == typedStripped[j - 1]) 0 else 1
                if (dp[i][j] == dp[i - 1][j - 1] + cost) {
                    aligned.add((i - 1) to (j - 1))
                    i--
                    j--
                } else if (dp[i][j] == dp[i - 1][j] + 1) {
                    aligned.add((i - 1) to null)
                    i--
                } else {
                    aligned.add(null to (j - 1))
                    j--
                }
            }
            i > 0 -> {
                aligned.add((i - 1) to null)
                i--
            }
            else -> {
                aligned.add(null to (j - 1))
                j--
            }
        }
    }
    aligned.reverse()

    val results = ArrayList<DictationResult>()
    for ((expIdx, typedIdx) in aligned) {
        if (expIdx == null) continue
        val expRaw = expectedRawWords[expIdx]
        val expWord = expectedStripped[expIdx]

        if (typedIdx == null) {
            val category = DictationCategory.MISSING_WORD
            results.add(
                DictationResult(
                    position = expIdx,
                    expectedWord = expWord,
                    typedWord = null,
                    isCorrect = false,
                    category = category,
                    ruleAr = category.ruleAr,
                    expectedHighlights = listOf(CharDiffPart(expWord, isHighlighted = true)),
                    typedHighlights = emptyList()
                )
            )
        } else {
            val typedWord = typedStripped[typedIdx]
            if (expWord == typedWord) {
                results.add(
                    DictationResult(
                        position = expIdx,
                        expectedWord = expWord,
                        typedWord = typedWord,
                        isCorrect = true,
                        category = null,
                        ruleAr = null,
                        expectedHighlights = listOf(CharDiffPart(expWord, isHighlighted = false)),
                        typedHighlights = listOf(CharDiffPart(typedWord, isHighlighted = false))
                    )
                )
            } else {
                val category = classifyMistake(expRaw = expRaw, expWord = expWord, typedWord = typedWord)
                val (expHighlights, typedHighlights) = buildCharDiffHighlights(expWord, typedWord)
                results.add(
                    DictationResult(
                        position = expIdx,
                        expectedWord = expWord,
                        typedWord = typedWord,
                        isCorrect = false,
                        category = category,
                        ruleAr = category.ruleAr,
                        expectedHighlights = expHighlights,
                        typedHighlights = typedHighlights
                    )
                )
            }
        }
    }

    return results
}

fun classifyMistake(expRaw: String, expWord: String, typedWord: String): DictationCategory {
    if (typedWord.isEmpty()) return DictationCategory.MISSING_WORD

    // 1. Tanween fath (e.g., هدفًا -> هدف or هدفن; سؤالًا -> سؤال)
    val hasTanweenFath = expRaw.contains('\u064B')
    if (hasTanweenFath && expWord.endsWith("ا") &&
        (typedWord == expWord.dropLast(1) || typedWord == expWord.dropLast(1) + "ن")
    ) {
        return DictationCategory.TANWEEN
    }
    // Also detect adding nun for tanween kasr/damm (e.g., كتابن for كتابٍ / يومن for يومًا)
    if ((expRaw.contains('\u064B') || expRaw.contains('\u064C') || expRaw.contains('\u064D')) &&
        typedWord.endsWith("ن") && !expWord.endsWith("ن")
    ) {
        val typedBase = typedWord.dropLast(1)
        val expBase = if (expWord.endsWith("ا")) expWord.dropLast(1) else expWord
        if (typedBase == expBase) {
            return DictationCategory.TANWEEN
        }
    }

    // 2. Waw al-Jamaa (missing trailing ا after و, e.g., لعبوا -> لعبو; or extra ا after trailing و like يدعو -> يدعوا)
    if (expWord.endsWith("وا") && typedWord == expWord.dropLast(1)) {
        return DictationCategory.WAW_AL_JAMAA
    }
    if (expWord.endsWith("و") && typedWord == expWord + "ا") {
        return DictationCategory.WAW_AL_JAMAA
    }

    // 3. Al-Shamsiyya (dropped ل in ال + sun letter, e.g., الشمس -> اشمس, الشاشة -> اشاشة, الصيف -> اصيف)
    if (expWord.startsWith("ال") && expWord.length >= 3 && expWord[2] in SUN_LETTERS) {
        val withoutLam = "ا" + expWord.substring(2)
        if (typedWord == withoutLam ||
            ArabicTextUtils.charEditDistance(typedWord, withoutLam) == 0 ||
            (typedWord.startsWith("ا" + expWord[2]) && !typedWord.startsWith("ال"))
        ) {
            return DictationCategory.SHAMSIYYA_LAM
        }
    }

    // Check character-level operations between expWord and typedWord
    val ops = computeCharOps(expWord, typedWord)

    // 4. Ta marbuta vs Ha (ة / ه)
    val hasTaHaSwap = ops.any {
        (it.expChar == 'ة' && it.typedChar == 'ه') || (it.expChar == 'ه' && it.typedChar == 'ة')
    }
    if (hasTaHaSwap) return DictationCategory.TA_MARBUTA_HA

    // 5. Ta marbuta vs Ta maftuha (ة / ت)
    val hasTaTaaSwap = ops.any {
        (it.expChar == 'ة' && it.typedChar == 'ت') || (it.expChar == 'ت' && it.typedChar == 'ة')
    }
    if (hasTaTaaSwap) return DictationCategory.TA_MARBUTA_MAFTUHA

    // 6. Alif maqsura vs Ya (ى / ي)
    val hasMaqsuraYaSwap = ops.any {
        (it.expChar == 'ى' && it.typedChar == 'ي') || (it.expChar == 'ي' && it.typedChar == 'ى')
    }
    if (hasMaqsuraYaSwap) return DictationCategory.ALIF_MAQSURA_YA

    // 7. Hamzat (أ إ ء ؤ ئ ا آ ٱ)
    val hasHamzaMismatch = ops.any { op ->
        when (op.type) {
            CharOpType.SUBSTITUTE -> op.expChar in HAMZA_CHARS && op.typedChar in HAMZA_CHARS
            CharOpType.DELETE -> op.expChar in setOf('أ', 'إ', 'ء', 'ؤ', 'ئ', 'آ')
            CharOpType.INSERT -> op.typedChar in setOf('أ', 'إ', 'ء', 'ؤ', 'ئ', 'آ')
            CharOpType.MATCH -> false
        }
    }
    if (hasHamzaMismatch) return DictationCategory.HAMZAT

    // 8. Similar-sounding letters (س/ص، ت/ط، ذ/ز/ظ، د/ض، ق/ك)
    val hasSimilarSound = ops.any { op ->
        op.type == CharOpType.SUBSTITUTE &&
            SIMILAR_SOUND_GROUPS.any { group -> op.expChar in group && op.typedChar in group }
    }
    if (hasSimilarSound) return DictationCategory.SIMILAR_SOUNDS

    // 9. Madd (missing or extra ا / و / ي)
    val nonMatchOps = ops.filter { it.type != CharOpType.MATCH }
    val hasMaddInsertOrDelete = nonMatchOps.any { op ->
        (op.type == CharOpType.DELETE && op.expChar in MADD_CHARS) ||
            (op.type == CharOpType.INSERT && op.typedChar in MADD_CHARS)
    }
    if (hasMaddInsertOrDelete && nonMatchOps.all {
            (it.type == CharOpType.DELETE && it.expChar in MADD_CHARS) ||
                (it.type == CharOpType.INSERT && it.typedChar in MADD_CHARS)
        }
    ) {
        return DictationCategory.MADD
    }

    return DictationCategory.OTHER
}

private enum class CharOpType { MATCH, SUBSTITUTE, DELETE, INSERT }
private data class CharOp(val type: CharOpType, val expChar: Char?, val typedChar: Char?)

private fun computeCharOps(exp: String, typed: String): List<CharOp> {
    val n = exp.length
    val m = typed.length
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in 0..n) dp[i][0] = i
    for (j in 0..m) dp[0][j] = j

    for (i in 1..n) {
        for (j in 1..m) {
            val cost = if (exp[i - 1] == typed[j - 1]) 0 else 1
            dp[i][j] = minOf(dp[i - 1][j - 1] + cost, dp[i - 1][j] + 1, dp[i][j - 1] + 1)
        }
    }

    val ops = ArrayList<CharOp>()
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        when {
            i > 0 && j > 0 -> {
                val cost = if (exp[i - 1] == typed[j - 1]) 0 else 1
                if (dp[i][j] == dp[i - 1][j - 1] + cost) {
                    if (cost == 0) {
                        ops.add(CharOp(CharOpType.MATCH, exp[i - 1], typed[j - 1]))
                    } else {
                        ops.add(CharOp(CharOpType.SUBSTITUTE, exp[i - 1], typed[j - 1]))
                    }
                    i--
                    j--
                } else if (dp[i][j] == dp[i - 1][j] + 1) {
                    ops.add(CharOp(CharOpType.DELETE, exp[i - 1], null))
                    i--
                } else {
                    ops.add(CharOp(CharOpType.INSERT, null, typed[j - 1]))
                    j--
                }
            }
            i > 0 -> {
                ops.add(CharOp(CharOpType.DELETE, exp[i - 1], null))
                i--
            }
            else -> {
                ops.add(CharOp(CharOpType.INSERT, null, typed[j - 1]))
                j--
            }
        }
    }
    ops.reverse()
    return ops
}

private fun buildCharDiffHighlights(
    expWord: String,
    typedWord: String
): Pair<List<CharDiffPart>, List<CharDiffPart>> {
    val ops = computeCharOps(expWord, typedWord)
    val expParts = ArrayList<CharDiffPart>()
    val typedParts = ArrayList<CharDiffPart>()

    for (op in ops) {
        when (op.type) {
            CharOpType.MATCH -> {
                op.expChar?.let { appendCharPart(expParts, it, isHighlighted = false) }
                op.typedChar?.let { appendCharPart(typedParts, it, isHighlighted = false) }
            }
            CharOpType.SUBSTITUTE -> {
                op.expChar?.let { appendCharPart(expParts, it, isHighlighted = true) }
                op.typedChar?.let { appendCharPart(typedParts, it, isHighlighted = true) }
            }
            CharOpType.DELETE -> {
                op.expChar?.let { appendCharPart(expParts, it, isHighlighted = true) }
            }
            CharOpType.INSERT -> {
                op.typedChar?.let { appendCharPart(typedParts, it, isHighlighted = true) }
            }
        }
    }
    return expParts to typedParts
}

private fun appendCharPart(list: MutableList<CharDiffPart>, ch: Char, isHighlighted: Boolean) {
    val last = list.lastOrNull()
    if (last != null && last.isHighlighted == isHighlighted) {
        list[list.lastIndex] = last.copy(text = last.text + ch)
    } else {
        list.add(CharDiffPart(ch.toString(), isHighlighted))
    }
}
