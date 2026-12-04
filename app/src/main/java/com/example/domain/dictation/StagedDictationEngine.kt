package com.example.domain.dictation

import com.example.domain.model.DictationCategory
import com.example.domain.model.MasteryConfig
import com.example.domain.model.StoryText
import com.example.domain.reading.ArabicTextUtils
import kotlin.random.Random

enum class DictationStage(val number: Int, val labelAr: String) {
    CHOOSE_LETTER(1, "اختر الحرف"),
    ARRANGE_TILES(2, "رتّب المقاطع"),
    TYPE_WORD(3, "اكتب الكلمة");

    fun nextStage(): DictationStage? = when (this) {
        CHOOSE_LETTER -> ARRANGE_TILES
        ARRANGE_TILES -> TYPE_WORD
        TYPE_WORD -> null
    }
}

data class DictationTargetWord(
    val sentenceIndex: Int,
    val sentenceText: String,
    val wordIndex: Int,
    val rawWord: String,
    val cleanWord: String,
    val category: DictationCategory,
    val trickyStartIndex: Int,
    val trickyLength: Int,
    val correctSegment: String,
    val stage1Options: List<String>,
    val stage2CanonicalTiles: List<String>,
    val stage2ShuffledTiles: List<String>,
    val stage2ShuffledDisplayTiles: List<String> = emptyList()
)

object StagedDictationEngine {
    /** Tip for a wrong syllable order: the word's letter rule does not apply to ordering. */
    const val ARRANGE_TILES_TIP_AR =
        "اسمع الكلمة تاني على مهلك، واضغط المقاطع بنفس ترتيب ما بتسمعها (من اليمين للشمال)."

    /** The tip shown after a mistake depends on what the stage asked the child to do. */
    fun stageMistakeRuleAr(stage: DictationStage, category: DictationCategory): String =
        if (stage == DictationStage.ARRANGE_TILES) ARRANGE_TILES_TIP_AR else category.ruleAr

    /** An ordering mistake is not a spelling-rule mistake, so it is logged as OTHER. */
    fun stageMistakeCategory(stage: DictationStage, category: DictationCategory): DictationCategory =
        if (stage == DictationStage.ARRANGE_TILES) DictationCategory.OTHER else category

    const val TATWEEL_CHAR: Char = '\u0640'
    const val TATWEEL: String = "ـ"

    val NON_CONNECTING_LETTERS: Set<Char> = setOf(
        'ا', 'أ', 'إ', 'آ', 'ٱ',
        'د', 'ذ', 'ر', 'ز',
        'و', 'ؤ',
        'ة', 'ى',
        'ء'
    )

    private val SUN_LETTERS = setOf('ت', 'ث', 'د', 'ذ', 'ر', 'ز', 'س', 'ش', 'ص', 'ض', 'ط', 'ظ', 'ل', 'ن')
    private val LONG_VOWELS = setOf('ا', 'و', 'ي')
    private val MADD_LETTERS = setOf('ا', 'و', 'ي', 'ى')
    private val HAMZA_ONLY = setOf('أ', 'إ', 'آ', 'ء', 'ؤ', 'ئ')
    private val SHORT_VOWEL_AND_TANWEEN_MARKS = setOf(
        '\u064B', '\u064C', '\u064D', '\u064E', '\u064F', '\u0650', '\u0670'
    )
    private val TASHKEEL_SET = setOf(
        '\u064B', '\u064C', '\u064D', '\u064E', '\u064F', '\u0650', '\u0651', '\u0652', '\u0670'
    )
    private val CONFUSABLE_MAP = mapOf(
        'س' to listOf("ص", "ث"),
        'ص' to listOf("س", "ض"),
        'ت' to listOf("ط", "ة"),
        'ط' to listOf("ت", "ض"),
        'د' to listOf("ض", "ذ"),
        'ض' to listOf("د", "ظ"),
        'ذ' to listOf("ز", "ظ"),
        'ز' to listOf("ذ", "ظ"),
        'ظ' to listOf("ض", "ز"),
        'ق' to listOf("ك", "غ"),
        'ك' to listOf("ق", "ت"),
        'ه' to listOf("ة", "ح"),
        'ح' to listOf("خ", "ه"),
        'خ' to listOf("ح", "غ"),
        'ع' to listOf("غ", "أ"),
        'غ' to listOf("ع", "خ")
    )

