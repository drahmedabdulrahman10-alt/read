package com.example.ui.dictation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.CharDiffPart
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.domain.model.DictationResult
import com.example.domain.reading.ArabicTextUtils
import com.example.ui.components.CalmNoVoiceSnackbarHost
import com.example.ui.components.DOWNLOAD_VOICE_ACTION_AR
import com.example.ui.components.DailySoftCapScreen
import com.example.ui.components.MovementBreakScreen
import com.example.ui.components.NO_ARABIC_VOICE_MESSAGE_AR
import com.example.ui.components.PermissionRationaleCard
import com.example.ui.components.PracticeSessionLifecycleTracker
import com.example.ui.components.TtsArabicNoticeCard
import com.example.ui.components.UnreviewedBadge
import com.example.ui.components.observePracticeTouchActivity
import com.example.ui.components.openTtsVoiceDownloadSettings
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
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictationSessionScreen(
    viewModel: DictationViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    if (state.showMovementBreak) {
        MovementBreakScreen(onDoneOrSkip = { viewModel.dismissMovementBreak() })
        return
    }
    if (state.showDailySoftCap) {
        DailySoftCapScreen(
            todayRounds = state.todayRoundsAfterCompletion,
            onGoHome = onBack,
            onContinueAnyway = { viewModel.continuePastSoftCap() }
        )
        return
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            viewModel.setShowCameraCapture(true)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val copied = copyUriToPaperFile(context, uri)
            if (copied != null) {
                viewModel.onPaperPhotoCaptured(copied)
            }
        }
    }

    if (state.story != null) {
        PracticeSessionLifecycleTracker(
            onResume = { viewModel.onSessionResumed() },
            onPause = { viewModel.onSessionPaused() },
            onTick = { viewModel.onSessionTick() }
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.noVoiceEvents.collect {
            snackbarHostState.currentSnackbarData?.dismiss()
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

    Scaffold(
        modifier = Modifier.observePracticeTouchActivity { viewModel.onSessionUserActivity() },
        containerColor = WarmOffWhite,
        snackbarHost = { CalmNoVoiceSnackbarHost(snackbarHostState) },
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
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "الإملاء · ${state.mode.labelAr}",
                                style = MaterialTheme.typography.titleLarge
                            )
                            val currentSentence = state.sentences.getOrNull(state.currentIndex)
                            if (currentSentence != null && !currentSentence.reviewed) {
                                UnreviewedBadge()
                            }
                        }
                        Text(
                            text = "${state.inputMethod.labelAr} · ${state.story?.title.orEmpty()}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedNavy
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (state.showCameraCapture && hasCameraPermission) {
            CameraXCaptureView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                onPhotoCaptured = { file -> viewModel.onPaperPhotoCaptured(file) },
                onCancel = { viewModel.setShowCameraCapture(false) }
            )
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
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (state.showTtsArabicNotice) {
                    TtsArabicNoticeCard(
                        onDismiss = { viewModel.dismissTtsArabicNotice() }
                    )
                }

                when (state.inputMethod) {
                    DictationInputMethod.STAGED -> {
                        if (state.isSessionFinished || state.staged.isFinished) {
                            Surface(
                                color = CalmGreenContainer,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "أحسنت! اكتمل الإملاء المرحلي",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = CalmGreen
                                    )
                                    Text(
                                        text = "تدرّبتَ على ${state.staged.targets.size} كلمات عبر المراحل الثلاث.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = DeepNavy
                                    )
                                }
                            }
                            Button(
                                onClick = onBack,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                            ) {
                                Text("العودة إلى المسار")
                            }
                        } else {
                            StagedDictationPanel(
                                state = state.staged,
                                textSizeSp = state.settings.storyTextSizeSp,
                                slowMode = state.slowMode,
                                onSpeakSentence = { viewModel.speakStagedSentence(it) },
                                onSpeakWord = { viewModel.speakWord(it) },
                                onSpeakTargetWord = { viewModel.speakStagedTargetWord(it) },
                                onToggleSlow = { viewModel.toggleSlowMode() },
                                onStage1Pick = { viewModel.onStagedStage1Pick(it) },
                                onStage2PickTile = { viewModel.onStagedStage2PickTile(it) },
                                onStage2RemovePicked = { viewModel.onStagedStage2RemovePicked(it) },
                                onStage2Submit = { viewModel.onStagedStage2Submit() },
                                onStage3Key = { viewModel.onStagedStage3Key(it) },
                                onStage3Backspace = { viewModel.onStagedStage3Backspace() },
                                onStage3Clear = { viewModel.onStagedStage3Clear() },
                                onStage3Submit = { viewModel.onStagedStage3Submit() },
                                onRetryStage = { viewModel.onStagedRetry() },
                                onAdvance = { viewModel.onStagedAdvance() }
                            )
                        }
                    }
                    DictationInputMethod.SCREEN -> {
                        ScreenDictationContent(
                            state = state,
                            onSpeak = { isReplay -> viewModel.speakCurrentSentence(isReplay) },
                            onTapWordInSentence = { sIdx, wPos, word ->
                                viewModel.speakWordInSentence(word, sIdx, wPos)
                            },
                            onToggleSlow = { viewModel.toggleSlowMode() },
                            onObservedReady = { viewModel.markObservedReady() },
                            onTypedChange = { viewModel.updateTypedText(it) },
                            onSubmitSentence = { viewModel.submitCurrentScreenSentence() },
                            onNextSentence = { viewModel.goToNextScreenSentence() },
                            onOverrideWord = { sIdx, wPos -> viewModel.overrideScreenWord(sIdx, wPos) },
                            onBack = onBack
                        )
                    }
                    DictationInputMethod.PAPER -> {
                        PaperDictationContent(
                            state = state,
                            hasCameraPermission = hasCameraPermission,
                            onSpeak = { isReplay -> viewModel.speakCurrentSentence(isReplay) },
                            onTapWord = { word -> viewModel.speakWord(word) },
                            onToggleSlow = { viewModel.toggleSlowMode() },
                            onObservedReady = { viewModel.markObservedReady() },
                            onNextAudioSentence = { viewModel.goToNextScreenSentence() },
                            onOpenCamera = {
                                if (hasCameraPermission) {
                                    viewModel.setShowCameraCapture(true)
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            onPickPhoto = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onToggleWordWrong = { pos -> viewModel.togglePaperWordWrong(pos) },
                            onRequestAiSuggestions = { viewModel.requestPaperAiSuggestions() },
                            onAcceptSuggestion = { viewModel.acceptPaperSuggestion(it) },
                            onRejectSuggestion = { viewModel.rejectPaperSuggestion(it) },
                            onFinishPaper = { viewModel.finishPaperSession() },
                            onBack = onBack
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ScreenDictationContent(
    state: DictationUiState,
    onSpeak: (Boolean) -> Unit,
    onTapWordInSentence: (Int, Int, String) -> Unit,
    onToggleSlow: () -> Unit,
    onObservedReady: () -> Unit,
    onTypedChange: (String) -> Unit,
    onSubmitSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onOverrideWord: (Int, Int) -> Unit,
    onBack: () -> Unit
) {
    if (state.isSessionFinished) {
        DictationFinalSummary(
            state = state,
            onTapWordInSentence = onTapWordInSentence,
            onOverrideWord = onOverrideWord,
            onDone = onBack
        )
        return
    }

    val sentence = state.sentences.getOrNull(state.currentIndex) ?: return
    val textSizeSp = state.settings.storyTextSizeSp

    Text(
        text = "الجملة ${state.currentIndex + 1} من ${state.sentences.size} — ${state.mode.descriptionAr}",
        style = MaterialTheme.typography.bodyMedium,
        color = MutedNavy
    )

    // Source sentence visibility per mode
    when (state.mode) {
        DictationMode.COPIED -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                border = BorderStroke(1.dp, WarmBorder)
            ) {
                Text(
                    text = sentence.text,
                    fontFamily = StoryArabicFontFamily,
                    fontSize = textSizeSp.sp,
                    lineHeight = (textSizeSp * 1.85f).sp,
                    color = DeepNavy,
                    modifier = Modifier.padding(18.dp)
                )
            }
        }
        DictationMode.OBSERVED -> {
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
                        text = sentence.text,
                        fontFamily = StoryArabicFontFamily,
                        fontSize = textSizeSp.sp,
                        lineHeight = (textSizeSp * 1.85f).sp,
                        color = DeepNavy,
                        modifier = if (state.isObservedReady) Modifier.blur(18.dp) else Modifier
                    )
                    if (!state.isObservedReady) {
                        Button(
                            onClick = onObservedReady,
                            modifier = Modifier.testTag("dictation_ready_button")
                        ) {
                            Icon(Icons.Filled.VisibilityOff, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("جاهز — أخفِ النص وانطقه")
                        }
                    }
                }
            }
        }
        DictationMode.AUDIO, DictationMode.TEST -> {
            val isTest = state.mode == DictationMode.TEST
            val initialPlayed = state.currentIndex in state.hasPlayedInitialByIndex
            val replaysLeft = state.replaysLeftByIndex[state.currentIndex] ?: 0
            val canSpeak = !isTest || !initialPlayed || replaysLeft > 0

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onSpeak(initialPlayed) },
                    enabled = canSpeak,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dictation_speak_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        when {
                            !isTest -> "أعِد"
                            !initialPlayed -> "استمع للجملة"
                            replaysLeft > 0 -> "أعِد (مرة واحدة)"
                            else -> "انتهت الإعادة"
                        }
                    )
                }

                if (!isTest) {
                    OutlinedButton(
                        onClick = onToggleSlow,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (state.slowMode) LearnerBlueContainer else WarmSurface
                        )
                    ) {
                        Icon(Icons.Filled.SlowMotionVideo, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.slowMode) "أبطأ ✓" else "أبطأ")
                    }
                }
            }
        }
    }

    OutlinedTextField(
        value = state.typedText,
        onValueChange = onTypedChange,
        label = { Text("اكتب الجملة هنا") },
        textStyle = MaterialTheme.typography.titleLarge.copy(
            fontFamily = StoryArabicFontFamily,
            fontSize = 24.sp,
            lineHeight = 40.sp,
            color = LearnerBlue
        ),
        minLines = 2,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dictation_input_field")
    )

    val currentChecked = state.currentSentenceChecked
    if (currentChecked == null) {
        Button(
            onClick = onSubmitSentence,
            enabled = state.typedText.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("dictation_check_button")
        ) {
            Text(if (state.mode == DictationMode.TEST) "التالي" else "تحقّق من الإملاء")
        }
    } else {
        DictationSentenceResultsCard(
            item = currentChecked,
            speakingWord = state.speakingWord,
            onTapWord = { wPos, word -> onTapWordInSentence(currentChecked.sentenceIndex, wPos, word) },
            onOverrideWord = { pos -> onOverrideWord(currentChecked.sentenceIndex, pos) }
        )
        Button(
            onClick = onNextSentence,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dictation_next_button")
        ) {
            Text(
                if (state.currentIndex + 1 >= state.sentences.size) "إنهاء الجلسة" else "التالي"
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DictationSentenceResultsCard(
    item: LoggedDictationItem,
    speakingWord: String?,
    onTapWord: (Int, String) -> Unit,
    onOverrideWord: (Int) -> Unit
) {
    val rawDiacritizedWords = remember(item.expectedSentence) {
        ArabicTextUtils.tokenizeRawWords(item.expectedSentence)
    }
    val wrong = item.results.filter { !it.isCorrect }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "اضغط على أي كلمة لسماع نطقها:",
                style = MaterialTheme.typography.labelLarge,
                color = MutedNavy
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item.results.forEach { res ->
                    val wordToSpeak = rawDiacritizedWords.getOrNull(res.position) ?: res.expectedWord
                    val isSpeaking = !speakingWord.isNullOrBlank() &&
                        ArabicTextUtils.cleanWordForSpeech(wordToSpeak) == speakingWord
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            isSpeaking -> LearnerBlueContainer
                            res.isCorrect -> CalmGreenContainer
                            else -> CorrectionRedContainer
                        },
                        border = if (isSpeaking) BorderStroke(2.dp, LearnerBlue) else null,
                        modifier = Modifier.clickable { onTapWord(res.position, wordToSpeak) }
                    ) {
                        Text(
                            text = wordToSpeak,
                            fontFamily = StoryArabicFontFamily,
                            fontSize = 22.sp,
                            color = when {
                                isSpeaking -> LearnerBlue
                                res.isCorrect -> CalmGreen
                                else -> CorrectionRed
                            },
                            fontWeight = if (isSpeaking) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }

    if (wrong.isEmpty()) {
        Surface(
            color = CalmGreenContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CalmGreen)
                Text(
                    text = "كتابة سليمة ومتقنة!",
                    style = MaterialTheme.typography.titleMedium,
                    color = CalmGreen
                )
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            wrong.forEach { res ->
                val wordToSpeak = rawDiacritizedWords.getOrNull(res.position) ?: res.expectedWord
                val isSpeaking = !speakingWord.isNullOrBlank() &&
                    ArabicTextUtils.cleanWordForSpeech(wordToSpeak) == speakingWord
                DictationWordComparisonCard(
                    result = res,
                    isSpeakingExpected = isSpeaking,
                    onHearExpected = { onTapWord(res.position, wordToSpeak) },
                    onOverride = { onOverrideWord(res.position) }
                )
            }
        }
    }
}

@Composable
private fun DictationWordComparisonCard(
    result: DictationResult,
    isSpeakingExpected: Boolean,
    onHearExpected: () -> Unit,
    onOverride: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isSpeakingExpected) LearnerBlueContainer else WarmSurface
        ),
        border = BorderStroke(
            if (isSpeakingExpected) 2.dp else 1.dp,
            if (isSpeakingExpected) LearnerBlue else CorrectionRed.copy(alpha = 0.35f)
        )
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
                        text = "كلمتك:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedNavy
                    )
                    if (result.typedWord == null) {
                        Text(
                            text = "— (كلمة ناقصة)",
                            style = MaterialTheme.typography.titleLarge,
                            color = CorrectionRed
                        )
                    } else {
                        HighlightedWordText(
                            parts = result.typedHighlights,
                            baseColor = LearnerBlue,
                            highlightColor = CorrectionRed
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onHearExpected() }
                        .padding(4.dp)
                ) {
                    Text(
                        text = "الصواب (اضغط للسماع):",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSpeakingExpected) LearnerBlue else MutedNavy
                    )
                    HighlightedWordText(
                        parts = result.expectedHighlights,
                        baseColor = if (isSpeakingExpected) LearnerBlue else DeepNavy,
                        highlightColor = CalmGreen
                    )
                }
            }

            if (result.category != null) {
                Surface(
                    color = CorrectionRedContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = result.category.labelAr,
                        style = MaterialTheme.typography.labelLarge,
                        color = CorrectionRed,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            if (!result.ruleAr.isNullOrBlank()) {
                Text(
                    text = result.ruleAr,
                    style = MaterialTheme.typography.bodyMedium,
                    color = DeepNavy
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onHearExpected) {
                    Text("اسمعها")
                }
                OutlinedButton(
                    onClick = onOverride,
                    modifier = Modifier.testTag("override_dictation_${result.position}")
                ) {
                    Text("كتبتُها صحيحة")
                }
            }
        }
    }
}

