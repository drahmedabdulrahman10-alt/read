package com.example.data.content

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.seed.SeedRepository
import com.example.domain.model.StoryText
import com.example.domain.reading.ArabicTextUtils
import com.example.domain.reading.tokenizeSentenceForHumanGrading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun `parses optional words and dictationWords timings and returns null when absent or invalid`() {
        val json = """
            {
              "version": 1,
              "texts": {
                "level1_goal": {
                  "sentences": {
                    "0": "s0.m4a",
                    "1": "s1.m4a"
                  },
                  "words": {
                    "0": [[120, 460], [480, 890], [920, 1210], [1240, 1780]],
                    "2": [[100, 400]],
                    "bad_non_monotonic": [[300, 500], [200, 600]],
                    "3": [[500, 500]]
                  },
                  "dictation": {
                    "0": "d0.m4a"
                  },
                  "dictationWords": {
                    "0": [[80, 420], [450, 910]]
                  },
                  "cover": "cover.webp"
                },
                "level1_cycling": {
                  "sentences": {
                    "0": "s0.m4a"
                  }
                }
              }
            }
        """.trimIndent()

        val bundled = BundledContent(json)

        assertEquals(120L to 460L, bundled.wordSegment("level1_goal", 0, 0))
        assertEquals(1240L to 1780L, bundled.wordSegment("level1_goal", 0, 3))
        assertNull(bundled.wordSegment("level1_goal", 0, 4))
        assertNull(bundled.wordSegment("level1_goal", 1, 0))
        assertNull(bundled.wordSegment("level1_goal", 3, 0))
        assertNull(bundled.wordSegment("level1_cycling", 0, 0))
        assertNull(bundled.wordSegment("unknown", 0, 0))

        val clip = bundled.wordClip("level1_goal", sentenceIndex = 0, wordIndex = 1)
        assertNotNull(clip)
        assertEquals("content/level1_goal/s0.m4a", clip!!.assetPath)
        assertEquals(480L, clip.startMs)
        assertEquals(890L, clip.endMs)

        // Sentence 2 has word timings in JSON, but no sentence audio entry -> wordClip resolves null
        assertEquals(100L to 400L, bundled.wordSegment("level1_goal", 2, 0))
        assertNull(bundled.wordClip("level1_goal", sentenceIndex = 2, wordIndex = 0))

        // Dictation word timings
        assertEquals(450L to 910L, bundled.dictationWordSegment("level1_goal", 0, 1))
        val dictClip = bundled.wordClip("level1_goal", sentenceIndex = 0, wordIndex = 1, isDictation = true)
        assertNotNull(dictClip)
        assertEquals("content/level1_goal/d0.m4a", dictClip!!.assetPath)
        assertEquals(450L, dictClip.startMs)
        assertEquals(910L, dictClip.endMs)
    }

    @Test
    fun `manifest consistency check verifies word timing counts and monotonic bounds against app tokenizer`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storiesById = SeedRepository(context).getAllTexts().associateBy { it.id }
        assertTrue("Expected seed stories to load", storiesById.isNotEmpty())

        // 1. Confirm all curriculum sentences produce identical token counts across reading/dictation UI tokenizers
        for (story in storiesById.values) {
            for (sentence in story.sentences) {
                val chipCount = ArabicTextUtils.tokenizeSentenceChips(sentence.text).size
                val rawCount = ArabicTextUtils.tokenizeRawWords(sentence.text).size
                val humanCount = tokenizeSentenceForHumanGrading(sentence.text).size
                assertEquals("Tokenizer mismatch in ${story.id}/${sentence.id}", chipCount, rawCount)
                assertEquals("Human tokenizer mismatch in ${story.id}/${sentence.id}", chipCount, humanCount)
            }
        }

        // 2. Validate shipped assets/content/manifest.json (stories without timings pass; any present timings must match)
        val shippedRawJson = context.assets.open(BundledContent.MANIFEST_PATH)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val shippedParsed = BundledContent.parseManifest(shippedRawJson)
        assertManifestWordTimingsConsistent(shippedParsed, storiesById)

        // 2b. Every bundled narration clip ships per-word timings (narrator voice on word tap + karaoke)
        for ((storyId, assets) in shippedParsed) {
            for (sentenceIdx in assets.sentences.keys) {
                assertTrue(
                    "$storyId sentence $sentenceIdx has audio but no word timings",
                    assets.words.containsKey(sentenceIdx)
                )
            }
            for (dictIdx in assets.dictation.keys) {
                assertTrue(
                    "$storyId dictation $dictIdx has audio but no word timings",
                    assets.dictationWords.containsKey(dictIdx)
                )
            }
        }

        // 3. Also verify validator enforces exact token counts & monotonicity when timings ARE present
        val goal = storiesById.getValue("level1_goal")
        val s0Count = ArabicTextUtils.tokenizeSentenceChips(goal.sentences[0].text).size
        val s0PairsJson = (0 until s0Count).joinToString(", ") { i ->
            "[${i * 300 + 50}, ${(i + 1) * 300}]"
        }
        val populatedManifestJson = """
            {
              "version": 1,
              "texts": {
                "level1_goal": {
                  "sentences": { "0": "s0.m4a" },
                  "words": { "0": [$s0PairsJson] }
                },
                "level1_cycling": {
                  "sentences": { "0": "s0.m4a" }
                }
              }
            }
        """.trimIndent()
        assertManifestWordTimingsConsistent(
            BundledContent.parseManifest(populatedManifestJson),
            storiesById
        )
    }

    private fun assertManifestWordTimingsConsistent(
        manifestEntries: Map<String, BundledTextAssets>,
        storiesById: Map<String, StoryText>
    ) {
        for ((storyId, assets) in manifestEntries) {
            val story = storiesById[storyId]
            if (assets.words.isNotEmpty()) {
                assertNotNull("Story '$storyId' in manifest.json not found in seed_texts.json", story)
                for ((sentenceIdx, timings) in assets.words) {
                    assertTrue(
                        "Sentence index $sentenceIdx out of bounds for $storyId",
                        sentenceIdx in story!!.sentences.indices
                    )
                    val expectedTokens = ArabicTextUtils.tokenizeSentenceChips(story.sentences[sentenceIdx].text)
                    assertEquals(
                        "Word timing count mismatch for $storyId sentence[$sentenceIdx]",
                        expectedTokens.size,
                        timings.size
                    )
                    assertMonotonicStartBeforeEnd("$storyId sentence[$sentenceIdx]", timings)
                }
            }
            if (assets.dictationWords.isNotEmpty()) {
                assertNotNull("Story '$storyId' in manifest.json not found in seed_texts.json", story)
                for ((dictIdx, timings) in assets.dictationWords) {
                    assertTrue(
                        "Dictation index $dictIdx out of bounds for $storyId",
                        dictIdx in story!!.dictationSentences.indices
                    )
                    val expectedTokens = ArabicTextUtils.tokenizeSentenceChips(story.dictationSentences[dictIdx].text)
                    assertEquals(
                        "Dictation word timing count mismatch for $storyId dictation[$dictIdx]",
                        expectedTokens.size,
                        timings.size
                    )
                    assertMonotonicStartBeforeEnd("$storyId dictation[$dictIdx]", timings)
                }
            }
        }
    }

    private fun assertMonotonicStartBeforeEnd(label: String, timings: List<Pair<Long, Long>>) {
        var prevStart = -1L
        var prevEnd = -1L
        timings.forEachIndexed { wIdx, (startMs, endMs) ->
            assertTrue("$label word[$wIdx] startMs ($startMs) must be >= 0", startMs >= 0L)
            assertTrue("$label word[$wIdx] expected start < end, got [$startMs, $endMs]", startMs < endMs)
            assertTrue(
                "$label word[$wIdx] non-monotonic start ($startMs < $prevStart)",
                startMs >= prevStart
            )
            assertTrue(
                "$label word[$wIdx] non-monotonic end ($endMs < $prevEnd)",
                endMs >= prevEnd
            )
            prevStart = startMs
            prevEnd = endMs
        }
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