    private data class CandidateMatch(
        val priority: Int,
        val category: DictationCategory,
        val startIndex: Int,
        val length: Int,
        val correctSegment: String,
        val rawOptions: List<String>
    )

    /**
     * Picks 1-2 target words from [sentenceText], strongly preferring words with tricky Arabic
     * spelling features: ة/ه/ت, hamzas (ا/أ/إ/آ/ء/ؤ/ئ), ى/ي/ا, ال الشمسية/القمرية,
     * tanween, shadda, waw al-jamaa, and long vowels.
     */
    fun selectTargetWordsForSentence(
        sentenceText: String,
        sentenceIndex: Int = 0,
        maxTargets: Int = 2
    ): List<DictationTargetWord> {
        val rawWords = ArabicTextUtils.tokenizeRawWords(sentenceText)
        if (rawWords.isEmpty() || maxTargets <= 0) return emptyList()

        val desiredCount = when {
            rawWords.size <= 2 -> minOf(1, maxTargets)
            else -> minOf(2, maxTargets)
        }

        val scored = rawWords.mapIndexedNotNull { idx, raw ->
            val clean = ArabicTextUtils.stripTashkeelKeepSpaces(raw)
            if (clean.length < 2) return@mapIndexedNotNull null
            val match = detectTrickySpot(raw, clean) ?: return@mapIndexedNotNull null
            Triple(idx, raw to clean, match)
        }

        val candidates = if (scored.isNotEmpty()) {
            scored
        } else {
            // Fallback: pick longest word(s)
            rawWords.mapIndexedNotNull { idx, raw ->
                val clean = ArabicTextUtils.stripTashkeelKeepSpaces(raw)
                if (clean.length < 2) return@mapIndexedNotNull null
                val fallback = buildFallbackMatch(clean)
                Triple(idx, raw to clean, fallback)
            }
        }

        if (candidates.isEmpty()) return emptyList()

        // Sort by priority desc, then word length desc, then index asc
        val ranked = candidates.sortedWith(
            compareByDescending<Triple<Int, Pair<String, String>, CandidateMatch>> { it.third.priority }
                .thenByDescending { it.second.second.length }
                .thenBy { it.first }
        )

        val picked = mutableListOf<Triple<Int, Pair<String, String>, CandidateMatch>>()
        // First pick highest-priority word
        picked.add(ranked.first())
        // For second word, prefer a different spelling category and distinct clean word
        if (desiredCount >= 2 && ranked.size >= 2) {
            val second = ranked.drop(1).firstOrNull { cand ->
                cand.second.second != picked.first().second.second &&
                    cand.third.category != picked.first().third.category
            } ?: ranked.drop(1).firstOrNull { cand ->
                cand.second.second != picked.first().second.second
            }
            if (second != null) {
                picked.add(second)
            }
        }

        return picked
            .sortedBy { it.first }
            .map { (wordIdx, rawAndClean, match) ->
                val (raw, clean) = rawAndClean
                val options = normalizeStage1Options(match.correctSegment, match.rawOptions, clean)
                val canonicalTiles = buildSyllableTiles(raw, clean)
                val canonicalDisplayTiles = formatTilesWithTatweel(canonicalTiles)
                val shuffledIndices = shuffleTileIndicesDeterministically(canonicalTiles, clean)
                val shuffledTiles = shuffledIndices.map { canonicalTiles[it] }
                val shuffledDisplayTiles = shuffledIndices.map { canonicalDisplayTiles[it] }
                DictationTargetWord(
                    sentenceIndex = sentenceIndex,
                    sentenceText = sentenceText,
                    wordIndex = wordIdx,
                    rawWord = raw,
                    cleanWord = clean,
                    category = match.category,
                    trickyStartIndex = match.startIndex,
                    trickyLength = match.length,
                    correctSegment = match.correctSegment,
                    stage1Options = options,
                    stage2CanonicalTiles = canonicalTiles,
                    stage2ShuffledTiles = shuffledTiles,
                    stage2ShuffledDisplayTiles = shuffledDisplayTiles
                )
            }
    }