@Composable
private fun HighlightedWordText(
    parts: List<CharDiffPart>,
    baseColor: androidx.compose.ui.graphics.Color,
    highlightColor: androidx.compose.ui.graphics.Color
) {
    val annotated = buildAnnotatedString {
        parts.forEach { part ->
            if (part.isHighlighted) {
                withStyle(
                    SpanStyle(
                        color = highlightColor,
                        fontWeight = FontWeight.Bold,
                        background = highlightColor.copy(alpha = 0.14f)
                    )
                ) {
                    append(part.text)
                }
            } else {
                withStyle(SpanStyle(color = baseColor)) {
                    append(part.text)
                }
            }
        }
    }
    Text(
        text = annotated,
        fontFamily = StoryArabicFontFamily,
        fontSize = 24.sp
    )
}

@Composable
private fun DictationFinalSummary(
    state: DictationUiState,
    onTapWordInSentence: (Int, Int, String) -> Unit,
    onOverrideWord: (Int, Int) -> Unit,
    onDone: () -> Unit
) {
    val totalWords = state.checkedItems.sumOf { it.results.size }.coerceAtLeast(1)
    val correctWords = state.checkedItems.sumOf { item -> item.results.count { it.isCorrect } }

    Surface(
        color = CalmGreenContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "اكتملت جلسة الإملاء",
                style = MaterialTheme.typography.titleLarge,
                color = CalmGreen
            )
            Text(
                text = "الكلمات الصحيحة: $correctWords من $totalWords",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy
            )
        }
    }

    if (!state.coachFeedback.isNullOrBlank()) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = LearnerBlueContainer.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("ملحوظة المدرّب الذكي", style = MaterialTheme.typography.titleMedium, color = LearnerBlue)
                Text(state.coachFeedback, style = MaterialTheme.typography.bodyLarge, color = DeepNavy)
            }
        }
    }

    state.checkedItems.forEach { item ->
        DictationSentenceResultsCard(
            item = item,
            speakingWord = state.speakingWord,
            onTapWord = { wPos, word -> onTapWordInSentence(item.sentenceIndex, wPos, word) },
            onOverrideWord = { pos -> onOverrideWord(item.sentenceIndex, pos) }
        )
    }

    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
        Text("العودة إلى المسار")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaperDictationContent(
    state: DictationUiState,
    hasCameraPermission: Boolean,
    onSpeak: (Boolean) -> Unit,
    onTapWord: (String) -> Unit,
    onToggleSlow: () -> Unit,
    onObservedReady: () -> Unit,
    onNextAudioSentence: () -> Unit,
    onOpenCamera: () -> Unit,
    onPickPhoto: () -> Unit,
    onToggleWordWrong: (Int) -> Unit,
    onRequestAiSuggestions: () -> Unit,
    onAcceptSuggestion: (com.example.data.ai.PaperMistakeSuggestion) -> Unit,
    onRejectSuggestion: (com.example.data.ai.PaperMistakeSuggestion) -> Unit,
    onFinishPaper: () -> Unit,
    onBack: () -> Unit
) {
    if (state.isSessionFinished) {
        Surface(
            color = CalmGreenContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("تم حفظ تصحيح الإملاء الورقي", style = MaterialTheme.typography.titleLarge, color = CalmGreen)
                val wrongCount = state.paperWords.count { it.isMarkedWrong }
                Text("عدد الكلمات المحددة للمراجعة: $wrongCount", style = MaterialTheme.typography.bodyLarge, color = DeepNavy)
            }
        }
        if (state.paperWords.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                border = BorderStroke(1.dp, WarmBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "اضغط على أي كلمة لسماع نطقها:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MutedNavy
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.paperWords.forEach { pw ->
                            val isSpeaking = !state.speakingWord.isNullOrBlank() &&
                                ArabicTextUtils.cleanWordForSpeech(pw.word) == state.speakingWord
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when {
                                    isSpeaking -> LearnerBlueContainer
                                    pw.isMarkedWrong -> CorrectionRedContainer
                                    else -> CalmGreenContainer
                                },
                                border = if (isSpeaking) BorderStroke(2.dp, LearnerBlue) else null,
                                modifier = Modifier.clickable { onTapWord(pw.word) }
                            ) {
                                Text(
                                    text = pw.word,
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = 20.sp,
                                    color = when {
                                        isSpeaking -> LearnerBlue
                                        pw.isMarkedWrong -> CorrectionRed
                                        else -> CalmGreen
                                    },
                                    fontWeight = if (isSpeaking) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("العودة إلى المسار")
        }
        return
    }

    val currentSentence = state.sentences.getOrNull(state.currentIndex)
    if (currentSentence != null) {
        Text(
            text = "استمع للجمل واكتبها على الورق، ثم التقط صورة للورقة للمقارنة:",
            style = MaterialTheme.typography.bodyMedium,
            color = MutedNavy
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onSpeak(false) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("اسمع الجملة ${state.currentIndex + 1}/${state.sentences.size}")
            }
            if (state.mode != DictationMode.TEST) {
                OutlinedButton(onClick = onToggleSlow) {
                    Text(if (state.slowMode) "أبطأ ✓" else "أبطأ")
                }
            }
            if (state.currentIndex + 1 < state.sentences.size) {
                OutlinedButton(onClick = onNextAudioSentence) {
                    Text("التالية")
                }
            }
        }
    }

    if (!hasCameraPermission) {
        PermissionRationaleCard(
            title = "تصوير ورقة الإملاء",
            rationale = stringResource(R.string.camera_permission_rationale),
            onRequestClick = onOpenCamera,
            onSecondaryClick = onPickPhoto,
            secondaryLabel = "اختيار صورة من الجهاز"
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onOpenCamera,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("تصوير الورقة")
            }
            OutlinedButton(
                onClick = onPickPhoto,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("اختيار صورة")
            }
        }
    }

    val photo = state.paperPhotoFile
    if (photo != null && photo.exists()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Photo side
            Card(
                modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                border = BorderStroke(1.dp, WarmBorder)
            ) {
                AsyncImage(
                    model = photo,
                    contentDescription = "صورة ورقة الإملاء",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentScale = ContentScale.Fit
                )
            }

            // Word-by-word correct text beside the photo
            Card(
                modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                border = BorderStroke(1.dp, WarmBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "اضغط على أي كلمة بها خطأ:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MutedNavy
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.paperWords.forEach { pw ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (pw.isMarkedWrong) CorrectionRedContainer else WarmOffWhite,
                                border = BorderStroke(
                                    1.dp,
                                    if (pw.isMarkedWrong) CorrectionRed else WarmBorder
                                ),
                                modifier = Modifier.clickable { onToggleWordWrong(pw.position) }
                            ) {
                                Text(
                                    text = pw.word,
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = 20.sp,
                                    color = if (pw.isMarkedWrong) CorrectionRed else DeepNavy,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.settings.aiEnabled && state.settings.hasApiKey) {
            OutlinedButton(
                onClick = onRequestAiSuggestions,
                enabled = !state.isLoadingSuggestions,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.isLoadingSuggestions) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جاري قراءة الورقة...")
                } else {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("اقترح الأخطاء")
                }
            }
        }

        if (!state.aiError.isNullOrBlank()) {
            Surface(color = CalmAmberContainer, shape = RoundedCornerShape(10.dp)) {
                Text(
                    text = state.aiError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = DeepNavy,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (!state.paperAiTranscript.isNullOrBlank()) {
            Surface(color = LearnerBlueContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "ما قرأه الذكاء الاصطناعي من الورقة: ${state.paperAiTranscript}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DeepNavy,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        state.paperSuggestions.forEach { sug ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "اقتراح: «${sug.observedWord}» بدل «${sug.expectedWord}» (${sug.reasonAr})",
                        style = MaterialTheme.typography.bodyLarge,
                        color = DeepNavy
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onAcceptSuggestion(sug) }) { Text("قبول") }
                        OutlinedButton(onClick = { onRejectSuggestion(sug) }) { Text("رفض") }
                    }
                }
            }
        }
    }

    Button(
        onClick = onFinishPaper,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("حفظ وإنهاء الجلسة")
    }
}

@Composable
private fun CameraXCaptureView(
    modifier: Modifier = Modifier,
    onPhotoCaptured: (File) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val imageCapture = remember { ImageCapture.Builder().build() }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val provider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture
                        )
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            OutlinedButton(onClick = onCancel) {
                Text("إلغاء", color = WarmSurface)
            }
            Button(
                onClick = {
                    val dir = File(context.filesDir, "paper_photos").apply { mkdirs() }
                    val outFile = File(dir, "paper_${System.currentTimeMillis()}.jpg")
                    val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                    imageCapture.takePicture(
                        opts,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                onPhotoCaptured(outFile)
                            }
                            override fun onError(exception: ImageCaptureException) {
                                onCancel()
                            }
                        }
                    )
                }
            ) {
                Text("التقاط الصورة")
            }
        }
    }
}

private fun copyUriToPaperFile(context: Context, uri: Uri): File? {
    return runCatching {
        val dir = File(context.filesDir, "paper_photos").apply { mkdirs() }
        val file = File(dir, "paper_${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { out -> input.copyTo(out) }
        }
        file
    }.getOrNull()
}
