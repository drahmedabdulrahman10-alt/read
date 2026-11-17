package com.example.data.speech

import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class TtsEngine(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var isReady = false
    private val mainScope = CoroutineScope(Dispatchers.Main)

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _ttsAvailable = MutableStateFlow(true)
    val ttsAvailable: StateFlow<Boolean> = _ttsAvailable.asStateFlow()

    private var activeWordRanges: List<IntRange> = emptyList()
    private var onWordIndexCallback: ((Int) -> Unit)? = null
    private var onSentenceDoneCallback: (() -> Unit)? = null
    private var onRangeSupported = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val saResult = engine.setLanguage(Locale("ar", "SA"))
                if (saResult == TextToSpeech.LANG_MISSING_DATA || saResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    val arResult = engine.setLanguage(Locale("ar"))
                    isReady = arResult != TextToSpeech.LANG_MISSING_DATA && arResult != TextToSpeech.LANG_NOT_SUPPORTED
                } else {
                    isReady = true
                }
                _ttsAvailable.value = isReady
                setupListener(engine)
            } else {
                isReady = false
                _ttsAvailable.value = false
            }
        }
    }

    private fun setupListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                onRangeSupported = false
                mainScope.launch {
                    _isSpeaking.value = true
                }
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                onRangeSupported = true
                val wordIdx = activeWordRanges.indexOfFirst { range ->
                    start in range || (start <= range.first && end >= range.first)
                }
                if (wordIdx >= 0) {
                    mainScope.launch {
                        onWordIndexCallback?.invoke(wordIdx)
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                mainScope.launch {
                    _isSpeaking.value = false
                    onWordIndexCallback?.invoke(-1)
                    onSentenceDoneCallback?.invoke()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainScope.launch {
                    _isSpeaking.value = false
                    onWordIndexCallback?.invoke(-1)
                    onSentenceDoneCallback?.invoke()
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                mainScope.launch {
                    _isSpeaking.value = false
                    onWordIndexCallback?.invoke(-1)
                    onSentenceDoneCallback?.invoke()
                }
            }
        })
    }

    fun speakSentence(
        sentence: String,
        speechRate: Float = 1.0f,
        onWordIndex: (Int) -> Unit = {},
        onDone: () -> Unit = {}
    ) {
        if (!isReady) {
            onDone()
            return
        }
        activeWordRanges = computeWordRanges(sentence)
        onWordIndexCallback = onWordIndex
        onSentenceDoneCallback = onDone

        tts?.setSpeechRate(speechRate)
        val utteranceId = UUID.randomUUID().toString()
        tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, utteranceId)

        // Fallback highlighting for API < 26 where onRangeStart is unavailable
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            onWordIndex(0)
        }
    }

    fun speakWord(word: String, speechRate: Float = 0.9f) {
        if (!isReady || word.isBlank()) return
        activeWordRanges = emptyList()
        onWordIndexCallback = null
        onSentenceDoneCallback = null
        tts?.setSpeechRate(speechRate)
        tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    fun stop() {
        onWordIndexCallback = null
        onSentenceDoneCallback = null
        tts?.stop()
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private fun computeWordRanges(sentence: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var idx = 0
        while (idx < sentence.length) {
            while (idx < sentence.length && sentence[idx].isWhitespace()) idx++
            if (idx >= sentence.length) break
            val start = idx
            while (idx < sentence.length && !sentence[idx].isWhitespace()) idx++
            ranges.add(start until idx)
        }
        return ranges
    }
}