    /**
     * Picks [targetCount] target words (default 2) for one reading round of a story.
     *
     * The words come from the sentences the child has JUST read in that round (reading-to-spelling
     * transfer). `sentenceIndex` on each target is the index in `story.sentences`, so the bundled
     * story narration plays it. Falls back to the whole story only when the round sentences have
     * no suitable target word.
     */
    fun selectTargetWordsForRound(
        story: StoryText,
        roundIndex: Int,
        targetCount: Int = 2,
        sentencesPerRound: Int = MasteryConfig.SENTENCES_PER_ROUND
    ): List<DictationTargetWord> {
        if (story.sentences.isEmpty()) return emptyList()
        val count = targetCount.coerceAtLeast(1)
        val perRound = sentencesPerRound.coerceAtLeast(1)
        val start = (roundIndex.coerceAtLeast(0) * perRound).coerceAtMost(story.sentences.lastIndex)
        val end = minOf(start + perRound, story.sentences.size)

        fun poolFor(range: IntRange) = range
            .flatMap { idx -> selectTargetWordsForSentence(story.sentences[idx].text, sentenceIndex = idx, maxTargets = 2) }
            .distinctBy { it.cleanWord }

        val roundPool = poolFor(start until end)
        if (roundPool.size >= count) {
            // Spread the picks over the round's sentences instead of taking two from the first one.
            val bySentence = roundPool.groupBy { it.sentenceIndex }.values.toList()
            val picked = mutableListOf<DictationTargetWord>()
            var layer = 0
            while (picked.size < count) {
                var added = false
                for (group in bySentence) {
                    val item = group.getOrNull(layer) ?: continue
                    picked.add(item)
                    added = true
                    if (picked.size == count) break
                }
                if (!added) break
                layer++
            }
            return picked
        }
        val storyPool = (roundPool + poolFor(story.sentences.indices)).distinctBy { it.cleanWord }
        return storyPool.take(minOf(count, storyPool.size))
    }

    fun selectAllTargetWordsForStory(story: StoryText): List<DictationTargetWord> {
        val sentences = story.dictationSentences.map { it.text }.ifEmpty {
            story.sentences.map { it.text }
        }
        return sentences.flatMapIndexed { idx, text ->
            selectTargetWordsForSentence(text, sentenceIndex = idx, maxTargets = 2)
        }
    }

    fun blankSentenceTokens(sentenceText: String, targetWordIndex: Int): List<Pair<String, Boolean>> {
        return ArabicTextUtils.tokenizeRawWords(sentenceText).mapIndexed { idx, word ->
            word to (idx == targetWordIndex)
        }
    }

    fun buildStage1MaskedParts(target: DictationTargetWord): Pair<String, String> {
        val clean = target.cleanWord
        val start = target.trickyStartIndex.coerceIn(0, clean.length)
        val end = (start + target.trickyLength).coerceIn(start, clean.length)
        return clean.substring(0, start) to clean.substring(end)
    }

    fun checkTargetWordSpelling(expectedCleanWord: String, userTypedWord: String): Boolean {
        val expected = ArabicTextUtils.stripTashkeelKeepSpaces(expectedCleanWord)
        val typed = ArabicTextUtils.stripTashkeelKeepSpaces(userTypedWord)
        return expected.isNotEmpty() && expected == typed
    }

