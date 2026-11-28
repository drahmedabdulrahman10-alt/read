package com.example.ui.dictation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArabicKeyboardLayoutTest {
    @Test
    fun `rows contain every letter and accent exactly once`() {
        val rows = arabicKeyboardRows()
        assertTrue(rows.all { it.size in 1..8 })
        val keys = rows.flatten()
        val required = "ابتثجحخدذرزسشصضطظعغفقكلمنهويءأإآؤئةى".map { it.toString() }
        assertEquals(36, required.size)
        required.forEach { key -> assertEquals(key, 1, keys.count { it == key }) }
        assertEquals(required.toSet() + "لا", keys.toSet())
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `standard keyboard order survives row splitting on narrow screens`() {
        val expected = "ض ص ث ق ف غ ع ه خ ح ج د ش س ي ب ل ا ت ن م ك ط ئ ء ؤ ر لا ى ة و ز ظ ذ أ إ آ".split(" ")
        for (limit in 1..8) {
            val rows = arabicKeyboardRows(limit)
            assertTrue(rows.all { it.size <= limit })
            assertEquals(expected, rows.flatten())
        }
    }
}
