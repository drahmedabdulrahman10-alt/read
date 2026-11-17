package com.example.domain.dictation

import com.example.domain.model.DictationCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationCheckerTest {

    @Test
    fun `exact match ignoring tashkeel passes`() {
        val results = checkDictation(
            expected = "ذَهَبَتْ فَاطِمَةُ إِلَى المَدْرَسَةِ.",
            typed = "ذهبت فاطمة إلى المدرسة"
        )
        assertTrue(results.all { it.isCorrect })
    }

    @Test
    fun `category 1 ta marbuta vs ha`() {
        val results = checkDictation("الْمَدْرَسَةِ", "المدرسه")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.TA_MARBUTA_HA, results[0].category)
    }

    @Test
    fun `category 2 ta marbuta vs ta maftuha`() {
        val results = checkDictation("ذَهَبَتْ", "ذهبة")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.TA_MARBUTA_MAFTUHA, results[0].category)
    }

    @Test
    fun `category 3 hamzat`() {
        val results = checkDictation("إِلَى", "الى")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.HAMZAT, results[0].category)
    }

    @Test
    fun `category 4 alif maqsura vs ya`() {
        val results = checkDictation("مُسْتَشْفًى", "مستشفي")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.ALIF_MAQSURA_YA, results[0].category)
    }

    @Test
    fun `category 5 tanween missing alif`() {
        val results = checkDictation("هَدَفًا", "هدف")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.TANWEEN, results[0].category)
    }

    @Test
    fun `category 6 al shamsiyya dropped lam`() {
        val results = checkDictation("الشَّاشَةُ", "اشاشة")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.SHAMSIYYA_LAM, results[0].category)
    }

    @Test
    fun `category 7 madd missing long vowel`() {
        val results = checkDictation("كَثِيرًا", "كثرا")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.MADD, results[0].category)
    }

    @Test
    fun `category 8 waw al jamaa missing alif`() {
        val results = checkDictation("لَعِبُوا", "لعبو")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.WAW_AL_JAMAA, results[0].category)
    }

    @Test
    fun `category 9 similar sounding letters`() {
        val results = checkDictation("صَعْبًا", "سعبا")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.SIMILAR_SOUNDS, results[0].category)
    }

    @Test
    fun `category 10 missing word`() {
        val results = checkDictation("سَأَلَ المُعَلِّمُ سُؤَالًا", "سأل سؤالًا")
        assertEquals(3, results.size)
        assertFalse(results[1].isCorrect)
        assertEquals(DictationCategory.MISSING_WORD, results[1].category)
    }

    @Test
    fun `category 11 other spelling difference`() {
        val results = checkDictation("القَرْيَةِ", "المدينة")
        assertFalse(results[0].isCorrect)
        assertEquals(DictationCategory.OTHER, results[0].category)
        assertTrue(results[0].expectedHighlights.any { it.isHighlighted })
    }
}
