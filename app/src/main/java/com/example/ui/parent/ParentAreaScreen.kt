package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.MasteryConfig
import com.example.domain.model.SpeechEngineMode
import com.example.ui.components.BarDatum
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentAreaScreen(
    viewModel: ParentViewModel,
    openAiSetup: Boolean = false,
    onBack: () -> Unit,
    onOpenLab: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember(openAiSetup) {
        mutableStateOf(if (openAiSetup) ParentTab.SETTINGS else ParentTab.OVERVIEW)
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
                            ParentSettingsContent(
                                state = state,
                                highlightAiOnboarding = openAiSetup,
                                onToggleAi = { viewModel.setAiEnabled(it) },
                                onActivateAiOnboarding = { key, cfg ->
                                    viewModel.activateAiOnboarding(key, cfg)
                                },
                                onSaveApiKey = { viewModel.saveApiKey(it) },
                                onTestConnection = { viewModel.testConnection(it) },
                                onSelectEngine = { viewModel.setEngineMode(it) },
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
                    "اختر رمزًا من 4 أرقام لحماية الإعدادات ومفتاح Gemini."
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

    if (state.settings.hasApiKey) {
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

    SimpleBarChart(
        title = "دقائق التدريب (آخر 14 يومًا)",
        data = state.last14Days.map { d ->
            BarDatum(
                label = d.shortLabel,
                value = d.minutes,
                valueLabel = if (d.minutes >= 1f) "${d.minutes.roundToInt()}" else "",
                color = if (d.minutes >= MasteryConfig.DAILY_GOAL_MINUTES) CalmGreen else LearnerBlue
            )
        }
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

@Suppress("DEPRECATION")
@Composable
private fun ParentSettingsContent(
    state: ParentUiState,
    highlightAiOnboarding: Boolean,
    onToggleAi: (Boolean) -> Unit,
    onActivateAiOnboarding: (String, GeminiModelsConfig) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onTestConnection: (GeminiModelsConfig) -> Unit,
    onSelectEngine: (SpeechEngineMode) -> Unit,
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

    // AI Onboarding & Key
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
                        text = "تفعيل الذكاء الاصطناعي",
                        style = MaterialTheme.typography.titleMedium,
                        color = DeepNavy,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (state.settings.hasApiKey && state.settings.aiEnabled) {
                            "مفعّل — الاستماع مضبوط على وضع «${state.settings.engineMode.labelAr}»"
                        } else {
                            "الصق مفتاح Gemini API ثم اختبر الاتصال لتفعيل الذكاء الاصطناعي ووضع «الاثنان» تلقائيًا."
                        },
                        style = MaterialTheme.typography.bodyMedium,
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
                                    Text(
                                        text = res.modelId,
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
                            Text(
                                text = if (usage.didFallback) {
                                    "• ${usage.roleLabelAr}: ${usage.actualModel} (بديل تلقائي عن ${usage.configuredModel})"
                                } else {
                                    "• ${usage.roleLabelAr}: ${usage.actualModel}"
                                },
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
                    OutlinedTextField(
                        value = transcriptionModel,
                        onValueChange = { transcriptionModel = it },
                        label = { Text("نموذج تفريغ الصوت") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = coachModel,
                        onValueChange = { coachModel = it },
                        label = { Text("نموذج المدرّب الذكي") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = visionModel,
                        onValueChange = { visionModel = it },
                        label = { Text("نموذج قراءة الورق (Vision)") },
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
