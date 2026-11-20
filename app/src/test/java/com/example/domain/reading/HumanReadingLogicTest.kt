package com.example.domain.reading

import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.WordStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HumanReadingLogicTest {

    @Test
    fun `human-graded sentence with no flagged words marks every word CORRECT`() {
        val sentence = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        val results = buildHumanGradedWordResults(
            expectedSentence = sentence,
            flaggedPositions = emptySet()
        )

        assertEquals(4, results.size)
        assertEquals(listOf(0, 1, 2, 3), results.map { it.position })
        assertEquals(listOf("ذَهَبَ", "سَامِي", "إِلَى", "المَلْعَبِ"), results.map { it.expectedWord })
        assertTrue(results.all { it.status == WordStatus.CORRECT })
        assertTrue(results.all { it.heardWord == it.expectedWord })
        assertTrue(results.none { it.status.isFlaggedForPractice })
    }

    @Test
    fun `human-graded sentence marks listener-toggled words for practice and keeps others CORRECT`() {
        val sentence = "ذَهَبَ سَامِي إِلَى المَلْعَبِ مَعَ أَصْحَابِهِ."
        val results = buildHumanGradedWordResults(
            expectedSentence = sentence,
            flaggedPositions = setOf(1, 3)
        )

        assertEquals(6, results.size)
        assertEquals(WordStatus.CORRECT, results[0].status)
        assertEquals(WordStatus.WRONG, results[1].status)
        assertTrue(results[1].status.isFlaggedForPractice)
        assertNull(results[1].heardWord)
        assertEquals("سَامِي", results[1].expectedWord)
        assertEquals(WordStatus.CORRECT, results[2].status)
        assertEquals(WordStatus.WRONG, results[3].status)
        assertTrue(results[3].status.isFlaggedForPractice)
        assertNull(results[3].heardWord)
        assertEquals("المَلْعَبِ", results[3].expectedWord)
        assertEquals(WordStatus.CORRECT, results[4].status)
        assertEquals(WordStatus.CORRECT, results[5].status)
    }

    @Test
    fun `human-graded sentence enforces max 2 practice words cap and ignores out-of-range indices`() {
        val sentence = "ذَهَبَ سَامِي إِلَى المَلْعَبِ مَعَ أَصْحَابِهِ."
        val results = buildHumanGradedWordResults(
            expectedSentence = sentence,
            flaggedPositions = setOf(-1, 0, 2, 4, 5, 99)
        )

        val flagged = results.filter { it.status.isFlaggedForPractice }
        assertEquals(2, flagged.size)
        assertEquals(listOf(0, 2), flagged.map { it.position })
        assertEquals(4, results.count { it.status == WordStatus.CORRECT })
    }

    @Test
    fun `toggleHumanFlaggedPosition toggles on and off and caps at max 2 words`() {
        val r1 = toggleHumanFlaggedPosition(emptySet(), 0)
        assertEquals(setOf(0), r1.flaggedPositions)
        assertFalse(r1.hitMaxLimit)

        val r2 = toggleHumanFlaggedPosition(r1.flaggedPositions, 2)
        assertEquals(setOf(0, 2), r2.flaggedPositions)
        assertFalse(r2.hitMaxLimit)

        // 3rd distinct word is rejected cleanly without replacing existing selections
        val r3 = toggleHumanFlaggedPosition(r2.flaggedPositions, 3)
        assertEquals(setOf(0, 2), r3.flaggedPositions)
        assertTrue(r3.hitMaxLimit)

        // Tapping an already-selected word unselects it
        val r4 = toggleHumanFlaggedPosition(r3.flaggedPositions, 0)
        assertEquals(setOf(2), r4.flaggedPositions)
        assertFalse(r4.hitMaxLimit)

        // Now another word can be selected
        val r5 = toggleHumanFlaggedPosition(r4.flaggedPositions, 3)
        assertEquals(setOf(2, 3), r5.flaggedPositions)
        assertFalse(r5.hitMaxLimit)
    }

    @Test
    fun `resolveInitialReadingListenerMode respects defaults remembers last choice and preselects HUMAN when mic or recognition unavailable`() {
        // Default ASK_EVERY_TIME with mic+recognition and no last choice -> preselect APP, show chooser
        val askFresh = resolveInitialReadingListenerMode(
            defaultPreference = ReadingListenerDefaultPreference.ASK_EVERY_TIME,
            lastChoice = null,
            hasMicPermission = true,
            isRecognitionAvailable = true
        )
        assertEquals(ReadingListenerMode.APP, askFresh.selectedMode)
        assertTrue(askFresh.showChooser)
        assertFalse(askFresh.preselectedHumanBecauseMicUnavailable)

        // ASK_EVERY_TIME remembers lastChoice = HUMAN
        val askRememberHuman = resolveInitialReadingListenerMode(
            defaultPreference = ReadingListenerDefaultPreference.ASK_EVERY_TIME,
            lastChoice = ReadingListenerMode.HUMAN,
            hasMicPermission = true,
            isRecognitionAvailable = true
        )
        assertEquals(ReadingListenerMode.HUMAN, askRememberHuman.selectedMode)
        assertTrue(askRememberHuman.showChooser)
        assertFalse(askRememberHuman.preselectedHumanBecauseMicUnavailable)

        // No microphone permission -> preselect HUMAN even if lastChoice was APP
        val noMic = resolveInitialReadingListenerMode(
            defaultPreference = ReadingListenerDefaultPreference.ASK_EVERY_TIME,
            lastChoice = ReadingListenerMode.APP,
            hasMicPermission = false,
            isRecognitionAvailable = true
        )
        assertEquals(ReadingListenerMode.HUMAN, noMic.selectedMode)
        assertTrue(noMic.showChooser)
        assertTrue(noMic.preselectedHumanBecauseMicUnavailable)

        // Recognition unavailable -> preselect HUMAN even if parent default was APP
        val noRecog = resolveInitialReadingListenerMode(
            defaultPreference = ReadingListenerDefaultPreference.APP,
            lastChoice = ReadingListenerMode.APP,
            hasMicPermission = true,
            isRecognitionAvailable = false
        )
        assertEquals(ReadingListenerMode.HUMAN, noRecog.selectedMode)
        assertTrue(noRecog.showChooser)
        assertTrue(noRecog.preselectedHumanBecauseMicUnavailable)

        // Explicit parent defaults when mic & recognition are available
        val defaultHuman = resolveInitialReadingListenerMode(
            defaultPreference = ReadingListenerDefaultPreference.HUMAN,
            lastChoice = ReadingListenerMode.APP,
            hasMicPermission = true,
            isRecognitionAvailable = true
        )
        assertEquals(ReadingListenerMode.HUMAN, defaultHuman.selectedMode)
        assertFalse(defaultHuman.showChooser)

        val defaultApp = resolveInitialReadingListenerMode(
            defaultPreference = ReadingListenerDefaultPreference.APP,
            lastChoice = ReadingListenerMode.HUMAN,
            hasMicPermission = true,
            isRecognitionAvailable = true
        )
        assertEquals(ReadingListenerMode.APP, defaultApp.selectedMode)
        assertFalse(defaultApp.showChooser)
    }
}
