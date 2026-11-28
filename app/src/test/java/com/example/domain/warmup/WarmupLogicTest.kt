package com.example.domain.warmup

import com.example.data.local.db.TextProgressEntity
import com.example.data.local.db.WordBankEntity
import com.example.domain.model.SentenceItem
import com.example.domain.model.StoryText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmupLogicTest {

    private fun sampleStory(
        id: String = "level1_goal",
        level: Int = 1,
        sentences: List<String> = listOf(
            "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
            "سَجَّلَ هَدَفًا جَمِيلًا.",
            "ذَهَبَتْ فَاطِمَةُ إِلَى المَدْرَسَةِ.",
            "هَذَا مُسْتَشْفًى كَبِيرٌ."
        )
    ): StoryText = StoryText(
        id = id,
        level = level,
        title = "قصة تجريبية",
        reviewed = true,
        sentences = sentences.mapIndexed { idx, s -> SentenceItem("s$idx", s) },
        questions = emptyList(),
        dictationSentences = emptyList()
    )

    @Test
    fun `selectWarmupWords prioritizes word bank by wrongCount and recency and caps at 3`() {
        val bank = listOf(
            WordBankEntity("كِتَاب", "كِتَاب", "القراءة", "مد", wrongCount = 1, lastSeenTimestamp = 100L),
            WordBankEntity("مَدْرَسَة", "مَدْرَسَة", "الإملاء", "تاء", wrongCount = 4, lastSeenTimestamp = 200L),
            WordBankEntity("سُؤَال", "سُؤَال", "الإملاء", "همزات", wrongCount = 2, lastSeenTimestamp = 500L),
            WordBankEntity("مُسْتَشْفَى", "مُسْتَشْفَى", "الإملاء", "ألف", wrongCount = 2, lastSeenTimestamp = 900L)
        )

        val selected = WarmupLogic.selectWarmupWords(wordBank = bank, nextStory = sampleStory())

        assertEquals(3, selected.size)
        assertEquals(listOf("مدرسة", "مستشفى", "سؤال"), selected.map { it.target.cleanWord })
        assertTrue(selected.all { it.fromWordBank })
        assertTrue(selected.all { it.audioContext == null })
    }

    @Test
    fun `selectWarmupWords fills remaining slots from next story without duplicates and attaches WordAudioContext`() {
        // "الملعب" appears in BOTH wordBank and sentence 0 of sampleStory -> must NOT duplicate!
        val bank = listOf(
            WordBankEntity("المَلْعَبِ", "المَلْعَبِ", "القراءة", "قراءة", wrongCount = 3, lastSeenTimestamp = 300L),
            WordBankEntity("الملعب", "الملعب", "الإملاء", "ال", wrongCount = 1, lastSeenTimestamp = 400L)
        )
        val story = sampleStory(id = "story_next")

        val selected = WarmupLogic.selectWarmupWords(wordBank = bank, nextStory = story)

        assertEquals(3, selected.size)
        assertEquals(3, selected.map { it.target.cleanWord }.distinct().size)

        // First comes from word bank
        assertEquals("الملعب", selected[0].target.cleanWord)
        assertTrue(selected[0].fromWordBank)
        assertNull(selected[0].audioContext)

        // Remaining 2 come from story with valid WordAudioContext
        for (storyItem in selected.drop(1)) {
            assertFalse(storyItem.fromWordBank)
            val ctx = storyItem.audioContext
            assertNotNull(ctx)
            assertEquals("story_next", ctx!!.storyId)
            assertTrue(ctx.sentenceIndex in story.sentences.indices)
            assertTrue(ctx.wordIndex >= 0)
            assertFalse(ctx.isDictation)
        }
    }

    @Test
    fun `selectWarmupWords fills all 3 words from next story when word bank is empty`() {
        val story = sampleStory(id = "level1_first")
        val selected = WarmupLogic.selectWarmupWords(wordBank = emptyList(), nextStory = story)

        assertEquals(3, selected.size)
        assertEquals(3, selected.map { it.target.cleanWord }.distinct().size)
        assertTrue(selected.all { !it.fromWordBank && it.audioContext?.storyId == "level1_first" })
    }

    @Test
    fun `findNextUnfinishedStoryRound picks next unfinished round of next unfinished visible story`() {
        val story1 = sampleStory(id = "s1", level = 1)
        val story2 = sampleStory(
            id = "s2",
            level = 1,
            sentences = (1..6).map { "ذَهَبَ سَامِي إِلَى المَلْعَبِ $it." }
        )
        val progress = mapOf(
            "s1" to TextProgressEntity(textId = "s1", passedReading = true, completedRoundsCsv = "0,1"),
            "s2" to TextProgressEntity(textId = "s2", passedReading = false, completedRoundsCsv = "0")
        )

        val next = WarmupLogic.findNextUnfinishedStoryRound(
            allStories = listOf(story1, story2),
            progressMap = progress,
            unlockedLevels = setOf(1)
        )

        assertNotNull(next)
        assertEquals("s2", next!!.story.id)
        assertEquals(1, next.roundIndex)
    }
}
