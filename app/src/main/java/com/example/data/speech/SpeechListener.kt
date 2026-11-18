package com.example.data.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.reading.ArabicTextUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

data class EngineTranscript(
    val primary: String,
    val alternatives: List<String> = emptyList(),
    val errorMessage: String? = null
)

interface SpeechListener {
    suspend fun transcribe(wavFile: File?): EngineTranscript
}

/**
 * DeviceListener uses Android's SpeechRecognizer (ar-SA), checking offline Arabic support up front
 * on API 33+ and persisting any offline-language fallback (error 12/13) across the process and DataStore.
 */
open class DeviceListener(
    private val context: Context,
    private val settingsDataStore: SettingsDataStore? = null
) : SpeechListener {

    private val appScope = CoroutineScope(Dispatchers.Main)
    @Volatile
    private var expectedTextHint: String = ""

    internal fun setExpectedTextHint(expectedText: String) {
        expectedTextHint = expectedText
    }

    fun initializeStartupSupport() {
        appScope.launch(Dispatchers.IO) {
            val persistedUnsupported = runCatching {
                settingsDataStore?.getOfflineArabicUnsupported() ?: false
            }.getOrDefault(false)
            if (persistedUnsupported) {
                forceOnlineRecognition = true
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withContext(Dispatchers.Main) {
                    probeOfflineArabicSupportApi33()
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun probeOfflineArabicSupportApi33() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            markOfflineArabicUnsupported()
            return
        }
        val probeRecognizer = runCatching {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        }.getOrNull()
        if (probeRecognizer == null) {
            markOfflineArabicUnsupported()
            return
        }

        val intent = buildBaseRecognitionIntent(preferOffline = true)
        try {
            probeRecognizer.checkRecognitionSupport(
                intent,
                ContextCompat.getMainExecutor(context),
                object : RecognitionSupportCallback {
                    override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                        val hasOfflineArabic = recognitionSupport.installedOnDeviceLanguages.any { lang ->
                            lang.lowercase(Locale.ROOT).startsWith("ar")
                        }
                        if (hasOfflineArabic) {
                            forceOnlineRecognition = false
                            appScope.launch(Dispatchers.IO) {
                                runCatching { settingsDataStore?.setOfflineArabicUnsupported(false) }
                            }
                        } else {
                            markOfflineArabicUnsupported()
                        }
                        runCatching { probeRecognizer.destroy() }
                    }

                    override fun onError(error: Int) {
                        markOfflineArabicUnsupported()
                        runCatching { probeRecognizer.destroy() }
                    }
                }
            )
        } catch (_: Exception) {
            markOfflineArabicUnsupported()
            runCatching { probeRecognizer.destroy() }
        }
    }

    internal fun markOfflineArabicUnsupported() {
        forceOnlineRecognition = true
        appScope.launch(Dispatchers.IO) {
            runCatching { settingsDataStore?.setOfflineArabicUnsupported(true) }
        }
    }

    override suspend fun transcribe(wavFile: File?): EngineTranscript {
        if (wavFile == null) {
            return EngineTranscript(primary = "", errorMessage = "لا يوجد ملف صوتي لقراءته.")
        }
        val sentenceHint = expectedTextHint
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val initialOnline = forceOnlineRecognition
            val firstAttempt = transcribeFromWavApi33Once(
                wavFile = wavFile,
                useOnline = initialOnline,
                expectedText = sentenceHint
            )
            if (!initialOnline && firstAttempt.second) {
                markOfflineArabicUnsupported()
                transcribeFromWavApi33Once(
                    wavFile = wavFile,
                    useOnline = true,
                    expectedText = sentenceHint
                ).first
            } else {
                firstAttempt.first
            }
        } else {
            EngineTranscript(
                primary = "",
                errorMessage = "قراءة ملف WAV عبر محرّك الجهاز متاحة بدءًا من أندرويد 13 (API 33)."
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun transcribeFromWavApi33Once(
        wavFile: File,
        useOnline: Boolean,
        expectedText: String = ""
    ): Pair<EngineTranscript, Boolean> = withContext(Dispatchers.Main) {
        if (!wavFile.exists()) {
            return@withContext EngineTranscript(primary = "", errorMessage = "ملف التسجيل غير موجود.") to false
        }
        val recognizer = createRecognizer(context, forceOnline = useOnline)
            ?: return@withContext (EngineTranscript(
                primary = "",
                errorMessage = "خدمة التعرّف على الكلام غير متوفرة على هذا الجهاز."
            ) to false)

        val deferred = CompletableDeferred<Pair<EngineTranscript, Boolean>>()
        var bestPartial = ""
        var pfd: ParcelFileDescriptor? = null

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = extractPartialText(partialResults)
                if (partial.isNotEmpty()) {
                    bestPartial = chooseBetterPartial(bestPartial, partial)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                    .map { it.trim() }
                    .filter { ArabicTextUtils.normalizeForReading(it).isNotBlank() }
                val effectiveMatches = if (matches.isNotEmpty()) {
                    (matches + listOfNotNull(bestPartial.takeIf { it.isNotEmpty() })).distinct()
                } else if (bestPartial.isNotEmpty()) {
                    listOf(bestPartial)
                } else {
                    emptyList()
                }
                if (!deferred.isCompleted) {
                    deferred.complete(
                        EngineTranscript(
                            primary = effectiveMatches.firstOrNull().orEmpty(),
                            alternatives = effectiveMatches
                        ) to false
                    )
                }
            }

            override fun onError(error: Int) {
                if (!deferred.isCompleted) {
                    if (!useOnline && (error == 12 || error == 13)) {
                        deferred.complete(EngineTranscript(primary = "") to true)
                        return
                    }
                    if (bestPartial.isNotEmpty()) {
                        deferred.complete(
                            EngineTranscript(
                                primary = bestPartial,
                                alternatives = listOf(bestPartial)
                            ) to false
                        )
                        return
                    }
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
                        ) to false
                    )
                }
            }
        })

        try {
            val wavBytesLen = (wavFile.length() - 44L).coerceAtLeast(0L)
            val wavDurationMs = (wavBytesLen * 1_000L) / (WavRecorder.SAMPLE_RATE * 2L)
            pfd = ParcelFileDescriptor.open(wavFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val intent = buildBaseRecognitionIntent(
                preferOffline = !useOnline,
                expectedText = expectedText,
                minAudioDurationMs = wavDurationMs + 1_000L
            ).apply {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, WavRecorder.SAMPLE_RATE)
            }
            recognizer.startListening(intent)
            val waitTimeoutMs = maxOf(18_000L, wavDurationMs + 8_000L).coerceAtMost(40_000L)
            withTimeoutOrNull(waitTimeoutMs) { deferred.await() }
                ?: if (bestPartial.isNotEmpty()) {
                    EngineTranscript(primary = bestPartial, alternatives = listOf(bestPartial)) to false
                } else {
                    EngineTranscript(primary = "", errorMessage = "انتهى وقت تحليل التسجيل الصوتي.") to false
                }
        } catch (e: Exception) {
            EngineTranscript(primary = "", errorMessage = "تعذّر تشغيل محرّك الجهاز على الملف الصوتي.") to false
        } finally {
            runCatching { recognizer.destroy() }
            runCatching { pfd?.close() }
        }
    }

    fun startLiveContinuousSession(
        scope: CoroutineScope,
        onPartialSegment: (String) -> Unit,
        onReady: () -> Unit = {},
        onRmsLevel: (Float) -> Unit = {},
        expectedText: String = ""
    ): LiveSpeechSession {
        expectedTextHint = expectedText
        return LiveSpeechSession(
            context = context,
            scope = scope,
            onPartialSegment = onPartialSegment,
            onReady = onReady,
            onRmsLevel = onRmsLevel,
            onOfflineUnsupported = { markOfflineArabicUnsupported() },
            expectedText = expectedText
        ).also { it.start() }
    }

    companion object {
        internal const val EXTRA_UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"

        @Volatile
        internal var forceOnlineRecognition: Boolean = false

        val isForceOnlineRecognition: Boolean
            get() = forceOnlineRecognition

        internal fun extractPartialText(partialResults: Bundle?): String {
            if (partialResults == null) return ""
            val stable = partialResults
                .getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
            val unstable = partialResults
                .getStringArrayList(EXTRA_UNSTABLE_TEXT)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
            return when {
                stable.isNotEmpty() && unstable.isNotEmpty() -> "$stable $unstable".trim()
                stable.isNotEmpty() -> stable
                else -> unstable
            }
        }

        fun isRecognitionSupported(context: Context): Boolean {
            return SpeechRecognizer.isRecognitionAvailable(context) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
        }

        internal fun createRecognizer(context: Context, forceOnline: Boolean): SpeechRecognizer? {
            return when {
                !forceOnline &&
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

        const val READING_COMPLETE_SILENCE_MS = 3_500L
        const val READING_POSSIBLY_COMPLETE_SILENCE_MS = 3_000L

        private fun normalizedWordCount(text: String): Int {
            val norm = ArabicTextUtils.normalizeForReading(text)
            if (norm.isBlank()) return 0
            return norm.split(Regex("\\s+")).count { it.isNotEmpty() }
        }

        internal fun chooseBetterPartial(previousBest: String, candidate: String): String {
            val cleanCandidate = candidate.trim()
            if (ArabicTextUtils.normalizeForReading(cleanCandidate).isBlank()) return previousBest
            if (previousBest.isBlank()) return cleanCandidate
            val prevWords = normalizedWordCount(previousBest)
            val candWords = normalizedWordCount(cleanCandidate)
            return if (candWords >= prevWords) cleanCandidate else previousBest
        }

        internal fun computeMinimumSpeechLengthMillis(
            expectedText: String? = null,
            minAudioDurationMs: Long = 0L
        ): Long {
            val wordCount = expectedText?.let { normalizedWordCount(it) }?.takeIf { it > 0 }
                ?: expectedText?.trim()?.split(Regex("\\s+"))?.count { it.isNotBlank() }
                ?: 0
            val sentenceScaledMs = if (wordCount <= 0) {
                5_000L
            } else {
                (2_500L + wordCount * 1_200L).coerceIn(4_500L, 20_000L)
            }
            return maxOf(sentenceScaledMs, minAudioDurationMs).coerceAtMost(30_000L)
        }

        internal fun buildBaseRecognitionIntent(
            preferOffline: Boolean = true,
            expectedText: String? = null,
            minAudioDurationMs: Long = 0L
        ): Intent {
            val minLengthMs = computeMinimumSpeechLengthMillis(expectedText, minAudioDurationMs)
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
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    READING_COMPLETE_SILENCE_MS
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    READING_POSSIBLY_COMPLETE_SILENCE_MS
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                    minLengthMs
                )
            }
        }

        internal fun mapRecognizerError(errorCode: Int): String = when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "مشكلة في التقاط الصوت من الميكروفون."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "يرجى منح إذن الميكروفون."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "لا يتوفر اتصال لتحويل الصوت."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "محرّك الصوت مشغول حاليًا."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم يُسمع صوت واضح."
            12, 13 -> "التعرّف على العربية غير متاح دون إنترنت على هذا الجهاز؛ يُرجى تفعيل الإنترنت."
            else -> "تعذّر التعرّف على الصوت (رمز $errorCode)."
        }
    }
}

