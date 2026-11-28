package com.example.data.speech

import android.media.AudioRecord
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WavRecorderInitializationTest {
    @Test
    fun `uninitialized recorder is released without starting`() {
        var released = false
        val started = startInitializedRecorder(
            AudioRecord.STATE_UNINITIALIZED,
            start = { error("must not start an uninitialized recorder") },
            release = { released = true }
        )
        assertFalse(started)
        assertTrue(released)
    }

    @Test
    fun `initialized recorder starts without being released`() {
        var started = false
        assertTrue(startInitializedRecorder(
            AudioRecord.STATE_INITIALIZED,
            start = { started = true },
            release = { error("must keep the recording open") }
        ))
        assertTrue(started)
    }

    @Test
    fun `start failure releases recorder and returns false`() {
        var released = false
        assertFalse(startInitializedRecorder(
            AudioRecord.STATE_INITIALIZED,
            start = { throw IllegalStateException("microphone unavailable") },
            release = { released = true }
        ))
        assertTrue(released)
    }
}
