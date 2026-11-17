package com.example.data.speech

import com.example.data.ai.AiProvider
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.reading.ArabicTextUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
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
        onBeforePlay: () -> Unit = {}
    ) {
        val clean = ArabicTextUtils.cleanWordForSpeech(rawWord)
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
            try {
                val settings = settingsDataStore.settingsFlow.first()
                val aiReady = settings.hasApiKey && settings.aiEnabled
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
                    }
                }

                if (!playedWithGemini) {
                    speakViaAndroidTtsAndAwait(clean)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Silent fallback on unexpected errors
            } finally {
                if (_speakingWord.value == clean) {
                    _speakingWord.value = null
                }
            }
        }
    }

    private suspend fun playWavAndAwait(file: File): Boolean =
        suspendCancellableCoroutine { cont ->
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

    private suspend fun speakViaAndroidTtsAndAwait(cleanWord: String) {
        val doneSignal = kotlinx.coroutines.CompletableDeferred<Unit>()
        val started = ttsEngine.speakWord(cleanWord, speechRate = 0.9f) {
            if (!doneSignal.isCompleted) {
                doneSignal.complete(Unit)
            }
        }
        if (started) {
            // Safety cap so UI highlight always clears even if OEM TTS omits onDone
            kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                doneSignal.await()
            }
        } else {
            // Brief visual pulse so tap feels responsive even if engine is re-initializing
            delay(350L)
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        _speakingWord.value = null
        ttsEngine.stop()
        audioPlayer.stop()
    }
}
