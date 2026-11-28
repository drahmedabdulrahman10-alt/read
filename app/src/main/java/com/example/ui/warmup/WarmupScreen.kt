package com.example.ui.warmup

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.CalmNoVoiceSnackbarHost
import com.example.ui.components.DOWNLOAD_VOICE_ACTION_AR
import com.example.ui.components.NO_ARABIC_VOICE_MESSAGE_AR
import com.example.ui.components.PracticeSessionLifecycleTracker
import com.example.ui.components.observePracticeTouchActivity
import com.example.ui.components.openTtsVoiceDownloadSettings
import com.example.ui.dictation.Stage1ChooseLetterCard
import com.example.ui.theme.CalmGreen
import com.example.ui.theme.CalmGreenContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.StoryArabicFontFamily
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmOffWhite
import com.example.ui.theme.WarmSurface
import com.example.ui.theme.WarmSurfaceVariant
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WarmupScreen(
    viewModel: WarmupViewModel,
    onBackHome: () -> Unit,
    onOpenNextRound: (String, Int) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    PracticeSessionLifecycleTracker(
        onResume = { viewModel.onSessionResumed() },
        onPause = { viewModel.onSessionPaused() },
        onTick = { viewModel.onSessionTick() }
    )

    LaunchedEffect(viewModel) {
        viewModel.noVoiceEvents.collect {
            val result = snackbarHostState.showSnackbar(
                message = NO_ARABIC_VOICE_MESSAGE_AR,
                actionLabel = DOWNLOAD_VOICE_ACTION_AR,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                openTtsVoiceDownloadSettings(context)
            }
        }
    }

    // Soft 60s timer — never blocks or forces failure
    LaunchedEffect(state.isLoading, state.isFinished) {
        while (!state.isLoading && !state.isFinished && state.elapsedSeconds < state.durationSeconds) {
            delay(1_000L)
            viewModel.onTimerSecondTick()
        }
    }

    Scaffold(
        containerColor = WarmOffWhite,
        snackbarHost = { CalmNoVoiceSnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = WarmOffWhite,
                    titleContentColor = DeepNavy
                ),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.flushPracticeSeconds()
                            onBackHome()
                        },
                        modifier = Modifier.testTag("warmup_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع للرئيسية",
                            tint = DeepNavy
                        )
                    }
                },
                title = {
                    Text(
                        text = "إحماء في دقيقة",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .observePracticeTouchActivity { viewModel.onSessionUserActivity() },
            contentAlignment = Alignment.TopCenter
        ) {
            if (state.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = LearnerBlue)
                }
                return@Box
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (!state.isFinished) {
                    SoftWarmupTimerCard(
                        elapsedSeconds = state.elapsedSeconds,
                        durationSeconds = state.durationSeconds
                    )

                    val currentItem = state.currentItem
                    if (currentItem != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "كلمة ${state.currentIndex + 1} من ${state.words.size}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = DeepNavy
                            )
                            Surface(
                                color = LearnerBlueContainer,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "اختيار سريع",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LearnerBlue,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("warmup_word_card"),
                            colors = CardDefaults.cardColors(containerColor = WarmSurface),
                            border = BorderStroke(1.dp, WarmBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.speakCurrentWord() },
                                    colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("warmup_speaker_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "اسمع الكلمة",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                val feedback = state.answerFeedback
                                if (feedback == null) {
                                    Stage1ChooseLetterCard(
                                        target = currentItem.target,
                                        onPickOption = { viewModel.onPickOption(it) }
                                    )
                                } else {
                                    Surface(
                                        color = if (feedback.isCorrect) CalmGreenContainer else LearnerBlueContainer,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (feedback.isCorrect) CalmGreen.copy(alpha = 0.4f) else LearnerBlue.copy(alpha = 0.4f)
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("warmup_word_feedback")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Text(
                                                text = currentItem.target.rawWord,
                                                fontFamily = StoryArabicFontFamily,
                                                fontSize = 40.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = DeepNavy,
                                                textAlign = TextAlign.Center
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (feedback.isCorrect) {
                                                    Icon(
                                                        imageVector = Icons.Filled.CheckCircle,
                                                        contentDescription = null,
                                                        tint = CalmGreen,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Text(
                                                    text = if (feedback.isCorrect) {
                                                        "صح! عاش يا بطل"
                                                    } else {
                                                        "ولا يهمك! ده شكل الكلمة الصح"
                                                    },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = if (feedback.isCorrect) CalmGreen else LearnerBlue,
                                                    fontWeight = FontWeight.SemiBold,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                            Button(
                                                onClick = { viewModel.onAdvanceWord() },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (feedback.isCorrect) CalmGreen else LearnerBlue
                                                ),
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(54.dp)
                                                    .testTag("warmup_next_button")
                                            ) {
                                                Text(
                                                    text = if (state.currentIndex + 1 >= state.words.size) "تم الإحماء" else "الكلمة الجاية",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    WarmupEndCard(
                        onStartRound = {
                            viewModel.flushPracticeSeconds()
                            val nextId = state.nextStoryId
                            if (!nextId.isNullOrBlank()) {
                                onOpenNextRound(nextId, state.nextRoundIndex)
                            } else {
                                onBackHome()
                            }
                        },
                        onDoneToday = {
                            viewModel.flushPracticeSeconds()
                            onBackHome()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SoftWarmupTimerCard(
    elapsedSeconds: Int,
    durationSeconds: Int
) {
    val safeDuration = durationSeconds.coerceAtLeast(1)
    val remaining = (safeDuration - elapsedSeconds).coerceAtLeast(0)
    val progress = (remaining.toFloat() / safeDuration).coerceIn(0f, 1f)

    Surface(
        color = WarmSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, WarmBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("warmup_timer_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Timer,
                    contentDescription = null,
                    tint = LearnerBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (remaining > 0) {
                        "دقيقة تسخين هادية · $remaining ث"
                    } else {
                        "على مهلك خالص — كمّل براحتك"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedNavy,
                    fontWeight = FontWeight.Medium
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .testTag("warmup_timer_bar"),
                color = LearnerBlue,
                trackColor = WarmSurfaceVariant,
                strokeCap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun WarmupEndCard(
    onStartRound: () -> Unit,
    onDoneToday: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("warmup_end_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.5.dp, CalmGreen.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = "عاش! 💪 تكمّل جولة قصيرة؟",
                style = MaterialTheme.typography.headlineMedium,
                color = DeepNavy,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "سخّنت دماغك في دقيقة! تحب تدخل جولة قراءة سريعة دلوقتي؟",
                style = MaterialTheme.typography.bodyLarge,
                color = MutedNavy,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onStartRound,
                colors = ButtonDefaults.buttonColors(containerColor = CalmGreen),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("warmup_start_round_button")
            ) {
                Text(
                    text = "يلا جولة",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = onDoneToday,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, LearnerBlue.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("warmup_done_today_button")
            ) {
                Text(
                    text = "كفاية النهارده",
                    style = MaterialTheme.typography.titleMedium,
                    color = LearnerBlue,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
