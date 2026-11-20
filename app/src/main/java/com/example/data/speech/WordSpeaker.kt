package com.example.data.speech

import android.util.Log
import com.example.data.ai.AiProvider
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.reading.ArabicTextUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

class WordSpeaker(
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    private val aiProvider: AiProvider,
    private val settingsDataStore: SettingsDataStore
) {
    private val _speakingWord = MutableStateFlow<String?>(null)
    val speakingWord: StateFlow<String?> = _speakingWord.asStateFlow()

    private var activeJob: Job? = null

    fun speak(
        rawWord: String,
        scope: CoroutineScope,
        allowAi: Boolean = true,
        onBeforePlay: () -> Unit = {}
    ) {
        val clean = ArabicTextUtils.cleanWordForSpeech(rawWord)
        Log.d(TtsEngine.LOG_TAG, "TextToSpeech tap-to-hear clicked: raw='$rawWord' clean='$clean'")
        if (clean.isBlank()) return

        // Tapping the same word while it is speaking stops it cleanly
        if (_speakingWord.value == clean && activeJob?.isActive == true) {
            stop()
            return
        }

        activeJob?.cancel()
        onBeforePlay()
        ttsEngine.stop()
        audioPlayer.stop()
        _speakingWord.value = clean

        activeJob = scope.launch {
            val tapStartMs = System.currentTimeMillis()
            try {
                val settings = settingsDataStore.settingsFlow.first()
                val aiReady = allowAi && settings.hasApiKey && settings.aiEnabled
                var playedWithGemini = false

                if (aiReady) {
                    val fileResult = aiProvider.generateWordTtsAudio(
                        word = clean,
                        modelId = settings.modelsConfig.ttsModel,
                        voiceName = settings.modelsConfig.ttsVoice
                    )
                    val wavFile = fileResult.getOrNull()
                    if (wavFile != null && wavFile.exists()) {
                        playedWithGemini = playWavAndAwait(wavFile)
                    } else {
                        Log.d(
                            TtsEngine.LOG_TAG,
                            "TextToSpeech word Gemini TTS unavailable (${fileResult.exceptionOrNull()?.message}), falling back to Android TTS"
                        )
                    }
                }

                if (!playedWithGemini) {
                    speakViaAndroidTtsAndAwait(clean)
                }

                // Ensure highlight stays visible long enough to perceive on very short words
                val elapsed = System.currentTimeMillis() - tapStartMs
                if (elapsed < MIN_HIGHLIGHT_MS) {
                    delay(MIN_HIGHLIGHT_MS - elapsed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TtsEngine.LOG_TAG, "TextToSpeech tap-to-hear error: ${t.message}")
            } finally {
                if (_speakingWord.value == clean) {
                    _speakingWord.value = null
                }
            }
        }
    }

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

    private suspend fun speakViaAndroidTtsAndAwait(cleanWord: String) {
        ttsEngine.awaitReady(timeoutMs = 2_500L)
        val doneSignal = CompletableDeferred<Unit>()
        val started = ttsEngine.speakWord(cleanWord, speechRate = 0.9f) {
            if (!doneSignal.isCompleted) {
                doneSignal.complete(Unit)
            }
        }
        if (started) {
            // Safety cap so UI highlight always clears even if OEM TTS omits onDone
            withTimeoutOrNull(5_000L) {
                doneSignal.await()
            }
        } else {
            delay(MIN_HIGHLIGHT_MS)
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        _speakingWord.value = null
        ttsEngine.stop()
        audioPlayer.stop()
    }

    companion object {
        private const val MIN_HIGHLIGHT_MS = 350L
    }
}
