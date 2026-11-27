package com.example.domain.dictation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.TextProgressEntity
import com.example.data.seed.SeedRepository
import com.example.domain.model.MasteryConfig
import com.example.domain.practice.PracticeGoalLogic
import com.example.ui.parent.ParentViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InLessonDictationTargetsTest {

    private val stories by lazy {
        SeedRepository(ApplicationProvider.getApplicationContext<Context>()).getAllTexts()
    }

    @Test
    fun `in-lesson dictation words come from the sentences the child just read`() {
        var checkedRounds = 0
        stories.forEach { story ->
            PracticeGoalLogic.splitStoryIntoRounds(story).forEach { round ->
                val targets = StagedDictationEngine.selectTargetWordsForRound(
                    story = story,
                    roundIndex = round.roundIndex,
                    targetCount = MasteryConfig.DICTATION_TARGETS_PER_ROUND
                )
                val roundRange = round.sentenceStartIndex until round.sentenceStartIndex + round.sentences.size
                val roundHasCandidates = roundRange.any { idx ->
                    StagedDictationEngine.selectTargetWordsForSentence(story.sentences[idx].text, idx, 2).isNotEmpty()
                }
                if (roundHasCandidates) {
                    assertTrue("${story.id} round ${round.roundIndex}: no targets", targets.isNotEmpty())
                    assertTrue(
                        "${story.id} round ${round.roundIndex}: first target must come from the round",
                        targets.first().sentenceIndex in roundRange
                    )
                }
                targets.forEach { t ->
                    // sentenceIndex points into story.sentences (not dictationSentences)
                    assertTrue(t.sentenceIndex in story.sentences.indices)
                    val words = com.example.domain.reading.ArabicTextUtils.tokenizeRawWords(story.sentences[t.sentenceIndex].text)
                    assertEquals(t.rawWord, words[t.wordIndex])
                }
                assertEquals(targets.size, targets.distinctBy { it.cleanWord }.size)
                checkedRounds++
            }
        }
        assertTrue(checkedRounds > 30)
    }

    @Test
    fun `round targets are spread over different sentences when possible`() {
        val story = stories.first { s ->
            val round = PracticeGoalLogic.splitStoryIntoRounds(s).first()
            round.sentences.indices.count { i ->
                StagedDictationEngine.selectTargetWordsForSentence(round.sentences[i].text, i, 2).isNotEmpty()
            } >= 2
        }
        val targets = StagedDictationEngine.selectTargetWordsForRound(story, 0, 2)
        assertEquals(2, targets.map { it.sentenceIndex }.distinct().size)
    }

    @Test
    fun `parent dictation level counts passed stories and advanced modes`() {
        assertFalse(ParentViewModel.hasPracticedDictation(null))
        assertFalse(ParentViewModel.hasPracticedDictation(TextProgressEntity(textId = "a")))
        assertTrue(ParentViewModel.hasPracticedDictation(TextProgressEntity(textId = "a", passedReading = true)))
        assertTrue(ParentViewModel.hasPracticedDictation(TextProgressEntity(textId = "a", passedDictationModesCsv = "AUDIO")))
    }
}