    private fun detectTrickySpot(raw: String, clean: String): CandidateMatch? {
        if (clean.length < 2) return null

        // 1. Ta marbuta (ة) at end — highest pedagogical priority
        if (clean.endsWith('ة') && clean.length >= 3) {
            return CandidateMatch(
                priority = 100,
                category = DictationCategory.TA_MARBUTA_HA,
                startIndex = clean.lastIndex,
                length = 1,
                correctSegment = "ة",
                rawOptions = listOf("ة", "ه", "ت")
            )
        }

        // 2. Hamzat (أ، إ، آ، ء، ؤ، ئ)
        val hamzaIdx = clean.indexOfFirst { it in HAMZA_ONLY }
        if (hamzaIdx >= 0) {
            val ch = clean[hamzaIdx]
            val opts = when (ch) {
                'ؤ' -> listOf("ؤ", "ء", "و")
                'ئ' -> listOf("ئ", "ء", "ي")
                'ء' -> listOf("ء", "أ", "ئ")
                'آ' -> listOf("آ", "أ", "ا")
                'إ' -> listOf("إ", "أ", "ا")
                else -> if (hamzaIdx == 0) listOf("أ", "إ", "ا") else listOf("أ", "ء", "ا")
            }
            return CandidateMatch(
                priority = 95,
                category = DictationCategory.HAMZAT,
                startIndex = hamzaIdx,
                length = 1,
                correctSegment = ch.toString(),
                rawOptions = opts
            )
        }

        // 3. Alif maqsura (ى) at end
        if (clean.endsWith('ى') && clean.length >= 3) {
            return CandidateMatch(
                priority = 92,
                category = DictationCategory.ALIF_MAQSURA_YA,
                startIndex = clean.lastIndex,
                length = 1,
                correctSegment = "ى",
                rawOptions = listOf("ى", "ي", "ا")
            )
        }

        // 4. Tanween fath with trailing alif (e.g., هَدَفًا، صَعْبًا)
        if (raw.contains('\u064B') && clean.endsWith('ا') && clean.length >= 3) {
            return CandidateMatch(
                priority = 88,
                category = DictationCategory.TANWEEN,
                startIndex = clean.lastIndex,
                length = 1,
                correctSegment = "ا",
                rawOptions = listOf("ا", "ن", "ة")
            )
        }

        // 5. Al-Shamsiyya (ال + sun letter)
        if (clean.startsWith("ال") && clean.length >= 4 && clean[2] in SUN_LETTERS) {
            return CandidateMatch(
                priority = 86,
                category = DictationCategory.SHAMSIYYA_LAM,
                startIndex = 0,
                length = 2,
                correctSegment = "ال",
                rawOptions = listOf("ال", "ا", "ل")
            )
        }

        // 6. Waw al-Jamaa (وا at end)
        if (clean.endsWith("وا") && clean.length >= 4) {
            return CandidateMatch(
                priority = 84,
                category = DictationCategory.WAW_AL_JAMAA,
                startIndex = clean.length - 2,
                length = 2,
                correctSegment = "وا",
                rawOptions = listOf("وا", "و", "ون")
            )
        }

        // 7. Ta maftuha (ت) or final Ha (ه) on >= 4-letter word
        if (clean.endsWith('ت') && clean.length >= 4) {
            return CandidateMatch(
                priority = 80,
                category = DictationCategory.TA_MARBUTA_MAFTUHA,
                startIndex = clean.lastIndex,
                length = 1,
                correctSegment = "ت",
                rawOptions = listOf("ت", "ة", "ه")
            )
        }
        if (clean.endsWith('ه') && clean.length >= 4) {
            return CandidateMatch(
                priority = 78,
                category = DictationCategory.TA_MARBUTA_HA,
                startIndex = clean.lastIndex,
                length = 1,
                correctSegment = "ه",
                rawOptions = listOf("ه", "ة", "ت")
            )
        }

        // 8. Al-Qamariyya (ال + lunar letter)
        if (clean.startsWith("ال") && clean.length >= 4) {
            return CandidateMatch(
                priority = 74,
                category = DictationCategory.SHAMSIYYA_LAM,
                startIndex = 0,
                length = 2,
                correctSegment = "ال",
                rawOptions = listOf("ال", "ل", "أ")
            )
        }

        // 9. Final Ya (ي) on >= 4-letter word (ي vs ى vs ا)
        if (clean.endsWith('ي') && clean.length >= 4) {
            return CandidateMatch(
                priority = 72,
                category = DictationCategory.ALIF_MAQSURA_YA,
                startIndex = clean.lastIndex,
                length = 1,
                correctSegment = "ي",
                rawOptions = listOf("ي", "ى", "ا")
            )
        }

        // 10. Shadda letter in raw word
        val shaddaCleanIdx = findShaddaLetterIndexInClean(raw, clean)
        if (shaddaCleanIdx != null && shaddaCleanIdx in clean.indices) {
            val ch = clean[shaddaCleanIdx]
            val distractors = CONFUSABLE_MAP[ch] ?: listOf("ل", "ن", "ر").filter { it != ch.toString() }
            return CandidateMatch(
                priority = 68,
                category = DictationCategory.SIMILAR_SOUNDS,
                startIndex = shaddaCleanIdx,
                length = 1,
                correctSegment = ch.toString(),
                rawOptions = listOf(ch.toString()) + distractors.take(2)
            )
        }

        // 11. Long vowel (madd: ا / و / ي) in middle of word
        if (clean.length >= 3) {
            val maddIdx = (1 until clean.lastIndex).firstOrNull { clean[it] in LONG_VOWELS }
            if (maddIdx != null) {
                val ch = clean[maddIdx]
                return CandidateMatch(
                    priority = 64,
                    category = DictationCategory.MADD,
                    startIndex = maddIdx,
                    length = 1,
                    correctSegment = ch.toString(),
                    rawOptions = listOf("ا", "و", "ي")
                )
            }
        }

        // 12. Confusable consonant (ص/س، ط/ت، ض/د، ظ/ذ/ز، ق/ك)
        if (clean.length >= 3) {
            val confIdx = clean.indexOfFirst { it in CONFUSABLE_MAP }
            if (confIdx >= 0) {
                val ch = clean[confIdx]
                return CandidateMatch(
                    priority = 55,
                    category = DictationCategory.SIMILAR_SOUNDS,
                    startIndex = confIdx,
                    length = 1,
                    correctSegment = ch.toString(),
                    rawOptions = listOf(ch.toString()) + CONFUSABLE_MAP[ch].orEmpty().take(2)
                )
            }
        }

        return null
    }

