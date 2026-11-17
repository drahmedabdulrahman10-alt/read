package com.example.domain.reading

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
}
