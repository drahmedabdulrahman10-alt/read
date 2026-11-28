package com.example.domain.warmup

import com.example.data.local.db.TextProgressEntity
import com.example.data.local.db.WordBankEntity
import com.example.data.speech.WordAudioContext
import com.example.domain.dictation.DictationTargetWord
import com.example.domain.dictation.StagedDictationEngine
import com.example.domain.model.StoryText
import com.example.domain.practice.PracticeGoalLogic
import com.example.domain.progress.LevelProgressLogic

data class NextStoryRoundTarget(
    val story: StoryText,
    val roundIndex: Int
)

data class WarmupWordItem(
    val target: DictationTargetWord,
    val audioContext: WordAudioContext?,
    val fromWordBank: Boolean
)

object WarmupLogic {
    const val DEFAULT_WARMUP_WORDS = 3
    const val WARMUP_DURATION_SECONDS = 60

    /**
     * Finds the next unfinished round of the next unfinished visible story (ordered by level asc,
     * preferring unlocked levels first). Falls back to round 0 of the first visible story when
     * all stories have already been completed.
     */
    fun findNextUnfinishedStoryRound(
        allStories: List<StoryText>,
        progressMap: Map<String, TextProgressEntity>,
        hiddenStoryIds: Set<String> = emptySet(),
        unlockedLevels: Set<Int>? = null
    ): NextStoryRoundTarget? {
        if (allStories.isEmpty()) return null

        val visibleStories = allStories
            .groupBy { it.level }
            .toSortedMap()
            .values
            .flatMap { levelStories -> LevelProgressLogic.visibleStories(levelStories, hiddenStoryIds) }

        if (visibleStories.isEmpty()) return null

        fun unfinishedRoundOrNull(story: StoryText): Int? {
            val progress = progressMap[story.id]
            if (progress?.passedReading == true) return null
            val rounds = PracticeGoalLogic.splitStoryIntoRounds(story)
            if (rounds.isEmpty()) return 0
            val completed = progress?.completedRoundsCsv.orEmpty()
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
            val nextRound = rounds.firstOrNull { it.roundIndex !in completed } ?: return null
            return nextRound.roundIndex
        }

        if (unlockedLevels != null) {
            for (story in visibleStories) {
                if (story.level in unlockedLevels) {
                    val roundIdx = unfinishedRoundOrNull(story)
                    if (roundIdx != null) {
                        return NextStoryRoundTarget(story = story, roundIndex = roundIdx)
                    }
                }
            }
        }

        for (story in visibleStories) {
            val roundIdx = unfinishedRoundOrNull(story)
            if (roundIdx != null) {
                return NextStoryRoundTarget(story = story, roundIndex = roundIdx)
            }
        }

        return NextStoryRoundTarget(story = visibleStories.first(), roundIndex = 0)
    }

    /**
     * Selects up to [maxWords] (default 3) distinct words for the 60-second warm-up:
     * 1. From [wordBank] first, ordered by highest `wrongCount` then most recent `lastSeenTimestamp`.
     * 2. If fewer than [maxWords], fills remaining slots with target words from [nextStory]'s
     *    sentences via [StagedDictationEngine.selectTargetWordsForSentence], attaching
     *    [WordAudioContext] when a word comes from [nextStory].
     */
    fun selectWarmupWords(
        wordBank: List<WordBankEntity>,
        nextStory: StoryText?,
        maxWords: Int = DEFAULT_WARMUP_WORDS
    ): List<WarmupWordItem> {
        val limit = maxWords.coerceAtLeast(0)
        if (limit == 0) return emptyList()

        val picked = mutableListOf<WarmupWordItem>()
        val seenCleanWords = mutableSetOf<String>()

        val prioritizedBank = wordBank.sortedWith(
            compareByDescending<WordBankEntity> { it.wrongCount }
                .thenByDescending { it.lastSeenTimestamp }
        )

        for (entry in prioritizedBank) {
            if (picked.size >= limit) break
            val candidate = entry.correctForm.ifBlank { entry.word }.trim()
            if (candidate.isEmpty()) continue
            val target = StagedDictationEngine.selectTargetWordsForSentence(
                sentenceText = candidate,
                sentenceIndex = -1,
                maxTargets = 1
            ).firstOrNull() ?: continue
            if (!seenCleanWords.add(target.cleanWord)) continue
            picked.add(
                WarmupWordItem(
                    target = target,
                    audioContext = null,
                    fromWordBank = true
                )
            )
        }

        if (picked.size < limit && nextStory != null) {
            for ((sentenceIdx, sentence) in nextStory.sentences.withIndex()) {
                if (picked.size >= limit) break
                val storyTargets = StagedDictationEngine.selectTargetWordsForSentence(
                    sentenceText = sentence.text,
                    sentenceIndex = sentenceIdx
                )
                for (target in storyTargets) {
                    if (picked.size >= limit) break
                    if (!seenCleanWords.add(target.cleanWord)) continue
                    val context = WordAudioContext(
                        storyId = nextStory.id,
                        sentenceIndex = target.sentenceIndex,
                        wordIndex = target.wordIndex,
                        isDictation = false
                    )
                    picked.add(
                        WarmupWordItem(
                            target = target,
                            audioContext = context,
                            fromWordBank = false
                        )
                    )
                }
            }
        }

        return picked
    }
}
