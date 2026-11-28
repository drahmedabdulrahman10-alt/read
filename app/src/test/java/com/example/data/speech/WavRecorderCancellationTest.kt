package com.example.data.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WavRecorderCancellationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `cancel keeps the file until pending IO finishes then deletes it`() = runBlocking {
        withTimeout(10_000) {
            val recorder = WavRecorder(ApplicationProvider.getApplicationContext<Context>())
            val file = tempFolder.newFile("pending.wav")
            val writing = CompletableDeferred<Unit>()
            val finishWriting = CompletableDeferred<Unit>()
            val job = launch(Dispatchers.IO) {
                // Model an in-flight blocking write that cannot stop immediately on cancellation.
                withContext(NonCancellable) {
                    file.outputStream().use { output ->
                        output.write(ByteArray(44))
                        writing.complete(Unit)
                        finishWriting.await()
                        output.write(byteArrayOf(1, 2))
                    }
                }
            }
            writing.await()
            WavRecorder::class.java.getDeclaredField("recordingJob").apply {
                isAccessible = true
                set(recorder, job)
            }
            WavRecorder::class.java.getDeclaredField("outputFile").apply {
                isAccessible = true
                set(recorder, file)
            }
            try {
                recorder.cancelRecording()
                assertTrue(job.isCancelled)
                assertTrue("file must survive until its writer closes", file.exists())
            } finally {
                finishWriting.complete(Unit)
                job.join()
            }
            assertFalse("cancelled output must be removed after IO ends", file.exists())
        }
    }
}