    private fun buildFallbackMatch(clean: String): CandidateMatch {
        val idx = clean.lastIndex.coerceAtLeast(0)
        val ch = clean[idx]
        val distractors = (CONFUSABLE_MAP[ch] ?: listOf("ن", "م", "ل", "ر"))
            .filter { it != ch.toString() }
            .take(2)
        return CandidateMatch(
            priority = 10,
            category = DictationCategory.OTHER,
            startIndex = idx,
            length = 1,
            correctSegment = ch.toString(),
            rawOptions = listOf(ch.toString()) + distractors
        )
    }

    private fun findShaddaLetterIndexInClean(raw: String, clean: String): Int? {
        if (!raw.contains('\u0651')) return null
        var cleanIdx = -1
        for (ch in raw) {
            if (ch in TASHKEEL_SET) {
                if (ch == '\u0651' && cleanIdx in clean.indices) {
                    return cleanIdx
                }
            } else if (!ch.isWhitespace() && ch != '\u0640') {
                cleanIdx++
            }
        }
        return null
    }

    private fun normalizeStage1Options(
        correct: String,
        rawOptions: List<String>,
        seedWord: String
    ): List<String> {
        val unique = linkedSetOf(correct)
        for (opt in rawOptions) {
            if (opt.isNotBlank()) unique.add(opt)
            if (unique.size >= 3) break
        }
        val fallbackPool = listOf("ا", "ة", "ه", "ت", "ي", "ى", "و", "ن")
        for (fb in fallbackPool) {
            if (unique.size >= 3) break
            if (fb != correct) unique.add(fb)
        }
        return unique.toList().shuffled(Random(seedWord.hashCode()))
    }

