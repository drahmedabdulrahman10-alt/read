package com.example.ui.parent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.reminder.ReminderNotificationHelper
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeDay
import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.SpeechEngineMode
import com.example.domain.practice.PracticeGoalLogic
import com.example.domain.reading.HUMAN_EVALUATION_LABEL_AR
import com.example.ui.components.BarDatum
import com.example.ui.components.Last7DaysGoalBarChart
import com.example.ui.components.SimpleBarChart
import com.example.ui.theme.CalmAmber
import com.example.ui.theme.CalmAmberContainer
import com.example.ui.theme.CalmGreen
import com.example.ui.theme.CalmGreenContainer
import com.example.ui.theme.CorrectionRed
import com.example.ui.theme.CorrectionRedContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.StoryArabicFontFamily
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmOffWhite
import com.example.ui.theme.WarmSurface
import kotlin.math.roundToInt

private enum class ParentTab(val labelAr: String) {
    OVERVIEW("التقدّم"),
    SETTINGS("الإعدادات")
}

internal const val CHILD_DATA_CONSENT_NOTICE_AR =
    "عند تشغيل الذكاء الاصطناعي يُرسَل صوت الطفل إلى خدمة Gemini من Google لتصحيح القراءة. " +
        "مع المفتاح المجاني قد تستخدم Google هذه البيانات لتحسين خدماتها، وقد يراجعها موظفون. " +
        "مع مفتاح مدفوع (مفعّل عليه الفوترة) لا تُستخدم للتدريب. " +
        "لا يُرسل أي شيء قبل موافقتك."
