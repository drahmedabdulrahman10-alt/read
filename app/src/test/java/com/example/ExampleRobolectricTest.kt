package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.seed.SeedRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("قراءة وإملاء", appName)
    }

    @Test
    fun `seed repository loads 5 levels with 6 reviewed and 24 unreviewed texts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SeedRepository(context)
        val all = repo.getAllTexts()
        assertEquals(30, all.size)
        assertEquals(listOf(1, 2, 3, 4, 5), all.map { it.level }.distinct().sorted())
        for (level in 1..5) {
            assertEquals(6, repo.getTextsForLevel(level).size)
        }
        assertEquals(6, all.count { it.reviewed })
        assertEquals(24, all.count { !it.reviewed })
        assertTrue(all.all { it.questions.size == 2 && it.language == "ar" && it.direction == "rtl" })
    }
}