    private data class LetterCluster(
        val letter: Char,
        val diacritics: String
    ) {
        val raw: String get() = "$letter$diacritics"
        val hasShortVowel: Boolean
            get() = letter == 'آ' || diacritics.any { it in SHORT_VOWEL_AND_TANWEEN_MARKS }
        val hasSukun: Boolean
            get() = diacritics.contains('\u0652')
        val hasShadda: Boolean
            get() = diacritics.contains('\u0651')
        val isBare: Boolean
            get() = diacritics.isEmpty()
    }

    private fun isDiacriticMark(ch: Char): Boolean =
        ch in '\u064B'..'\u065F' || ch == '\u0670' || ch in '\u06D6'..'\u06ED'

    private fun isArabicBaseLetter(ch: Char): Boolean =
        !isDiacriticMark(ch) && ch != TATWEEL_CHAR && !ch.isWhitespace() &&
            (ch in '\u0621'..'\u064A' || ch in '\u0671'..'\u06D3')

    /**
     * Pure helper: true when [letter] connects forward (to the left in RTL) to a following letter.
     * Non-connecting letters: ا أ إ آ د ذ ر ز و ؤ ة ى and ء.
     */
    fun isConnectingLetter(letter: Char): Boolean {
        return isArabicBaseLetter(letter) && letter !in NON_CONNECTING_LETTERS
    }

    /**
     * True when [letter] can accept a right-hand join from a preceding connecting letter.
     * All standard Arabic letters except standalone hamza ('ء') join on their right side.
     */
    fun canAcceptConnectionFromPrevious(letter: Char): Boolean {
        return isArabicBaseLetter(letter) && letter != 'ء'
    }

    /**
     * Pure helper deciding whether two adjacent tiles' boundary letters connect in Arabic script.
     */
    fun shouldJoinAcrossBoundary(prevLastLetter: Char?, nextFirstLetter: Char?): Boolean {
        if (prevLastLetter == null || nextFirstLetter == null) return false
        return isConnectingLetter(prevLastLetter) && canAcceptConnectionFromPrevious(nextFirstLetter)
    }

    fun firstBaseLetter(text: String): Char? = text.firstOrNull { isArabicBaseLetter(it) }

    fun lastBaseLetter(text: String): Char? = text.lastOrNull { isArabicBaseLetter(it) }

    /**
     * Formats canonical RTL syllable tiles with tatweel ("ـ") so each tile shows its real
     * initial/medial/final connecting letter forms:
     * - appends "ـ" when a tile's last letter connects to the next tile's first letter;
     * - prepends "ـ" when the previous tile's last letter connects to this tile's first letter.
     */
    fun formatTilesWithTatweel(canonicalTiles: List<String>): List<String> {
        if (canonicalTiles.isEmpty()) return emptyList()
        return canonicalTiles.mapIndexed { index, tile ->
            val stripped = tile.replace(TATWEEL, "")
            if (stripped.isEmpty()) {
                ""
            } else {
                val firstLetter = firstBaseLetter(stripped)
                val lastLetter = lastBaseLetter(stripped)
                val prevLast = if (index > 0) lastBaseLetter(canonicalTiles[index - 1]) else null
                val nextFirst = if (index < canonicalTiles.lastIndex) firstBaseLetter(canonicalTiles[index + 1]) else null
                val prefix = if (shouldJoinAcrossBoundary(prevLast, firstLetter)) TATWEEL else ""
                val suffix = if (shouldJoinAcrossBoundary(lastLetter, nextFirst)) TATWEEL else ""
                "$prefix$stripped$suffix"
            }
        }
    }