internal const val CHILD_DATA_CONSENT_SWITCH_LABEL_AR = "أوافق على إرسال صوت الطفل إلى Gemini"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentAreaScreen(
    viewModel: ParentViewModel,
    openAiSetup: Boolean = false,
    onBack: () -> Unit,
    onOpenLab: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val showConsentPrompt by viewModel.showChildDataConsentPrompt.collectAsStateWithLifecycle()
    var selectedTab by remember(openAiSetup) {
        mutableStateOf(if (openAiSetup) ParentTab.SETTINGS else ParentTab.OVERVIEW)
    }

    if (showConsentPrompt) {
        AlertDialog(
            onDismissRequest = { viewModel.postponeChildDataConsentPrompt() },
            modifier = Modifier.testTag("child_data_consent_dialog"),
            title = { Text("إرسال صوت الطفل إلى Gemini") },
            text = { Text(CHILD_DATA_CONSENT_NOTICE_AR) },
            confirmButton = {
                Button(
                    onClick = { viewModel.setChildDataAiConsent(true) },
                    modifier = Modifier.testTag("child_data_consent_accept")
                ) {
                    Text("أوافق")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.postponeChildDataConsentPrompt() },
                    modifier = Modifier.testTag("child_data_consent_later")
                ) {
                    Text("لاحقًا")
                }
            }
        )
    }

    Scaffold(
        containerColor = WarmOffWhite,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = WarmOffWhite,
                    titleContentColor = DeepNavy
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Text(
                        text = "منطقة وليّ الأمر",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    if (state.isUnlocked) {
                        IconButton(onClick = { viewModel.lockArea() }) {
                            Icon(Icons.Filled.Lock, contentDescription = "قفل")
                        }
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
            if (!state.isUnlocked) {
                PinGateContent(
                    isPinSet = state.isPinSet,
                    error = state.pinError,
                    onSubmitPin = { pin, confirm -> viewModel.submitPin(pin, confirm) }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 16.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = selectedTab == ParentTab.OVERVIEW,
                            onClick = { selectedTab = ParentTab.OVERVIEW },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = { Icon(Icons.Filled.Analytics, contentDescription = null) }
                        ) {
                            Text(ParentTab.OVERVIEW.labelAr)
                        }
                        SegmentedButton(
                            selected = selectedTab == ParentTab.SETTINGS,
                            onClick = { selectedTab = ParentTab.SETTINGS },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = { Icon(Icons.Filled.Settings, contentDescription = null) }
                        ) {
                            Text(ParentTab.SETTINGS.labelAr)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (!state.statusMessage.isNullOrBlank()) {
                            Surface(
                                color = LearnerBlueContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = state.statusMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = DeepNavy,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { viewModel.clearStatusMessage() }) {
                                        Text("حسنًا")
                                    }
                                }
                            }
                        }

                        if (selectedTab == ParentTab.OVERVIEW) {
                            ParentOverviewContent(
                                state = state,
                                onRequestSmartSummary = { viewModel.requestSmartSummary() },
                                onRemoveWord = { viewModel.removeWordFromBank(it) }
                            )
                        } else {
                            ParentProgressSection(viewModel = viewModel)
                            Spacer(modifier = Modifier.height(12.dp))
                            ParentSettingsContent(
                                state = state,
                                highlightAiOnboarding = openAiSetup,
                                onSelectDailyGoalRounds = { viewModel.setDailyGoalRounds(it) },
                                onTogglePracticeDay = { viewModel.togglePracticeDay(it) },
                                onToggleReminder = { viewModel.setReminderEnabled(it) },
                                onNotificationPermissionDenied = { viewModel.onNotificationPermissionDenied() },
                                onClearNotificationPermissionDenied = { viewModel.clearNotificationPermissionDenied() },
                                onSelectReminderTime = { h, m -> viewModel.setReminderTime(h, m) },
                                onSendTestReminder = { viewModel.sendTestReminder() },
                                onToggleAdvancedDictation = { viewModel.setAdvancedDictationEnabled(it) },
                                onToggleKeepRecordings = { viewModel.setKeepDiagnosticRecordings(it) },
                                onToggleAi = { viewModel.setAiEnabled(it) },
                                onToggleChildDataConsent = { viewModel.setChildDataAiConsent(it) },
                                onActivateAiOnboarding = { key, cfg ->
                                    viewModel.activateAiOnboarding(key, cfg)
                                },
                                onSaveApiKey = { viewModel.saveApiKey(it) },
                                onTestConnection = { viewModel.testConnection(it) },
                                onSelectEngine = { viewModel.setEngineMode(it) },
                                onSelectReadingListenerDefault = { viewModel.setReadingListenerDefault(it) },
                                onSaveModels = { viewModel.saveModelsConfig(it) },
                                onChangeTextSize = { viewModel.setStoryTextSize(it) },
                                onResetProgress = { viewModel.resetProgress() },
                                onOpenLab = onOpenLab
                            )
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PinGateContent(
    isPinSet: Boolean,
    error: String?,
    onSubmitPin: (String, String?) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    Card(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .padding(24.dp),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (isPinSet) "أدخل رمز وليّ الأمر" else "تعيين رمز وليّ الأمر (4 أرقام)",
                style = MaterialTheme.typography.titleLarge,
                color = DeepNavy
            )
            Text(
                text = if (isPinSet) {
                    "هذه المنطقة مخصّصة لمتابعة التقدّم وضبط الإعدادات."
                } else {
                    "اختر رمزًا من 4 أرقام لحماية إعدادات وليّ الأمر."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )

            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin = it },
                label = { Text("الرمز (4 أرقام)") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("parent_pin_input")
            )

            if (!isPinSet) {
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) confirmPin = it },
                    label = { Text("تأكيد الرمز") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_pin_confirm_input")
                )
            }

            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CorrectionRed
                )
            }

            Button(
                onClick = { onSubmitPin(pin, if (isPinSet) null else confirmPin) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("parent_pin_submit")
            ) {
                Text(if (isPinSet) "دخول" else "حفظ الرمز والدخول")
            }
        }
    }
}

