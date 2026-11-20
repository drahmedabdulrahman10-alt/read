package com.example.domain.reading

import com.example.domain.model.MasteryConfig
import com.example.domain.model.WordStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingAlignerTest {

    @Test
    fun `exact match ignores tashkeel and punctuation`() {
        val expected = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        val heard = listOf("ذهب سامي الى الملعب")
        val results = alignReading(expected, heard)

        assertEquals(4, results.size)
        assertTrue(results.all { it.status == WordStatus.CORRECT })
    }

    @Test
    fun `skipped word is marked SKIPPED`() {
        val expected = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        val heard = listOf("ذهب إلى الملعب")
        val results = alignReading(expected, heard)

        assertEquals(WordStatus.CORRECT, results[0].status)
        assertEquals(WordStatus.SKIPPED, results[1].status)
        assertEquals("سَامِي", results[1].expectedWord)
        assertEquals(WordStatus.CORRECT, results[2].status)
        assertEquals(WordStatus.CORRECT, results[3].status)
    }

    @Test
    fun `wrong word is marked WRONG with heardWord`() {
        val expected = "لَعِبَ مَعَ فَرِيقِهِ."
        val heard = listOf("لعب مع صديقه")
        val results = alignReading(expected, heard)

        assertEquals(WordStatus.CORRECT, results[0].status)
        assertEquals(WordStatus.CORRECT, results[1].status)
        assertEquals(WordStatus.WRONG, results[2].status)
        assertEquals("صديقه", results[2].heardWord)
    }

    @Test
    fun `extra word is listed in extraWords without failing expected words`() {
        val expected = "لَعِبَ مَعَ فَرِيقِهِ."
        val heard = listOf("لعب اليوم مع فريقه")
        val detailed = alignReadingDetailed(expected, heard)

        assertTrue(detailed.wordResults.all { it.status == WordStatus.CORRECT })
        assertEquals(listOf("اليوم"), detailed.extraWords)
    }

    @Test
    fun `repeated word aligns once and records repetition in extraWords`() {
        val expected = "سَجَّلَ هَدَفًا جَمِيلًا."
        val heard = listOf("سجل سجل هدفا جميلا")
        val detailed = alignReadingDetailed(expected, heard)

        assertTrue(detailed.wordResults.all { it.status == WordStatus.CORRECT })
        assertEquals(listOf("سجل"), detailed.extraWords)
    }

    @Test
    fun `hamza ta marbuta alif maqsura and final sukoon variants count as correct`() {
        val expected = "أَضَاءَتِ الشَّاشَةُ فِي مُسْتَشْفًى كَبِيرٍ."
        val heard = listOf("اضاءت الشاشهْ في مستشفي كبيرْ")
        val results = alignReading(expected, heard)

        assertTrue(results.all { it.status == WordStatus.CORRECT })
    }

    @Test
    fun `word matching in recognizer alternative counts as correct`() {
        val expected = "فَرِحَ أَصْحَابُهُ كَثِيرًا."
        val heard = listOf(
            "فرح احبابه كثيرا",
            "فرح اصحابه كثيرا"
        )
        val results = alignReading(expected, heard)
        assertTrue(results.all { it.status == WordStatus.CORRECT })
    }

    @Test
    fun `character edit distance at most 1 on 4 plus letter word counts as correct`() {
        val expected = "المُسَافِرُونَ"
        val heard = listOf("المسافرن")
        val results = alignReading(expected, heard)
        assertEquals(WordStatus.CORRECT, results.first().status)
    }

    @Test
    fun `computeReadingMetrics computes accuracy and wcpm`() {
        val results = alignReading("ذَهَبَ سَامِي إِلَى المَلْعَبِ.", listOf("ذهب سامي إلى البيت"))
        val metrics = computeReadingMetrics(results, durationMillis = 30_000L) // 0.5 min
        assertEquals(3, metrics.correctCount)
        assertEquals(4, metrics.expectedCount)
        assertEquals(0.75f, metrics.accuracy, 0.001f)
        assertEquals(6.0f, metrics.wcpm, 0.01f)
    }

    @Test
    fun `standalone diacritic or punctuation token in expected text does not shift results`() {
        val expected = "ذَهَبَ ّ سَامِي ، — إِلَى َ المَلْعَبِ."
        val heard = listOf("ذهب خالد إلى الملعب")
        val results = alignReading(expected, heard)

        assertEquals(4, results.size)
        assertEquals(listOf(0, 1, 2, 3), results.map { it.position })
        assertEquals(listOf("ذَهَبَ", "سَامِي", "إِلَى", "المَلْعَبِ"), results.map { it.expectedWord })
        assertEquals(WordStatus.CORRECT, results[0].status)
        assertEquals(WordStatus.WRONG, results[1].status)
        assertEquals("خالد", results[1].heardWord)
        assertEquals(WordStatus.CORRECT, results[2].status)
        assertEquals(WordStatus.CORRECT, results[3].status)
    }

    @Test
    fun `heard transcript with stray punctuation does not add extras or shift alignment`() {
        val expected = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        val heard = listOf("... ذهب ، — سامي ! ّ إلى ؟ الملعب ...")
        val detailed = alignReadingDetailed(expected, heard)

        assertEquals(4, detailed.wordResults.size)
        assertTrue(detailed.wordResults.all { it.status == WordStatus.CORRECT })
        assertTrue(detailed.extraWords.isEmpty())
    }

    @Test
    fun `fuzzy matching disabled when readingFuzzyMaxDistance is zero`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        val prevMinLength = MasteryConfig.readingFuzzyMinLength
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0

            val results = alignReading("لَعِبَ مَعَ فَرِيقِهِ.", listOf("لعب مع فريقي"))
            assertEquals(WordStatus.CORRECT, results[0].status)
            assertEquals(WordStatus.CORRECT, results[1].status)
            assertEquals(WordStatus.WRONG, results[2].status)
            assertEquals("فريقي", results[2].heardWord)

            // Trailing-alif (tanween) leniency stays active
            val tanweenResults = alignReading("سَجَّلَ هَدَفًا.", listOf("سجل هدف"))
            assertTrue(tanweenResults.all { it.status == WordStatus.CORRECT })
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
            MasteryConfig.readingFuzzyMinLength = prevMinLength
        }
    }

    @Test
    fun `hamza on waw normalizes to waw for comparison while keeping display word`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            assertEquals("فواد", ArabicTextUtils.normalizeForReading("فُؤَادٌ"))
            assertEquals("سوالا", ArabicTextUtils.normalizeForReading("سُؤَالًا"))

            val results = alignReading("سَأَلَ فُؤَادٌ سُؤَالًا.", listOf("سال فواد سوالا"))
            assertEquals(3, results.size)
            assertTrue(results.all { it.status == WordStatus.CORRECT })
            assertEquals("فُؤَادٌ", results[1].expectedWord)
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `hamza on ya normalizes to ya for comparison while keeping display word`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            assertEquals("رايد", ArabicTextUtils.normalizeForReading("رَائِدٌ"))
            assertEquals("الشاطي", ArabicTextUtils.normalizeForReading("الشَّاطِئِ"))

            val results = alignReading("جَلَسَ رَائِدٌ عَلَى الشَّاطِئِ.", listOf("جلس رايد على الشاطي"))
            assertEquals(4, results.size)
            assertTrue(results.all { it.status == WordStatus.CORRECT })
            assertEquals("الشَّاطِئِ", results[3].expectedWord)
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `separate hamza is dropped in normalizeForReading and alignment`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            assertEquals("الصحرا", ArabicTextUtils.normalizeForReading("الصَّحْرَاءِ"))
            assertEquals("قراه", ArabicTextUtils.normalizeForReading("قِرَاءَةٌ"))
            assertEquals("شي", ArabicTextUtils.normalizeForReading("شَيْءٌ"))

            val detailed = alignReadingDetailed(
                "قِرَاءَةٌ فِي الصَّحْرَاءِ كُلُّ شَيْءٍ.",
                listOf("قراه في الصحرا كل شي ء")
            )
            assertEquals(5, detailed.wordResults.size)
            assertTrue(detailed.wordResults.all { it.status == WordStatus.CORRECT })
            assertTrue(detailed.extraWords.isEmpty())
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `split definite article al merges with its following word`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            assertEquals("الملعب", ArabicTextUtils.normalizeForReading("ال ملعب"))

            val detailed = alignReadingDetailed(
                "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                listOf("ذهب سامي الى ال ملعب")
            )
            assertEquals(4, detailed.wordResults.size)
            assertTrue(detailed.wordResults.all { it.status == WordStatus.CORRECT })
            assertTrue(detailed.extraWords.isEmpty())
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `waw and fa prefixes match equally whether glued or split`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            assertEquals(
                ArabicTextUtils.normalizeForReading("وذهب"),
                ArabicTextUtils.normalizeForReading("و ذهب")
            )
            assertEquals(
                ArabicTextUtils.normalizeForReading("فدخل"),
                ArabicTextUtils.normalizeForReading("ف دخل")
            )
            assertEquals(
                ArabicTextUtils.normalizeForReading("والملعب"),
                ArabicTextUtils.normalizeForReading("و ال ملعب")
            )

            // Glued in expected, split in ASR output
            val splitHeard = alignReadingDetailed(
                "وَذَهَبَ سَامِي فَدَخَلَ وَالمَلْعَبُ قَرِيبٌ.",
                listOf("و ذهب سامي ف دخل و ال ملعب قريب")
            )
            assertEquals(5, splitHeard.wordResults.size)
            assertTrue(splitHeard.wordResults.all { it.status == WordStatus.CORRECT })
            assertTrue(splitHeard.extraWords.isEmpty())

            // Split in expected, glued in ASR output
            val gluedHeard = alignReadingDetailed(
                "وَ ذَهَبَ سَامِي فَ دَخَلَ.",
                listOf("وذهب سامي فدخل")
            )
            assertEquals(5, gluedHeard.wordResults.size)
            assertTrue(gluedHeard.wordResults.all { it.status == WordStatus.CORRECT })
            assertTrue(gluedHeard.extraWords.isEmpty())

            // Root waw in a 3-letter word is NOT stripped
            val rootWaw = alignReading("وَجَدَ الكِتَابَ.", listOf("جد الكتاب"))
            assertEquals(WordStatus.WRONG, rootWaw[0].status)
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 hesitation and syllable-by-syllable sounding out are accepted as correct`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0

            // Sounding out syllables followed by full word
            val soundedThenFull = alignReadingDetailed(
                "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                listOf("ذ ذهب س سا سامي الى ال مل عب الملعب")
            )
            assertTrue(
                "Expected all words CORRECT on sounding-out then full word: ${soundedThenFull.wordResults}",
                soundedThenFull.wordResults.all { it.status == WordStatus.CORRECT }
            )

            // Pure syllable-by-syllable sounding out merged into expected word
            val pureSyllables = alignReadingDetailed(
                "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                listOf("ذهب سا مي الى ال مل عب")
            )
            assertTrue(
                "Expected all words CORRECT on syllable-by-syllable sounding out: ${pureSyllables.wordResults}",
                pureSyllables.wordResults.all { it.status == WordStatus.CORRECT }
            )
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 repetitions and self-corrections use the last attempt`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0

            // Self-correction: misread then immediately said the right word
            val selfCorrected = alignReadingDetailed(
                "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                listOf("ذهب رامي سامي الى البيت الملعب")
            )
            assertTrue(
                "Expected self-corrected sentence to be all CORRECT: ${selfCorrected.wordResults}",
                selfCorrected.wordResults.all { it.status == WordStatus.CORRECT }
            )

            // Repeated words across sentence
            val repeated = alignReadingDetailed(
                "لَعِبَ مَعَ فَرِيقِهِ.",
                listOf("لعب لعب مع مع فريقه فريقه")
            )
            assertTrue(repeated.wordResults.all { it.status == WordStatus.CORRECT })
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 final short-vowel case-ending and pausal sukun differences are accepted`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0

            assertEquals("المَلْعَب", ArabicTextUtils.stripFinalShortVowelAndTanween("المَلْعَبِ"))
            assertEquals("هَدَف", ArabicTextUtils.stripFinalShortVowelAndTanween("هَدَفًا".dropLast(1)))

            // Pausal sukun + different case endings + tanween fath dropped/nunated
            val results = alignReading(
                "سَجَّلَ سَامِي هَدَفًا جَمِيلًا فِي المَلْعَبِ.",
                listOf("سَجَّلْ سَامِي هَدَفْ جَمِيلُنْ فِي المَلْعَبُ")
            )
            assertTrue(
                "Expected case-ending & pausal sukun variants to be all CORRECT: $results",
                results.all { it.status == WordStatus.CORRECT }
            )
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 common Arabic dialect substitutions do not mark words wrong`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0

            // ث~ت/س, ذ~د/ز, ظ~ض/ز, ق~ء/ك/ج, ة~ه, final ى~ي, hamza seats
            val results1 = alignReading(
                "ذَهَبَ التِّلْمِيذُ كَثِيرًا وَانْتَظَرَ قَرِيبًا فِي المَدْرَسَةِ.",
                listOf("دهب التلميز كتير وانتضر جريب في المدرسه")
            )
            assertTrue(
                "Expected dialect substitutions (د/ز/ت/ض/ج/ه) to be all CORRECT: $results1",
                results1.all { it.status == WordStatus.CORRECT }
            )

            val results2 = alignReading(
                "قَالَ طَارِقٌ ثَلَاثَةَ ظِلَالٍ حَتَّى المَسَاءِ.",
                listOf("كال طارء سلاسة زلال حتي المسا")
            )
            assertTrue(
                "Expected dialect substitutions (ك/ء/س/ز/ي/hamza) to be all CORRECT: $results2",
                results2.all { it.status == WordStatus.CORRECT }
            )
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 genuine wrong word is still flagged WRONG`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            val results = alignReading("ذَهَبَ سَامِي إِلَى المَلْعَبِ.", listOf("ذهب سامي الى المدرسة"))
            assertEquals(WordStatus.CORRECT, results[0].status)
            assertEquals(WordStatus.CORRECT, results[1].status)
            assertEquals(WordStatus.CORRECT, results[2].status)
            assertEquals(WordStatus.WRONG, results[3].status)
            assertEquals("المدرسة", results[3].heardWord)
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 low confidence and disagreeing ASR alternatives mark neutral UNCERTAIN never WRONG`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0

            // Disagreeing alternatives at position 1 ("سامي")
            val altDisagree = alignReading(
                "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                listOf(
                    "ذهب رامي الى الملعب",
                    "ذهب شادي الى الملعب"
                )
            )
            assertEquals(WordStatus.CORRECT, altDisagree[0].status)
            assertEquals(WordStatus.UNCERTAIN, altDisagree[1].status)
            assertTrue("UNCERTAIN must never be flagged as practice error", !altDisagree[1].status.isFlaggedForPractice)

            // Explicit lowConfidence=true (e.g. Gemini fallback / hallucination suspicion)
            val lowConf = alignReading(
                "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                listOf("ذهب خالد الى البيت"),
                lowConfidence = true
            )
            assertTrue("Low-confidence must never mark any word WRONG or SKIPPED", lowConf.none { it.status.isFlaggedForPractice })
            assertEquals(WordStatus.UNCERTAIN, lowConf[1].status)
            assertEquals(WordStatus.UNCERTAIN, lowConf[3].status)
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }

    @Test
    fun `P0-1 max 2 flagged words per sentence cap accepts remaining doubtful words`() {
        val prevMaxDistance = MasteryConfig.readingFuzzyMaxDistance
        try {
            MasteryConfig.readingFuzzyMaxDistance = 0
            val expected = "ذَهَبَ سَامِي إِلَى المَلْعَبِ مَعَ أَصْحَابِهِ."
            // 5 completely different words -> must cap flagged words to at most 2
            val results = alignReading(
                expected = expected,
                heard = listOf("خرج خالد نحو البيت مع جيرانه")
            )
            val flagged = results.filter { it.status.isFlaggedForPractice }
            assertEquals("At most 2 words may be flagged per sentence: $results", 2, flagged.size)
            assertEquals(4, results.count { it.status == WordStatus.CORRECT })
        } finally {
            MasteryConfig.readingFuzzyMaxDistance = prevMaxDistance
        }
    }
}
