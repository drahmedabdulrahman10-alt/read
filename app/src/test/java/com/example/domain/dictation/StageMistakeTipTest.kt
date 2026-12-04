package com.example.domain.dictation

import com.example.domain.model.DictationCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class StageMistakeTipTest {

    @Test
    fun `wrong syllable order gets an ordering tip, not the letter rule`() {
        val tip = StagedDictationEngine.stageMistakeRuleAr(
            DictationStage.ARRANGE_TILES,
            DictationCategory.SIMILAR_SOUNDS
        )
        assertEquals(StagedDictationEngine.ARRANGE_TILES_TIP_AR, tip)
    }

    @Test
    fun `letter and typing stages keep the word's spelling rule`() {
        for (stage in listOf(DictationStage.CHOOSE_LETTER, DictationStage.TYPE_WORD)) {
            assertEquals(
                DictationCategory.HAMZAT.ruleAr,
                StagedDictationEngine.stageMistakeRuleAr(stage, DictationCategory.HAMZAT)
            )
        }
    }

    @Test
    fun `ordering mistakes are logged as OTHER so the parent report stays accurate`() {
        assertEquals(
            DictationCategory.OTHER,
            StagedDictationEngine.stageMistakeCategory(DictationStage.ARRANGE_TILES, DictationCategory.SIMILAR_SOUNDS)
        )
        assertEquals(
            DictationCategory.SIMILAR_SOUNDS,
            StagedDictationEngine.stageMistakeCategory(DictationStage.TYPE_WORD, DictationCategory.SIMILAR_SOUNDS)
        )
    }
}
