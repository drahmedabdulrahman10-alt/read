package com.example.domain.dictation

import com.example.domain.model.DictationCategory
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
            assertEquals(t.cleanWord, t.stage2CanonicalTiles.joinToString(""))
            assertEquals(t.stage2CanonicalTiles.sorted(), t.stage2ShuffledTiles.sorted())
            assertTrue(StagedDictationEngine.checkTargetWordSpelling(t.cleanWord, t.cleanWord))
        }

        // Strict check distinguishes ة vs ه and ى vs ي
        assertFalse(StagedDictationEngine.checkTargetWordSpelling("المدرسة", "المدرسه"))
        assertFalse(StagedDictationEngine.checkTargetWordSpelling("مستشفى", "مستشفي"))
        assertTrue(StagedDictationEngine.checkTargetWordSpelling("المدرسة", "المَدْرَسَة"))
    }
}
