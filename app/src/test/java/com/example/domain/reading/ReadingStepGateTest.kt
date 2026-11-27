package com.example.domain.reading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingStepGateTest {

    @Test
    fun `canChildSelectStep blocks forward steps beyond maxReached`() {
        assertFalse(canChildSelectStep(targetStepIndex = 1, maxReachedStepIndex = 0))
        assertFalse(canChildSelectStep(targetStepIndex = 4, maxReachedStepIndex = 0))
        assertFalse(canChildSelectStep(targetStepIndex = 4, maxReachedStepIndex = 3))
    }

    @Test
    fun `canChildSelectStep allows current step`() {
        assertTrue(canChildSelectStep(targetStepIndex = 0, maxReachedStepIndex = 0))
        assertTrue(canChildSelectStep(targetStepIndex = 2, maxReachedStepIndex = 2))
        assertTrue(canChildSelectStep(targetStepIndex = 4, maxReachedStepIndex = 4))
    }

    @Test
    fun `canChildSelectStep allows going back to any earlier step including skipped CORRECT`() {
        // When READ -> DICTATION skips CORRECT (index 2), maxReached is 3; indices 0, 1, 2 are all allowed
        assertTrue(canChildSelectStep(targetStepIndex = 0, maxReachedStepIndex = 3))
        assertTrue(canChildSelectStep(targetStepIndex = 1, maxReachedStepIndex = 3))
        assertTrue(canChildSelectStep(targetStepIndex = 2, maxReachedStepIndex = 3))
    }

    @Test
    fun `isRoundCompletable returns false when sentence attempts are missing`() {
        assertFalse(
            isRoundCompletable(
                roundSentenceIds = listOf("s0", "s1", "s2"),
                attemptedSentenceIds = setOf("s0", "s1"),
                hasDictationTargets = true,
                isDictationFinished = true,
                parentSkipped = false
            )
        )
        assertFalse(
            isRoundCompletable(
                roundSentenceIds = listOf("s0"),
                attemptedSentenceIds = emptySet(),
                hasDictationTargets = false,
                isDictationFinished = true,
                parentSkipped = false
            )
        )
        assertFalse(
            isRoundCompletable(
                roundSentenceIds = emptyList(),
                attemptedSentenceIds = emptySet(),
                hasDictationTargets = false,
                isDictationFinished = true,
                parentSkipped = false
            )
        )
    }

    @Test
    fun `isRoundCompletable returns false when dictation has targets and is unfinished`() {
        assertFalse(
            isRoundCompletable(
                roundSentenceIds = listOf("s0", "s1"),
                attemptedSentenceIds = setOf("s0", "s1"),
                hasDictationTargets = true,
                isDictationFinished = false,
                parentSkipped = false
            )
        )
    }

    @Test
    fun `isRoundCompletable returns true when all sentences attempted and dictation finished or empty`() {
        assertTrue(
            isRoundCompletable(
                roundSentenceIds = listOf("s0", "s1"),
                attemptedSentenceIds = setOf("s0", "s1"),
                hasDictationTargets = true,
                isDictationFinished = true,
                parentSkipped = false
            )
        )
        assertTrue(
            isRoundCompletable(
                roundSentenceIds = listOf("s0", "s1"),
                attemptedSentenceIds = setOf("s0", "s1"),
                hasDictationTargets = false,
                isDictationFinished = false,
                parentSkipped = false
            )
        )
    }

    @Test
    fun `isRoundCompletable returns true when round was parentSkipped regardless of attempts or dictation`() {
        assertTrue(
            isRoundCompletable(
                roundSentenceIds = listOf("s0", "s1", "s2"),
                attemptedSentenceIds = emptySet(),
                hasDictationTargets = true,
                isDictationFinished = false,
                parentSkipped = true
            )
        )
    }

    @Test
    fun `findNextUnattemptedSentenceIndex wraps to earlier unattempted sentences before completing READ`() {
        val ids = listOf("s0", "s1", "s2")
        assertEquals(1, findNextUnattemptedSentenceIndex(ids, setOf("s0"), currentSentenceIdx = 0))
        // Child jumped to s2 first -> wraps back to s0 instead of exiting READ prematurely
        assertEquals(0, findNextUnattemptedSentenceIndex(ids, setOf("s2"), currentSentenceIdx = 2))
        assertNull(findNextUnattemptedSentenceIndex(ids, setOf("s0", "s1", "s2"), currentSentenceIdx = 2))
    }

    @Test
    fun `PinLockoutTracker locks for 30 seconds after 5 wrong attempts using injectable clock`() {
        var nowMs = 1_000L
        val tracker = PinLockoutTracker(clockMs = { nowMs })

        assertFalse(tracker.isLockedOut())
        assertEquals(0, tracker.remainingLockoutSeconds())

        // Attempts 1..4: wrong, not yet locked out
        for (attempt in 1..4) {
            val outcome = tracker.recordWrongAttempt()
            assertFalse("Attempt $attempt should not lock out yet", outcome.isLockedOut)
            assertEquals(attempt, outcome.failedAttempts)
            assertEquals(0, outcome.remainingSeconds)
            assertFalse(tracker.isLockedOut())
        }

        // 5th wrong attempt triggers 30s lockout
        val fifth = tracker.recordWrongAttempt()
        assertTrue(fifth.isLockedOut)
        assertEquals(5, fifth.failedAttempts)
        assertEquals(30, fifth.remainingSeconds)
        assertTrue(tracker.isLockedOut())
        assertEquals(30, tracker.remainingLockoutSeconds())

        // Extra attempt during lockout keeps original 30s deadline without extending it
        nowMs = 11_500L
        val duringLockout = tracker.recordWrongAttempt()
        assertTrue(duringLockout.isLockedOut)
        assertEquals(5, duringLockout.failedAttempts)
        assertEquals(20, duringLockout.remainingSeconds)

        // 29.999 seconds after lockout -> still locked, 1 second remaining
        nowMs = 30_999L
        assertTrue(tracker.isLockedOut())
        assertEquals(1, tracker.remainingLockoutSeconds())

        // Exactly 30.000 seconds after lockout -> unlocked!
        nowMs = 31_000L
        assertFalse(tracker.isLockedOut())
        assertEquals(0, tracker.remainingLockoutSeconds())

        // A wrong attempt after lockout expiry starts a fresh 5-attempt window (not instant re-lock)
        val afterExpiry = tracker.recordWrongAttempt()
        assertFalse(afterExpiry.isLockedOut)
        assertEquals(1, afterExpiry.failedAttempts)

        // Correct PIN resets failed attempts to 0
        tracker.recordSuccess()
        assertEquals(0, tracker.failedAttempts)
        assertFalse(tracker.isLockedOut())
    }
}
