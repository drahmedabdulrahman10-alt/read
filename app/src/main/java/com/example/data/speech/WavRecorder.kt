package com.example.data.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Keeps the failure path testable without relying on native microphone initialization. */
internal fun startInitializedRecorder(state: Int, start: () -> Unit, release: () -> Unit): Boolean {
    if (state != AudioRecord.STATE_INITIALIZED) {
        runCatching { release() }
        return false
    }
    return try {
        start()
        true
    } catch (_: Exception) {
        runCatching { release() }
        false
    }
}

class WavRecorder(private val context: Context) {

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private var outputFile: File? = null
    @Volatile
    private var isRecording = false

    @SuppressLint("MissingPermission")
    fun startRecording(
        filePrefix: String = "attempt",
        onReady: () -> Unit = {},
        onRmsLevel: (Float) -> Unit = {}
    ): File? {
        stopInternal()

        val dir = File(context.filesDir, "recordings").apply { mkdirs() }
        val file = File(dir, "${filePrefix}_${System.currentTimeMillis()}.wav")

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 2
            )
        } catch (_: Exception) {
            return null
        }
        if (!startInitializedRecorder(recorder.state, recorder::startRecording, recorder::release)) {
            return null
        }
        audioRecord = recorder
        outputFile = file
        isRecording = true

        recordingJob = CoroutineScope(Dispatchers.IO).launch {
            var notifiedReady = false
            FileOutputStream(file).use { fos ->
                fos.write(ByteArray(44))
                val buffer = ByteArray(minBuffer)
                while (isActive && isRecording) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        if (!notifiedReady) {
                            notifiedReady = true
                            withContext(Dispatchers.Main) { onReady() }
                        }
                        fos.write(buffer, 0, read)
                        val level = computePcmRmsLevel(buffer, read)
                        withContext(Dispatchers.Main) { onRmsLevel(level) }
                    }
                }
                fos.flush()
            }
            if (isActive) patchWavHeader(file)
        }

        return file
    }

    private fun computePcmRmsLevel(buffer: ByteArray, bytesRead: Int): Float {
        val samples = bytesRead / 2
        if (samples <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < bytesRead) {
            val lo = buffer[i].toInt() and 0xFF
            val hi = buffer[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = kotlin.math.sqrt(sumSq / samples).toFloat()
        return (rms * 4.5f).coerceIn(0f, 1f)
    }

    suspend fun stopRecording(): File? = withContext(Dispatchers.IO) {
        isRecording = false
        try {
            audioRecord?.let { rec ->
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            }
        } catch (_: Exception) {
        }

        recordingJob?.join()
        runCatching { audioRecord?.release() }
        audioRecord = null
        recordingJob = null
        val file = outputFile
        outputFile = null
        if (file != null && file.exists()) {
            file
        } else {
            null
        }
    }

    fun cancelRecording() {
        stopInternal()
    }

    private fun stopInternal() {
        isRecording = false
        val recorder = audioRecord
        val job = recordingJob
        val file = outputFile
        audioRecord = null
        recordingJob = null
        outputFile = null

        // Completion runs only after all IO/header work has ended, even if cancellation
        // happens before launch starts. Never block the main thread waiting for callbacks.
        job?.cancel()
        runCatching {
            if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        }
        if (job != null) {
            job.invokeOnCompletion {
                runCatching { recorder?.release() }
                file?.delete()
            }
        } else {
            runCatching { recorder?.release() }
            file?.delete()
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val BITS_PER_SAMPLE = 16

        fun getRecordingFile(context: Context, fileName: String): File {
            return File(File(context.filesDir, "recordings"), fileName)
        }

        fun getRecordingsDir(context: Context): File = File(context.filesDir, "recordings")

        fun getPaperPhotosDir(context: Context): File = File(context.filesDir, "paper_photos")

        /**
         * Privacy cleanup for learner audio recordings:
         * - When [keepForDiagnostic] is false (default), deletes ALL raw WAV files immediately.
         * - When [keepForDiagnostic] is true, deletes WAV files older than [retentionDays] (default 7).
         */
        fun cleanupRecordings(
            context: Context,
            keepForDiagnostic: Boolean,
            retentionDays: Int = com.example.domain.model.MasteryConfig.DIAGNOSTIC_RECORDINGS_RETENTION_DAYS,
            nowMillis: Long = System.currentTimeMillis()
        ): Set<String> {
            val dir = getRecordingsDir(context)
            if (!dir.exists() || !dir.isDirectory) return emptySet()
            val cutoff = nowMillis - retentionDays.coerceAtLeast(1).toLong() * 24L * 3600L * 1000L
            val deleted = mutableSetOf<String>()
            dir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    val shouldDelete = !keepForDiagnostic || file.lastModified() < cutoff
                    if (shouldDelete && runCatching { file.delete() }.getOrDefault(false)) {
                        deleted.add(file.name)
                    }
                }
            }
            return deleted
        }

        /**
         * Privacy cleanup: removes any leftover temporary paper-dictation photos.
         */
        fun cleanupPaperPhotos(context: Context): Int {
            val dir = getPaperPhotosDir(context)
            if (!dir.exists() || !dir.isDirectory) return 0
            var count = 0
            dir.listFiles()?.forEach { file ->
                if (file.isFile && runCatching { file.delete() }.getOrDefault(false)) {
                    count++
                }
            }
            return count
        }

        fun writePcmAsWav(pcmBytes: ByteArray, outFile: File, sampleRate: Int = 24_000) {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { fos ->
                fos.write(buildWavHeader(pcmBytes.size.toLong(), sampleRate, 1, 16))
                fos.write(pcmBytes)
            }
        }

        private fun patchWavHeader(file: File) {
            if (!file.exists() || file.length() < 44L) return
            val totalAudioLen = (file.length() - 44L).coerceAtLeast(0L)
            val header = buildWavHeader(totalAudioLen, SAMPLE_RATE, CHANNELS, BITS_PER_SAMPLE)
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0)
                raf.write(header)
            }
        }

        private fun buildWavHeader(
            totalAudioLen: Long,
            sampleRate: Int,
            channels: Int,
            bitsPerSample: Int
        ): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val totalDataLen = totalAudioLen + 36
            val blockAlign = (channels * bitsPerSample / 8).toShort()

            return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen.toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1.toShort())
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort(blockAlign)
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(totalAudioLen.toInt())
            }.array()
        }
    }
}
