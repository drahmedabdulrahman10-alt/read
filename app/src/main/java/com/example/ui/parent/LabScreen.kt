package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.GeminiFullDiagnosticsReport
import com.example.domain.model.WordStatus
import com.example.domain.reading.HUMAN_EVALUATION_LABEL_AR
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
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmOffWhite
import com.example.ui.theme.WarmSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LabScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }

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
                    Text("المختبر", style = MaterialTheme.typography.titleLarge)
                },
                actions = {
                    Button(
                        onClick = { viewModel.exportAndShareJson() },
                        enabled = state.attempts.isNotEmpty(),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("lab_export_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تصدير")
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
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "lab_models_settings") {
                    LabModelsSettingsCard(
                        modelsConfig = state.modelsConfig,
                        resolvedModels = state.resolvedModels,
                        onSaveModels = viewModel::saveModelsConfig
                    )
                }
                item(key = "lab_diagnostics") {
                    LabDiagnosticsCard(
                        diagnostics = state.diagnostics,
                        isRunningGeminiDiag = state.isRunningGeminiDiag,
                        geminiDiagReport = state.geminiDiagReport,
                        onRunGeminiDiag = { viewModel.runGeminiDiagnostics() }
                    )
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item {
                        Surface(
                            color = CalmAmberContainer,
                            shape = RoundedCornerShape(10.dp),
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
                                TextButton(onClick = { viewModel.clearStatus() }) {
                                    Text("إغلاق")
                                }
                            }
                        }
                    }
                }

                if (state.attempts.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = WarmSurface),
                            border = BorderStroke(1.dp, WarmBorder)
                        ) {
                            Text(
                                text = "لا توجد محاولات قراءة مسجّلة بعد. جرّب قراءة نص في «المسار» لتظهر التفاصيل الكاملة هنا.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MutedNavy,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                }

                items(state.attempts, key = { it.id }) { attempt ->
                    val isPlaying = state.playingFileName != null && state.playingFileName == attempt.wavFileName
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = WarmSurface),
                        border = BorderStroke(1.dp, WarmBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "محاولة #${attempt.id} · ${attempt.engineMode}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (attempt.isHumanGraded) CalmGreen else LearnerBlue
                                    )
                                    if (attempt.isHumanGraded) {
                                        Surface(
                                            color = CalmGreenContainer,
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.4f)),
                                            modifier = Modifier.testTag("lab_human_badge_${attempt.id}")
                                        ) {
                                            Text(
                                                text = HUMAN_EVALUATION_LABEL_AR,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = CalmGreen,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${attempt.durationMs / 1000.0} ث · ${dateFormat.format(Date(attempt.timestamp))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedNavy
                                )
                            }

                            Text(
                                text = "المتوقع: ${attempt.expectedSentence}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = DeepNavy
                            )

                            if (!attempt.deviceTranscript.isNullOrBlank()) {
                                Text(
                                    text = "نص الجهاز: ${attempt.deviceTranscript}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DeepNavy
                                )
                            }
                            if (!attempt.geminiTranscript.isNullOrBlank()) {
                                Text(
                                    text = "نص Gemini: ${attempt.geminiTranscript}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LearnerBlue
                                )
                            }
                            if (!attempt.engineNote.isNullOrBlank()) {
                                Surface(
                                    color = CalmAmberContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = attempt.engineNote,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = DeepNavy,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                attempt.wordResults.forEach { w ->
                                    val bg = when (w.status) {
                                        WordStatus.CORRECT -> CalmGreenContainer
                                        WordStatus.WRONG -> CalmAmberContainer
                                        WordStatus.SKIPPED -> CalmAmberContainer
                                        WordStatus.UNCERTAIN -> LearnerBlueContainer
                                    }
                                    val fg = when (w.status) {
                                        WordStatus.CORRECT -> CalmGreen
                                        WordStatus.WRONG -> CalmAmber
                                        WordStatus.SKIPPED -> CalmAmber
                                        WordStatus.UNCERTAIN -> LearnerBlue
                                    }
                                    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
                                        val label = buildString {
                                            append(w.expectedWord)
                                            if (w.status == WordStatus.WRONG && !w.heardWord.isNullOrBlank()) {
                                                append(" (${w.heardWord})")
                                            }
                                            if (w.status == WordStatus.UNCERTAIN) append(" [لم أتأكد]")
                                            if (w.wasOverridden) append(" [تعديل]")
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = fg,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            if (attempt.extraWords.isNotEmpty()) {
                                Text(
                                    text = "كلمات إضافية: ${attempt.extraWords.joinToString("، ")}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MutedNavy
                                )
                            }

                            if (attempt.overriddenCount > 0) {
                                Surface(color = LearnerBlueContainer, shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        text = "تم التعديل يدويًا (${attempt.overriddenCount}): ${attempt.overriddenWords.joinToString("، ")}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = LearnerBlue,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        attempt.isHumanGraded ->
                                            "$HUMAN_EVALUATION_LABEL_AR — بدون ميكروفون أو تسجيل صوتي"
                                        attempt.hasPlayableAudio && !attempt.wavFileName.isNullOrBlank() ->
                                            "WAV: ${attempt.wavFileName}"
                                        else ->
                                            "الصوت: محذوف تلقائيًا (حماية الخصوصية)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedNavy,
                                    modifier = Modifier.weight(1f)
                                )
                                if (attempt.hasPlayableAudio && !attempt.wavFileName.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = { viewModel.togglePlayWav(attempt.wavFileName) },
                                        modifier = Modifier.testTag("lab_play_wav_${attempt.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                            contentDescription = null
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (isPlaying) "إيقاف" else "تشغيل")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabDiagnosticsCard(
    diagnostics: LabDiagnosticsUi,
    isRunningGeminiDiag: Boolean,
    geminiDiagReport: GeminiFullDiagnosticsReport?,
    onRunGeminiDiag: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lab_diagnostics_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تشخيص",
                    style = MaterialTheme.typography.titleMedium,
                    color = LearnerBlue
                )
                Button(
                    onClick = onRunGeminiDiag,
                    enabled = !isRunningGeminiDiag,
                    modifier = Modifier.testTag("lab_gemini_diag_button")
                ) {
                    if (isRunningGeminiDiag) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = WarmSurface,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("جارٍ الفحص…")
                    } else {
                        Text("تشخيص Gemini")
                    }
                }
            }
            DiagnosticRow(label = "حزمة محرّك النطق (TTS)", value = diagnostics.ttsEnginePackage)
            DiagnosticRow(
                label = "توفّر العربية والصوت المختار",
                value = "${diagnostics.ttsArabicAvailability} · الصوت: ${diagnostics.ttsChosenVoiceName}"
            )
            DiagnosticRow(label = "وضع التعرّف على الكلام", value = diagnostics.recognizerModeSummary)
            DiagnosticRow(label = "الذكاء الاصطناعي", value = diagnostics.aiEnabledSummary)
            DiagnosticRow(label = "النماذج المُعدّة", value = diagnostics.configuredModelsSummary)
            if (!diagnostics.actualModelsSummary.isNullOrBlank()) {
                DiagnosticRow(
                    label = "النماذج المُستخدمة فعليًا",
                    value = diagnostics.actualModelsSummary
                )
            }
            if (!diagnostics.ttsQuotaNoteAr.isNullOrBlank()) {
                Surface(
                    color = CalmAmberContainer,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lab_tts_quota_note")
                ) {
                    Text(
                        text = diagnostics.ttsQuotaNoteAr,
                        style = MaterialTheme.typography.bodySmall,
                        color = DeepNavy,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            DiagnosticRow(label = "آخر خطأ Gemini والزمن", value = diagnostics.lastGeminiErrorSummary)

            if (geminiDiagReport != null && geminiDiagReport.steps.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lab_gemini_diag_results"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "نتائج تشخيص Gemini المباشر (سجل QiraaDiag):",
                        style = MaterialTheme.typography.labelLarge,
                        color = LearnerBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                    geminiDiagReport.steps.forEach { step ->
                        val bg = if (step.isSuccess) CalmGreenContainer else CorrectionRedContainer
                        val fg = if (step.isSuccess) CalmGreen else CorrectionRed
                        Surface(
                            color = bg,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lab_gemini_diag_step_${step.stepNumber}")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = step.titleAr,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = DeepNavy
                                    )
                                    Text(
                                        text = "${step.code} · ${step.elapsedMs}ms",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = fg
                                    )
                                }
                                Text(
                                    text = step.detailAr,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DeepNavy
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MutedNavy
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = DeepNavy
        )
    }
}
