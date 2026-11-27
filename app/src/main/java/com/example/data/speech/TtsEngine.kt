package com.example.data.speech

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID

interface WordTtsDriver {
    suspend fun awaitReady(timeoutMs: Long = 3_000L): Boolean
    fun speakWord(
        word: String,
        speechRate: Float = 0.9f,
        onError: () -> Unit = {},
        onDone: () -> Unit = {}
    ): Boolean
    fun stop()
}

data class TtsDiagnostics(
    val enginePackage: String = "initializing",
    val arabicAvailability: String = "initializing",
    val chosenVoiceName: String? = null,
    val isReady: Boolean = false,
    val arabicMissingOrUnsupported: Boolean = false
)

class TtsEngine(private val context: Context) : WordTtsDriver {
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

    private val _diagnostics = MutableStateFlow(TtsDiagnostics())
    val diagnostics: StateFlow<TtsDiagnostics> = _diagnostics.asStateFlow()

    private var activeWordRanges: List<IntRange> = emptyList()
    private var onWordIndexCallback: ((Int) -> Unit)? = null
    private var onSentenceDoneCallback: (() -> Unit)? = null
    private var onUtteranceErrorCallback: (() -> Unit)? = null
    private var onRangeSupported = false

    init {
        initializeEngine()
    }

    fun retryInitIfNeeded() {
        if (!isReady && !initializing) {
            initializeEngine()
        }
    }

    override suspend fun awaitReady(timeoutMs: Long): Boolean {
        if (isReady && tts != null) return true
        if (!initializing) {
            initializeEngine()
        }
        val ready = withTimeoutOrNull(timeoutMs) {
            while (initializing) {
                delay(60L)
            }
            isReady && tts != null
        } ?: false
        return ready
    }