    /**
     * Splits [rawWord] into real Arabic syllables while preserving original diacritics for display.
     * - Vowelled words: syllable = consonant + short vowel (fatha/damma/kasra/tanween, optional shadda),
     *   optionally + long vowel (ا/و/ي/ى) and/or sakin consonant (sukun or pausal final coda).
     *   Definite article "ال" stays its own tile; ة/ـة attaches to the previous syllable.
     * - Unvowelled words: deterministic CV-ish fallback that never produces single-letter tiles
     *   unless the word has <= 2 letters.
     */
    fun buildSyllableTiles(
        rawWord: String,
        cleanWord: String = ArabicTextUtils.stripTashkeelKeepSpaces(rawWord)
    ): List<String> {
        val sanitizedRaw = ArabicTextUtils.cleanWordForSpeech(rawWord).replace(Regex("\\s+"), "")
        val source = sanitizedRaw.ifEmpty { ArabicTextUtils.stripTashkeelKeepSpaces(cleanWord) }
        if (source.isEmpty()) return emptyList()

        val clusters = parseLetterClusters(source)
        if (clusters.isEmpty()) return emptyList()
        if (clusters.size <= 2) {
            return clusters.map { it.raw }
        }

        val hasAlPrefix = clusters.size >= 3 && clusters[0].letter == 'ا' && clusters[1].letter == 'ل'
        val stem = if (hasAlPrefix) clusters.subList(2, clusters.size) else clusters
        val core = stem.filter { it.letter !in MADD_LETTERS && it.letter != 'ة' }.ifEmpty { stem }
        val markedCore = core.count { it.hasShortVowel || it.hasSukun }
        val isVowelled = stem.any { it.hasShortVowel } && markedCore * 2 >= core.size

        val tiles = if (isVowelled) {
            splitVowelledClusters(clusters, hasAlPrefix)
        } else {
            splitUnvowelledClusters(clusters)
        }

        return tiles.filter { it.isNotEmpty() }
    }

    private fun parseLetterClusters(source: String): List<LetterCluster> {
        val clusters = mutableListOf<LetterCluster>()
        var leadingMarks = StringBuilder()
        for (ch in source) {
            if (isDiacriticMark(ch)) {
                if (clusters.isEmpty()) {
                    leadingMarks.append(ch)
                } else {
                    val prev = clusters.removeAt(clusters.lastIndex)
                    clusters.add(prev.copy(diacritics = prev.diacritics + ch))
                }
            } else if (!ch.isWhitespace() && ch != TATWEEL_CHAR) {
                val initMarks = if (leadingMarks.isNotEmpty()) {
                    val m = leadingMarks.toString()
                    leadingMarks = StringBuilder()
                    m
                } else {
                    ""
                }
                clusters.add(LetterCluster(letter = ch, diacritics = initMarks))
            }
        }
        return clusters
    }

    private fun joinClusters(clusters: List<LetterCluster>, start: Int, endExclusive: Int): String {
        val sb = StringBuilder()
        for (i in start until endExclusive) {
            sb.append(clusters[i].raw)
        }
        return sb.toString()
    }

