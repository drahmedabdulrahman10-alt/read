package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.ai.GeminiRequestBuilder
import com.example.data.local.db.TextProgressEntity
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.domain.model.StoryText
import com.example.domain.practice.PracticeGoalLogic
import com.example.ui.components.UnreviewedBadge
import com.example.ui.theme.CalmAmber
import com.example.ui.theme.CalmAmberContainer
import com.example.ui.theme.CalmGreen
import com.example.ui.theme.CalmGreenContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmOffWhite
import com.example.ui.theme.WarmSurface
import com.example.ui.theme.WarmSurfaceVariant
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenReading: (String, Int) -> Unit,
    onOpenDictation: (String, DictationMode, DictationInputMethod) -> Unit,
    onOpenParent: (Boolean) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        containerColor = WarmOffWhite,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = WarmOffWhite,
                    titleContentColor = DeepNavy
                ),
                title = {
                    Column {
                        Text(
                            text = "قراءة وإملاء",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "جولات قصيرة ومريحة",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedNavy
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onOpenParent(false) },
                        modifier = Modifier.testTag("parent_area_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "منطقة وليّ الأمر",
                            tint = DeepNavy
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    DailyGoalBanner(
                        todayRounds = state.todayRounds,
                        goalRounds = state.dailyGoalRounds,
                        streakDays = state.streakDays
                    )
                }

                state.levels.forEach { level ->
                    val unlocked = level in state.unlockedLevels
                    val texts = state.textsByLevel[level].orEmpty()
                    val selectedTab = state.selectedTabByLevel[level] ?: LevelTab.READING

                    item(key = "level_$level") {
                        LevelPathCard(
                            level = level,
                            unlocked = unlocked,
                            selectedTab = selectedTab,
                            texts = texts,
                            progressMap = state.progressMap,
                            bundledCoverUris = state.bundledCoverUris,
                            illustrationsDir = File(context.filesDir, "illustrations"),
                            imageModel = state.imageModel,
                            advancedDictationEnabled = state.advancedDictationEnabled,
                            onSelectTab = { tab -> viewModel.selectTab(level, tab) },
                            onOpenReading = onOpenReading,
                            isDictationModeUnlocked = { textId, mode ->
                                viewModel.isDictationModeUnlocked(textId, mode, state.progressMap)
                            },
                            onOpenDictation = onOpenDictation
                        )
                    }
                }
                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun DailyGoalBanner(
    todayRounds: Int,
    goalRounds: Int,
    streakDays: Int
) {
    val effectiveGoal = goalRounds.coerceAtLeast(1)
    val goalMet = todayRounds >= effectiveGoal
    val progress = (todayRounds.toFloat() / effectiveGoal).coerceIn(0f, 1f)
    val accentColor = if (goalMet) CalmGreen else LearnerBlue

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_daily_goal_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, if (goalMet) CalmGreen.copy(alpha = 0.45f) else WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(56.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("home_daily_goal_ring"),
                        color = accentColor,
                        trackColor = WarmSurfaceVariant,
                        strokeWidth = 5.5.dp,
                        strokeCap = StrokeCap.Round
                    )
                    if (goalMet) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "تحقق الهدف اليومي",
                            tint = CalmGreen,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Timer,
                            contentDescription = null,
                            tint = LearnerBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "اليوم: $todayRounds من $effectiveGoal جولات",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = DeepNavy,
                        modifier = Modifier.testTag("home_daily_goal_text")
                    )

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = accentColor,
                        trackColor = WarmSurfaceVariant
                    )

                    Surface(
                        color = if (streakDays > 0) CalmAmberContainer else WarmSurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (streakDays > 0) CalmAmber.copy(alpha = 0.35f) else WarmBorder
                        ),
                        modifier = Modifier.testTag("home_streak_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LocalFireDepartment,
                                contentDescription = null,
                                tint = if (streakDays > 0) CalmAmber else MutedNavy,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = PracticeGoalLogic.formatStreakLabelAr(streakDays),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (streakDays > 0) CalmAmber else MutedNavy,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (goalMet) {
                Surface(
                    color = CalmGreenContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_goal_met_message")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = CalmGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "أحسنت! أتممتَ جولات اليوم — يمكنك التوقّف وأنت فخور بإنجازك.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CalmGreen,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
                Text(
                    text = "كل جولة 3–4 دقائق فقط: 3 جمل قراءة + كلمتا إملاء.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedNavy
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LevelPathCard(
    level: Int,
    unlocked: Boolean,
    selectedTab: LevelTab,
    texts: List<StoryText>,
    progressMap: Map<String, TextProgressEntity>,
    bundledCoverUris: Map<String, String>,
    illustrationsDir: File,
    imageModel: String,
    advancedDictationEnabled: Boolean,
    onSelectTab: (LevelTab) -> Unit,
    onOpenReading: (String, Int) -> Unit,
    isDictationModeUnlocked: (String, DictationMode) -> Boolean,
    onOpenDictation: (String, DictationMode, DictationInputMethod) -> Unit
) {
    val levelTitle = when (level) {
        1 -> "المستوى الأول · البداية الواضحة"
        2 -> "المستوى الثاني · الطلاقة والدقّة"
        3 -> "المستوى الثالث · القراءة دون تشكيل"
        4 -> "المستوى الرابع · قراءة مستقلة"
        5 -> "المستوى الخامس · نصوص معلوماتية"
        else -> "المستوى $level"
    }

    val passedCount = texts.count { progressMap[it.id]?.passedReading == true }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("level_card_$level"),
        colors = CardDefaults.cardColors(
            containerColor = if (unlocked) WarmSurface else WarmSurfaceVariant.copy(alpha = 0.7f)
        ),
        border = BorderStroke(
            width = if (unlocked) 1.5.dp else 1.dp,
            color = if (unlocked) LearnerBlue.copy(alpha = 0.35f) else WarmBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (unlocked) LearnerBlueContainer else WarmBorder),
                    contentAlignment = Alignment.Center
                ) {
                    if (unlocked) {
                        Text(
                            text = "$level",
                            style = MaterialTheme.typography.titleMedium,
                            color = LearnerBlue,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "مستوى مغلق",
                            tint = MutedNavy,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = levelTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = DeepNavy
                    )
                    Text(
                        text = if (unlocked) {
                            "أُنجِز $passedCount من ${texts.size} نصوص"
                        } else {
                            "يُفتح بعد إتمام نصوص المستوى السابق"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedNavy
                    )
                }
            }

            if (unlocked) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedTab == LevelTab.READING,
                        onClick = { onSelectTab(LevelTab.READING) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.testTag("level_${level}_tab_reading")
                    ) {
                        Text("الجولات (قراءة)")
                    }
                    SegmentedButton(
                        selected = selectedTab == LevelTab.DICTATION,
                        onClick = { onSelectTab(LevelTab.DICTATION) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.EditNote,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.testTag("level_${level}_tab_dictation")
                    ) {
                        Text("الإملاء")
                    }
                }

                if (selectedTab == LevelTab.READING) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        texts.forEach { text ->
                            val progress = progressMap[text.id]
                            val cachedFile = GeminiRequestBuilder.resolveIllustrationCacheFile(
                                cacheDir = illustrationsDir,
                                textId = text.id,
                                title = text.title,
                                storyText = text.fullText,
                                modelId = imageModel,
                                evictStale = false
                            )
                            val hasCachedIllust = cachedFile.exists() && cachedFile.length() > 0L
                            val coverModel: Any? = bundledCoverUris[text.id]
                                ?: cachedFile.takeIf { hasCachedIllust }
                            ReadingTextItem(
                                story = text,
                                progress = progress,
                                coverModel = coverModel,
                                onOpenRound = { roundIdx -> onOpenReading(text.id, roundIdx) }
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        texts.forEach { text ->
                            DictationTextModesCard(
                                story = text,
                                progress = progressMap[text.id],
                                advancedDictationEnabled = advancedDictationEnabled,
                                isModeUnlocked = { mode -> isDictationModeUnlocked(text.id, mode) },
                                onStartDictation = { mode, method ->
                                    onOpenDictation(text.id, mode, method)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingTextItem(
    story: StoryText,
    progress: TextProgressEntity?,
    coverModel: Any?,
    onOpenRound: (Int) -> Unit
) {
    val rounds = remember(story.id) { PracticeGoalLogic.splitStoryIntoRounds(story) }
    val completedRounds = remember(progress?.completedRoundsCsv) {
        progress?.completedRoundsCsv.orEmpty()
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()
    }
    val passed = progress?.passedReading == true ||
        (rounds.isNotEmpty() && rounds.all { it.roundIndex in completedRounds })
    val nextRoundIndex = rounds.firstOrNull { it.roundIndex !in completedRounds }?.roundIndex ?: 0

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reading_text_${story.id}"),
        shape = RoundedCornerShape(14.dp),
        color = WarmOffWhite,
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = "صورة ${story.title}",
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = story.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = DeepNavy
                        )
                        if (!story.reviewed) {
                            UnreviewedBadge()
                        }
                        if (passed) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "متقَن",
                                tint = CalmGreen,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    val subtitle = buildString {
                        if (story.topic.isNotBlank()) append(story.topic)
                        if (rounds.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append("الجولات: ${completedRounds.size} من ${rounds.size}")
                        }
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedNavy
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onOpenRound(nextRoundIndex) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (passed) CalmGreen else LearnerBlue
                    ),
                    modifier = Modifier.testTag("start_reading_${story.id}")
                ) {
                    Text(
                        when {
                            passed -> "مراجعة"
                            completedRounds.isNotEmpty() -> "أكمل ج${nextRoundIndex + 1}"
                            else -> "ابدأ"
                        }
                    )
                }
            }

            if (rounds.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    rounds.forEach { r ->
                        val done = r.roundIndex in completedRounds
                        FilterChip(
                            selected = done,
                            onClick = { onOpenRound(r.roundIndex) },
                            label = { Text(if (done) "جولة ${r.roundIndex + 1} ✓" else "جولة ${r.roundIndex + 1}") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CalmGreenContainer,
                                selectedLabelColor = CalmGreen
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DictationTextModesCard(
    story: StoryText,
    progress: TextProgressEntity?,
    advancedDictationEnabled: Boolean,
    isModeUnlocked: (DictationMode) -> Boolean,
    onStartDictation: (DictationMode, DictationInputMethod) -> Unit
) {
    var selectedLegacyMethod by remember { mutableStateOf(DictationInputMethod.SCREEN) }
    val legacyMethods = remember { listOf(DictationInputMethod.SCREEN, DictationInputMethod.PAPER) }
    val passedSet = progress?.passedDictationModesCsv
        ?.split(",")
        ?.filter { it.isNotBlank() }
        ?.toSet()
        .orEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = WarmOffWhite,
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = story.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = DeepNavy
                        )
                        if (!story.reviewed || story.dictationSentences.any { !it.reviewed }) {
                            UnreviewedBadge()
                        }
                    }
                    Text(
                        text = "إملاء مرحلي: اختر الحرف ← رتّب المقاطع ← اكتب الكلمة",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onStartDictation(DictationMode.AUDIO, DictationInputMethod.STAGED) },
                    modifier = Modifier.testTag("start_staged_dictation_${story.id}")
                ) {
                    Text("ابدأ")
                }
            }

            // Optional legacy full-sentence / paper-photo modes ONLY when parent enabled "وضع متقدم"
            if (advancedDictationEnabled) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("advanced_dictation_section_${story.id}")
                ) {
                    Text(
                        text = "وضع متقدم (جملة كاملة / ورق):",
                        style = MaterialTheme.typography.labelLarge,
                        color = MutedNavy
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        legacyMethods.forEach { method ->
                            FilterChip(
                                selected = selectedLegacyMethod == method,
                                onClick = { selectedLegacyMethod = method },
                                label = { Text(method.labelAr) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = LearnerBlueContainer,
                                    selectedLabelColor = LearnerBlue
                                )
                            )
                        }
                    }

                    DictationMode.entries.forEach { mode ->
                        val modeUnlocked = isModeUnlocked(mode)
                        val modeDone = passedSet.contains(mode.name)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = when {
                                        modeDone -> Icons.Filled.CheckCircle
                                        modeUnlocked -> Icons.Filled.EditNote
                                        else -> Icons.Filled.Lock
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        modeDone -> CalmGreen
                                        modeUnlocked -> LearnerBlue
                                        else -> MutedNavy
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "${mode.order + 1}. ${mode.labelAr}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (modeUnlocked) DeepNavy else MutedNavy
                                )
                            }
                            if (modeUnlocked) {
                                OutlinedButton(
                                    onClick = { onStartDictation(mode, selectedLegacyMethod) },
                                    modifier = Modifier.testTag("start_dictation_${story.id}_${mode.name}")
                                ) {
                                    Text(if (modeDone) "أعِد" else "ابدأ")
                                }
                            } else {
                                Surface(
                                    color = WarmSurfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "مقفل",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedNavy,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
