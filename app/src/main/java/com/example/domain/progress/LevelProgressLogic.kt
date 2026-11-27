package com.example.domain.progress

import com.example.data.local.db.TextProgressEntity
import com.example.domain.model.MasteryConfig
import com.example.domain.model.StoryText

/**
 * Parent-controlled level settings (stored in DataStore):
 *  - [parentUnlockedUpToLevel]: levels 1..N are open even if the child has not earned them yet
 *    (e.g. after reinstalling the app, or for an older child);
 *  - [hiddenStoryIds]: stories the parent removed from the child's home screen.
 */
data class LevelControls(
    val parentUnlockedUpToLevel: Int = 1,
    val hiddenStoryIds: Set<String> = emptySet()
)

/** How a story became "done", seen from the parent area. */
enum class StoryCompletion {
    /** Not passed. */
    NOT_DONE,

    /** Passed only because a parent marked it ("عدّاها قبل كده"); the parent may undo it. */
    PARENT_MARKED,

    /** Passed by the child (AI / speech / human listener). Never switched off silently. */
    EARNED
}

object LevelProgressLogic {

    /**
     * Stories the child should see / that count for completing the level.
     * If (through bad data) every story of a level is hidden, the hidden list is ignored for that
     * level so the level can never become impossible to finish.
     */
    fun visibleStories(stories: List<StoryText>, hiddenStoryIds: Set<String>): List<StoryText> {
        if (hiddenStoryIds.isEmpty()) return stories
        val visible = stories.filter { it.id !in hiddenStoryIds }
        return visible.ifEmpty { stories }
    }

    /**
     * Levels the child may open: 1..parentUnlockedUpToLevel (parent choice) plus every level whose
     * previous level is open and has all of its *visible* stories passed (earned).
     */
    fun computeUnlockedLevels(
        allTexts: List<StoryText>,
        progressMap: Map<String, TextProgressEntity>,
        controls: LevelControls
    ): Set<Int> {
        val byLevel = allTexts.groupBy { it.level }
        val levels = byLevel.keys.sorted()
        if (levels.isEmpty()) return setOf(1)

        val unlocked = mutableSetOf(levels.first())
        levels.filterTo(unlocked) { it <= controls.parentUnlockedUpToLevel }

        for ((prevLevel, nextLevel) in levels.zipWithNext()) {
            val prevTexts = visibleStories(byLevel[prevLevel].orEmpty(), controls.hiddenStoryIds)
            if (prevLevel in unlocked &&
                prevTexts.isNotEmpty() &&
                prevTexts.all { progressMap[it.id]?.passedReading == true }
            ) {
                unlocked.add(nextLevel)
            }
        }
        return unlocked
    }

    /** A story can be hidden only if at least one other story of its level stays visible. */
    fun canHide(storyId: String, allTexts: List<StoryText>, hiddenStoryIds: Set<String>): Boolean {
        val story = allTexts.firstOrNull { it.id == storyId } ?: return false
        if (storyId in hiddenStoryIds) return true
        val stillVisible = allTexts.count { it.level == story.level && it.id !in hiddenStoryIds && it.id != storyId }
        return stillVisible >= 1
    }

    /** Evidence that the child really earned the pass (so a parent mark must never remove it). */
    fun hasChildEarnedEvidence(progress: TextProgressEntity): Boolean =
        progress.passedByHuman ||
            (progress.bestAccuracy >= MasteryConfig.PASS_ACCURACY_THRESHOLD &&
                progress.questionsAnswered >= MasteryConfig.REQUIRED_QUESTIONS_ANSWERED)

    fun completionState(progress: TextProgressEntity?): StoryCompletion = when {
        progress == null || !progress.passedReading -> StoryCompletion.NOT_DONE
        progress.passedByParent && !hasChildEarnedEvidence(progress) -> StoryCompletion.PARENT_MARKED
        else -> StoryCompletion.EARNED
    }

    /**
     * Settings merge used when importing a backup: level = max(local, imported) (never above the
     * highest real level), hidden ids = union restricted to real stories, and never leaving a
     * level with every story hidden (imported hides that would do so are dropped).
     */
    fun mergeControls(
        local: LevelControls,
        importedLevel: Int,
        importedHidden: Set<String>,
        allTexts: List<StoryText>
    ): LevelControls {
        val maxLevel = allTexts.maxOfOrNull { it.level } ?: Int.MAX_VALUE
        val level = maxOf(local.parentUnlockedUpToLevel, importedLevel).coerceIn(1, maxOf(1, maxLevel))
        val knownIds = allTexts.map { it.id }.toSet()
        val hidden = local.hiddenStoryIds.filterTo(mutableSetOf()) { it in knownIds }
        for (id in importedHidden) {
            if (id in knownIds && canHide(id, allTexts, hidden)) hidden.add(id)
        }
        return LevelControls(parentUnlockedUpToLevel = level, hiddenStoryIds = hidden)
    }
}
