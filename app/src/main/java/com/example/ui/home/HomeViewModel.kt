package com.example.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.content.BundledContent
import com.example.data.local.AppRepository
import com.example.data.local.db.TextProgressEntity
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.model.DictationMode
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.MasteryConfig
import com.example.domain.model.StoryText
import com.example.domain.practice.PracticeGoalLogic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LevelTab {
    READING,
    DICTATION
}

data class HomeUiState(
    val levels: List<Int> = emptyList(),
    val textsByLevel: Map<Int, List<StoryText>> = emptyMap(),
    val progressMap: Map<String, TextProgressEntity> = emptyMap(),
    val bundledCoverUris: Map<String, String> = emptyMap(),
    val unlockedLevels: Set<Int> = setOf(1),
    val todayMinutes: Int = 0,
    val dailyGoalMinutes: Int = MasteryConfig.DAILY_GOAL_MINUTES,
    val streakDays: Int = 0,
    val showOptionalAiCard: Boolean = false,
    val imageModel: String = GeminiModelsConfig().imageModel,
    val selectedTabByLevel: Map<Int, LevelTab> = emptyMap()
)

class HomeViewModel(
    private val repository: AppRepository,
    private val settingsDataStore: SettingsDataStore,
    private val bundledContent: BundledContent
) : ViewModel() {

    private val allLevels: List<Int> = repository.allTexts
        .map { it.level }
        .distinct()
        .sorted()
        .ifEmpty { listOf(1) }

    private val bundledCoversById: Map<String, String> = repository.allTexts
        .mapNotNull { story -> bundledContent.coverUri(story.id)?.let { story.id to it } }
        .toMap()

    private val selectedTabs = MutableStateFlow(
        allLevels.associateWith { LevelTab.READING }
    )

    val uiState: StateFlow<HomeUiState> = combine(
        repository.observeProgressMap(),
        repository.observeUnlockedLevels(),
        repository.observeDailyMinutesMap(),
        selectedTabs,
        settingsDataStore.settingsFlow
    ) { progressMap, unlockedLevels, dailyMinutesMap, tabs, settings ->
        val grouped = repository.allTexts.groupBy { it.level }
        val todayIso = repository.currentDateIso()
        val todayMinutes = dailyMinutesMap[todayIso] ?: 0
        val streak = PracticeGoalLogic.calculatePracticeStreak(
            todayIso = todayIso,
            minutesByDate = dailyMinutesMap,
            goalMinutes = settings.dailyGoalMinutes,
            practiceDays = settings.practiceDays
        )
        HomeUiState(
            levels = allLevels,
            textsByLevel = grouped,
            progressMap = progressMap,
            bundledCoverUris = bundledCoversById,
            unlockedLevels = unlockedLevels,
            todayMinutes = todayMinutes,
            dailyGoalMinutes = settings.dailyGoalMinutes,
            streakDays = streak,
            showOptionalAiCard = (!settings.hasApiKey || !settings.aiEnabled) && !settings.aiHintDismissed,
            imageModel = settings.modelsConfig.imageModel,
            selectedTabByLevel = tabs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState(
            levels = allLevels,
            textsByLevel = repository.allTexts.groupBy { it.level },
            bundledCoverUris = bundledCoversById,
            selectedTabByLevel = allLevels.associateWith { LevelTab.READING }
        )
    )

    fun dismissOptionalAiCard() {
        viewModelScope.launch {
            settingsDataStore.dismissAiHint()
        }
    }

    fun selectTab(level: Int, tab: LevelTab) {
        selectedTabs.value = selectedTabs.value.toMutableMap().apply {
            put(level, tab)
        }
    }

    fun isDictationModeUnlocked(textId: String, mode: DictationMode, progressMap: Map<String, TextProgressEntity>): Boolean {
        if (mode == DictationMode.COPIED) return true
        val passedModes = progressMap[textId]?.passedDictationModesCsv
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
        val prevMode = DictationMode.entries.firstOrNull { it.order == mode.order - 1 } ?: return true
        return passedModes.contains(prevMode.name)
    }

    class Factory(
        private val repository: AppRepository,
        private val settingsDataStore: SettingsDataStore,
        private val bundledContent: BundledContent
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(repository, settingsDataStore, bundledContent) as T
        }
    }
}
