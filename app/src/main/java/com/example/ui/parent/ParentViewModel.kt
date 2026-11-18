package com.example.ui.parent

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiProvider
import com.example.data.ai.GeminiRequestBuilder
import com.example.data.ai.ModelConnectionResult
import com.example.data.ai.ResolvedModelUsage
import com.example.data.local.AppRepository
import com.example.data.local.DayPracticeUi
import com.example.data.local.db.ReadingSessionSummaryEntity
import com.example.data.local.db.WordBankEntity
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.model.DictationCategory
import com.example.domain.model.DictationMode
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.SpeechEngineMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CategoryBreakdownItem(
    val categoryLabel: String,
    val count: Int,
    val examples: List<String>
)

data class ParentUiState(
    val isUnlocked: Boolean = false,
    val isPinSet: Boolean = false,
    val pinError: String? = null,
    val settings: AppSettings = AppSettings(),
    val currentReadingLevel: Int = 1,
    val currentDictationLevel: Int = 1,
    val last14Days: List<DayPracticeUi> = emptyList(),
    val readingSummaries: List<ReadingSessionSummaryEntity> = emptyList(),
    val categoryBreakdowns: List<CategoryBreakdownItem> = emptyList(),
    val wordBank: List<WordBankEntity> = emptyList(),
    val totalOverrides: Int = 0,
    val isApi33Plus: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val statusMessage: String? = null,
    val isTestingConnection: Boolean = false,
    val connectionTestResults: List<ModelConnectionResult> = emptyList(),
    val resolvedModels: List<ResolvedModelUsage> = emptyList(),
    val isLoadingSmartSummary: Boolean = false,
    val smartSummaryText: String? = null,
    val smartSummaryError: String? = null
)

class ParentViewModel(
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val aiProvider: AiProvider
) : ViewModel() {

    private val isUnlocked = MutableStateFlow(false)
    private val pinError = MutableStateFlow<String?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val connectionTestState = MutableStateFlow(ConnectionTestBundle())
    private val smartSummaryState = MutableStateFlow(SmartSummaryBundle())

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
        aiProvider.resolvedModels
    ) { connTest, smartSummary, resolved ->
        Triple(connTest, smartSummary, resolved)
    }

    val uiState: StateFlow<ParentUiState> = combine(
        coreFlows,
        dataFlows,
        repository.observeProgressMap(),
        auxFlows
    ) { core, data, progressMap, (connTest, smartSummary, resolvedMap) ->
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

        ParentUiState(
            isUnlocked = core.unlocked,
            isPinSet = core.settings.isPinSet,
            pinError = core.err,
            settings = core.settings,
            currentReadingLevel = readingLevel,
            currentDictationLevel = dictLevel,
            last14Days = data.days,
            readingSummaries = data.summaries,
            categoryBreakdowns = groupedMistakes,
            wordBank = data.bank,
            totalOverrides = data.overrides,
            statusMessage = core.msg,
            isTestingConnection = connTest.isTesting,
            connectionTestResults = connTest.results,
            resolvedModels = resolvedMap.values.toList(),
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
        }
    }

    fun saveApiKey(rawKey: String) {
        viewModelScope.launch {
            settingsDataStore.setApiKey(rawKey)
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
            }
            val results = runConnectionProbesSafely(config)
            connectionTestState.value = ConnectionTestBundle(isTesting = false, results = results)
            if (isConnectionSufficient(results, config)) {
                settingsDataStore.activateAiAndBothMode()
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

    fun clearStatusMessage() {
        statusMessage.value = null
    }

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
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val aiProvider: AiProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ParentViewModel(repository, settingsDataStore, aiProvider) as T
        }
    }
}