/**
 * Keeps listening continuously by automatically restarting SpeechRecognizer across silences,
 * preserving partial transcripts across segments, and waiting up to 4s on stopAndCollect().
 */
class LiveSpeechSession(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPartialSegment: (String) -> Unit,
    private val onReady: () -> Unit = {},
    private val onRmsLevel: (Float) -> Unit = {},
    private val onOfflineUnsupported: () -> Unit = {},
    private val expectedText: String = ""
) {
    private var recognizer: SpeechRecognizer? = null
    private var usingOnlineRecognizer: Boolean = DeviceListener.forceOnlineRecognition
    private var sessionActive = false
    private var hasNotifiedReady = false
    private var readyFallbackJob: Job? = null

    private val collectedPrimaries = mutableListOf<String>()
    private val collectedAlternatives = mutableListOf<List<String>>()
    private var currentSegmentPartial: String = ""
    private var bestSegmentPartial: String = ""
    private var lastNonBlankPartialSnapshot: String = ""
    private var lastFatalError: String? = null
    private var pendingFinalResult = CompletableDeferred<Unit>()
    private var waitingForFinal = false

    fun start() {
        sessionActive = true
        usingOnlineRecognizer = DeviceListener.forceOnlineRecognition
        scope.launch(Dispatchers.Main) {
            val rec = DeviceListener.createRecognizer(context, forceOnline = usingOnlineRecognizer)
            if (rec == null) {
                lastFatalError = "خدمة التعرّف على الكلام غير متوفرة على هذا الجهاز."
                sessionActive = false
                notifyReadyOnce()
                if (!pendingFinalResult.isCompleted) pendingFinalResult.complete(Unit)
                return@launch
            }
            recognizer = rec
            rec.setRecognitionListener(buildListener())
            startListeningOnce()
        }
    }

    private fun notifyReadyOnce() {
        readyFallbackJob?.cancel()
        readyFallbackJob = null
        if (!hasNotifiedReady) {
            hasNotifiedReady = true
            onReady()
        }
    }

    private fun scheduleReadySafetyFallback() {
        if (hasNotifiedReady) return
        readyFallbackJob?.cancel()
        readyFallbackJob = scope.launch(Dispatchers.Main) {
            delay(2_500L)
            if (sessionActive && !hasNotifiedReady) {
                notifyReadyOnce()
            }
        }
    }

    private fun commitDanglingPartialIfAny() {
        val dangling = bestSegmentPartial.trim().ifEmpty { currentSegmentPartial.trim() }
        if (ArabicTextUtils.normalizeForReading(dangling).isNotBlank()) {
            collectedPrimaries.add(dangling)
            collectedAlternatives.add(listOf(dangling))
            currentSegmentPartial = ""
            bestSegmentPartial = ""
            val full = collectedPrimaries.joinToString(" ")
            lastNonBlankPartialSnapshot = DeviceListener.chooseBetterPartial(lastNonBlankPartialSnapshot, full)
            onPartialSegment(full)
        } else {
            currentSegmentPartial = ""
            bestSegmentPartial = ""
        }
    }

    private fun buildListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            notifyReadyOnce()
        }

        override fun onBeginningOfSpeech() {
            notifyReadyOnce()
        }

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            onRmsLevel(normalized)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = DeviceListener.extractPartialText(partialResults)
            if (ArabicTextUtils.normalizeForReading(partial).isNotBlank()) {
                notifyReadyOnce()
                bestSegmentPartial = DeviceListener.chooseBetterPartial(bestSegmentPartial, partial)
                currentSegmentPartial = bestSegmentPartial
                val prefix = collectedPrimaries.joinToString(" ")
                val full = if (prefix.isBlank()) currentSegmentPartial else "$prefix $currentSegmentPartial"
                lastNonBlankPartialSnapshot = DeviceListener.chooseBetterPartial(lastNonBlankPartialSnapshot, full)
                onPartialSegment(full)
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
                .map { it.trim() }
                .filter { ArabicTextUtils.normalizeForReading(it).isNotBlank() }
            val best = matches.firstOrNull().orEmpty()
            if (best.isNotEmpty()) {
                val richPartial = bestSegmentPartial.trim()
                val segAlts = (matches + listOfNotNull(richPartial.takeIf { it.isNotEmpty() })).distinct()
                collectedPrimaries.add(best)
                collectedAlternatives.add(segAlts)
                currentSegmentPartial = ""
                bestSegmentPartial = ""
                val full = collectedPrimaries.joinToString(" ")
                lastNonBlankPartialSnapshot = DeviceListener.chooseBetterPartial(lastNonBlankPartialSnapshot, full)
                onPartialSegment(full)
            } else {
                commitDanglingPartialIfAny()
            }
            if (sessionActive) {
                restartListeningSoon()
            } else if (waitingForFinal && !pendingFinalResult.isCompleted) {
                pendingFinalResult.complete(Unit)
            }
        }

        override fun onError(error: Int) {
            // 12 = ERROR_LANGUAGE_NOT_SUPPORTED, 13 = ERROR_LANGUAGE_UNAVAILABLE:
            // Make online fallback sticky across the whole app process + DataStore.
            if ((error == 12 || error == 13) && !usingOnlineRecognizer &&
                SpeechRecognizer.isRecognitionAvailable(context)
            ) {
                readyFallbackJob?.cancel()
                usingOnlineRecognizer = true
                onOfflineUnsupported()
                if (sessionActive) {
                    val old = recognizer
                    recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
                        it.setRecognitionListener(this)
                    }
                    runCatching { old?.destroy() }
                    restartListeningSoon(delayMs = 80L)
                    return
                }
            }

            commitDanglingPartialIfAny()

            val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT
            if (sessionActive && recoverable) {
                restartListeningSoon()
            } else if (sessionActive) {
                lastFatalError = DeviceListener.mapRecognizerError(error)
                notifyReadyOnce()
                restartListeningSoon(delayMs = 350L)
            } else if (waitingForFinal && !pendingFinalResult.isCompleted) {
                pendingFinalResult.complete(Unit)
            }
        }
    }

    private fun startListeningOnce() {
        try {
            recognizer?.startListening(
                DeviceListener.buildBaseRecognitionIntent(
                    preferOffline = !usingOnlineRecognizer,
                    expectedText = expectedText
                )
            )
            scheduleReadySafetyFallback()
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
        readyFallbackJob?.cancel()
        readyFallbackJob = null
        sessionActive = false
        waitingForFinal = true
        pendingFinalResult = CompletableDeferred()
        runCatching { recognizer?.stopListening() }
        withTimeoutOrNull(FINAL_RESULT_WAIT_MS) { pendingFinalResult.await() }
        commitDanglingPartialIfAny()
        onRmsLevel(0f)
        runCatching { recognizer?.destroy() }
        recognizer = null

        val combinedPrimary = collectedPrimaries.joinToString(" ").trim()
            .ifEmpty { lastNonBlankPartialSnapshot.trim() }
        val maxAltCount = collectedAlternatives.maxOfOrNull { it.size } ?: 0
        val mergedAlternatives = (0 until maxAltCount).map { altIdx ->
            collectedAlternatives.mapNotNull { segAlts ->
                segAlts.getOrNull(altIdx)?.trim()?.takeIf { it.isNotEmpty() } ?: segAlts.firstOrNull()
            }.joinToString(" ").trim()
        }.filter { it.isNotEmpty() }.distinct()

        EngineTranscript(
            primary = combinedPrimary,
            alternatives = if (mergedAlternatives.isNotEmpty()) {
                mergedAlternatives
            } else {
                listOfNotNull(combinedPrimary.takeIf { it.isNotEmpty() })
            },
            errorMessage = if (combinedPrimary.isEmpty()) lastFatalError else null
        )
    }

    fun cancel() {
        readyFallbackJob?.cancel()
        readyFallbackJob = null
        sessionActive = false
        waitingForFinal = false
        currentSegmentPartial = ""
        bestSegmentPartial = ""
        lastNonBlankPartialSnapshot = ""
        onRmsLevel(0f)
        scope.launch(Dispatchers.Main) {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    companion object {
        const val FINAL_RESULT_WAIT_MS = 4_000L
    }
}
