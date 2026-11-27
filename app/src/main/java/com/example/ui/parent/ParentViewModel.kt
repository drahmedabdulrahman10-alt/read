package com.example.ui.parent

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.ai.GeminiRequestBuilder
import com.example.data.ai.GeminiTtsQuotaState
import com.example.data.ai.ModelConnectionResult
import com.example.data.ai.ResolvedModelUsage
import com.example.data.local.AppRepository
import com.example.data.local.DayPracticeUi
import com.example.data.local.db.ReadingSessionSummaryEntity
import com.example.data.local.db.WordBankEntity
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.reminder.ReminderNotificationHelper
import com.example.data.reminder.ReminderScheduler
import com.example.domain.model.DictationCategory
import com.example.domain.model.DictationMode
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.PracticeDay
import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.SpeechEngineMode
import com.example.domain.practice.ErrorPatternItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CategoryBreakdownItem(
    val categoryLabel: String,
    val count: Int,
    val examples: List<String>
)

data class RecentReadingSessionUi(
    val id: Long,
    val timestamp: Long,
    val storyTitle: String,
    val accuracy: Float,
    val wcpm: Float,
    val isHumanGraded: Boolean
)

data class ParentUiState(
    val isUnlocked: Boolean = false,
    val isPinSet: Boolean = false,
    val pinError: String? = null,
    val settings: AppSettings = AppSettings(),
    val currentReadingLevel: Int = 1,
    val currentDictationLevel: Int = 1,
    val last7Days: List<DayPracticeUi> = emptyList(),
    val last14Days: List<DayPracticeUi> = emptyList(),
    val readingSummaries: List<ReadingSessionSummaryEntity> = emptyList(),
    val recentReadingSessions: List<RecentReadingSessionUi> = emptyList(),
    val humanPassedStoryTitles: List<String> = emptyList(),
    val errorPatterns: List<ErrorPatternItem> = emptyList(),
    val categoryBreakdowns: List<CategoryBreakdownItem> = emptyList(),
    val wordBank: List<WordBankEntity> = emptyList(),
    val totalOverrides: Int = 0,
    val isApi33Plus: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val notificationPermissionDenied: Boolean = false,
    val statusMessage: String? = null,
    val isTestingConnection: Boolean = false,
    val connectionTestResults: List<ModelConnectionResult> = emptyList(),
    val resolvedModels: List<ResolvedModelUsage> = emptyList(),
    val ttsQuotaNoteAr: String? = null,
    val isLoadingSmartSummary: Boolean = false,
    val smartSummaryText: String? = null,
    val smartSummaryError: String? = null
)

