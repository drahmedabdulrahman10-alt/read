package com.example.data.content

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BundledContentTest {

    @Test
    fun `valid manifest parses sentence audio, dictation audio, and cover paths`() {
        val json = """
            {
              "version": 1,
              "texts": {
                "level1_goal": {
                  "sentences": {
                    "0": "s0.wav",
                    "1": "s1.wav"
                  },
                  "dictation": {
                    "0": "d0.wav",
                    "2": "d2.wav"
                  },
                  "cover": "cover.png"
                },
                "level2_engineer": {
                  "sentences": {
                    "0": "content/level2_engineer/s0.wav"
                  },
                  "dictation": {},
                  "cover": "cover.webp"
                }
              }
            }
        """.trimIndent()

        val parsed = BundledContent.parseManifest(json)
        assertEquals(2, parsed.size)

        val goal = parsed["level1_goal"]!!
        assertEquals("s0.wav", goal.sentences[0])
        assertEquals("s1.wav", goal.sentences[1])
        assertNull(goal.sentences[2])
        assertEquals("d0.wav", goal.dictation[0])
        assertNull(goal.dictation[1])
        assertEquals("d2.wav", goal.dictation[2])
        assertEquals("cover.png", goal.cover)

        val eng = parsed["level2_engineer"]!!
        assertEquals("content/level2_engineer/s0.wav", eng.sentences[0])
        assertEquals("cover.webp", eng.cover)

        val bundled = BundledContent(json)
        assertEquals("content/level1_goal/s0.wav", bundled.sentenceAudio("level1_goal", 0))
        assertEquals("content/level1_goal/s1.wav", bundled.sentenceAudio("level1_goal", 1))
        assertNull(bundled.sentenceAudio("level1_goal", 2))
        assertEquals("content/level1_goal/d0.wav", bundled.dictationAudio("level1_goal", 0))
        assertNull(bundled.dictationAudio("level1_goal", 1))
        assertEquals("content/level1_goal/d2.wav", bundled.dictationAudio("level1_goal", 2))
        assertEquals("content/level1_goal/cover.png", bundled.cover("level1_goal"))
        assertEquals("file:///android_asset/content/level1_goal/cover.png", bundled.coverUri("level1_goal"))
        assertEquals("content/level2_engineer/s0.wav", bundled.sentenceAudio("level2_engineer", 0))
        assertEquals("content/level2_engineer/cover.webp", bundled.cover("level2_engineer"))
        assertNull(bundled.sentenceAudio("unknown_story", 0))
        assertNull(bundled.cover("unknown_story"))
    }

    @Test
    fun `shipped manifest resolves bundled narration and covers, unknown ids stay null`() {
        // The APK now ships real content (AI Studio narration + covers). Missing/empty
        // manifests are covered by the malformed-input test below.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bundled = BundledContent(context)

        assertEquals("content/level1_goal/s0.m4a", bundled.sentenceAudio("level1_goal", 0))
        assertEquals("content/level1_goal/d0.m4a", bundled.dictationAudio("level1_goal", 0))
        assertEquals("content/level3_desert/cover.webp", bundled.cover("level3_desert"))
        assertEquals("content/level1_cycling/s0.m4a", bundled.sentenceAudio("level1_cycling", 0))
        assertEquals("content/level1_cycling/d0.m4a", bundled.dictationAudio("level1_cycling", 0))
        assertEquals("content/level1_cycling/cover.webp", bundled.cover("level1_cycling"))
        assertEquals("content/level2_robot/s0.m4a", bundled.sentenceAudio("level2_robot", 0))
        assertEquals("content/level2_robot/d0.m4a", bundled.dictationAudio("level2_robot", 0))
        assertEquals("content/level2_robot/cover.webp", bundled.cover("level2_robot"))
        assertEquals("content/level3_valley/s0.m4a", bundled.sentenceAudio("level3_valley", 0))
        assertEquals("content/level3_valley/d0.m4a", bundled.dictationAudio("level3_valley", 0))
        assertEquals("content/level3_valley/cover.webp", bundled.cover("level3_valley"))
        assertNull(bundled.sentenceAudio("level1_goal", 99))
        assertNull(bundled.sentenceAudio("unknown_story", 0))
        assertNull(bundled.cover("unknown_story"))
    }

    @Test
    fun `malformed manifests return empty content without crashing`() {
        val malformedInputs = listOf(
            "",
            "   ",
            "{not valid json",
            "[1, 2, 3]",
            "null",
            """{"version": 1, "texts": "oops"}""",
            """{"version": 1, "texts": {"level1_goal": null}}""",
            """{"version": 1, "texts": {"level1_goal": {"sentences": 123}}}""",
            """{"version": 1, "texts": {"level1_goal": {"sentences": {"-1": "s.wav", "abc": "s2.wav", "0": "  "}, "cover": ""}}}"""
        )

        for (bad in malformedInputs) {
            val parsed = BundledContent.parseManifest(bad)
            assertTrue("Expected empty map for input: $bad", parsed.isEmpty())
        }
    }
}
