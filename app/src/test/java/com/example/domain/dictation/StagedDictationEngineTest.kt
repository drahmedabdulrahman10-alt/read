package com.example.domain.dictation

import com.example.domain.model.DictationCategory
import com.example.domain.reading.ArabicTextUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedDictationEngineTest {

    @Test
    fun `selects 1 to 2 target words preferring tricky Arabic spelling patterns`() {
        val sentence = "ذَهَبَتْ فَاطِمَةُ إِلَى المَدْرَسَةِ مُبَكِّرَةً."
        val targets = StagedDictationEngine.selectTargetWordsForSentence(sentence, sentenceIndex = 0, maxTargets = 2)

        assertTrue("Expected 1-2 target words, got ${targets.size}", targets.size in 1..2)
        // Must pick tricky words (ة/ت/همزة/ال) and prefer distinct categories
        val categories = targets.map { it.category }.toSet()
        assertTrue(
            "Expected tricky spelling categories, got $categories",
            categories.any {
                it == DictationCategory.TA_MARBUTA_HA ||
                    it == DictationCategory.HAMZAT ||
                    it == DictationCategory.TA_MARBUTA_MAFTUHA
            }
        )
        assertEquals("Expected distinct categories when picking 2 targets", targets.size, categories.size)
    }

    @Test
    fun `stage 1 option generation produces 2 to 3 unique options including exact tricky letter and valid mask`() {
        val sentences = listOf(
            "ذَهَبَتْ فَاطِمَةُ إِلَى المَدْرَسَةِ.",
            "سَأَلَ المُعَلِّمُ سُؤَالًا صَعْبًا.",
            "هَذَا مُسْتَشْفًى كَبِيرٌ بَنَاهُ أَهْلُ القَرْيَةِ.",
            "أَضَاءَتِ الشَّاشَةُ فِي الصَّبَاحِ.",
            "الأَوْلَادُ لَعِبُوا فِي الحَدِيقَةِ."
        )

        for (sentence in sentences) {
            val targets = StagedDictationEngine.selectTargetWordsForSentence(sentence)
            assertTrue("Must select at least 1 target for: $sentence", targets.isNotEmpty())
            for (t in targets) {
                assertTrue(
                    "Stage-1 options should have 2..3 choices for ${t.cleanWord}: ${t.stage1Options}",
                    t.stage1Options.size in 2..3
                )
                assertEquals(
                    "Stage-1 options must be unique for ${t.cleanWord}: ${t.stage1Options}",
                    t.stage1Options.size,
                    t.stage1Options.distinct().size
                )
                assertTrue(
                    "Stage-1 options must contain correct segment '${t.correctSegment}': ${t.stage1Options}",
                    t.correctSegment in t.stage1Options
                )
                // Reconstructing prefix + correctSegment + suffix must yield exact cleanWord
                val (prefix, suffix) = StagedDictationEngine.buildStage1MaskedParts(t)
                assertEquals(t.cleanWord, prefix + t.correctSegment + suffix)
            }
        }
    }

    @Test
    fun `stage 1 options include expected confusables for ta marbuta hamza alif maqsura and al shamsiyya`() {
        val taTarget = StagedDictationEngine.selectTargetWordsForSentence("المَدْرَسَةِ", maxTargets = 1).single()
        assertEquals("ة", taTarget.correctSegment)
        assertTrue(taTarget.stage1Options.containsAll(listOf("ة", "ه", "ت")))

        val hamzaTarget = StagedDictationEngine.selectTargetWordsForSentence("سُؤَالًا", maxTargets = 1).single()
        assertEquals("ؤ", hamzaTarget.correctSegment)
        assertTrue("ؤ" in hamzaTarget.stage1Options)
        assertTrue("ء" in hamzaTarget.stage1Options || "و" in hamzaTarget.stage1Options)

        val maqsuraTarget = StagedDictationEngine.selectTargetWordsForSentence("مُسْتَشْفًى", maxTargets = 1).single()
        assertEquals("ى", maqsuraTarget.correctSegment)
        assertTrue(maqsuraTarget.stage1Options.containsAll(listOf("ى", "ي", "ا")))

        val shamsiyyaTarget = StagedDictationEngine.selectTargetWordsForSentence("الشَّمْسُ", maxTargets = 1).single()
        assertEquals("ال", shamsiyyaTarget.correctSegment)
        assertTrue("ال" in shamsiyyaTarget.stage1Options)
        assertTrue("ا" in shamsiyyaTarget.stage1Options)
    }

    @Test
    fun `stage 2 tiles recombine to exact target word and stage 3 enforces strict Arabic spelling`() {
        val targets = StagedDictationEngine.selectTargetWordsForSentence("هَذَا مُسْتَشْفًى كَبِيرٌ.")
        assertTrue(targets.isNotEmpty())
        for (t in targets) {
            assertTrue("Expected 2..5 tiles for ${t.cleanWord}", t.stage2CanonicalTiles.size in 2..5)
            assertTrue("No empty tiles allowed", t.stage2CanonicalTiles.none { it.isEmpty() })
            assertEquals(
                ArabicTextUtils.cleanWordForSpeech(t.rawWord),
                t.stage2CanonicalTiles.joinToString("")
            )
            assertEquals(
                t.cleanWord,
                ArabicTextUtils.stripTashkeelKeepSpaces(t.stage2CanonicalTiles.joinToString(""))
            )
            assertEquals(t.stage2CanonicalTiles.sorted(), t.stage2ShuffledTiles.sorted())
            assertTrue(StagedDictationEngine.checkTargetWordSpelling(t.cleanWord, t.cleanWord))
            assertTrue(
                StagedDictationEngine.checkTargetWordSpelling(
                    t.cleanWord,
                    t.stage2CanonicalTiles.joinToString("")
                )
            )
        }

        // Strict check distinguishes ة vs ه and ى vs ي
        assertFalse(StagedDictationEngine.checkTargetWordSpelling("المدرسة", "المدرسه"))
        assertFalse(StagedDictationEngine.checkTargetWordSpelling("مستشفى", "مستشفي"))
        assertTrue(StagedDictationEngine.checkTargetWordSpelling("المدرسة", "المَدْرَسَة"))
    }

    @Test
    fun `buildSyllableTiles cuts real vowelled Arabic syllables and preserves diacritics`() {
        assertEquals(
            listOf("مَدْ", "رَ", "سَة"),
            StagedDictationEngine.buildSyllableTiles("مَدْرَسَة")
        )
        assertEquals(
            listOf("مُسْ", "تَشْ", "فَى"),
            StagedDictationEngine.buildSyllableTiles("مُسْتَشْفَى")
        )
        assertEquals(
            listOf("كِ", "تَاب"),
            StagedDictationEngine.buildSyllableTiles("كِتَاب")
        )
        assertEquals(
            listOf("ال", "مَلْ", "عَب"),
            StagedDictationEngine.buildSyllableTiles("المَلْعَب")
        )

        val vowelledSamples = listOf(
            "مَدْرَسَة",
            "مُسْتَشْفَى",
            "كِتَاب",
            "المَلْعَب",
            "المَدْرَسَةِ",
            "الشَّمْسُ",
            "هَدَفًا",
            "لَعِبُوا"
        )
        for (word in vowelledSamples) {
            val tiles = StagedDictationEngine.buildSyllableTiles(word)
            assertTrue("Tiles must not be empty for $word", tiles.isNotEmpty())
            assertTrue("No blank tile allowed for $word: $tiles", tiles.all { it.isNotEmpty() })
            assertEquals("Tiles must concatenate back to exact vowelled word", word, tiles.joinToString(""))
        }
    }

    @Test
    fun `buildSyllableTiles falls back deterministically for unvowelled words without single-letter tiles`() {
        val longUnvowelled = listOf("قلم", "كتاب", "مدرسة", "مستشفى", "الملعب", "المدرسة", "مدارس", "مفاتيح")
        for (word in longUnvowelled) {
            val tiles = StagedDictationEngine.buildSyllableTiles(word)
            val secondCall = StagedDictationEngine.buildSyllableTiles(word)
            assertEquals("Fallback must be deterministic for $word", tiles, secondCall)
            assertTrue("No empty tiles for $word", tiles.isNotEmpty() && tiles.none { it.isEmpty() })
            assertEquals("Tiles must concatenate back to $word", word, tiles.joinToString(""))
            assertTrue(
                "Unvowelled word >2 letters must never produce single-letter tiles for $word, got $tiles",
                tiles.all { ArabicTextUtils.stripTashkeelKeepSpaces(it).length >= 2 }
            )
        }

        // Words with <= 2 letters are allowed single-letter tiles and must concatenate back
        assertEquals(listOf("م", "ن"), StagedDictationEngine.buildSyllableTiles("من"))
        assertEquals(listOf("و"), StagedDictationEngine.buildSyllableTiles("و"))
    }

    @Test
    fun `tatweel joining helper distinguishes connecting vs non-connecting Arabic letters`() {
        val nonConnecting = listOf('ا', 'أ', 'إ', 'آ', 'د', 'ذ', 'ر', 'ز', 'و', 'ؤ', 'ة', 'ى', 'ء')
        for (ch in nonConnecting) {
            assertFalse("Expected '$ch' to be non-connecting forward", StagedDictationEngine.isConnectingLetter(ch))
        }

        val connecting = listOf('ب', 'ت', 'ث', 'ج', 'ح', 'خ', 'س', 'ش', 'ص', 'ض', 'ط', 'ظ', 'ع', 'غ', 'ف', 'ق', 'ك', 'ل', 'م', 'ن', 'ه', 'ي', 'ئ')
        for (ch in connecting) {
            assertTrue("Expected '$ch' to connect forward", StagedDictationEngine.isConnectingLetter(ch))
        }

        // Standalone hamza ('ء') neither connects forward nor accepts right-side connection
        assertFalse(StagedDictationEngine.shouldJoinAcrossBoundary('ف', 'ء'))
        assertFalse(StagedDictationEngine.shouldJoinAcrossBoundary('ء', 'ب'))

        // Right-joining letters accept connection from a preceding connecting letter, but never join forward
        assertTrue(StagedDictationEngine.shouldJoinAcrossBoundary('س', 'ة'))
        assertTrue(StagedDictationEngine.shouldJoinAcrossBoundary('ك', 'ا'))
        assertFalse(StagedDictationEngine.shouldJoinAcrossBoundary('د', 'ر'))
        assertFalse(StagedDictationEngine.shouldJoinAcrossBoundary('ر', 'س'))

        assertEquals(
            listOf("مَدْ", "رَ", "سَة"),
            StagedDictationEngine.formatTilesWithTatweel(listOf("مَدْ", "رَ", "سَة"))
        )
        assertEquals(
            listOf("مُسْـ", "ـتَشْـ", "ـفَى"),
            StagedDictationEngine.formatTilesWithTatweel(listOf("مُسْ", "تَشْ", "فَى"))
        )
        assertEquals(
            listOf("كِـ", "ـتَاب"),
            StagedDictationEngine.formatTilesWithTatweel(listOf("كِ", "تَاب"))
        )
        assertEquals(
            listOf("الـ", "ـمَلْـ", "ـعَب"),
            StagedDictationEngine.formatTilesWithTatweel(listOf("ال", "مَلْ", "عَب"))
        )
    }
}
