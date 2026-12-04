package com.example.ui.reading

import org.junit.Assert.assertEquals
import org.junit.Test

class ArabicCountsTest {
    @Test
    fun `arabic sentence count uses correct forms`() {
        assertEquals("بدون جمل", arabicSentenceCount(0))
        assertEquals("جملة واحدة", arabicSentenceCount(1))
        assertEquals("جملتان", arabicSentenceCount(2))
        assertEquals("3 جمل", arabicSentenceCount(3))
        assertEquals("10 جمل", arabicSentenceCount(10))
        assertEquals("11 جملة", arabicSentenceCount(11))
    }
}
