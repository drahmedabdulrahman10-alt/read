package com.example.data.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class EngineTranscript(
    val primary: String,
    val alternatives: List<String> = emptyList(),
    val errorMessage: String? = null
)

interface SpeechListener {
    suspend fun transcribe(wavFile: File?): EngineTranscript
}

/**
 * DeviceListener uses Android's SpeechRecognizer (ar-SA), preferring on-device recognition
 * when available, requesting 5 alternatives, and supporting both:
 *  - API 33+: EXTRA_AUDIO_SOURCE fed from a pre-recorded 16 kHz mono WAV file
 *  - API 24-32: Continuous live microphone listening with auto-restart across silences until the learner taps "انتهيت"
 */
class DeviceListener(private val context: Context) : SpeechListener {

    override suspend fun transcribe(wavFile: File?): EngineTranscript {
        if (wavFile == null) {
            return EngineTranscript(primary = "", errorMessage = "لا يوجد ملف صوتي لقراءته.")
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            transcribeFromWavApi33(wavFile)
        } else {
            EngineTranscript(
                primary = "",
                errorMessage = "قراءة ملف WAV عبر محرّك الجهاز متاحة بدءًا من أندرويد 13 (API 33)."
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun transcribeFromWavApi33(wavFile: File): EngineTranscript =
        withContext(Dispatchers.Main) {
            if (!wavFile.exists()) {
                return@withContext EngineTranscript(primary = "", errorMessage = "ملف التسجيل غير موجود.")
            }
            val recognizer = createPreferredRecognizer(context)
                ?: return@withContext EngineTranscript(
                    primary = "",
                    errorMessage = "خدمة التعرّف على الكلام غير متوفرة على هذا الجهاز."
                )

            val deferred = CompletableDeferred<EngineTranscript>()
            var pfd: ParcelFileDescriptor? = null

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    val matches = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    if (!deferred.isCompleted) {
                        deferred.complete(
                            EngineTranscript(
                                primary = matches.firstOrNull().orEmpty(),
                                alternatives = matches
                            )
                        )
                    }
                }

                override fun onError(error: Int) {
                    if (!deferred.isCompleted) {
                        val msg = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            ""
                        } else {
                            mapRecognizerError(error)
                        }
                        deferred.complete(
                            EngineTranscript(
                                primary = "",
                                alternatives = emptyList(),
                                errorMessage = msg.takeIf { it.isNotEmpty() }
                            )
                        )
                    }
                }
            })

            try {
                pfd = ParcelFileDescriptor.open(wavFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val intent = buildBaseRecognitionIntent().apply {
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, WavRecorder.SAMPLE_RATE)
                }
                recognizer.startListening(intent)
                withTimeoutOrNull(25_000L) { deferred.await() }
                    ?: EngineTranscript(primary = "", errorMessage = "انتهى وقت تحليل التسجيل الصوتي.")
            } catch (e: Exception) {
                EngineTranscript(primary = "", errorMessage = "تعذّر تشغيل محرّك الجهاز على الملف الصوتي: ${e.message}")
            } finally {
                runCatching { recognizer.destroy() }
                runCatching { pfd?.close() }
            }
        }

    fun startLiveContinuousSession(
        scope: CoroutineScope,
        onPartialSegment: (String) -> Unit
    ): LiveSpeechSession {
        return LiveSpeechSession(context, scope, onPartialSegment).also { it.start() }
    }

    companion object {
        fun isRecognitionSupported(context: Context): Boolean {
            return SpeechRecognizer.isRecognitionAvailable(context) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
        }

        internal fun createPreferredRecognizer(context: Context): SpeechRecognizer? {
            return when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context) -> {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                }
                SpeechRecognizer.isRecognitionAvailable(context) -> {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
                else -> null
            }
        }

        internal fun buildBaseRecognitionIntent(preferOffline: Boolean = true): Intent {
            return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            }
        }

        internal fun mapRecognizerError(errorCode: Int): String = when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "مشكلة في التقاط الصوت من الميكروفون."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "يرجى منح إذن الميكروفون."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "لا يتوفر اتصال لتحويل الصوت."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "محرّك الصوت مشغول حاليًا."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم يُسمع صوت واضح."
            12, 13 -> "التعرّف على العربية غير متاح على هذا الجهاز. ثبّت حزمة العربية من إعدادات «الكتابة الصوتية من Google» أو فعّل الإنترنت."
            else -> "تعذّر التعرّف على الصوت (رمز $errorCode)."
        }
    }
}

/**
 * Keeps listening continuously on API < 33 (or live mode) by automatically restarting
 * SpeechRecognizer after silences and concatenating every segment until stopAndCollect() is called.
 */
