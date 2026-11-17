package com.example.data.speech

import android.content.Context
import android.content.Intent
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
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    @Volatile private var isReady = false
    @Volatile private var initializing = false
    @Volatile private var currentUtteranceId: String? = null
    private val mainScope = CoroutineScope(Dispatchers.Main)

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _ttsAvailable = MutableStateFlow(true)
    val ttsAvailable: StateFlow<Boolean> = _ttsAvailable.asStateFlow()

    private val _arabicUnavailable = MutableStateFlow(false)
    val arabicUnavailable: StateFlow<Boolean> = _arabicUnavailable.asStateFlow()

    private var activeWordRanges: List<IntRange> = emptyList()
    private var onWordIndexCallback: ((Int) -> Unit)? = null
    private var onSentenceDoneCallback: (() -> Unit)? = null
    private var onRangeSupported = false

    init {
        initializeEngine()
    }

    fun retryInitIfNeeded() {
        if (!isReady && !initializing) {
            initializeEngine()
        }
    }

    private fun initializeEngine() {
        initializing = true
        mainScope.launch {
            runCatching { tts?.shutdown() }
            tts = null
            if (isGoogleTtsInstalled(appContext)) {
                initGoogleThenFallback()
            } else {
                initDefaultEngine()
            }
        }
    }

    private fun initGoogleThenFallback() {
        var googleEngine: TextToSpeech? = null
        try {
            googleEngine = TextToSpeech(
                appContext,
                { status ->
                    val engine = googleEngine
                    if (status == TextToSpeech.SUCCESS && engine != null && configureArabicLanguage(engine)) {
                        tts = engine
                        isReady = true
                        initializing = false
                        _ttsAvailable.value = true
                        _arabicUnavailable.value = false
                        setupListener(engine)
                    } else {
                        runCatching { engine?.shutdown() }
                        initDefaultEngine()
                    }
                },
                GOOGLE_TTS_PACKAGE
            )
        } catch (_: Exception) {
            runCatching { googleEngine?.shutdown() }
            initDefaultEngine()
        }
    }

    private fun initDefaultEngine() {
        var defaultEngine: TextToSpeech? = null
        try {
            defaultEngine = TextToSpeech(appContext) { status ->
                val engine = defaultEngine
                if (status == TextToSpeech.SUCCESS && engine != null && configureArabicLanguage(engine)) {
                    tts = engine
                    isReady = true
                    initializing = false
                    _ttsAvailable.value = true
                    _arabicUnavailable.value = false
                    setupListener(engine)
                } else {
                    runCatching { engine?.shutdown() }
                    tts = null
                    isReady = false
                    initializing = false
                    _ttsAvailable.value = false
                    _arabicUnavailable.value = true
                }
            }
        } catch (_: Exception) {
            runCatching { defaultEngine?.shutdown() }
            tts = null
            isReady = false
            initializing = false
            _ttsAvailable.value = false
            _arabicUnavailable.value = true
        }
    }

    private fun configureArabicLanguage(engine: TextToSpeech): Boolean {
        val candidates = listOf(
            Locale("ar", "SA"),
            Locale("ar"),
            Locale("ar", "EG")
        )
        for (locale in candidates) {
            val res = runCatching { engine.setLanguage(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                return true
            }
        }
        return false
    }

    private fun setupListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId != null && utteranceId != currentUtteranceId) return
                onRangeSupported = false
                mainScope.launch {
                    _isSpeaking.value = true
                }
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId != null && utteranceId != currentUtteranceId) return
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
                finishUtterance(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                finishUtterance(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                finishUtterance(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                finishUtterance(utteranceId)
            }
        })
    }

    private fun finishUtterance(utteranceId: String?) {
        if (utteranceId != null && utteranceId != currentUtteranceId) return
        mainScope.launch {
            if (utteranceId != null && utteranceId != currentUtteranceId) return@launch
            _isSpeaking.value = false
            onWordIndexCallback?.invoke(-1)
            val done = onSentenceDoneCallback
            onSentenceDoneCallback = null
            done?.invoke()
        }
    }

    fun speakSentence(
        sentence: String,
        speechRate: Float = 1.0f,
        onWordIndex: (Int) -> Unit = {},
        onDone: () -> Unit = {}
    ) {
        if (!isReady) {
            retryInitIfNeeded()
            onDone()
            return
        }
        val utteranceId = UUID.randomUUID().toString()
        currentUtteranceId = utteranceId
        activeWordRanges = computeWordRanges(sentence)
        onWordIndexCallback = onWordIndex
        onSentenceDoneCallback = onDone

        tts?.setSpeechRate(speechRate)
        val res = tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            ?: TextToSpeech.ERROR
        if (res == TextToSpeech.ERROR) {
            currentUtteranceId = null
            onSentenceDoneCallback = null
            onDone()
            return
        }

        // Fallback highlighting for API < 26 where onRangeStart is unavailable
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            onWordIndex(0)
        }
    }

    fun speakWord(
        word: String,
        speechRate: Float = 0.9f,
        onDone: () -> Unit = {}
    ): Boolean {
        if (word.isBlank()) {
            onDone()
            return false
        }
        if (!isReady) {
            retryInitIfNeeded()
            onDone()
            return false
        }
        val utteranceId = UUID.randomUUID().toString()
        currentUtteranceId = utteranceId
        activeWordRanges = emptyList()
        onWordIndexCallback = null
        onSentenceDoneCallback = onDone
        tts?.setSpeechRate(speechRate)
        val res = tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            ?: TextToSpeech.ERROR
        if (res == TextToSpeech.ERROR) {
            currentUtteranceId = null
            onSentenceDoneCallback = null
            onDone()
            return false
        }
        return true
    }

    fun stop() {
        currentUtteranceId = null
        onWordIndexCallback = null
        val pendingDone = onSentenceDoneCallback
        onSentenceDoneCallback = null
        tts?.stop()
        _isSpeaking.value = false
        pendingDone?.invoke()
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

    companion object {
        const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
        const val TTS_SETTINGS_ACTION = "com.android.settings.TTS_SETTINGS"

        internal fun isGoogleTtsInstalled(context: Context): Boolean {
            val pm = context.packageManager
            val services = runCatching {
                pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            }.getOrDefault(emptyList())
            if (services.any { it.serviceInfo?.packageName == GOOGLE_TTS_PACKAGE }) {
                return true
            }
            return runCatching {
                pm.getPackageInfo(GOOGLE_TTS_PACKAGE, 0) != null
            }.getOrDefault(false)
        }
    }
}