@Composable
private fun ParentOverviewContent(
    state: ParentUiState,
    onRequestSmartSummary: () -> Unit,
    onRemoveWord: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatSummaryCard(
            title = "مستوى القراءة",
            value = "المستوى ${state.currentReadingLevel}",
            modifier = Modifier.weight(1f)
        )
        StatSummaryCard(
            title = "مستوى الإملاء",
            value = "المستوى ${state.currentDictationLevel}",
            modifier = Modifier.weight(1f)
        )
        StatSummaryCard(
            title = "تعديلات المتعلّم",
            value = "${state.totalOverrides}",
            modifier = Modifier.weight(1f)
        )
    }

    if (state.settings.childDataAiAllowed) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("parent_smart_summary_card"),
            colors = CardDefaults.cardColors(containerColor = LearnerBlueContainer.copy(alpha = 0.55f)),
            border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "تقرير آخر 14 يومًا",
                            style = MaterialTheme.typography.titleMedium,
                            color = DeepNavy
                        )
                        Text(
                            text = "نقاط القوة، أبرز 3 أنماط متكررة، واقتراحان عمليّان للتدريب.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedNavy
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onRequestSmartSummary,
                        enabled = !state.isLoadingSmartSummary,
                        modifier = Modifier.testTag("parent_smart_summary_button")
                    ) {
                        if (state.isLoadingSmartSummary) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = WarmSurface,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("جارٍ التحليل…")
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ملخّص ذكي")
                        }
                    }
                }

                if (!state.smartSummaryError.isNullOrBlank()) {
                    Surface(
                        color = CalmAmberContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.smartSummaryError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = DeepNavy,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (!state.smartSummaryText.isNullOrBlank()) {
                    Surface(
                        color = WarmSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.smartSummaryText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = DeepNavy,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
        }
    }

    // P0-4: Aggregated plain-Arabic error patterns card (no learner audio)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("parent_error_patterns_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "تقرير أنماط الأخطاء",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = DeepNavy
            )
            Text(
                text = "ملخّص نصّي مجمّع من آخر المحاولات دون الاحتفاظ بالتسجيلات الصوتية.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedNavy
            )
            if (state.errorPatterns.isEmpty()) {
                Text(
                    text = "لا توجد أنماط أخطاء متكررة حاليًا — استمرار هادئ ورائع!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CalmGreen
                )
            } else {
                state.errorPatterns.forEach { pattern ->
                    Surface(
                        color = WarmOffWhite,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = pattern.patternTitleAr,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CalmAmber,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${pattern.count} مرات",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = DeepNavy
                                )
                            }
                            if (pattern.guidanceAr.isNotBlank()) {
                                Text(
                                    text = pattern.guidanceAr,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MutedNavy
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Last7DaysGoalBarChart(
        days = state.last7Days,
        goalRounds = state.settings.dailyGoalRounds,
        practiceDays = state.settings.practiceDays
    )

    val recentReadings = state.readingSummaries.takeLast(8)
    SimpleBarChart(
        title = "دقّة القراءة عبر الجلسات (%)",
        data = recentReadings.mapIndexed { idx, r ->
            BarDatum(
                label = "#${idx + 1}",
                value = r.accuracy * 100f,
                valueLabel = "${(r.accuracy * 100f).roundToInt()}%",
                color = if (r.accuracy >= MasteryConfig.PASS_ACCURACY_THRESHOLD) CalmGreen else LearnerBlue
            )
        },
        maxValue = 100f
    )

    SimpleBarChart(
        title = "سرعة القراءة الصحيحة (كلمة/دقيقة)",
        data = recentReadings.mapIndexed { idx, r ->
            BarDatum(
                label = "#${idx + 1}",
                value = r.wcpm,
                valueLabel = "${r.wcpm.roundToInt()}",
                color = LearnerBlue
            )
        }
    )

    if (state.recentReadingSessions.isNotEmpty() || state.humanPassedStoryTitles.isNotEmpty()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("parent_recent_reading_sessions_card"),
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            border = BorderStroke(1.dp, WarmBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "آخر تقييمات القراءة",
                    style = MaterialTheme.typography.titleMedium,
                    color = DeepNavy
                )
                if (state.humanPassedStoryTitles.isNotEmpty()) {
                    Text(
                        text = "قصص مجتازة ($HUMAN_EVALUATION_LABEL_AR): ${state.humanPassedStoryTitles.joinToString(" · ")}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CalmGreen
                    )
                }
                state.recentReadingSessions.forEach { session ->
                    Surface(
                        color = WarmOffWhite,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.storyTitle,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = DeepNavy,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "الدقة: ${(session.accuracy * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedNavy
                                )
                            }
                            Surface(
                                color = if (session.isHumanGraded) CalmGreenContainer else LearnerBlueContainer,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (session.isHumanGraded) CalmGreen.copy(alpha = 0.4f) else LearnerBlue.copy(alpha = 0.35f)
                                )
                            ) {
                                Text(
                                    text = if (session.isHumanGraded) HUMAN_EVALUATION_LABEL_AR else "تقييم التطبيق",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (session.isHumanGraded) CalmGreen else LearnerBlue,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dictation mistakes grouped by category
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "أخطاء الإملاء حسب التصنيف (الأكثر تكرارًا أولًا)",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy
            )
            if (state.categoryBreakdowns.isEmpty()) {
                Text(
                    text = "لا توجد أخطاء إملائية مسجّلة حتى الآن.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedNavy
                )
            } else {
                state.categoryBreakdowns.forEach { cat ->
                    Surface(
                        color = WarmOffWhite,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = cat.categoryLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CorrectionRed
                                )
                                Text(
                                    text = "${cat.count} أخطاء",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = DeepNavy
                                )
                            }
                            if (cat.examples.isNotEmpty()) {
                                Text(
                                    text = "أمثلة: ${cat.examples.joinToString(" · ")}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MutedNavy
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Word Bank
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "بنك الكلمات للمراجعة (${state.wordBank.size})",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy
            )
            if (state.wordBank.isEmpty()) {
                Text(
                    text = "بنك الكلمات فارغ حاليًا.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedNavy
                )
            } else {
                state.wordBank.forEach { wb ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = wb.correctForm,
                                fontFamily = StoryArabicFontFamily,
                                fontSize = 20.sp,
                                color = DeepNavy
                            )
                            Text(
                                text = "${wb.source} · ${wb.categoryName} · تكررت ${wb.wrongCount} مرة",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedNavy
                            )
                        }
                        IconButton(onClick = { onRemoveWord(wb.word) }) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "إزالة من بنك الكلمات",
                                tint = MutedNavy
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatSummaryCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = MutedNavy)
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("DEPRECATION")
@Composable
private fun ParentSettingsContent(
    state: ParentUiState,
    highlightAiOnboarding: Boolean,
    onSelectDailyGoalRounds: (Int) -> Unit,
    onTogglePracticeDay: (PracticeDay) -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onNotificationPermissionDenied: () -> Unit,
    onClearNotificationPermissionDenied: () -> Unit,
    onSelectReminderTime: (Int, Int) -> Unit,
    onSendTestReminder: () -> Unit,
    onToggleAdvancedDictation: (Boolean) -> Unit,
    onToggleKeepRecordings: (Boolean) -> Unit,
    onToggleAi: (Boolean) -> Unit,
    onToggleChildDataConsent: (Boolean) -> Unit,
    onActivateAiOnboarding: (String, GeminiModelsConfig) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onTestConnection: (GeminiModelsConfig) -> Unit,
    onSelectEngine: (SpeechEngineMode) -> Unit,
    onSelectReadingListenerDefault: (ReadingListenerDefaultPreference) -> Unit,
    onSaveModels: (GeminiModelsConfig) -> Unit,
    onChangeTextSize: (Float) -> Unit,
    onResetProgress: () -> Unit,
    onOpenLab: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var apiKeyInput by remember { mutableStateOf("") }
    var showModelsSection by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val models = state.settings.modelsConfig
    var transcriptionModel by remember(models.transcriptionModel) { mutableStateOf(models.transcriptionModel) }
    var coachModel by remember(models.coachModel) { mutableStateOf(models.coachModel) }
    var visionModel by remember(models.visionModel) { mutableStateOf(models.visionModel) }
    var imageModel by remember(models.imageModel) { mutableStateOf(models.imageModel) }
    var ttsModel by remember(models.ttsModel) { mutableStateOf(models.ttsModel) }
    var ttsVoice by remember(models.ttsVoice) { mutableStateOf(models.ttsVoice) }

    val currentEditedConfig = GeminiModelsConfig(
        transcriptionModel = transcriptionModel,
        coachModel = coachModel,
        visionModel = visionModel,
        imageModel = imageModel,
        ttsModel = ttsModel,
        ttsVoice = ttsVoice
    )

    DailyGoalAndReminderSection(
        state = state,
        onSelectDailyGoalRounds = onSelectDailyGoalRounds,
        onTogglePracticeDay = onTogglePracticeDay,
        onToggleReminder = onToggleReminder,
        onNotificationPermissionDenied = onNotificationPermissionDenied,
        onClearNotificationPermissionDenied = onClearNotificationPermissionDenied,
        onSelectReminderTime = onSelectReminderTime,
        onSendTestReminder = onSendTestReminder
    )

    // Default Reading Listener Mode ("التطبيق يستمع" / "مستمع بجانبي" / "اسأل في كل مرة")
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reading_listener_default_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "وضع الاستماع الافتراضي للقراءة",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "اختر كيف تبدأ خطوة «اقرأ» افتراضيًا. وضع «مستمع بجانبي» يعمل بالكامل دون ميكروفون أو تسجيل أو ذكاء اصطناعي.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedNavy
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReadingListenerDefaultPreference.entries.forEach { pref ->
                    FilterChip(
                        selected = state.settings.readingListenerDefault == pref,
                        onClick = { onSelectReadingListenerDefault(pref) },
                        label = { Text(pref.labelAr) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LearnerBlueContainer,
                            selectedLabelColor = LearnerBlue
                        ),
                        modifier = Modifier.testTag("reading_listener_default_${pref.name}")
                    )
                }
            }
        }
    }

    // P0-2 & P0-4: Privacy & Advanced Dictation toggles
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("privacy_and_advanced_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "الخصوصية والإملاء",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "الاحتفاظ بالتسجيلات للتشخيص",
                        style = MaterialTheme.typography.labelLarge,
                        color = DeepNavy
                    )
                    Text(
                        text = "الافتراضي: متوقف (تُحذَف تسجيلات القراءة فورًا بعد التقييم). عند التفعيل تُحفَظ 7 أيام فقط ثم تُحذَف تلقائيًا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = state.settings.keepDiagnosticRecordings,
                    onCheckedChange = onToggleKeepRecordings,
                    modifier = Modifier.testTag("keep_diagnostic_recordings_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "وضع متقدم",
                        style = MaterialTheme.typography.labelLarge,
                        color = DeepNavy
                    )
                    Text(
                        text = "إتاحة كتابة الجملة الكاملة والإملاء الورقي بالتصوير بالإضافة إلى الإملاء المرحلي (تُحذَف صور الورق فورًا بعد التصحيح).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = state.settings.advancedDictationEnabled,
                    onCheckedChange = onToggleAdvancedDictation,
                    modifier = Modifier.testTag("advanced_dictation_switch")
                )
            }
        }
    }

    // AI Onboarding & Key (strictly optional, with privacy notice)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_onboarding_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(
            if (highlightAiOnboarding) 2.dp else 1.dp,
            if (highlightAiOnboarding) LearnerBlue else WarmBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "الذكاء الاصطناعي (اختياري)",
                        style = MaterialTheme.typography.titleMedium,
                        color = DeepNavy,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "يعمل التطبيق بالكامل دون مفتاح (بالتعرّف الصوتي على الجهاز والصوت المدمج). عند تفعيل مفتاح Gemini اختياريًا، تُرسَل التسجيلات الصوتية إلى Google للمعالجة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                }
                Switch(
                    checked = state.settings.aiEnabled,
                    onCheckedChange = onToggleAi,
                    enabled = state.settings.hasApiKey,
                    modifier = Modifier.testTag("settings_ai_switch")
                )
            }

            Surface(
                color = if (state.settings.childDataAiConsent) CalmGreenContainer else CalmAmberContainer,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (state.settings.childDataAiConsent) CalmGreen.copy(alpha = 0.4f) else CalmAmber.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("child_data_consent_card")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = CHILD_DATA_CONSENT_NOTICE_AR,
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = CHILD_DATA_CONSENT_SWITCH_LABEL_AR,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = DeepNavy,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = state.settings.childDataAiConsent,
                            onCheckedChange = onToggleChildDataConsent,
                            modifier = Modifier.testTag("child_data_consent_switch")
                        )
                    }
                }
            }

            if (state.settings.hasApiKey && state.settings.aiEnabled) {
                Surface(
                    color = CalmGreenContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "✓ مفتاح Gemini محفوظ ومشفّر محليًا، وميزات الذكاء الاصطناعي نشطة.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CalmGreen,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (!state.ttsQuotaNoteAr.isNullOrBlank()) {
                Surface(
                    color = CalmAmberContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_tts_quota_note")
                ) {
                    Text(
                        text = state.ttsQuotaNoteAr,
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = {
                        Text(
                            if (state.settings.hasApiKey) {
                                "تحديث مفتاح Gemini API"
                            } else {
                                "الصق مفتاح Gemini API هنا"
                            }
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_api_key_input")
                )
                OutlinedButton(
                    onClick = {
                        val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                        if (clip.isNotEmpty()) {
                            apiKeyInput = clip
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("لصق")
                }
            }

            Button(
                onClick = {
                    val keyToUse = apiKeyInput
                    apiKeyInput = ""
                    onActivateAiOnboarding(keyToUse, currentEditedConfig)
                },
                enabled = !state.isTestingConnection && (apiKeyInput.isNotBlank() || state.settings.hasApiKey),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("activate_ai_flow_button")
            ) {
                if (state.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = WarmSurface,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جارٍ اختبار الاتصال والتفعيل…")
                } else {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("تفعيل الذكاء الاصطناعي واختبار الاتصال")
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        onSaveApiKey(apiKeyInput)
                        apiKeyInput = ""
                    },
                    enabled = apiKeyInput.isNotBlank()
                ) {
                    Text("حفظ المفتاح فقط")
                }
                OutlinedButton(
                    onClick = { onTestConnection(currentEditedConfig) },
                    enabled = !state.isTestingConnection && state.settings.hasApiKey,
                    modifier = Modifier.testTag("test_connection_button")
                ) {
                    Text("اختبار الاتصال")
                }
                if (state.settings.hasApiKey) {
                    TextButton(onClick = { onSaveApiKey("") }) {
                        Text("حذف المفتاح", color = CorrectionRed)
                    }
                }
            }

            if (state.connectionTestResults.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("connection_test_results"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.connectionTestResults.forEach { res ->
                        Surface(
                            color = if (res.isWorking) WarmOffWhite else CorrectionRedContainer,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (res.isWorking) CalmGreen.copy(alpha = 0.4f) else CorrectionRed.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val displayProbeId = if (GeminiModelsConfig.isAutoFastFlash(res.modelId)) {
                                        res.actualModelId.takeIf { it.isNotBlank() && !GeminiModelsConfig.isAutoFastFlash(it) }
                                            ?: GeminiModelsConfig.displayModelLabel(res.modelId)
                                    } else {
                                        res.modelId
                                    }
                                    Text(
                                        text = displayProbeId,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = DeepNavy
                                    )
                                    if (res.isWorking) {
                                        Text(
                                            text = if (res.didFallback) {
                                                "✓ يعمل (${res.actualModelId})"
                                            } else {
                                                "✓ يعمل"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = CalmGreen,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (res.isWorking && res.didFallback) {
                                    Text(
                                        text = "النموذج المُستخدم فعليًا: ${res.actualModelId} (بديل تلقائي عن ${res.modelId})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LearnerBlue
                                    )
                                }
                                if (!res.isWorking && !res.errorAr.isNullOrBlank()) {
                                    Text(
                                        text = res.errorAr,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CorrectionRed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Listening Engine Selection
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("محرّك الاستماع للقراءة", style = MaterialTheme.typography.titleMedium, color = DeepNavy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeechEngineMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.settings.engineMode == mode,
                        onClick = { onSelectEngine(mode) },
                        label = { Text(mode.labelAr) }
                    )
                }
            }
            Text(
                text = if (state.isApi33Plus) {
                    "وضع «الاثنان» يسجّل الجملة مرة واحدة بصيغة WAV (16kHz أحادي) ويمرّرها للمحرّكين معًا."
                } else {
                    "ملاحظة: على أندرويد أقل من 13 (API 33)، لا يدعم محرّك الجهاز قراءة ملفات WAV؛ في وضع «الاثنان» سيعمل Gemini فقط مع توضيح ذلك في المختبر."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
        }
    }

    // Editable Gemini Model IDs
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showModelsSection = !showModelsSection },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("إعدادات نماذج Gemini", style = MaterialTheme.typography.titleMedium, color = DeepNavy)
                Icon(
                    imageVector = if (showModelsSection) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null
                )
            }
            if (state.resolvedModels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = LearnerBlueContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_actual_models_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "النماذج المُستخدمة فعليًا:",
                            style = MaterialTheme.typography.labelLarge,
                            color = LearnerBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                        state.resolvedModels.forEach { usage ->
                            val line = when {
                                usage.didFallback ->
                                    "• ${usage.roleLabelAr}: ${usage.actualModel} (بديل تلقائي عن ${usage.configuredModel})"
                                GeminiModelsConfig.isAutoFastFlash(usage.configuredModel) ->
                                    "• ${usage.roleLabelAr}: ${usage.actualModel} (تلقائي)"
                                else ->
                                    "• ${usage.roleLabelAr}: ${usage.actualModel}"
                            }
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = DeepNavy
                            )
                        }
                    }
                }
            }
            if (showModelsSection) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "القيمة «auto» تختار أسرع نموذج Flash مستقر تلقائيًا من قائمة حسابك. اكتب اسم نموذج صريح (مثل gemini-4-hydrogen) فقط إذا رغبت في تحديده يدويًا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                    OutlinedTextField(
                        value = transcriptionModel,
                        onValueChange = { transcriptionModel = it },
                        label = { Text("نموذج تفريغ الصوت") },
                        placeholder = { Text("auto (أسرع Flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = coachModel,
                        onValueChange = { coachModel = it },
                        label = { Text("نموذج المدرّب الذكي") },
                        placeholder = { Text("auto (أسرع Flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = visionModel,
                        onValueChange = { visionModel = it },
                        label = { Text("نموذج قراءة الورق (Vision)") },
                        placeholder = { Text("auto (أسرع Flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = imageModel,
                        onValueChange = { imageModel = it },
                        label = { Text("نموذج رسومات القصص") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ttsModel,
                        onValueChange = { ttsModel = it },
                        label = { Text("نموذج النطق الصوتي (TTS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ttsVoice,
                        onValueChange = { ttsVoice = it },
                        label = { Text("صوت النطق (TTS Voice)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSaveModels(currentEditedConfig)
                            }
                        ) {
                            Text("حفظ النماذج")
                        }
                        OutlinedButton(
                            onClick = {
                                val def = GeminiModelsConfig()
                                transcriptionModel = def.transcriptionModel
                                coachModel = def.coachModel
                                visionModel = def.visionModel
                                imageModel = def.imageModel
                                ttsModel = def.ttsModel
                                ttsVoice = def.ttsVoice
                                onSaveModels(def)
                            }
                        ) {
                            Text("الافتراضي")
                        }
                    }
                }
            }
        }
    }

    // Story Text Size
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "حجم نص القصص (${state.settings.storyTextSizeSp.roundToInt()} sp)",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy
            )
            Slider(
                value = state.settings.storyTextSizeSp,
                onValueChange = onChangeTextSize,
                valueRange = MasteryConfig.MIN_TEXT_SIZE_SP..MasteryConfig.MAX_TEXT_SIZE_SP,
                steps = 5
            )
            Text(
                text = "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                fontFamily = StoryArabicFontFamily,
                fontSize = state.settings.storyTextSizeSp.sp,
                lineHeight = (state.settings.storyTextSizeSp * 1.85f).sp,
                color = DeepNavy
            )
        }
    }

    // Developer Lab & Reset
    OutlinedButton(
        onClick = onOpenLab,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("open_lab_button")
    ) {
        Icon(Icons.Filled.Science, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("فتح المختبر (المختبر)")
    }

    OutlinedButton(
        onClick = { showResetDialog = true },
        colors = ButtonDefaults.outlinedButtonColors(contentColor = CorrectionRed),
        border = BorderStroke(1.dp, CorrectionRed.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("إعادة ضبط التقدّم")
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("تأكيد إعادة الضبط") },
            text = { Text("سيتم مسح سجل القراءة والإملاء وبنك الكلمات والبدء من المستوى الأول. هل أنت متأكد؟") },
            confirmButton = {
                Button(
                    onClick = {
                        onResetProgress()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CorrectionRed)
                ) {
                    Text("تأكيد المسح")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DailyGoalAndReminderSection(
    state: ParentUiState,
    onSelectDailyGoalRounds: (Int) -> Unit,
    onTogglePracticeDay: (PracticeDay) -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onNotificationPermissionDenied: () -> Unit,
    onClearNotificationPermissionDenied: () -> Unit,
    onSelectReminderTime: (Int, Int) -> Unit,
    onSendTestReminder: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings = state.settings
    var showTimePickerDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            onClearNotificationPermissionDenied()
            onToggleReminder(true)
        } else {
            onNotificationPermissionDenied()
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                ReminderNotificationHelper.hasNotificationPermission(context)
            ) {
                onClearNotificationPermissionDenied()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_goal_reminder_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "الهدف اليومي والتذكير",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                fontWeight = FontWeight.Bold
            )

            // 1. Daily goal choices in rounds (2, 3, 4, 5; default 3; 1 round ≈ 3.5 min)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "الهدف اليومي بالجولات (الجولة ≈ 3.5 دقائق)",
                    style = MaterialTheme.typography.labelLarge,
                    color = DeepNavy
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MasteryConfig.DAILY_GOAL_ROUNDS_CHOICES.forEach { roundsChoice ->
                        val selected = settings.dailyGoalRounds == roundsChoice
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectDailyGoalRounds(roundsChoice) },
                            label = { Text(PracticeGoalLogic.formatRoundsGoalChipLabelAr(roundsChoice)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LearnerBlueContainer,
                                selectedLabelColor = LearnerBlue
                            ),
                            modifier = Modifier.testTag("goal_rounds_chip_$roundsChoice")
                        )
                    }
                }
            }

            // 2. Practice days of the week (Sat..Fri, Arabic names, default all 7)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "أيام التدريب في الأسبوع",
                    style = MaterialTheme.typography.labelLarge,
                    color = DeepNavy
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PracticeDay.entries.forEach { day ->
                        val selected = day in settings.practiceDays
                        FilterChip(
                            selected = selected,
                            onClick = { onTogglePracticeDay(day) },
                            label = { Text(day.labelAr) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LearnerBlueContainer,
                                selectedLabelColor = LearnerBlue
                            ),
                            modifier = Modifier.testTag("practice_day_chip_${day.name}")
                        )
                    }
                }
                if (settings.practiceDays.isEmpty()) {
                    Text(
                        text = "لم يُحدَّد أي يوم للتدريب حاليًا؛ اختر يومًا واحدًا على الأقل لتفعيل التذكيرات.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CalmAmber
                    )
                } else {
                    Text(
                        text = "أيام الراحة غير المحدّدة لا تقطع السلسلة، كما يُسمح بيوم غياب واحد أسبوعيًا ضمن «السلسلة المرنة».",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedNavy
                    )
                }
            }

            // 3. Reminder toggle + TimePicker (default 17:00)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "تذكير يومي بوقت القراءة",
                        style = MaterialTheme.typography.labelLarge,
                        color = DeepNavy
                    )
                    Text(
                        text = "يُرسَل في الأيام المحدّدة فقط إذا لم يكتمل الهدف اليومي بعد.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedNavy
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = settings.reminderEnabled,
                    onCheckedChange = { wantEnabled ->
                        if (!wantEnabled) {
                            onToggleReminder(false)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted && NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                                onClearNotificationPermissionDenied()
                                onToggleReminder(true)
                            } else if (!granted) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onNotificationPermissionDenied()
                            }
                        } else {
                            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                                onClearNotificationPermissionDenied()
                                onToggleReminder(true)
                            } else {
                                onNotificationPermissionDenied()
                            }
                        }
                    },
                    modifier = Modifier.testTag("reminder_switch")
                )
            }

            if (state.notificationPermissionDenied) {
                Surface(
                    color = CorrectionRedContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CorrectionRed.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notification_permission_denied_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "تم رفض إذن الإشعارات. لا يمكن إرسال التذكير اليومي إلا بعد السماح بالإشعارات من إعدادات الجهاز.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CorrectionRed
                        )
                        OutlinedButton(
                            onClick = {
                                val notifIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                } else {
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = android.net.Uri.parse("package:${context.packageName}")
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                }
                                runCatching { context.startActivity(notifIntent) }
                            },
                            modifier = Modifier.testTag("open_notification_settings_button")
                        ) {
                            Text("فتح إعدادات الإشعارات")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showTimePickerDialog = true },
                    modifier = Modifier.testTag("reminder_time_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccessTime,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "وقت التذكير: ${PracticeGoalLogic.formatTime24h(settings.reminderHour, settings.reminderMinute)}"
                    )
                }

                if (settings.reminderEnabled) {
                    TextButton(
                        onClick = onSendTestReminder,
                        modifier = Modifier.testTag("send_test_reminder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تجربة التذكير الآن")
                    }
                }
            }
        }
    }

    if (showTimePickerDialog) {
        val pickerState = rememberTimePickerState(
            initialHour = settings.reminderHour,
            initialMinute = settings.reminderMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePickerDialog = false },
            title = { Text("اختيار وقت التذكير") },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        TimePicker(state = pickerState)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSelectReminderTime(pickerState.hour, pickerState.minute)
                        showTimePickerDialog = false
                    },
                    modifier = Modifier.testTag("confirm_reminder_time_button")
                ) {
                    Text("حفظ الوقت")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePickerDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}