    private fun initializeEngine() {
        initializing = true
        mainScope.launch {
            runCatching { tts?.shutdown() }
            tts = null
            if (isGoogleTtsInstalled(appContext)) {
                initGoogleThenFallback()
            } else {
                initDefaultEngine(previousDiag = null)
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
                    if (status == TextToSpeech.SUCCESS && engine != null) {
                        val configResult = configureArabicLanguageAndVoice(engine, GOOGLE_TTS_PACKAGE)
                        if (configResult.usable) {
                            applyConfiguredEngine(engine, configResult)
                        } else {
                            val defaultPkg = runCatching { engine.defaultEngine }.getOrNull()
                            runCatching { engine.shutdown() }
                            if (!defaultPkg.isNullOrBlank() && defaultPkg != GOOGLE_TTS_PACKAGE) {
                                initDefaultEngine(previousDiag = configResult.diagnostics)
                            } else {
                                markArabicUnavailable(configResult.diagnostics)
                            }
                        }
                    } else {
                        Log.w(LOG_TAG, "TextToSpeech Google bind failed: status=$status")
                        runCatching { engine?.shutdown() }
                        initDefaultEngine(previousDiag = null)
                    }
                },
                GOOGLE_TTS_PACKAGE
            )
        } catch (e: Exception) {
            Log.w(LOG_TAG, "TextToSpeech Google init exception: ${e.message}")
            runCatching { googleEngine?.shutdown() }
            initDefaultEngine(previousDiag = null)
        }
    }

    private fun initDefaultEngine(previousDiag: TtsDiagnostics?) {
        var defaultEngine: TextToSpeech? = null
        try {
            defaultEngine = TextToSpeech(appContext) { status ->
                val engine = defaultEngine
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    val pkg = runCatching { engine.defaultEngine }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "default"
                    val configResult = configureArabicLanguageAndVoice(engine, pkg)
                    if (configResult.usable) {
                        applyConfiguredEngine(engine, configResult)
                    } else {
                        runCatching { engine.shutdown() }
                        markArabicUnavailable(previousDiag ?: configResult.diagnostics)
                    }
                } else {
                    Log.w(LOG_TAG, "TextToSpeech default bind failed: status=$status")
                    runCatching { engine?.shutdown() }
                    markArabicUnavailable(
                        previousDiag ?: TtsDiagnostics(
                            enginePackage = "none",
                            arabicAvailability = "INIT_ERROR($status)",
                            chosenVoiceName = null,
                            isReady = false,
                            arabicMissingOrUnsupported = true
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "TextToSpeech default init exception: ${e.message}")
            runCatching { defaultEngine?.shutdown() }
            markArabicUnavailable(
                previousDiag ?: TtsDiagnostics(
                    enginePackage = "none",
                    arabicAvailability = "EXCEPTION(${e.javaClass.simpleName})",
                    chosenVoiceName = null,
                    isReady = false,
                    arabicMissingOrUnsupported = true
                )
            )
        }
    }

    private data class ArabicConfigOutcome(
        val usable: Boolean,
        val diagnostics: TtsDiagnostics
    )

    private fun applyConfiguredEngine(engine: TextToSpeech, outcome: ArabicConfigOutcome) {
        runCatching {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        }
        tts = engine
        isReady = true
        initializing = false
        _ttsAvailable.value = true
        _arabicUnavailable.value = outcome.diagnostics.arabicMissingOrUnsupported
        _diagnostics.value = outcome.diagnostics.copy(isReady = true)
        setupListener(engine)
    }

    private fun markArabicUnavailable(diag: TtsDiagnostics) {
        tts = null
        isReady = false
        initializing = false
        _ttsAvailable.value = false
        _arabicUnavailable.value = true
        _diagnostics.value = diag.copy(isReady = false, arabicMissingOrUnsupported = true)
    }

    private fun configureArabicLanguageAndVoice(
        engine: TextToSpeech,
        enginePackage: String
    ): ArabicConfigOutcome {
        val localeAr = Locale("ar")
        val localeArSa = Locale("ar", "SA")
        val localeArEg = Locale("ar", "EG")
        val probedLocales = listOf(
            "ar" to localeAr,
            "ar-SA" to localeArSa,
            "ar-EG" to localeArEg
        )

        val availabilityByTag = probedLocales.map { (tag, loc) ->
            val code = runCatching { engine.isLanguageAvailable(loc) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            Triple(tag, loc, code)
        }

        val availabilitySummary = availabilityByTag.joinToString(", ") { (tag, _, code) ->
            "$tag=${availabilityCodeLabel(code)}"
        }

        val allVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val decision = decideArabicConfig(availabilityByTag, allVoices)

        if (!decision.usable) {
            Log.i(
                LOG_TAG,
                "TextToSpeech Arabic availability: engine=$enginePackage ${decision.availabilitySummary} chosenVoice=none usable=false"
            )
            return ArabicConfigOutcome(
                usable = false,
                diagnostics = TtsDiagnostics(
                    enginePackage = enginePackage,
                    arabicAvailability = decision.availabilitySummary,
                    chosenVoiceName = null,
                    isReady = false,
                    arabicMissingOrUnsupported = true
                )
            )
        }

        val targetLocale = decision.targetLocale ?: localeArSa
        runCatching { engine.setLanguage(targetLocale) }
        val chosenVoice = decision.chosenVoice
        var appliedVoiceName: String? = null
        if (chosenVoice != null) {
            val setVoiceRes = runCatching { engine.setVoice(chosenVoice) }
                .getOrDefault(TextToSpeech.ERROR)
            if (setVoiceRes == TextToSpeech.SUCCESS) {
                appliedVoiceName = chosenVoice.name
            } else {
                appliedVoiceName = runCatching { engine.voice?.name }.getOrNull() ?: chosenVoice.name
            }
        } else {
            appliedVoiceName = runCatching { engine.voice?.name }.getOrNull()
        }

        Log.i(
            LOG_TAG,
            "TextToSpeech Arabic availability: engine=$enginePackage ${decision.availabilitySummary} chosenVoice=${appliedVoiceName ?: "default"} totalArVoices=${decision.totalArabicVoices} installedArVoices=${decision.installedArabicVoices} usable=true"
        )

        return ArabicConfigOutcome(
            usable = true,
            diagnostics = TtsDiagnostics(
                enginePackage = enginePackage,
                arabicAvailability = decision.availabilitySummary,
                chosenVoiceName = appliedVoiceName,
                isReady = true,
                arabicMissingOrUnsupported = false
            )
        )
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
                finishUtterance(utteranceId, isError = false)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                finishUtterance(utteranceId, isError = true)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                finishUtterance(utteranceId, isError = true)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                finishUtterance(utteranceId, isError = false)
            }
        })
    }

    private fun finishUtterance(utteranceId: String?, isError: Boolean) {
        if (utteranceId != null && utteranceId != currentUtteranceId) return
        mainScope.launch {
            if (utteranceId != null && utteranceId != currentUtteranceId) return@launch
            _isSpeaking.value = false
            onWordIndexCallback?.invoke(-1)
            val errCb = onUtteranceErrorCallback
            val doneCb = onSentenceDoneCallback
            onUtteranceErrorCallback = null
            onSentenceDoneCallback = null
            if (isError && errCb != null) {
                errCb.invoke()
            } else {
                doneCb?.invoke()
            }
        }
    }

    fun speakSentence(
        sentence: String,
        speechRate: Float = 1.0f,
        onWordIndex: (Int) -> Unit = {},
        onDone: () -> Unit = {}
    ) {
        Log.d(
            LOG_TAG,
            "TextToSpeech speakSentence: len=${sentence.length} rate=$speechRate isReady=$isReady engine=${_diagnostics.value.enginePackage} voice=${_diagnostics.value.chosenVoiceName ?: "none"}"
        )
        if (!isReady) {
            retryInitIfNeeded()
            onDone()
            return
        }
        val utteranceId = UUID.randomUUID().toString()
        currentUtteranceId = utteranceId
        activeWordRanges = computeWordRanges(sentence)
        onWordIndexCallback = onWordIndex
        onUtteranceErrorCallback = null
        onSentenceDoneCallback = onDone

        tts?.setSpeechRate(speechRate)
        val res = tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            ?: TextToSpeech.ERROR
        if (res == TextToSpeech.ERROR) {
            Log.w(LOG_TAG, "TextToSpeech speakSentence returned ERROR")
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

    override fun speakWord(
        word: String,
        speechRate: Float,
        onError: () -> Unit,
        onDone: () -> Unit
    ): Boolean {
        Log.d(
            LOG_TAG,
            "TextToSpeech speakWord: word='$word' rate=$speechRate isReady=$isReady engine=${_diagnostics.value.enginePackage} voice=${_diagnostics.value.chosenVoiceName ?: "none"}"
        )
        if (word.isBlank()) {
            onError()
            onDone()
            return false
        }
        if (!isReady) {
            retryInitIfNeeded()
            onError()
            onDone()
            return false
        }
        val utteranceId = UUID.randomUUID().toString()
        currentUtteranceId = utteranceId
        activeWordRanges = emptyList()
        onWordIndexCallback = null
        onUtteranceErrorCallback = onError
        onSentenceDoneCallback = onDone
        tts?.setSpeechRate(speechRate)
        val res = tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            ?: TextToSpeech.ERROR
        if (res == TextToSpeech.ERROR) {
            Log.w(LOG_TAG, "TextToSpeech speakWord returned ERROR for '$word'")
            currentUtteranceId = null
            onUtteranceErrorCallback = null
            onSentenceDoneCallback = null
            onError()
            onDone()
            return false
        }
        return true
    }

    override fun stop() {
        currentUtteranceId = null
        onWordIndexCallback = null
        onUtteranceErrorCallback = null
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
        const val LOG_TAG = "QiraaTextToSpeech"
        const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
        const val TTS_SETTINGS_ACTION = "com.android.settings.TTS_SETTINGS"

        internal data class ArabicConfigDecision(
            val usable: Boolean,
            val targetLocale: Locale?,
            val chosenVoice: Voice?,
            val availabilitySummary: String,
            val arabicMissingOrUnsupported: Boolean,
            val totalArabicVoices: Int = 0,
            val installedArabicVoices: Int = 0
        )

        /**
         * Pure decision for whether an Android TTS engine can speak Arabic.
         * When [firstSupportedLocale] != null, the engine stays usable (`setLanguage(firstSupportedLocale)`)
         * even if every Arabic [Voice] carries [TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED].
         * Arabic is treated as unavailable ONLY when no locale is supported AND no installed voice exists.
         */
        internal fun decideArabicConfig(
            availabilityByTag: List<Triple<String, Locale, Int>>,
            allVoices: List<Voice>
        ): ArabicConfigDecision {
            val baseSummary = availabilityByTag.joinToString(", ") { (tag, _, code) ->
                "$tag=${availabilityCodeLabel(code)}"
            }
            val arabicVoices = allVoices.filter { v ->
                v.locale?.language?.equals("ar", ignoreCase = true) == true
            }
            val installedArabicVoices = arabicVoices.filter { v ->
                v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            }
            val chosenVoice = pickBestArabicVoice(installedArabicVoices)
            val firstSupportedLocale = availabilityByTag
                .firstOrNull { (_, _, code) -> isPositiveAvailability(code) }
                ?.second

            val allVoicesUninstalled = arabicVoices.isNotEmpty() && installedArabicVoices.isEmpty()
            val summary = if (allVoicesUninstalled && firstSupportedLocale != null) {
                "$baseSummary [voices=${arabicVoices.size}, installed=0 -> localeFallback]"
            } else {
                baseSummary
            }

            if (firstSupportedLocale == null && chosenVoice == null) {
                return ArabicConfigDecision(
                    usable = false,
                    targetLocale = null,
                    chosenVoice = null,
                    availabilitySummary = summary,
                    arabicMissingOrUnsupported = true,
                    totalArabicVoices = arabicVoices.size,
                    installedArabicVoices = installedArabicVoices.size
                )
            }

            val targetLocale = chosenVoice?.locale ?: firstSupportedLocale ?: Locale("ar", "SA")
            return ArabicConfigDecision(
                usable = true,
                targetLocale = targetLocale,
                chosenVoice = chosenVoice,
                availabilitySummary = summary,
                arabicMissingOrUnsupported = false,
                totalArabicVoices = arabicVoices.size,
                installedArabicVoices = installedArabicVoices.size
            )
        }

        internal fun isPositiveAvailability(code: Int): Boolean {
            return code >= TextToSpeech.LANG_AVAILABLE &&
                code != TextToSpeech.LANG_MISSING_DATA &&
                code != TextToSpeech.LANG_NOT_SUPPORTED
        }

        internal fun availabilityCodeLabel(code: Int): String = when (code) {
            TextToSpeech.LANG_AVAILABLE -> "LANG_AVAILABLE(0)"
            TextToSpeech.LANG_COUNTRY_AVAILABLE -> "LANG_COUNTRY_AVAILABLE(1)"
            TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE -> "LANG_COUNTRY_VAR_AVAILABLE(2)"
            TextToSpeech.LANG_MISSING_DATA -> "LANG_MISSING_DATA(-1)"
            TextToSpeech.LANG_NOT_SUPPORTED -> "LANG_NOT_SUPPORTED(-2)"
            else -> "CODE($code)"
        }

        internal fun pickBestArabicVoice(installedArabicVoices: List<Voice>): Voice? {
            if (installedArabicVoices.isEmpty()) return null
            return installedArabicVoices.sortedWith(
                compareBy<Voice>(
                    // 1. Prefer offline/local voices over network-dependent voices
                    { it.isNetworkConnectionRequired },
                    // 2. Prefer concrete voices (e.g. ar-xa-x-*-local) over generic *-language alias
                    { it.name.endsWith("-language", ignoreCase = true) },
                    // 3. Prefer standard/pan-Arabic (SA, XA, 001) and EG
                    { voice ->
                        val country = voice.locale?.country?.uppercase(Locale.ROOT).orEmpty()
                        when (country) {
                            "SA", "XA", "001", "" -> 0
                            "EG" -> 1
                            else -> 2
                        }
                    },
                    // 4. Higher quality first
                    { -it.quality },
                    // 5. Deterministic tie-breaker
                    { it.name }
                )
            ).firstOrNull()
        }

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
