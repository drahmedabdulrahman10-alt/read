package com.example.data.speech

import android.util.Log
import com.example.data.ai.AiProvider
import com.example.data.content.BundledContent
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.reading.ArabicTextUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

data class WordAudioContext(
    val storyId: String,
    val sentenceIndex: Int,
    val wordIndex: Int,
    val isDictation: Boolean = false
)

enum class WordPlaybackPhase {
    IDLE,
    LOADING,
    PLAYING
}

class WordSpeaker(
    private val ttsEngine: WordTtsDriver,
    private val audioPlayer: WordAudioPlayer,
    private val aiProvider: AiProvider,
    private val settingsProvider: suspend () -> AppSettings,
    private val bundledContent: BundledContent? = null,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    constructor(
        ttsEngine: WordTtsDriver,
        audioPlayer: WordAudioPlayer,
        aiProvider: AiProvider,
        settingsDataStore: SettingsDataStore,
        bundledContent: BundledContent? = null
    ) : this(
        ttsEngine = ttsEngine,
        audioPlayer = audioPlayer,
        aiProvider = aiProvider,
        settingsProvider = { settingsDataStore.settingsFlow.first() },
        bundledContent = bundledContent
    )

    private val _speakingWord = MutableStateFlow<String?>(null)
    val speakingWord: StateFlow<String?> = _speakingWord.asStateFlow()

    private val _phase = MutableStateFlow(WordPlaybackPhase.IDLE)
    val phase: StateFlow<WordPlaybackPhase> = _phase.asStateFlow()

    private val _noVoiceEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val noVoiceEvents: SharedFlow<Unit> = _noVoiceEvents.asSharedFlow()

    private var activeJob: Job? = null
    private val runCounter = AtomicLong(0L)

    fun speak(
        rawWord: String,
        scope: CoroutineScope,
        allowAi: Boolean = true,
        wordContext: WordAudioContext? = null,
        onBeforePlay: () -> Unit = {}
    ) {
        val clean = ArabicTextUtils.cleanWordForSpeech(rawWord)
        Log.d(
            TtsEngine.LOG_TAG,
            "TextToSpeech tap-to-hear clicked: raw='$rawWord' clean='$clean' context=$wordContext"
        )
        if (clean.isBlank()) return

        if (_speakingWord.value == clean && activeJob?.isActive == true) {
            when (_phase.value) {
                WordPlaybackPhase.LOADING -> {
                    Log.d(
                        TtsEngine.LOG_TAG,
                        "TextToSpeech repeat tap ignored while LOADING: word='$clean'"
                    )
                    return
                }
                WordPlaybackPhase.PLAYING -> {
                    stop()
                    return
                }
                WordPlaybackPhase.IDLE -> Unit
            }
        }

        val myToken = runCounter.incrementAndGet()
        activeJob?.cancel()
        onBeforePlay()
        ttsEngine.stop()
        audioPlayer.stop()
        _speakingWord.value = clean
        _phase.value = WordPlaybackPhase.LOADING

        activeJob = scope.launch {
            val tapStartMs = nowMsProvider()
            var played = false
            try {
                // 1. Bundled studio word segment first (zero network)
                val bundledClip = wordContext?.let { ctx ->
                    bundledContent?.wordClip(
                        storyId = ctx.storyId,
                        sentenceIndex = ctx.sentenceIndex,
                        wordIndex = ctx.wordIndex,
                        isDictation = ctx.isDictation
                    )
                }
                if (bundledClip != null) {
                    _phase.value = WordPlaybackPhase.PLAYING
                    played = playBundledSegmentAndAwait(
                        assetPath = bundledClip.assetPath,
                        startMs = bundledClip.startMs,
                        endMs = bundledClip.endMs
                    )
                    if (!played && runCounter.get() == myToken) {
                        _phase.value = WordPlaybackPhase.LOADING
                    }
                }

                // 2. Gemini word TTS
                if (!played) {
                    val settings = settingsProvider()
                    val aiReady = allowAi && settings.hasApiKey && settings.aiEnabled
                    if (aiReady) {
                        val fileResult = aiProvider.generateWordTtsAudio(
                            word = clean,
                            modelId = settings.modelsConfig.ttsModel,
                            voiceName = settings.modelsConfig.ttsVoice
                        )
                        val wavFile = fileResult.getOrNull()
                        if (wavFile != null && wavFile.exists()) {
                            _phase.value = WordPlaybackPhase.PLAYING
                            played = playWavAndAwait(wavFile)
                            if (!played && runCounter.get() == myToken) {
                                _phase.value = WordPlaybackPhase.LOADING
                            }
                        } else {
                            Log.d(
                                TtsEngine.LOG_TAG,
                                "TextToSpeech word Gemini TTS unavailable (${fileResult.exceptionOrNull()?.message}), falling back to Android TTS"
                            )
                        }
                    }
                }

                // 3. Android TTS fallback
                if (!played) {
                    played = speakViaAndroidTtsAndAwait(clean, myToken)
                }

                if (played) {
                    // Ensure highlight stays visible long enough to perceive on very short words
                    val elapsed = nowMsProvider() - tapStartMs
                    if (elapsed < MIN_HIGHLIGHT_MS) {
                        delay(MIN_HIGHLIGHT_MS - elapsed)
                    }
                } else {
                    Log.w(TtsEngine.LOG_TAG, "TextToSpeech no voice available for '$clean'")
                    _noVoiceEvents.emit(Unit)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TtsEngine.LOG_TAG, "TextToSpeech tap-to-hear error: ${t.message}")
                if (!played) {
                    _noVoiceEvents.tryEmit(Unit)
                }
            } finally {
                if (runCounter.get() == myToken) {
                    _speakingWord.value = null
                    _phase.value = WordPlaybackPhase.IDLE
                }
            }
        }
    }

    private suspend fun playBundledSegmentAndAwait(
        assetPath: String,
        startMs: Long,
        endMs: Long
    ): Boolean =
        withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                cont.invokeOnCancellation {
                    audioPlayer.stop()
                }
                audioPlayer.playAssetSegment(
                    assetPath = assetPath,
                    startMs = startMs,
                    endMs = endMs,
                    speed = 1.0f,
                    onCompletion = {
                        if (cont.isActive) cont.resume(true)
                    },
                    onError = {
                        if (cont.isActive) cont.resume(false)
                    }
                )
            }
        } ?: false

    private suspend fun playWavAndAwait(file: File): Boolean =
        withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                cont.invokeOnCancellation {
                    audioPlayer.stop()
                }
                audioPlayer.play(
                    file = file,
                    speed = 0.95f,
                    onCompletion = {
                        if (cont.isActive) cont.resume(true)
                    },
                    onError = {
                        if (cont.isActive) cont.resume(false)
                    }
                )
            }
        } ?: false

    private suspend fun speakViaAndroidTtsAndAwait(cleanWord: String, token: Long): Boolean {
        val ready = ttsEngine.awaitReady(timeoutMs = 2_500L)
        if (!ready) {
            return false
        }
        val outcomeSignal = CompletableDeferred<Boolean>()
        val started = ttsEngine.speakWord(
            word = cleanWord,
            speechRate = 0.9f,
            onError = {
                if (!outcomeSignal.isCompleted) {
                    outcomeSignal.complete(false)
                }
            },
            onDone = {
                if (!outcomeSignal.isCompleted) {
                    outcomeSignal.complete(true)
                }
            }
        )
        if (!started) {
            return false
        }
        if (runCounter.get() == token) {
            _phase.value = WordPlaybackPhase.PLAYING
        }
        // Safety cap so UI highlight always clears even if OEM TTS omits onDone
        return withTimeoutOrNull(5_000L) {
            outcomeSignal.await()
        } ?: true
    }

    fun stop() {
        runCounter.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        _speakingWord.value = null
        _phase.value = WordPlaybackPhase.IDLE
        ttsEngine.stop()
        audioPlayer.stop()
    }

    companion object {
        internal const val MIN_HIGHLIGHT_MS = 350L
    }
}
