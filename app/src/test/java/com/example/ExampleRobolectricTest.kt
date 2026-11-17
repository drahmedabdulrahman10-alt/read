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
    fun `seed repository loads 3 reviewed and 3 unreviewed texts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SeedRepository(context)
        val all = repo.getAllTexts()
        assertEquals(6, all.size)
        assertEquals(3, all.count { it.reviewed })
        assertEquals(3, all.count { !it.reviewed })
        assertTrue(all.all { it.questions.size == 2 && it.language == "ar" && it.direction == "rtl" })
    }
}