    private fun splitVowelledClusters(
        clusters: List<LetterCluster>,
        hasAlPrefix: Boolean
    ): List<String> {
        val tiles = mutableListOf<String>()
        var idx = 0
        if (hasAlPrefix) {
            tiles.add(joinClusters(clusters, 0, 2))
            idx = 2
        }

        while (idx < clusters.size) {
            if (clusters[idx].letter == 'ة' && tiles.isNotEmpty()) {
                tiles[tiles.lastIndex] = tiles.last() + clusters[idx].raw
                idx++
                continue
            }

            val sb = StringBuilder(clusters[idx].raw)
            var cursor = idx + 1

            // 1. Optional long vowel (ا / و / ي / ى)
            if (cursor < clusters.size) {
                val maybeMadd = clusters[cursor]
                if (maybeMadd.letter in MADD_LETTERS &&
                    !maybeMadd.hasShortVowel &&
                    !maybeMadd.hasShadda &&
                    !maybeMadd.hasSukun
                ) {
                    sb.append(maybeMadd.raw)
                    cursor++
                    // Silent alif al-jamaa after waw (e.g. لَعِبُوا -> بُوا)
                    if (maybeMadd.letter == 'و' &&
                        cursor == clusters.lastIndex &&
                        clusters[cursor].letter == 'ا' &&
                        clusters[cursor].isBare
                    ) {
                        sb.append(clusters[cursor].raw)
                        cursor++
                    }
                }
            }

            // 2. Optional sakin consonant(s) (explicit sukun or pausal unvowelled final consonant)
            while (cursor < clusters.size) {
                val coda = clusters[cursor]
                val isSakinConsonant = coda.hasSukun && !coda.hasShadda && coda.letter != 'ة'
                val isPausalFinalCoda = cursor == clusters.lastIndex && !coda.hasShortVowel && coda.letter != 'ة'
                if (isSakinConsonant || isPausalFinalCoda) {
                    sb.append(coda.raw)
                    cursor++
                } else {
                    break
                }
            }

            // 3. ة / ـة attaches to the previous syllable
            if (cursor < clusters.size && clusters[cursor].letter == 'ة') {
                sb.append(clusters[cursor].raw)
                cursor++
            }

            tiles.add(sb.toString())
            idx = cursor
        }

        while (tiles.size > 5) {
            val last = tiles.removeAt(tiles.lastIndex)
            tiles[tiles.lastIndex] = tiles.last() + last
        }
        return tiles
    }

    private fun splitUnvowelledClusters(clusters: List<LetterCluster>): List<String> {
        val n = clusters.size
        if (n == 0) return emptyList()
        if (n <= 2) return clusters.map { it.raw }
        if (n == 3) return listOf(joinClusters(clusters, 0, 3))

        val tiles = mutableListOf<String>()
        var idx = 0

        // Definite article "ال" gets its own tile when at least 2 letters follow
        if (clusters[0].letter == 'ا' && clusters[1].letter == 'ل') {
            tiles.add(joinClusters(clusters, 0, 2))
            idx = 2
        }

        while (idx < n) {
            val remaining = n - idx
            when {
                remaining <= 3 -> {
                    tiles.add(joinClusters(clusters, idx, n))
                    idx = n
                }
                remaining == 4 -> {
                    tiles.add(joinClusters(clusters, idx, idx + 2))
                    tiles.add(joinClusters(clusters, idx + 2, n))
                    idx = n
                }
                else -> {
                    val step = if (clusters[idx + 2].letter in MADD_LETTERS) 3 else 2
                    tiles.add(joinClusters(clusters, idx, idx + step))
                    idx += step
                }
            }
        }

        while (tiles.size > 5) {
            val last = tiles.removeAt(tiles.lastIndex)
            tiles[tiles.lastIndex] = tiles.last() + last
        }
        return tiles
    }

    private fun shuffleTileIndicesDeterministically(tiles: List<String>, seedWord: String): List<Int> {
        val indices = tiles.indices.toList()
        if (indices.size <= 1) return indices
        val rng = Random(seedWord.hashCode() * 31 + indices.size)
        var shuffled = indices.shuffled(rng)
        if (shuffled.map { tiles[it] } == tiles && tiles.distinct().size >= 2) {
            // Rotate by 1 so learner always has to arrange at least one tile
            shuffled = shuffled.drop(1) + shuffled.first()
        }
        return shuffled
    }
}