class ParentViewModel(
    private val appContext: Context,
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val aiProvider: AiProvider
) : ViewModel() {

    private val isUnlocked = MutableStateFlow(false)
    private val pinError = MutableStateFlow<String?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val notificationPermissionDenied = MutableStateFlow(false)
    private val connectionTestState = MutableStateFlow(ConnectionTestBundle())
    private val smartSummaryState = MutableStateFlow(SmartSummaryBundle())
    private val consentPromptRequested = MutableStateFlow(false)

    /** True while the consent notice dialog should be shown (AI on, key present, no consent yet). */
    val showChildDataConsentPrompt: StateFlow<Boolean> = combine(
        consentPromptRequested,
        settingsDataStore.settingsFlow
    ) { requested, settings ->
        requested && settings.aiEnabled && settings.hasApiKey && !settings.childDataAiConsent
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    private val coreFlows = combine(
        isUnlocked,
        pinError,
        statusMessage,
        settingsDataStore.settingsFlow,
        repository.observeUnlockedLevels()
    ) { unlocked, err, msg, settings, unlockedLevels ->
        CoreBundle(unlocked, err, msg, settings, unlockedLevels)
    }

    private val dataFlows = combine(
        repository.observeLast14DaysPractice(),
        repository.observeReadingSummaries(),
        repository.observeDictationMistakes(),
        repository.observeWordBank(),
        repository.observeTotalOverrides()
    ) { days, summaries, mistakes, bank, overrides ->
        DataBundle(days, summaries, mistakes, bank, overrides)
    }

    private val auxFlows = combine(
        connectionTestState,
        smartSummaryState,
        aiProvider.resolvedModels,
        aiProvider.ttsQuotaState,
        combine(
            repository.observeLast7DaysPractice(),
            notificationPermissionDenied,
            repository.observeErrorPatterns()
        ) { d, n, p -> Triple(d, n, p) }
    ) { connTest, smartSummary, resolved, ttsQuota, (days7, notifDenied, patterns) ->
        AuxBundle(connTest, smartSummary, resolved, ttsQuota, days7, notifDenied, patterns)
    }

    val uiState: StateFlow<ParentUiState> = combine(
        coreFlows,
        dataFlows,
        repository.observeProgressMap(),
        auxFlows
    ) { core, data, progressMap, aux ->
        val connTest = aux.connTest
        val smartSummary = aux.smartSummary
        val resolvedMap = aux.resolvedMap
        val readingLevel = core.unlockedLevels.maxOrNull() ?: 1
        val dictLevel = repository.allTexts
            .filter { text ->
                val modes = progressMap[text.id]?.passedDictationModesCsv.orEmpty()
                modes.contains(DictationMode.COPIED.name)
            }
            .maxOfOrNull { it.level }
            ?.coerceAtLeast(1) ?: 1

        val groupedMistakes = data.mistakes
            .filter { !it.wasOverridden }
            .groupBy { it.categoryName }
            .map { (catName, list) ->
                val label = DictationCategory.entries.firstOrNull { it.name == catName }?.labelAr ?: catName
                CategoryBreakdownItem(
                    categoryLabel = label,
                    count = list.size,
                    examples = list.map { "${it.typedWord} ← ${it.expectedWord}" }.distinct().take(3)
                )
            }
            .sortedByDescending { it.count }

        val titlesById = repository.allTexts.associate { it.id to it.title }
        val recentSessions = data.summaries
            .takeLast(8)
            .reversed()
            .map { s ->
                RecentReadingSessionUi(
                    id = s.id,
                    timestamp = s.timestamp,
                    storyTitle = titlesById[s.textId] ?: s.textId,
                    accuracy = s.accuracy,
                    wcpm = s.wcpm,
                    isHumanGraded = s.isHumanGraded
                )
            }
        val humanPassedTitles = repository.allTexts
            .filter { progressMap[it.id]?.passedReading == true && progressMap[it.id]?.passedByHuman == true }
            .map { it.title }

        ParentUiState(
            isUnlocked = core.unlocked,
            isPinSet = core.settings.isPinSet,
            pinError = core.err,
            settings = core.settings,
            currentReadingLevel = readingLevel,
            currentDictationLevel = dictLevel,
            last7Days = aux.last7Days,
            last14Days = data.days,
            readingSummaries = data.summaries,
            recentReadingSessions = recentSessions,
            humanPassedStoryTitles = humanPassedTitles,
            errorPatterns = aux.errorPatterns,
            categoryBreakdowns = groupedMistakes,
            wordBank = data.bank,
            totalOverrides = data.overrides,
            notificationPermissionDenied = aux.notifDenied,
            statusMessage = core.msg,
            isTestingConnection = connTest.isTesting,
            connectionTestResults = connTest.results,
            resolvedModels = resolvedMap.values.toList(),
            ttsQuotaNoteAr = aux.ttsQuota.activeNoteAr(),
            isLoadingSmartSummary = smartSummary.isLoading,
            smartSummaryText = smartSummary.summaryText,
            smartSummaryError = smartSummary.errorAr
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ParentUiState()
    )

    fun submitPin(pin: String, confirmPin: String? = null) {
        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) {
            pinError.value = "يرجى إدخال رمز مكوّن من 4 أرقام."
            return
        }

        viewModelScope.launch {
            if (!uiState.value.isPinSet) {
                if (confirmPin != null && clean != confirmPin.trim()) {
                    pinError.value = "الرمزان غير متطابقين."
                    return@launch
                }
                settingsDataStore.setParentPin(clean)
                pinError.value = null
                isUnlocked.value = true
            } else {
                val ok = settingsDataStore.verifyParentPin(clean)
                if (ok) {
                    pinError.value = null
                    isUnlocked.value = true
                } else {
                    pinError.value = "الرمز غير صحيح."
                }
            }
        }
    }

    fun lockArea() {
        isUnlocked.value = false
    }

    fun setAiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAiEnabled(enabled)
            if (enabled) consentPromptRequested.value = true
        }
    }

    /** Parent's explicit choice about sending the child's voice/photos to Gemini. Effective immediately. */
    fun setChildDataAiConsent(consent: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setChildDataAiConsent(consent)
            consentPromptRequested.value = false
        }
    }

    /** "لاحقًا": keeps AI features that don't need child data working; consent stays off. */
    fun postponeChildDataConsentPrompt() {
        consentPromptRequested.value = false
    }

    fun saveApiKey(rawKey: String) {
        viewModelScope.launch {
            settingsDataStore.setApiKey(rawKey)
            if (rawKey.isNotBlank()) consentPromptRequested.value = true
            aiProvider.resetTtsQuotaCooldown()
            connectionTestState.value = ConnectionTestBundle()
            statusMessage.value = if (rawKey.isBlank()) {
                "تم مسح مفتاح Gemini وإيقاف الذكاء الاصطناعي."
            } else {
                "تم حفظ المفتاح مشفّرًا؛ اضغط «اختبار الاتصال» للتحقق وتفعيل وضع «الاثنان»."
            }
        }
    }

    fun activateAiOnboarding(
        rawKeyInput: String,
        config: GeminiModelsConfig = uiState.value.settings.modelsConfig
    ) {
        if (connectionTestState.value.isTesting) return
        connectionTestState.value = ConnectionTestBundle(isTesting = true, results = emptyList())
        viewModelScope.launch {
            val trimmed = rawKeyInput.trim()
            if (trimmed.isNotEmpty()) {
                settingsDataStore.setApiKey(trimmed)
                aiProvider.resetTtsQuotaCooldown()
            }
            val results = runConnectionProbesSafely(config)
            connectionTestState.value = ConnectionTestBundle(isTesting = false, results = results)
            if (isConnectionSufficient(results, config)) {
                settingsDataStore.activateAiAndBothMode()
                consentPromptRequested.value = true
                statusMessage.value = "تم تفعيل الذكاء الاصطناعي وضبط الاستماع على وضع «الاثنان» تلقائيًا."
            } else {
                statusMessage.value = "تعذّر تفعيل الذكاء الاصطناعي؛ تحقّق من صحة المفتاح والاتصال بالإنترنت."
            }
        }
    }

    fun testConnection(config: GeminiModelsConfig = uiState.value.settings.modelsConfig) {
        if (connectionTestState.value.isTesting) return
        connectionTestState.value = ConnectionTestBundle(isTesting = true, results = emptyList())
        viewModelScope.launch {
            val results = runConnectionProbesSafely(config)
            connectionTestState.value = ConnectionTestBundle(isTesting = false, results = results)
            if (isConnectionSufficient(results, config)) {
                settingsDataStore.activateAiAndBothMode()
                consentPromptRequested.value = true
                statusMessage.value = "نجح الاتصال! تم تفعيل الذكاء الاصطناعي وضبط الاستماع على وضع «الاثنان»."
            }
        }
    }

    private suspend fun runConnectionProbesSafely(config: GeminiModelsConfig): List<ModelConnectionResult> {
        return try {
            aiProvider.testModelsConnection(config)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            listOf(
                ModelConnectionResult(
                    modelId = "Gemini",
                    isWorking = false,
                    errorAr = "تعذّر إتمام اختبار الاتصال حاليًا."
                )
            )
        }
    }

    private fun isConnectionSufficient(
        results: List<ModelConnectionResult>,
        config: GeminiModelsConfig
    ): Boolean {
        if (results.isEmpty()) return false
        if (results.all { it.isWorking }) return true
        val defaults = GeminiModelsConfig()
        val primaryTextModel = GeminiRequestBuilder.cleanModelId(
            config.transcriptionModel.trim().ifBlank { defaults.transcriptionModel }
        )
        return results.any { it.modelId == primaryTextModel && it.isWorking }
    }

    fun requestSmartSummary() {
        if (smartSummaryState.value.isLoading) return
        smartSummaryState.value = SmartSummaryBundle(
            isLoading = true,
            summaryText = smartSummaryState.value.summaryText,
            errorAr = null
        )
        viewModelScope.launch {
            try {
                val report = repository.buildLast14DaysMistakesReport()
                val modelId = uiState.value.settings.modelsConfig.coachModel
                aiProvider.generateParentSmartSummary(report, modelId)
                    .onSuccess { summary ->
                        if (summary.isNotBlank()) {
                            smartSummaryState.value = SmartSummaryBundle(
                                isLoading = false,
                                summaryText = summary,
                                errorAr = null
                            )
                        } else {
                            smartSummaryState.value = SmartSummaryBundle(
                                isLoading = false,
                                summaryText = null,
                                errorAr = "لم يُرجع الملخّص الذكي نصًا واضحًا، حاول مجددًا."
                            )
                        }
                    }
                    .onFailure { err ->
                        smartSummaryState.value = SmartSummaryBundle(
                            isLoading = false,
                            summaryText = smartSummaryState.value.summaryText,
                            errorAr = err.message ?: "تعذّر إعداد الملخّص الذكي حاليًا."
                        )
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                smartSummaryState.value = SmartSummaryBundle(
                    isLoading = false,
                    summaryText = smartSummaryState.value.summaryText,
                    errorAr = "تعذّر إعداد الملخّص الذكي حاليًا."
                )
            }
        }
    }

    fun setEngineMode(mode: SpeechEngineMode) {
        viewModelScope.launch {
            settingsDataStore.setEngineMode(mode)
        }
    }

    fun setReadingListenerDefault(preference: ReadingListenerDefaultPreference) {
        viewModelScope.launch {
            settingsDataStore.setReadingListenerDefault(preference)
        }
    }

    fun setStoryTextSize(sizeSp: Float) {
        viewModelScope.launch {
            settingsDataStore.setStoryTextSizeSp(sizeSp)
        }
    }

    fun saveModelsConfig(config: GeminiModelsConfig) {
        viewModelScope.launch {
            settingsDataStore.setModelsConfig(config)
            statusMessage.value = "تم تحديث أسماء نماذج Gemini."
        }
    }

    fun removeWordFromBank(word: String) {
        viewModelScope.launch {
            repository.removeWordFromBank(word)
        }
    }

    fun resetProgress() {
        viewModelScope.launch {
            repository.resetAllProgress()
            smartSummaryState.value = SmartSummaryBundle()
            statusMessage.value = "تمت إعادة ضبط جميع السجلات والتقدم."
        }
    }

    fun setDailyGoalRounds(rounds: Int) {
        viewModelScope.launch {
            settingsDataStore.setDailyGoalRounds(rounds)
        }
    }

    fun setAdvancedDictationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAdvancedDictationEnabled(enabled)
        }
    }

    fun setKeepDiagnosticRecordings(keep: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setKeepDiagnosticRecordings(keep)
            repository.cleanupPrivacyMedia(keepDiagnosticRecordings = keep)
            statusMessage.value = if (keep) {
                "تم تفعيل الاحتفاظ بالتسجيلات للتشخيص لمدة 7 أيام ثم تُحذَف تلقائيًا."
            } else {
                "تم إيقاف الاحتفاظ بالتسجيلات وحذف جميع الملفات الصوتية المخزّنة فورًا."
            }
        }
    }

    fun togglePracticeDay(day: PracticeDay) {
        viewModelScope.launch {
            val current = settingsDataStore.settingsFlow.first().practiceDays
            val updated = if (day in current) current - day else current + day
            settingsDataStore.setPracticeDays(updated)
            ReminderScheduler.scheduleOrCancel(appContext, settingsDataStore.settingsFlow.first())
        }
    }

    fun setReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                notificationPermissionDenied.value = false
            }
            settingsDataStore.setReminderEnabled(enabled)
            ReminderScheduler.scheduleOrCancel(appContext, settingsDataStore.settingsFlow.first())
        }
    }

    fun onNotificationPermissionDenied() {
        notificationPermissionDenied.value = true
        viewModelScope.launch {
            settingsDataStore.setReminderEnabled(false)
            ReminderScheduler.scheduleOrCancel(appContext, settingsDataStore.settingsFlow.first())
        }
    }

    fun clearNotificationPermissionDenied() {
        notificationPermissionDenied.value = false
    }

    fun setReminderTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            settingsDataStore.setReminderTime(hour, minute)
            ReminderScheduler.scheduleOrCancel(appContext, settingsDataStore.settingsFlow.first())
        }
    }

    fun sendTestReminder() {
        viewModelScope.launch {
            val settings = settingsDataStore.settingsFlow.first()
            if (!ReminderNotificationHelper.hasNotificationPermission(appContext)) {
                notificationPermissionDenied.value = true
                return@launch
            }
            val todayRounds = repository.getTodayRoundsSnapshot()
            if (todayRounds >= settings.dailyGoalRounds) {
                statusMessage.value = "تحقّق الهدف اليومي بالفعل اليوم ($todayRounds من ${settings.dailyGoalRounds} جولات)، لذلك لا يظهر التذكير التلقائي عند اكتمال الهدف."
            } else {
                val shown = ReminderNotificationHelper.showDailyReminderNotification(
                    context = appContext,
                    todayRounds = todayRounds,
                    dailyGoalRounds = settings.dailyGoalRounds
                )
                statusMessage.value = if (shown) {
                    "أُرسل إشعار التذكير التجريبي الآن — يمكنك سحب شريط الإشعارات والضغط عليه."
                } else {
                    "تعذّر عرض الإشعار؛ تحقّق من تفعيل إشعارات التطبيق في النظام."
                }
            }
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    private data class AuxBundle(
        val connTest: ConnectionTestBundle,
        val smartSummary: SmartSummaryBundle,
        val resolvedMap: Map<String, ResolvedModelUsage>,
        val ttsQuota: GeminiTtsQuotaState,
        val last7Days: List<DayPracticeUi>,
        val notifDenied: Boolean,
        val errorPatterns: List<ErrorPatternItem>
    )

    private data class CoreBundle(
        val unlocked: Boolean,
        val err: String?,
        val msg: String?,
        val settings: AppSettings,
        val unlockedLevels: Set<Int>
    )

    private data class DataBundle(
        val days: List<DayPracticeUi>,
        val summaries: List<ReadingSessionSummaryEntity>,
        val mistakes: List<com.example.data.local.db.DictationMistakeEntity>,
        val bank: List<WordBankEntity>,
        val overrides: Int
    )

    private data class ConnectionTestBundle(
        val isTesting: Boolean = false,
        val results: List<ModelConnectionResult> = emptyList()
    )

    private data class SmartSummaryBundle(
        val isLoading: Boolean = false,
        val summaryText: String? = null,
        val errorAr: String? = null
    )

    class Factory(
        private val context: Context,
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val aiProvider: AiProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ParentViewModel(
                appContext = context.applicationContext,
                repository = repository,
                settingsDataStore = settingsDataStore,
                aiProvider = aiProvider
            ) as T
        }
    }
}
