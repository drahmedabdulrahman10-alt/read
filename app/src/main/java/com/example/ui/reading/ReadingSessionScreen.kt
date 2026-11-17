package com.example.ui.reading

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.MasteryConfig
import com.example.domain.model.WordStatus
import com.example.ui.components.BarDatum
import com.example.ui.components.PermissionRationaleCard
import com.example.ui.components.SimpleBarChart
import com.example.ui.components.StoryIllustrationCard
import com.example.ui.components.UnreviewedBadge
import com.example.ui.components.formatPercentAr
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
import com.example.ui.theme.WarmSurfaceVariant
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingSessionScreen(
    viewModel: ReadingViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val story = state.story
    val context = LocalContext.current

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var micDenied by remember { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        micDenied = !granted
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = story?.title ?: "جلسة القراءة",
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (story != null && !story.reviewed) {
                            UnreviewedBadge()
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (story == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("تعذّر العثور على النص.")
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp)
            ) {
                ReadingStepper(
                    currentStep = state.currentStep,
                    onSelectStep = { viewModel.selectStep(it) }
                )
                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (state.currentStep) {
                        ReadingStep.LISTEN -> ListenStepContent(
                            state = state,
                            onPlay = { viewModel.playModelStory() },
                            onStop = { viewModel.stopPlayback() },
                            onToggleSlow = { viewModel.toggleSlowMode() },
                            onNext = { viewModel.selectStep(ReadingStep.READ) }
                        )
                        ReadingStep.READ -> ReadStepContent(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            micDenied = micDenied,
                            onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onTapWord = { viewModel.speakWord(it) },
                            onSelectSentence = { viewModel.selectSentenceToRead(it) },
                            onStartListening = { viewModel.startSentenceRecording() },
                            onFinishListening = { viewModel.finishSentenceRecording() },
                            onGoToCorrect = { viewModel.selectStep(ReadingStep.CORRECT) }
                        )
                        ReadingStep.CORRECT -> CorrectStepContent(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onHearWord = { viewModel.speakWord(it) },
                            onOverrideWord = { sId, pos -> viewModel.overrideWordAsCorrect(sId, pos) },
                            onStartRetryWrong = { viewModel.startRetryWrongWords() },
                            onFinishRetryWrong = { viewModel.finishRetryWrongWords() },
                            onNext = { viewModel.selectStep(ReadingStep.RE_READ) }
                        )
                        ReadingStep.RE_READ -> ReReadStepContent(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onStartReRead = { viewModel.startFullReReading() },
                            onFinishReRead = { viewModel.finishFullReReading() },
                            onNext = { viewModel.selectStep(ReadingStep.COMPREHEND) }
                        )
                        ReadingStep.COMPREHEND -> ComprehendStepContent(
                            state = state,
                            onSelectAnswer = { qIdx, oIdx -> viewModel.selectAnswer(qIdx, oIdx) },
                            onDone = onBack
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun ReadingStepper(
    currentStep: ReadingStep,
    onSelectStep: (ReadingStep) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReadingStep.entries.forEach { step ->
            val selected = step == currentStep
            val completed = step.index < currentStep.index
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectStep(step) }
                    .testTag("reading_step_${step.name}"),
                color = when {
                    selected -> LearnerBlue
                    completed -> CalmGreenContainer
                    else -> WarmSurface
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        selected -> LearnerBlue
                        completed -> CalmGreen.copy(alpha = 0.4f)
                        else -> WarmBorder
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${step.index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            selected -> WarmSurface
                            completed -> CalmGreen
                            else -> MutedNavy
                        }
                    )
                    Text(
                        text = step.labelAr,
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            selected -> WarmSurface
                            completed -> CalmGreen
                            else -> DeepNavy
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListenStepContent(
    state: ReadingUiState,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onToggleSlow: () -> Unit,
    onNext: () -> Unit
) {
    val story = state.story ?: return
    val textSizeSp = state.settings.storyTextSizeSp

    StoryIllustrationCard(
        level = story.level,
        title = story.title,
        cachedImageFile = state.illustrationFile,
        bundledCoverUri = state.bundledCoverUri
    )
    if (!state.illustrationError.isNullOrBlank()) {
        Text(
            text = state.illustrationError,
            style = MaterialTheme.typography.bodyMedium,
            color = MutedNavy
        )
    }
    if (!state.ttsNotice.isNullOrBlank()) {
        Surface(
            color = CalmAmberContainer,
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(
                text = state.ttsNotice,
                style = MaterialTheme.typography.bodyMedium,
                color = DeepNavy,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            story.sentences.forEachIndexed { sIdx, sentence ->
                val activeSentence = state.isPlayingModel && state.listenSentenceIdx == sIdx
                val words = remember(sentence.text) { sentence.text.split(Regex("\\s+")).filter { it.isNotBlank() } }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (activeSentence && state.listenWordIdx < 0) LearnerBlueContainer.copy(alpha = 0.6f)
                            else WarmSurface
                        )
                        .padding(6.dp)
                ) {
                    words.forEachIndexed { wIdx, word ->
                        val activeWord = activeSentence && state.listenWordIdx == wIdx
                        Text(
                            text = word,
                            fontFamily = StoryArabicFontFamily,
                            fontSize = textSizeSp.sp,
                            lineHeight = (textSizeSp * 1.9f).sp,
                            color = if (activeWord) LearnerBlue else DeepNavy,
                            fontWeight = if (activeWord) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (activeWord) LearnerBlueContainer else WarmSurface)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(
            onClick = if (state.isPlayingModel) onStop else onPlay,
            modifier = Modifier
                .weight(1f)
                .testTag("listen_play_button")
        ) {
            Icon(
                imageVector = if (state.isPlayingModel) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (state.isPlayingModel) "إيقاف" else "إعادة")
        }

        OutlinedButton(
            onClick = onToggleSlow,
            modifier = Modifier.testTag("listen_slower_button"),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (state.slowMode) LearnerBlueContainer else WarmSurface
            )
        ) {
            Icon(imageVector = Icons.Filled.SlowMotionVideo, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (state.slowMode) "أبطأ ✓" else "أبطأ")
        }
    }

    Button(
        onClick = onNext,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("listen_next_to_read")
    ) {
        Text("الانتقال إلى «اقرأ»")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadStepContent(
    state: ReadingUiState,
    hasMicPermission: Boolean,
    micDenied: Boolean,
    onRequestMic: () -> Unit,
    onTapWord: (String) -> Unit,
    onSelectSentence: (Int) -> Unit,
    onStartListening: () -> Unit,
    onFinishListening: () -> Unit,
    onGoToCorrect: () -> Unit
) {
    val story = state.story ?: return
    val currentSentence = story.sentences.getOrNull(state.readSentenceIdx) ?: return
    val textSizeSp = state.settings.storyTextSizeSp

    if (!hasMicPermission) {
        PermissionRationaleCard(
            title = "إذن الميكروفون للقراءة",
            rationale = stringResource(R.string.mic_permission_rationale),
            onRequestClick = onRequestMic,
            testTag = "request_mic_button"
        )
        if (micDenied) {
            Text(
                text = "يمكنك الاستماع للنص أو منح إذن الميكروفون لاحقًا للتحقق من قراءتك.",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
        }
    }

    // Sentence selector chips
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        story.sentences.forEachIndexed { idx, s ->
            val attempted = state.sentenceAttempts.any { it.sentenceId == s.id }
            FilterChip(
                selected = idx == state.readSentenceIdx,
                onClick = { onSelectSentence(idx) },
                label = {
                    Text(if (attempted) "جملة ${idx + 1} ✓" else "جملة ${idx + 1}")
                }
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "اقرأ الجملة بصوت واضح، واضغط على أي كلمة لسماع نطقها:",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
            val words = remember(currentSentence.text) {
                currentSentence.text.split(Regex("\\s+")).filter { it.isNotBlank() }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                words.forEach { w ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = WarmOffWhite,
                        border = BorderStroke(1.dp, WarmBorder),
                        modifier = Modifier.clickable { onTapWord(w) }
                    ) {
                        Text(
                            text = w,
                            fontFamily = StoryArabicFontFamily,
                            fontSize = textSizeSp.sp,
                            lineHeight = (textSizeSp * 1.85f).sp,
                            color = DeepNavy,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }

    if (state.livePartialText.isNotBlank()) {
        Surface(
            color = LearnerBlueContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "ما سُمع حتى الآن: ${state.livePartialText}",
                style = MaterialTheme.typography.bodyLarge,
                color = DeepNavy,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    if (!state.listenError.isNullOrBlank()) {
        Surface(
            color = CorrectionRedContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = state.listenError,
                style = MaterialTheme.typography.bodyMedium,
                color = CorrectionRed,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    if (hasMicPermission) {
        Button(
            onClick = {
                if (state.isListening) onFinishListening() else onStartListening()
            },
            enabled = !state.isTranscribing,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isListening) CorrectionRed else LearnerBlue
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("read_mic_toggle_button")
        ) {
            if (state.isTranscribing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = WarmSurface,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("جاري تحليل القراءة...")
            } else {
                Icon(
                    imageVector = if (state.isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (state.isListening) "انتهيت" else "ابدأ القراءة (لن ينقطع عند التوقف)")
            }
        }
    }

    if (state.sentenceAttempts.isNotEmpty()) {
        OutlinedButton(
            onClick = onGoToCorrect,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("عرض التصحيح (${state.sentenceAttempts.size} جمل)")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CorrectStepContent(
    state: ReadingUiState,
    hasMicPermission: Boolean,
    onRequestMic: () -> Unit,
    onHearWord: (String) -> Unit,
    onOverrideWord: (String, Int) -> Unit,
    onStartRetryWrong: () -> Unit,
    onFinishRetryWrong: () -> Unit,
    onNext: () -> Unit
) {
    val textSizeSp = state.settings.storyTextSizeSp

    if (state.sentenceAttempts.isEmpty()) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            border = BorderStroke(1.dp, WarmBorder)
        ) {
            Text(
                text = "اقرأ جملة واحدة على الأقل في خطوة «اقرأ» لتظهر النتائج هنا.",
                style = MaterialTheme.typography.bodyLarge,
                color = MutedNavy,
                modifier = Modifier.padding(18.dp)
            )
        }
        return
    }

    // Legend explaining non-color signals
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("صحيحة ✓", style = MaterialTheme.typography.labelLarge, color = CalmGreen)
        Text(
            text = "تحتاج مراجعة",
            style = MaterialTheme.typography.labelLarge,
            color = CorrectionRed,
            textDecoration = TextDecoration.Underline
        )
        Text("ناقصة (متخطّاة)", style = MaterialTheme.typography.labelLarge, color = CalmAmber)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.sentenceAttempts.forEach { rec ->
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rec.words.forEach { word ->
                        val bg = when (word.status) {
                            WordStatus.CORRECT -> CalmGreenContainer
                            WordStatus.WRONG -> CorrectionRedContainer
                            WordStatus.SKIPPED -> CalmAmberContainer
                        }
                        val fg = when (word.status) {
                            WordStatus.CORRECT -> CalmGreen
                            WordStatus.WRONG -> CorrectionRed
                            WordStatus.SKIPPED -> CalmAmber
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = bg,
                            border = if (word.status == WordStatus.SKIPPED) {
                                BorderStroke(1.dp, CalmAmber)
                            } else null,
                            modifier = Modifier.clickable { onHearWord(word.expectedWord) }
                        ) {
                            Text(
                                text = word.expectedWord,
                                fontFamily = StoryArabicFontFamily,
                                fontSize = textSizeSp.sp,
                                lineHeight = (textSizeSp * 1.85f).sp,
                                color = fg,
                                textDecoration = if (word.status == WordStatus.WRONG) {
                                    TextDecoration.Underline
                                } else TextDecoration.None,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    val wrongList = state.sentenceAttempts.flatMap { rec ->
        rec.words.filter { it.status != WordStatus.CORRECT }.map { rec.sentenceId to it }
    }

    if (wrongList.isEmpty()) {
        Surface(
            color = CalmGreenContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CalmGreen)
                Text(
                    text = "جميع الكلمات مقروءة بدقّة!",
                    style = MaterialTheme.typography.titleMedium,
                    color = CalmGreen
                )
            }
        }
    } else {
        Text(
            text = "كلمات للمراجعة (${wrongList.size}):",
            style = MaterialTheme.typography.titleMedium,
            color = DeepNavy
        )

        if (hasMicPermission) {
            Button(
                onClick = { if (state.isRetryingWrongWords) onFinishRetryWrong() else onStartRetryWrong() },
                enabled = !state.isTranscribing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isRetryingWrongWords) CorrectionRed else LearnerBlue
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (state.isRetryingWrongWords) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (state.isRetryingWrongWords) "انتهيت من إعادة الكلمات" else "أعد قراءة الكلمات المتبقية فقط")
            }
        } else {
            OutlinedButton(onClick = onRequestMic, modifier = Modifier.fillMaxWidth()) {
                Text("منح إذن الميكروفون لإعادة القراءة")
            }
        }

        if (!state.retryMessage.isNullOrBlank()) {
            Text(
                text = state.retryMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = LearnerBlue
            )
        }

        wrongList.forEach { (sentenceId, word) ->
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = word.expectedWord,
                                fontFamily = StoryArabicFontFamily,
                                fontSize = 24.sp,
                                color = DeepNavy,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (word.status == WordStatus.SKIPPED) {
                                    "تُخطّيت هذه الكلمة"
                                } else {
                                    "سُمع: ${word.heardWord ?: "—"}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = CorrectionRed
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onHearWord(word.expectedWord) }) {
                                Text("اسمعها")
                            }
                            Button(
                                onClick = { onOverrideWord(sentenceId, word.position) },
                                colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                                modifier = Modifier.testTag("override_read_${word.position}")
                            ) {
                                Text("قرأتُها صحيحة")
                            }
                        }
                    }
                }
            }
        }
    }

    Button(
        onClick = onNext,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("الانتقال إلى «أعِد»")
    }
}

@Composable
private fun ReReadStepContent(
    state: ReadingUiState,
    hasMicPermission: Boolean,
    onRequestMic: () -> Unit,
    onStartReRead: () -> Unit,
    onFinishReRead: () -> Unit,
    onNext: () -> Unit
) {
    val story = state.story ?: return
    val textSizeSp = state.settings.storyTextSizeSp

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "اقرأ النص كاملًا (حتى ${MasteryConfig.MAX_RE_READINGS} قراءات) لتشاهد تحسّنك:",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
            Text(
                text = story.fullText,
                fontFamily = StoryArabicFontFamily,
                fontSize = textSizeSp.sp,
                lineHeight = (textSizeSp * 1.9f).sp,
                color = DeepNavy
            )
        }
    }

    if (!state.reReadFeedback.isNullOrBlank()) {
        Surface(
            color = LearnerBlueContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = state.reReadFeedback,
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                modifier = Modifier.padding(14.dp)
            )
        }
    }

    if (state.runSummaries.isNotEmpty()) {
        SimpleBarChart(
            title = "الدقّة في كل قراءة (%)",
            data = state.runSummaries.map {
                BarDatum(
                    label = "قراءة ${it.readingNumber}",
                    value = it.accuracy * 100f,
                    valueLabel = "${(it.accuracy * 100f).roundToInt()}%",
                    color = if (it.accuracy >= MasteryConfig.PASS_ACCURACY_THRESHOLD) CalmGreen else LearnerBlue
                )
            },
            maxValue = 100f
        )

        SimpleBarChart(
            title = "الكلمات الصحيحة في الدقيقة (WCPM)",
            data = state.runSummaries.map {
                BarDatum(
                    label = "قراءة ${it.readingNumber}",
                    value = it.wcpm,
                    valueLabel = "${it.wcpm.roundToInt()}",
                    color = LearnerBlue
                )
            }
        )
    }

    if (state.reReadCount < MasteryConfig.MAX_RE_READINGS) {
        if (hasMicPermission) {
            Button(
                onClick = { if (state.isListening) onFinishReRead() else onStartReRead() },
                enabled = !state.isTranscribing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isListening) CorrectionRed else LearnerBlue
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Icon(
                    imageVector = if (state.isListening) Icons.Filled.Stop else Icons.Filled.Refresh,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (state.isListening) "انتهيت" else "ابدأ القراءة رقم ${state.reReadCount + 1}"
                )
            }
        } else {
            PermissionRationaleCard(
                title = "إذن الميكروفون لإعادة القراءة",
                rationale = stringResource(R.string.mic_permission_rationale),
                onRequestClick = onRequestMic
            )
        }
    }

    Button(
        onClick = onNext,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("الانتقال إلى «افهم»")
    }
}

@Composable
private fun ComprehendStepContent(
    state: ReadingUiState,
    onSelectAnswer: (Int, Int) -> Unit,
    onDone: () -> Unit
) {
    val story = state.story ?: return

    if (!state.wrongAnswerHint.isNullOrBlank()) {
        Surface(
            color = CalmAmberContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = state.wrongAnswerHint,
                style = MaterialTheme.typography.bodyMedium,
                color = DeepNavy,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    story.questions.forEachIndexed { qIdx, q ->
        val solved = qIdx in state.questionSolved
        val picked = state.selectedOptionByQ[qIdx]

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            border = BorderStroke(1.dp, if (solved) CalmGreen else WarmBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${qIdx + 1}. ${q.question}",
                        style = MaterialTheme.typography.titleMedium,
                        color = DeepNavy,
                        modifier = Modifier.weight(1f)
                    )
                    if (solved) {
                        Icon(Icons.Filled.Check, contentDescription = "إجابة صحيحة", tint = CalmGreen)
                    }
                }

                q.options.forEachIndexed { oIdx, option ->
                    val isSelected = picked == oIdx
                    val isCorrect = solved && oIdx == q.correctIndex
                    val isWrongTry = isSelected && !isCorrect
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !solved) { onSelectAnswer(qIdx, oIdx) },
                        color = when {
                            isCorrect -> CalmGreenContainer
                            isWrongTry -> CorrectionRedContainer
                            else -> WarmOffWhite
                        },
                        border = BorderStroke(
                            1.dp,
                            when {
                                isCorrect -> CalmGreen
                                isWrongTry -> CorrectionRed
                                else -> WarmBorder
                            }
                        )
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyLarge,
                            color = DeepNavy,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
        }
    }

    if (state.settings.aiEnabled && state.settings.hasApiKey) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = LearnerBlueContainer.copy(alpha = 0.55f)),
            border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ملحوظة المدرّب الذكي",
                    style = MaterialTheme.typography.titleMedium,
                    color = LearnerBlue
                )
                if (state.isLoadingCoach) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("جاري إعداد التوصية...", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    Text(
                        text = state.coachFeedback ?: "قراءة جيّدة! استمر في الممارسة اليومية.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = DeepNavy
                    )
                }
            }
        }
    }

    val allSolved = state.questionSolved.size >= story.questions.size
    if (allSolved) {
        val bestAcc = state.runSummaries.maxOfOrNull { it.accuracy } ?: 0f
        Surface(
            color = if (state.sessionPassed) CalmGreenContainer else LearnerBlueContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (state.sessionPassed) {
                    "أحسنت! أتقنتَ نص «${story.title}» بدقّة ${formatPercentAr(bestAcc)}."
                } else {
                    "أجبتَ عن الأسئلة بنجاح (أفضل دقّة ${formatPercentAr(bestAcc)}). للفتح التلقائي للمستوى التالي، حاول الوصول إلى 90% في القراءة."
                },
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                modifier = Modifier.padding(16.dp)
            )
        }
    }

    Button(
        onClick = onDone,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("العودة إلى المسار")
    }
}