class LiveSpeechSession(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPartialSegment: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var usedNetworkFallback = false
    private var sessionActive = false
    private val collectedPrimaries = mutableListOf<String>()
    private val collectedAlternatives = mutableListOf<List<String>>()
    private var lastFatalError: String? = null
    private var pendingFinalResult = CompletableDeferred<Unit>()
    private var waitingForFinal = false

    fun start() {
        sessionActive = true
        scope.launch(Dispatchers.Main) {
            val rec = DeviceListener.createPreferredRecognizer(context)
            if (rec == null) {
                lastFatalError = "خدمة التعرّف على الكلام غير متوفرة على هذا الجهاز."
                sessionActive = false
                if (!pendingFinalResult.isCompleted) pendingFinalResult.complete(Unit)
                return@launch
            }
            recognizer = rec
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        val prefix = collectedPrimaries.joinToString(" ")
                        onPartialSegment(if (prefix.isBlank()) partial else "$prefix $partial")
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    val best = matches.firstOrNull().orEmpty().trim()
                    if (best.isNotEmpty()) {
                        collectedPrimaries.add(best)
                        collectedAlternatives.add(matches)
                        onPartialSegment(collectedPrimaries.joinToString(" "))
                    }
                    if (sessionActive) {
                        restartListeningSoon()
                    } else if (waitingForFinal && !pendingFinalResult.isCompleted) {
                        pendingFinalResult.complete(Unit)
                    }
                }

                override fun onError(error: Int) {
                    // 12 = ERROR_LANGUAGE_NOT_SUPPORTED, 13 = ERROR_LANGUAGE_UNAVAILABLE:
                    // the phone's on-device recognizer has no Arabic model. Switch once to the
                    // regular (Google, network) recognizer and keep the session going.
                    if (sessionActive && (error == 12 || error == 13) && !usedNetworkFallback &&
                        SpeechRecognizer.isRecognitionAvailable(context)
                    ) {
                        usedNetworkFallback = true
                        val listener = this
                        val old = recognizer
                        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
                            it.setRecognitionListener(listener)
                        }
                        runCatching { old?.destroy() }
                        restartListeningSoon()
                        return
                    }
                    val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                    if (sessionActive && recoverable) {
                        restartListeningSoon()
                    } else if (sessionActive) {
                        lastFatalError = DeviceListener.mapRecognizerError(error)
                        restartListeningSoon(delayMs = 350L)
                    } else if (waitingForFinal && !pendingFinalResult.isCompleted) {
                        pendingFinalResult.complete(Unit)
                    }
                }
            })
            startListeningOnce()
        }
    }

    private fun startListeningOnce() {
        try {
            // After an offline-language failure, ask the service for online (cloud) recognition.
            recognizer?.startListening(DeviceListener.buildBaseRecognitionIntent(preferOffline = !usedNetworkFallback))
        } catch (_: Exception) {
            if (sessionActive) restartListeningSoon(300L)
        }
    }

    private fun restartListeningSoon(delayMs: Long = 140L) {
        scope.launch(Dispatchers.Main) {
            delay(delayMs)
            if (sessionActive) {
                startListeningOnce()
            }
        }
    }

    suspend fun stopAndCollect(): EngineTranscript = withContext(Dispatchers.Main) {
        sessionActive = false
        waitingForFinal = true
        pendingFinalResult = CompletableDeferred()
        runCatching { recognizer?.stopListening() }
        withTimeoutOrNull(1_400L) { pendingFinalResult.await() }
        runCatching { recognizer?.destroy() }
        recognizer = null

        val combinedPrimary = collectedPrimaries.joinToString(" ").trim()
        // Build combined alternatives (index k combines k-th alternative of each segment)
        val maxAltCount = collectedAlternatives.maxOfOrNull { it.size } ?: 0
        val mergedAlternatives = (0 until maxAltCount).map { altIdx ->
            collectedAlternatives.mapNotNull { segAlts ->
                segAlts.getOrNull(altIdx)?.trim()?.takeIf { it.isNotEmpty() } ?: segAlts.firstOrNull()
            }.joinToString(" ").trim()
        }.filter { it.isNotEmpty() }.distinct()

        EngineTranscript(
            primary = combinedPrimary,
            alternatives = if (mergedAlternatives.isNotEmpty()) mergedAlternatives else listOfNotNull(combinedPrimary.takeIf { it.isNotEmpty() }),
            errorMessage = if (combinedPrimary.isEmpty()) lastFatalError else null
        )
    }

    fun cancel() {
        sessionActive = false
        waitingForFinal = false
        scope.launch(Dispatchers.Main) {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }
}
