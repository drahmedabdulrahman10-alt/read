package com.example.ui.reading

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.reading.ArabicTextUtils
import com.example.domain.reading.HUMAN_EVALUATION_LABEL_AR
import com.example.domain.reading.PARENT_SKIP_DIALOG_TITLE_AR
import com.example.domain.reading.canChildSelectStep
import com.example.domain.reading.findNextUnattemptedSentenceIndex
import com.example.domain.reading.tokenizeSentenceForHumanGrading
import kotlinx.coroutines.delay
import com.example.ui.components.CalmNoVoiceSnackbarHost
import com.example.ui.components.DOWNLOAD_VOICE_ACTION_AR
import com.example.ui.components.DailySoftCapScreen
import com.example.ui.components.MovementBreakScreen
import com.example.ui.components.NO_ARABIC_VOICE_MESSAGE_AR
import com.example.ui.components.PracticeSessionLifecycleTracker
import com.example.ui.components.TtsArabicNoticeCard
import com.example.ui.components.UnreviewedBadge
import com.example.ui.components.observePracticeTouchActivity
import com.example.ui.components.openTtsVoiceDownloadSettings
import com.example.ui.dictation.StagedDictationPanel
import com.example.ui.theme.CalmAmber
import com.example.ui.theme.CalmAmberContainer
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

internal enum class MicPermissionAction {
    REQUEST,
    OPEN_SETTINGS
}

internal fun micPermissionAction(
    wasDenied: Boolean,
    shouldShowRationale: Boolean
): MicPermissionAction =
    if (wasDenied && !shouldShowRationale) {
        MicPermissionAction.OPEN_SETTINGS
    } else {
        MicPermissionAction.REQUEST
    }

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        val base = current.baseContext
        if (base === current) return null
        current = base
    }
    return current as? Activity
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingSessionScreen(
    viewModel: ReadingViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val story = state.story
    val context = LocalContext.current

    // P0-3: Full-screen distraction-free movement break (no other content on screen)
    if (state.showMovementBreak) {
        MovementBreakScreen(
            onDoneOrSkip = { viewModel.dismissMovementBreak() }
        )
        return
    }

    // P0-3: Friendly daily soft cap screen
    if (state.showDailySoftCap) {
        DailySoftCapScreen(
            todayRounds = state.todayRoundsAfterCompletion,
            onGoHome = onBack,
            onContinueAnyway = { viewModel.continuePastSoftCap() }
        )
        return
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var micDenied by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, context, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                hasMicPermission = granted
                if (granted) micDenied = false
                viewModel.onMicPermissionChanged(granted)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shouldShowMicRationale = context.findActivity()
        ?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
    val permissionAction = micPermissionAction(
        wasDenied = micDenied,
        shouldShowRationale = shouldShowMicRationale
    )

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        micDenied = !granted
        viewModel.onMicPermissionChanged(granted)
    }

    if (story != null) {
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
                                text = story?.title ?: "جلسة القراءة",
                                style = MaterialTheme.typography.titleLarge
                            )
                            if (story != null && !story.reviewed) {
                                UnreviewedBadge()
                            }
                        }
                        val round = state.activeRound
                        if (round != null) {
                            Text(
                                text = "الجولة ${round.roundIndex + 1} من ${round.totalRounds} · ${arabicSentenceCount(state.roundSentences.size)} + كلمتا إملاء",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedNavy
                            )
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
                    maxReachedStepIndex = state.maxReachedStepIndex,
                    onSelectStep = { viewModel.selectStep(it) },
                    onLongPressLockedStep = { viewModel.requestParentSkip(it) }
                )
                val stepGateHint = state.stepGateHintAr
                if (!stepGateHint.isNullOrBlank()) {
                    LaunchedEffect(stepGateHint) {
                        delay(3_500L)
                        viewModel.dismissStepGateHint()
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = LearnerBlueContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("locked_step_hint_banner")
                    ) {
                        Text(
                            text = stepGateHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = DeepNavy,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                state.parentSkipDialog?.let { dialogState ->
                    ParentSkipPinDialog(
                        dialogState = dialogState,
                        onDismiss = { viewModel.dismissParentSkipDialog() },
                        onRefreshLockout = { viewModel.refreshParentSkipLockout() },
                        onSubmitPin = { viewModel.submitParentSkipPin(it) }
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (state.showTtsArabicNotice) {
                        TtsArabicNoticeCard(
                            onDismiss = { viewModel.dismissTtsArabicNotice() }
                        )
                    }

                    when (state.currentStep) {
                        ReadingStep.LISTEN -> ListenStepContent(
                            state = state,
                            onSelectSentence = { idx -> viewModel.selectListenSentence(idx) },
                            onTapWord = { localSIdx, wIdx, word ->
                                viewModel.speakWordInRoundSentence(word, localSIdx, wIdx)
                            },
                            onPlay = { viewModel.playModelStory() },
                            onStop = { viewModel.stopPlayback() },
                            onToggleSlow = { viewModel.toggleSlowMode() },
                            onNext = { viewModel.advanceFromListenToRead() }
                        )
                        ReadingStep.READ -> ReadStepContent(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            micDenied = micDenied,
                            permissionButtonLabel = if (permissionAction == MicPermissionAction.OPEN_SETTINGS) {
                                "افتح الإعدادات"
                            } else {
                                "منح الإذن"
                            },
                            onRequestMic = {
                                if (permissionAction == MicPermissionAction.OPEN_SETTINGS) {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                } else {
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onSelectListenerMode = { viewModel.selectListenerMode(it) },
                            onOpenListenerModeChooser = { viewModel.openListenerModeChooser() },
                            onToggleReadingRuler = { viewModel.setReadingRulerEnabled(it) },
                            onTapCurrentSentenceWord = { wIdx, word ->
                                viewModel.speakWordInRoundSentence(word, state.readSentenceIdx, wIdx)
                            },
                            onTapWordInSentenceById = { sId, wIdx, word ->
                                viewModel.speakWordInSentenceById(word, sId, wIdx)
                            },
                            onToggleHumanWordFlag = { viewModel.toggleHumanWordFlag(it) },
                            onToggleHumanTapToHear = { viewModel.toggleHumanTapToHearWord() },
                            onPlayCurrentSentenceOffline = { viewModel.playCurrentReadSentenceOffline() },
                            onConfirmHumanSentence = { viewModel.confirmHumanSentence() },
                            onRetryHumanSentence = { viewModel.retryHumanSentence() },
                            onSelectSentence = { viewModel.selectSentenceToRead(it) },
                            onStartListening = { viewModel.startSentenceRecording() },
                            onFinishListening = { viewModel.finishSentenceRecording() },
                            onOverrideWord = { sId, pos -> viewModel.overrideWordAsCorrect(sId, pos) },
                            onRequestTeacherNote = { sId -> viewModel.requestSentenceTeacherNote(sId) },
                            onRetryAiFeedback = { sId -> viewModel.retrySentenceAiFeedback(sId) },
                            onNextSentenceOrNextStep = { viewModel.advanceFromCurrentReadSentence() },
                            onGoToCorrect = { viewModel.selectStep(ReadingStep.CORRECT) }
                        )
                        ReadingStep.CORRECT -> CorrectStepContent(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onHearWordInSentence = { sId, wIdx, word ->
                                viewModel.speakWordInSentenceById(word, sId, wIdx)
                            },
                            onOverrideWord = { sId, pos -> viewModel.overrideWordAsCorrect(sId, pos) },
                            onMarkHumanRetryWordCorrect = { sId, pos ->
                                viewModel.markHumanRetryWordCorrect(sId, pos)
                            },
                            onRequestTeacherNote = { sId -> viewModel.requestSentenceTeacherNote(sId) },
                            onRetryAiFeedback = { sId -> viewModel.retrySentenceAiFeedback(sId) },
                            onStartRetryWrong = { viewModel.startRetryWrongWords() },
                            onFinishRetryWrong = { viewModel.finishRetryWrongWords() },
                            onNext = { viewModel.advanceFromCorrectToDictation() }
                        )
                        ReadingStep.DICTATION -> RoundDictationStepContent(
                            state = state,
                            onSpeakSentence = { viewModel.speakDictationSentence(it) },
                            onSpeakWord = { viewModel.speakWord(it) },
                            onSpeakTargetWord = { viewModel.speakDictationTargetWord(it) },
                            onToggleSlow = { viewModel.toggleSlowMode() },
                            onStage1Pick = { viewModel.onDictationStage1Pick(it) },
                            onStage2PickTile = { viewModel.onDictationStage2PickTile(it) },
                            onStage2RemovePicked = { viewModel.onDictationStage2RemovePicked(it) },
                            onStage2Submit = { viewModel.onDictationStage2Submit() },
                            onStage3Key = { viewModel.onDictationStage3Key(it) },
                            onStage3Backspace = { viewModel.onDictationStage3Backspace() },
                            onStage3Clear = { viewModel.onDictationStage3Clear() },
                            onStage3Submit = { viewModel.onDictationStage3Submit() },
                            onRetryStage = { viewModel.onDictationRetryStage() },
                            onAdvance = { viewModel.onDictationAdvance() },
                            onSkipToFinish = { viewModel.advanceFromDictationToFinish() }
                        )
                        ReadingStep.FINISH -> RoundFinishStepContent(
                            state = state,
                            onSelectAnswer = { qIdx, oIdx -> viewModel.selectAnswer(qIdx, oIdx) },
                            onToggleSpeakComprehension = { itemKey, text, slotIdx ->
                                viewModel.toggleSpeakComprehension(itemKey, text, slotIdx)
                            },
                            onRequestCoach = { viewModel.requestCoachFeedback() },
                            onRetryCoach = { viewModel.retryCoachFeedback() },
                            onHumanPassLesson = { viewModel.confirmHumanLessonPass() },
                            onHumanDeferLesson = { viewModel.deferHumanLessonForLater() },
                            onHearWordInSentence = { sId, wIdx, word ->
                                viewModel.speakWordInSentenceById(word, sId, wIdx)
                            },
                            onNextRound = { viewModel.startNextRoundInStory() },
                            onDone = onBack
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

private val LockedStepGrey = Color(0xFFECEEF2)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReadingStepper(
    currentStep: ReadingStep,
    maxReachedStepIndex: Int,
    onSelectStep: (ReadingStep) -> Unit,
    onLongPressLockedStep: (ReadingStep) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReadingStep.entries.forEach { step ->
            val selected = step == currentStep
            val locked = !canChildSelectStep(step.index, maxReachedStepIndex)
            val completed = !locked && step.index < currentStep.index
            val lockedContentColor = MutedNavy.copy(alpha = 0.65f)
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = { onSelectStep(step) },
                        onLongClick = if (locked) ({ onLongPressLockedStep(step) }) else null
                    )
                    .testTag("reading_step_${step.name}"),
                color = when {
                    selected -> LearnerBlue
                    completed -> CalmGreenContainer
                    locked -> LockedStepGrey
                    else -> WarmSurface
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        selected -> LearnerBlue
                        completed -> CalmGreen.copy(alpha = 0.4f)
                        locked -> MutedNavy.copy(alpha = 0.22f)
                        else -> WarmBorder
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "${step.index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                selected -> WarmSurface
                                completed -> CalmGreen
                                locked -> lockedContentColor
                                else -> MutedNavy
                            }
                        )
                        if (locked) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "مقفلة",
                                tint = lockedContentColor,
                                modifier = Modifier
                                    .size(11.dp)
                                    .testTag("reading_step_lock_${step.name}")
                            )
                        }
                    }
                    Text(
                        text = step.labelAr,
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            selected -> WarmSurface
                            completed -> CalmGreen
                            locked -> lockedContentColor
                            else -> DeepNavy
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ParentSkipPinDialog(
    dialogState: ParentSkipDialogState,
    onDismiss: () -> Unit,
    onRefreshLockout: () -> Unit,
    onSubmitPin: (String) -> Unit
) {
    var pinInput by remember(dialogState.targetStep, dialogState.failedAttempts) {
        mutableStateOf("")
    }

    if (dialogState.isLockedOut) {
        LaunchedEffect(dialogState.isLockedOut) {
            while (true) {
                delay(500L)
                onRefreshLockout()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WarmSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MutedNavy,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = PARENT_SKIP_DIALOG_TITLE_AR,
                    style = MaterialTheme.typography.titleLarge,
                    color = DeepNavy
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!dialogState.isPinConfigured) {
                    Text(
                        text = dialogState.errorOrInfoMessageAr.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = DeepNavy,
                        modifier = Modifier.testTag("parent_skip_no_pin_message")
                    )
                } else {
                    Text(
                        text = "أدخل الرقم السري (4 أرقام) للانتقال إلى خطوة «${dialogState.targetStep.labelAr}».",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedNavy
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pinInput = it },
                        label = { Text("الرقم السري (4 أرقام)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        enabled = !dialogState.isLockedOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("parent_skip_pin_input")
                    )
                    if (!dialogState.errorOrInfoMessageAr.isNullOrBlank()) {
                        Surface(
                            color = CalmAmberContainer,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("parent_skip_pin_message")
                        ) {
                            Text(
                                text = dialogState.errorOrInfoMessageAr,
                                style = MaterialTheme.typography.bodyMedium,
                                color = DeepNavy,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!dialogState.isPinConfigured) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                    modifier = Modifier.testTag("parent_skip_close_button")
                ) {
                    Text("حسنًا")
                }
            } else {
                Button(
                    onClick = { onSubmitPin(pinInput) },
                    enabled = !dialogState.isLockedOut && pinInput.length == 4,
                    colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                    modifier = Modifier.testTag("parent_skip_confirm_button")
                ) {
                    Text("تخطّي")
                }
            }
        },
        dismissButton = if (dialogState.isPinConfigured) {
            {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("parent_skip_cancel_button")
                ) {
                    Text("إلغاء", color = MutedNavy)
                }
            }
        } else {
            null
        }
    )
}

@Composable
private fun MicCaptureControls(
    isListening: Boolean,
    isMicReady: Boolean,
    micRmsLevel: Float,
    isTranscribing: Boolean,
    idleLabel: String,
    idleIcon: ImageVector = Icons.Filled.Mic,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    buttonTestTag: String? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (isListening && isMicReady) {
            Surface(
                color = CalmGreenContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mic_ready_indicator")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(CalmGreen)
                        )
                        Text(
                            text = "تحدّث الآن بهدوء",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = CalmGreen
                        )
                    }
                    LinearProgressIndicator(
                        progress = { micRmsLevel.coerceIn(0.06f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .testTag("mic_level_bar"),
                        color = CalmGreen,
                        trackColor = WarmSurface
                    )
                }
            }
        }

        if (isTranscribing) {
            Surface(
                color = LearnerBlueContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("analyzing_reading_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = LearnerBlue,
                        strokeWidth = 2.5.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "جارٍ تحليل قراءتك…",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = DeepNavy
                        )
                        Text(
                            text = "لحظات قليلة لمراجعة الجملة",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedNavy
                        )
                    }
                }
            }
        }

        val preparing = isListening && !isMicReady
        val btnModifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .let { mod -> if (buttonTestTag != null) mod.testTag(buttonTestTag) else mod }

        Button(
            onClick = { if (isListening) onFinish() else onStart() },
            enabled = !isTranscribing && !preparing,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isListening && isMicReady) CalmAmber else LearnerBlue
            ),
            modifier = btnModifier
        ) {
            when {
                isTranscribing -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = WarmSurface,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جارٍ تحليل قراءتك…")
                }
                preparing -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MutedNavy,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جارٍ التجهيز…")
                }
                isListening -> {
                    Icon(imageVector = Icons.Filled.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("انتهيت")
                }
                else -> {
                    Icon(imageVector = idleIcon, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(idleLabel)
                }
            }
        }
    }
}

@Composable
private fun SentenceAiFeedbackCard(
    record: SentenceAttemptRecord,
    onOverrideWord: (String, Int) -> Unit,
    onHearWord: (String, Int, String) -> Unit,
    onRetryFeedback: (String) -> Unit
) {
    val feedback = record.aiFeedback
    val hasContent = feedback != null && feedback.noteAr.isNotBlank()
    val errorAr = record.aiFeedbackError?.takeIf { it.isNotBlank() }
    if (!record.isLoadingAiFeedback && !hasContent && errorAr == null) return

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sentence_ai_feedback_card_${record.sentenceId}"),
        colors = CardDefaults.cardColors(containerColor = LearnerBlueContainer.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = LearnerBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "ملاحظة المعلّم",
                    style = MaterialTheme.typography.titleMedium,
                    color = LearnerBlue
                )
            }

            if (record.isLoadingAiFeedback) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("جارٍ إعداد الملاحظة…", style = MaterialTheme.typography.bodyMedium, color = MutedNavy)
                }
            } else if (hasContent && feedback != null) {
                Text(text = feedback.noteAr, style = MaterialTheme.typography.bodyLarge, color = DeepNavy)
                val suggestedWords = record.words.filter {
                    it.status.isFlaggedForPractice && it.position in feedback.likelyCorrectWordPositions
                }
                suggestedWords.forEach { w ->
                    Surface(
                        color = WarmSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = w.expectedWord,
                                fontFamily = StoryArabicFontFamily,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = DeepNavy,
                                modifier = Modifier.clickable {
                                    onHearWord(record.sentenceId, w.position, w.expectedWord)
                                }
                            )
                            Button(
                                onClick = { onOverrideWord(record.sentenceId, w.position) },
                                colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue)
                            ) {
                                Text("قرأتُها صحيحة")
                            }
                        }
                    }
                }
            } else if (errorAr != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = errorAr,
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { onRetryFeedback(record.sentenceId) }) {
                        Text("أعِد المحاولة")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingListenerModeCard(
    activeMode: ReadingListenerMode,
    showFullChooser: Boolean,
    preselectedDueToMic: Boolean,
    onSelectMode: (ReadingListenerMode) -> Unit,
    onExpandChooser: () -> Unit
) {
    if (!showFullChooser) {
        Surface(
            color = WarmSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, WarmBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reading_mode_compact_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (activeMode == ReadingListenerMode.HUMAN) Icons.Filled.People else Icons.Filled.Mic,
                        contentDescription = null,
                        tint = if (activeMode == ReadingListenerMode.HUMAN) CalmGreen else LearnerBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "وضع الاستماع: ${activeMode.labelAr}",
                        style = MaterialTheme.typography.labelLarge,
                        color = DeepNavy
                    )
                }
                TextButton(
                    onClick = onExpandChooser,
                    modifier = Modifier.testTag("reading_mode_change_button")
                ) {
                    Text("تغيير")
                }
            }
        }
        return
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reading_mode_chooser_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "كيف تقرأ الآن؟",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val appSelected = activeMode == ReadingListenerMode.APP
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (appSelected) LearnerBlueContainer else WarmOffWhite,
                    border = BorderStroke(
                        if (appSelected) 2.dp else 1.dp,
                        if (appSelected) LearnerBlue else WarmBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectMode(ReadingListenerMode.APP) }
                        .testTag("reading_mode_app_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = if (appSelected) LearnerBlue else MutedNavy,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = ReadingListenerMode.APP.labelAr,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (appSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (appSelected) LearnerBlue else DeepNavy
                        )
                    }
                }

                val humanSelected = activeMode == ReadingListenerMode.HUMAN
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (humanSelected) CalmGreenContainer else WarmOffWhite,
                    border = BorderStroke(
                        if (humanSelected) 2.dp else 1.dp,
                        if (humanSelected) CalmGreen else WarmBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectMode(ReadingListenerMode.HUMAN) }
                        .testTag("reading_mode_human_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.People,
                            contentDescription = null,
                            tint = if (humanSelected) CalmGreen else MutedNavy,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = ReadingListenerMode.HUMAN.labelAr,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (humanSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (humanSelected) CalmGreen else DeepNavy
                        )
                    }
                }
            }
            if (preselectedDueToMic && activeMode == ReadingListenerMode.HUMAN) {
                Text(
                    text = "تم اختيار «مستمع بجانبي» تلقائيًا لعدم توفّر إذن الميكروفون أو التعرّف الصوتي حاليًا.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedNavy
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ReadStepContent(
    state: ReadingUiState,
    hasMicPermission: Boolean,
    micDenied: Boolean,
    permissionButtonLabel: String,
    onRequestMic: () -> Unit,
    onSelectListenerMode: (ReadingListenerMode) -> Unit,
    onOpenListenerModeChooser: () -> Unit,
    onToggleReadingRuler: (Boolean) -> Unit,
    onTapCurrentSentenceWord: (Int, String) -> Unit,
    onTapWordInSentenceById: (String, Int, String) -> Unit,
    onToggleHumanWordFlag: (Int) -> Unit,
    onToggleHumanTapToHear: () -> Unit,
    onPlayCurrentSentenceOffline: () -> Unit,
    onConfirmHumanSentence: () -> Unit,
    onRetryHumanSentence: () -> Unit,
    onSelectSentence: (Int) -> Unit,
    onStartListening: () -> Unit,
    onFinishListening: () -> Unit,
    onOverrideWord: (String, Int) -> Unit,
    onRequestTeacherNote: (String) -> Unit,
    onRetryAiFeedback: (String) -> Unit,
    onNextSentenceOrNextStep: () -> Unit,
    onGoToCorrect: () -> Unit
) {
    val currentSentence = state.roundSentences.getOrNull(state.readSentenceIdx) ?: return
    val textSizeSp = state.settings.storyTextSizeSp
    val currentAttempt = state.sentenceAttempts.firstOrNull { it.sentenceId == currentSentence.id }
    val micReq = remember { BringIntoViewRequester() }
    val nextButtonReq = remember { BringIntoViewRequester() }
    val attemptedSentenceIds = remember(state.sentenceAttempts) {
        state.sentenceAttempts.map { it.sentenceId }.toSet()
    }

    LaunchedEffect(state.readSentenceIdx, state.isListening, hasMicPermission) {
        if (hasMicPermission && currentAttempt == null) {
            micReq.bringIntoView()
        }
    }
    LaunchedEffect(currentAttempt?.sentenceId, state.isListening, state.isTranscribing) {
        if (currentAttempt != null && !state.isListening && !state.isTranscribing) {
            nextButtonReq.bringIntoView()
        }
    }

    ReadingListenerModeCard(
        activeMode = state.activeListenerMode,
        showFullChooser = state.showListenerModeChooser,
        preselectedDueToMic = state.listenerModePreselectedDueToMic,
        onSelectMode = onSelectListenerMode,
        onExpandChooser = onOpenListenerModeChooser
    )

    ReadingRulerToggleRow(
        enabled = state.settings.readingRulerEnabled,
        onToggle = onToggleReadingRuler
    )

    if (state.isHumanListenerMode) {
        HumanListenerReadStepContent(
            state = state,
            currentSentence = currentSentence,
            textSizeSp = textSizeSp,
            attemptedSentenceIds = attemptedSentenceIds,
            onSelectSentence = onSelectSentence,
            onPlaySentenceOffline = onPlayCurrentSentenceOffline,
            onToggleTapToHear = onToggleHumanTapToHear,
            onTapWordToHear = onTapCurrentSentenceWord,
            onToggleWordFlag = onToggleHumanWordFlag,
            onConfirmSentence = onConfirmHumanSentence,
            onRetrySentence = onRetryHumanSentence
        )
        return
    }

    if (!hasMicPermission) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, WarmBorder)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "إذن الميكروفون للقراءة",
                    style = MaterialTheme.typography.titleMedium,
                    color = DeepNavy
                )
                Text(
                    text = stringResource(R.string.mic_permission_rationale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedNavy
                )
                Button(
                    onClick = onRequestMic,
                    modifier = Modifier.testTag("request_mic_button")
                ) {
                    Text(permissionButtonLabel)
                }
            }
        }
        if (micDenied) {
            Text(
                text = "يمكنك الاستماع للنص أو منح إذن الميكروفون لاحقًا للتحقق من قراءتك.",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        state.roundSentences.forEachIndexed { idx, s ->
            val attempted = s.id in attemptedSentenceIds
            FilterChip(
                selected = idx == state.readSentenceIdx,
                onClick = { onSelectSentence(idx) },
                label = { Text(if (attempted) "جملة ${idx + 1} ✓" else "جملة ${idx + 1}") }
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
                text = "اقرأ الجملة على مهلك، واضغط على أي كلمة لسماع نطقها:",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
            val words = remember(currentSentence.text) {
                ArabicTextUtils.tokenizeSentenceChips(currentSentence.text)
            }
            val rulerOn = state.settings.readingRulerEnabled
            ReadingRulerSentencesColumn(
                sentences = state.roundSentences,
                activeSentenceIdx = state.readSentenceIdx,
                attemptedSentenceIds = attemptedSentenceIds,
                rulerEnabled = rulerOn,
                textSizeSp = textSizeSp,
                onSelectSentence = onSelectSentence
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    words.forEachIndexed { wIdx, w ->
                        val highlighted = isWordCurrentlySpeaking(w, state.speakingWord)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                highlighted -> WarmSurface
                                rulerOn -> Color.Transparent
                                else -> WarmOffWhite
                            },
                            border = when {
                                highlighted -> BorderStroke(2.dp, LearnerBlue)
                                rulerOn -> null
                                else -> BorderStroke(1.dp, WarmBorder)
                            },
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onTapCurrentSentenceWord(wIdx, w) }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = w,
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = textSizeSp.sp,
                                    lineHeight = (textSizeSp * 1.85f).sp,
                                    color = if (highlighted) LearnerBlue else DeepNavy,
                                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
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
            color = CalmAmberContainer,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("read_listen_error_banner")
        ) {
            Text(
                text = state.listenError,
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                modifier = Modifier.padding(14.dp)
            )
        }
    }

    if (hasMicPermission) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(micReq)
        ) {
            MicCaptureControls(
                isListening = state.isListening,
                isMicReady = state.isMicReady,
                micRmsLevel = state.micRmsLevel,
                isTranscribing = state.isTranscribing,
                idleLabel = if (currentAttempt != null) {
                    "أعِد قراءة هذه الجملة"
                } else {
                    "ابدأ القراءة (خذ وقتك)"
                },
                onStart = onStartListening,
                onFinish = onFinishListening,
                buttonTestTag = "read_mic_toggle_button"
            )
        }
    }

    if (currentAttempt != null && !state.isListening && !state.isTranscribing) {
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
                    text = "نتيجة هذه الجملة (اضغط على أي كلمة لسماع نطقها):",
                    style = MaterialTheme.typography.labelLarge,
                    color = MutedNavy
                )
                SentenceResultWordsFlow(
                    words = currentAttempt.words,
                    speakingWord = state.speakingWord,
                    textSizeSp = textSizeSp,
                    onHearWord = { pos, word ->
                        onTapWordInSentenceById(currentAttempt.sentenceId, pos, word)
                    }
                )
                // Calm legend (no red!)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("صحيحة ✓", style = MaterialTheme.typography.labelMedium, color = CalmGreen)
                    if (currentAttempt.words.any { it.status.isFlaggedForPractice }) {
                        Text("لنتدرّب عليها", style = MaterialTheme.typography.labelMedium, color = CalmAmber)
                    }
                    if (currentAttempt.words.any { it.status == WordStatus.UNCERTAIN }) {
                        Text("لم أتأكد", style = MaterialTheme.typography.labelMedium, color = LearnerBlue)
                    }
                }
                val flagged = currentAttempt.words.filter { it.status.isFlaggedForPractice }
                flagged.forEach { w ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "لنتدرّب عليها: ${w.expectedWord}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CalmAmber,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { onOverrideWord(currentAttempt.sentenceId, w.position) }) {
                            Text("قرأتُها صحيحة")
                        }
                    }
                }
                val canRequestNote = !currentAttempt.isHumanGraded &&
                    state.settings.aiEnabled &&
                    state.settings.hasApiKey &&
                    !currentAttempt.isLoadingAiFeedback &&
                    (currentAttempt.aiFeedback == null || currentAttempt.aiFeedback.noteAr.isBlank()) &&
                    currentAttempt.aiFeedbackError.isNullOrBlank()
                if (canRequestNote) {
                    TeacherNoteRequestButton(
                        sentenceId = currentAttempt.sentenceId,
                        onClick = { onRequestTeacherNote(currentAttempt.sentenceId) }
                    )
                }
            }
        }

        SentenceAiFeedbackCard(
            record = currentAttempt,
            onOverrideWord = onOverrideWord,
            onHearWord = onTapWordInSentenceById,
            onRetryFeedback = onRetryAiFeedback
        )

        val nextUnattemptedIdx = findNextUnattemptedSentenceIndex(
            roundSentenceIds = state.roundSentences.map { it.id },
            attemptedSentenceIds = state.sentenceAttempts.map { it.sentenceId }.toSet(),
            currentSentenceIdx = state.readSentenceIdx
        )
        Button(
            onClick = onNextSentenceOrNextStep,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .bringIntoViewRequester(nextButtonReq)
                .testTag("read_next_sentence_button")
        ) {
            Text(
                if (nextUnattemptedIdx == null) {
                    "المتابعة"
                } else {
                    "الجملة التالية (${nextUnattemptedIdx + 1} من ${state.roundSentences.size})"
                },
                style = MaterialTheme.typography.titleMedium
            )
        }
    }

    if (state.sentenceAttempts.isNotEmpty() &&
        currentAttempt == null &&
        canChildSelectStep(ReadingStep.CORRECT.index, state.maxReachedStepIndex)
    ) {
        OutlinedButton(
            onClick = onGoToCorrect,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("عرض كلمات التدريب (${arabicSentenceCount(state.sentenceAttempts.size)})")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HumanListenerReadStepContent(
    state: ReadingUiState,
    currentSentence: com.example.domain.model.SentenceItem,
    textSizeSp: Float,
    attemptedSentenceIds: Set<String>,
    onSelectSentence: (Int) -> Unit,
    onPlaySentenceOffline: () -> Unit,
    onToggleTapToHear: () -> Unit,
    onTapWordToHear: (Int, String) -> Unit,
    onToggleWordFlag: (Int) -> Unit,
    onConfirmSentence: () -> Unit,
    onRetrySentence: () -> Unit
) {
    val words = remember(currentSentence.text) {
        tokenizeSentenceForHumanGrading(currentSentence.text)
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        state.roundSentences.forEachIndexed { idx, s ->
            val attempted = s.id in attemptedSentenceIds
            FilterChip(
                selected = idx == state.readSentenceIdx,
                onClick = { onSelectSentence(idx) },
                label = { Text(if (attempted) "جملة ${idx + 1} ✓" else "جملة ${idx + 1}") }
            )
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("human_sentence_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPlaySentenceOffline,
                    modifier = Modifier.testTag("human_listen_sentence_button")
                ) {
                    Icon(
                        imageVector = if (state.isPlayingReadSentence) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isPlayingReadSentence) "إيقاف" else "استمع أولًا")
                }

                FilterChip(
                    selected = state.humanTapToHearWord,
                    onClick = onToggleTapToHear,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("سماع كلمة") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LearnerBlueContainer,
                        selectedLabelColor = LearnerBlue
                    ),
                    modifier = Modifier.testTag("human_tap_to_hear_chip")
                )
            }

            Text(
                text = if (state.humanTapToHearWord) {
                    "اضغط على أي كلمة لسماع نطقها، ثم أوقف «سماع كلمة» لتحديد الكلمات التي تحتاج تدريبًا:"
                } else {
                    "يقرأ المتعلّم بصوت مسموع. اضغط على الكلمة لتحديدها للتدريب (بحد أقصى كلمتان)، أو على أيقونة السماعة تحتها لسماع نطقها:"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )

            val rulerOn = state.settings.readingRulerEnabled
            ReadingRulerSentencesColumn(
                sentences = state.roundSentences,
                activeSentenceIdx = state.readSentenceIdx,
                attemptedSentenceIds = attemptedSentenceIds,
                rulerEnabled = rulerOn,
                textSizeSp = textSizeSp,
                onSelectSentence = onSelectSentence
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    words.forEachIndexed { idx, w ->
                        val isSpeaking = isWordCurrentlySpeaking(w, state.speakingWord)
                        val isFlagged = idx in state.humanFlaggedPositions
                        val idleSurfaceColor = if (rulerOn) WarmSurface else WarmOffWhite
                        val bg = when {
                            isSpeaking -> LearnerBlueContainer
                            isFlagged -> CalmAmberContainer
                            else -> idleSurfaceColor
                        }
                        val borderColor = when {
                            isSpeaking -> LearnerBlue
                            isFlagged -> CalmAmber
                            else -> WarmBorder
                        }
                        val textColor = when {
                            isSpeaking -> LearnerBlue
                            isFlagged -> CalmAmber
                            else -> DeepNavy
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = bg,
                                border = BorderStroke(
                                    if (isSpeaking || isFlagged) 2.dp else 1.dp,
                                    borderColor
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (state.humanTapToHearWord) {
                                            onTapWordToHear(idx, w)
                                        } else {
                                            onToggleWordFlag(idx)
                                        }
                                    }
                                    .testTag("human_word_$idx")
                            ) {
                                Text(
                                    text = w,
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = textSizeSp.sp,
                                    lineHeight = (textSizeSp * 1.85f).sp,
                                    color = textColor,
                                    fontWeight = if (isSpeaking || isFlagged) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSpeaking) LearnerBlueContainer else idleSurfaceColor,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSpeaking) LearnerBlue else WarmBorder
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onTapWordToHear(idx, w) }
                                    .testTag("human_word_speaker_$idx")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = "اسمع كلمة $w",
                                        tint = if (isSpeaking) LearnerBlue else MutedNavy,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.humanFlaggedPositions.isNotEmpty()) {
                    Text(
                        text = "لنتدرّب عليها (${state.humanFlaggedPositions.size}/2)",
                        style = MaterialTheme.typography.labelLarge,
                        color = CalmAmber,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(
                        text = "لم تُحدَّد كلمات للتدريب بعد",
                        style = MaterialTheme.typography.labelLarge,
                        color = CalmGreen
                    )
                }
            }

            if (state.humanMaxFlaggedNotice) {
                Surface(
                    color = CalmAmberContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "الحد الأقصى كلمتان للتدريب في الجملة الواحدة — اضغط على كلمة محدّدة لإلغائها.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (state.humanRetrySentenceNotice) {
                Surface(
                    color = LearnerBlueContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "لا بأس — اقرأ الجملة مرة أخرى بهدوء.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }

    Button(
        onClick = onConfirmSentence,
        colors = ButtonDefaults.buttonColors(containerColor = CalmGreen),
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .testTag("human_sentence_correct_button")
    ) {
        Text(
            text = "قرأها صحيحة ✓",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }

    OutlinedButton(
        onClick = onRetrySentence,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("human_sentence_retry_button")
    ) {
        Icon(imageVector = Icons.Filled.Refresh, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "يعيد الجملة",
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SentenceResultWordsFlow(
    words: List<WordResult>,
    speakingWord: String?,
    textSizeSp: Float,
    onHearWord: (Int, String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        words.forEach { word ->
            val isSpeaking = isWordCurrentlySpeaking(word.expectedWord, speakingWord)
            // P0-1: Calm amber/blue palette — NEVER red!
            val bg = when {
                isSpeaking -> LearnerBlueContainer
                word.status == WordStatus.CORRECT -> CalmGreenContainer
                word.status == WordStatus.UNCERTAIN -> LearnerBlueContainer.copy(alpha = 0.7f)
                else -> CalmAmberContainer
            }
            val fg = when {
                isSpeaking -> LearnerBlue
                word.status == WordStatus.CORRECT -> CalmGreen
                word.status == WordStatus.UNCERTAIN -> LearnerBlue
                else -> CalmAmber
            }
            val border = when {
                isSpeaking -> BorderStroke(2.dp, LearnerBlue)
                word.status.isFlaggedForPractice -> BorderStroke(1.dp, CalmAmber.copy(alpha = 0.6f))
                word.status == WordStatus.UNCERTAIN -> BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.4f))
                else -> null
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = bg,
                border = border,
                modifier = Modifier.clickable { onHearWord(word.position, word.expectedWord) }
            ) {
                Text(
                    text = word.expectedWord,
                    fontFamily = StoryArabicFontFamily,
                    fontSize = textSizeSp.sp,
                    lineHeight = (textSizeSp * 1.85f).sp,
                    color = fg,
                    fontWeight = if (isSpeaking || word.status.isFlaggedForPractice) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CorrectStepContent(
    state: ReadingUiState,
    hasMicPermission: Boolean,
    onRequestMic: () -> Unit,
    onHearWordInSentence: (String, Int, String) -> Unit,
    onOverrideWord: (String, Int) -> Unit,
    onMarkHumanRetryWordCorrect: (String, Int) -> Unit,
    onRequestTeacherNote: (String) -> Unit,
    onRetryAiFeedback: (String) -> Unit,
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
                text = "اقرأ جملة واحدة على الأقل في خطوة «اقرأ» لتظهر كلمات التدريب هنا.",
                style = MaterialTheme.typography.bodyLarge,
                color = MutedNavy,
                modifier = Modifier.padding(18.dp)
            )
        }
        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Text("الانتقال إلى «إملاء»")
        }
        return
    }

    // Calm legend (no red!)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("صحيحة ✓", style = MaterialTheme.typography.labelLarge, color = CalmGreen)
        Text("لنتدرّب عليها", style = MaterialTheme.typography.labelLarge, color = CalmAmber)
        Text("لم أتأكد", style = MaterialTheme.typography.labelLarge, color = LearnerBlue)
    }

    state.sentenceAttempts.forEach { rec ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            border = BorderStroke(1.dp, WarmBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SentenceResultWordsFlow(
                    words = rec.words,
                    speakingWord = state.speakingWord,
                    textSizeSp = textSizeSp,
                    onHearWord = { pos, word -> onHearWordInSentence(rec.sentenceId, pos, word) }
                )
                val canRequestNote = !rec.isHumanGraded &&
                    state.settings.aiEnabled &&
                    state.settings.hasApiKey &&
                    !rec.isLoadingAiFeedback &&
                    (rec.aiFeedback == null || rec.aiFeedback.noteAr.isBlank()) &&
                    rec.aiFeedbackError.isNullOrBlank()
                if (canRequestNote) {
                    TeacherNoteRequestButton(
                        sentenceId = rec.sentenceId,
                        onClick = { onRequestTeacherNote(rec.sentenceId) }
                    )
                }
            }
        }

        SentenceAiFeedbackCard(
            record = rec,
            onOverrideWord = onOverrideWord,
            onHearWord = onHearWordInSentence,
            onRetryFeedback = onRetryAiFeedback
        )
    }

    // Only flagged words (WRONG/SKIPPED, capped at <= 2 per sentence). UNCERTAIN is never flagged!
    val flaggedList = state.sentenceAttempts.flatMap { rec ->
        rec.words.filter { it.status.isFlaggedForPractice }.map { word -> rec.sentenceId to word }
    }

    if (flaggedList.isEmpty()) {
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
                    text = "قراءة رائعة ومستقرة! لا توجد كلمات تحتاج لتدريب إضافي.",
                    style = MaterialTheme.typography.titleMedium,
                    color = CalmGreen
                )
            }
        }
    } else {
        Text(
            text = "كلمات لنتدرّب عليها (${flaggedList.size}):",
            style = MaterialTheme.typography.titleMedium,
            color = DeepNavy
        )

        if (state.isHumanListenerMode) {
            Surface(
                color = WarmSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, WarmBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("human_correct_step_hint")
            ) {
                Text(
                    text = "تدرّب مع المتعلّم على هذه الكلمات بصوت مسموع، ثم اضغط «قرأها صحيحة ✓» لكل كلمة أتقنها.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = DeepNavy,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else if (hasMicPermission) {
            MicCaptureControls(
                isListening = state.isRetryingWrongWords,
                isMicReady = state.isMicReady,
                micRmsLevel = state.micRmsLevel,
                isTranscribing = state.isTranscribing,
                idleLabel = "أعد قراءة هذه الكلمات فقط",
                onStart = onStartRetryWrong,
                onFinish = onFinishRetryWrong
            )
        } else {
            OutlinedButton(onClick = onRequestMic, modifier = Modifier.fillMaxWidth()) {
                Text("منح إذن الميكروفون لإعادة القراءة")
            }
        }

        if (!state.retryMessage.isNullOrBlank()) {
            Surface(
                color = LearnerBlueContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.retryMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = DeepNavy,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        flaggedList.forEach { (sentenceId, word) ->
            val speakingThis = isWordCurrentlySpeaking(word.expectedWord, state.speakingWord)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (speakingThis) LearnerBlueContainer else WarmSurface
                ),
                border = BorderStroke(
                    if (speakingThis) 2.dp else 1.dp,
                    if (speakingThis) LearnerBlue else CalmAmber.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                onHearWordInSentence(sentenceId, word.position, word.expectedWord)
                            }
                    ) {
                        Text(
                            text = word.expectedWord,
                            fontFamily = StoryArabicFontFamily,
                            fontSize = 24.sp,
                            color = if (speakingThis) LearnerBlue else DeepNavy,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "لنتدرّب عليها",
                            style = MaterialTheme.typography.bodySmall,
                            color = CalmAmber
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onHearWordInSentence(sentenceId, word.position, word.expectedWord)
                            }
                        ) {
                            Text("اسمعها")
                        }
                        Button(
                            onClick = {
                                if (state.isHumanListenerMode) {
                                    onMarkHumanRetryWordCorrect(sentenceId, word.position)
                                } else {
                                    onOverrideWord(sentenceId, word.position)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isHumanListenerMode) CalmGreen else LearnerBlue
                            ),
                            modifier = Modifier.testTag("override_read_${word.position}")
                        ) {
                            Text(if (state.isHumanListenerMode) "قرأها صحيحة ✓" else "قرأتُها صحيحة")
                        }
                    }
                }
            }
        }
    }

    Button(
        onClick = onNext,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("correct_next_to_dictation")
    ) {
        Text("الانتقال إلى «إملاء» (كلمتان)", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun RoundDictationStepContent(
    state: ReadingUiState,
    onSpeakSentence: (com.example.domain.dictation.DictationTargetWord) -> Unit,
    onSpeakWord: (String) -> Unit,
    onSpeakTargetWord: (com.example.domain.dictation.DictationTargetWord) -> Unit,
    onToggleSlow: () -> Unit,
    onStage1Pick: (String) -> Unit,
    onStage2PickTile: (Int) -> Unit,
    onStage2RemovePicked: (Int) -> Unit,
    onStage2Submit: () -> Unit,
    onStage3Key: (String) -> Unit,
    onStage3Backspace: () -> Unit,
    onStage3Clear: () -> Unit,
    onStage3Submit: () -> Unit,
    onRetryStage: () -> Unit,
    onAdvance: () -> Unit,
    onSkipToFinish: () -> Unit
) {
    if (state.dictationState.isFinished || state.dictationState.targets.isEmpty()) {
        Surface(
            color = CalmGreenContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "أحسنت! أنهيتَ كلمتي الإملاء لهذه الجولة.",
                style = MaterialTheme.typography.titleMedium,
                color = CalmGreen,
                modifier = Modifier.padding(16.dp)
            )
        }
        Button(
            onClick = onSkipToFinish,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Text("إنهاء الجولة", style = MaterialTheme.typography.titleMedium)
        }
        return
    }

    StagedDictationPanel(
        state = state.dictationState,
        textSizeSp = state.settings.storyTextSizeSp,
        slowMode = state.slowMode,
        onSpeakSentence = onSpeakSentence,
        onSpeakWord = onSpeakWord,
        onSpeakTargetWord = onSpeakTargetWord,
        onToggleSlow = onToggleSlow,
        onStage1Pick = onStage1Pick,
        onStage2PickTile = onStage2PickTile,
        onStage2RemovePicked = onStage2RemovePicked,
        onStage2Submit = onStage2Submit,
        onStage3Key = onStage3Key,
        onStage3Backspace = onStage3Backspace,
        onStage3Clear = onStage3Clear,
        onStage3Submit = onStage3Submit,
        onRetryStage = onRetryStage,
        onAdvance = onAdvance
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoundFinishStepContent(
    state: ReadingUiState,
    onSelectAnswer: (Int, Int) -> Unit,
    onToggleSpeakComprehension: (String, String, Int) -> Unit,
    onRequestCoach: () -> Unit,
    onRetryCoach: () -> Unit,
    onHumanPassLesson: () -> Unit,
    onHumanDeferLesson: () -> Unit,
    onHearWordInSentence: (String, Int, String) -> Unit,
    onNextRound: () -> Unit,
    onDone: () -> Unit
) {
    val story = state.story ?: return
    val round = state.activeRound
    val isLastRound = round == null || round.roundIndex + 1 >= round.totalRounds
    val isHumanFlow = state.usedHumanEvaluationInRound

    if (isHumanFlow && isLastRound) {
        val totalWords = state.sentenceAttempts.sumOf { it.words.size }
        val flaggedWords = state.sentenceAttempts.flatMap { rec ->
            rec.words
                .filter { it.status.isFlaggedForPractice && !it.wasOverridden }
                .map { w -> rec.sentenceId to w }
        }
        val correctWords = (totalWords - flaggedWords.size).coerceAtLeast(0)

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("human_finish_summary_card"),
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ملخّص نهاية القصة",
                        style = MaterialTheme.typography.titleLarge,
                        color = DeepNavy,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = CalmGreenContainer,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = HUMAN_EVALUATION_LABEL_AR,
                            style = MaterialTheme.typography.labelLarge,
                            color = CalmGreen,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (state.sentenceAttempts.isNotEmpty()) {
                        "الجمل المقيّمة في هذه الجولة: ${state.sentenceAttempts.size} من ${state.roundSentences.size} · الكلمات الصحيحة: $correctWords من $totalWords"
                    } else {
                        "أنهيتَ جولة القصة بمساعدة مستمع بجانبك."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = DeepNavy
                )

                if (flaggedWords.isNotEmpty()) {
                    Text(
                        text = "كلمات للتدريب (${flaggedWords.size}):",
                        style = MaterialTheme.typography.labelLarge,
                        color = CalmAmber
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        flaggedWords.forEach { (sId, w) ->
                            Surface(
                                color = CalmAmberContainer,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.5f)),
                                modifier = Modifier.clickable {
                                    onHearWordInSentence(sId, w.position, w.expectedWord)
                                }
                            ) {
                                Text(
                                    text = w.expectedWord,
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = 20.sp,
                                    color = CalmAmber,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "قراءة هادئة ومستقرة دون كلمات متعثّرة متبقّية.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CalmGreen
                    )
                }
            }
        }

        when (state.humanLessonDecision) {
            HumanLessonDecision.PENDING -> {
                Button(
                    onClick = onHumanPassLesson,
                    colors = ButtonDefaults.buttonColors(containerColor = CalmGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .testTag("human_pass_lesson_button")
                ) {
                    Icon(imageVector = Icons.Filled.CheckCircle, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "يجتاز الدرس",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onHumanDeferLesson,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("human_repeat_later_button")
                ) {
                    Text(
                        text = "نعيد القصة لاحقًا",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            HumanLessonDecision.PASSED -> {
                Surface(
                    color = CalmGreenContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("human_decision_passed_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CalmGreen)
                        Text(
                            text = "أحسنت! تم اعتماد اجتياز الدرس ($HUMAN_EVALUATION_LABEL_AR) ويُحتسب ضمن التقدّم وفتح المستوى التالي.",
                            style = MaterialTheme.typography.titleMedium,
                            color = CalmGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            HumanLessonDecision.DEFERRED -> {
                Surface(
                    color = CalmAmberContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("human_decision_deferred_banner")
                ) {
                    Text(
                        text = "تم حفظ تدريب اليوم دون احتساب اجتياز الدرس — يمكنكم إعادة القصة لاحقًا بهدوء.",
                        style = MaterialTheme.typography.titleMedium,
                        color = DeepNavy,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    } else {
        Surface(
            color = CalmGreenContainer,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("round_complete_card")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CalmGreen)
                    Text(
                        text = if (round != null) {
                            "أحسنت! أتممتَ الجولة ${round.roundIndex + 1} من ${round.totalRounds}"
                        } else {
                            "أحسنت! أتممتَ الجولة بنجاح"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = CalmGreen,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = if (isHumanFlow) {
                        "تم حفظ تقدّمك ($HUMAN_EVALUATION_LABEL_AR). في نهاية الجولة الأخيرة ستتمكّن من اعتماد اجتياز الدرس."
                    } else {
                        "تم حفظ تقدّمك لهذه الجولة؛ يمكنك التوقّف الآن أو متابعة جولة أخرى."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = DeepNavy
                )
            }
        }
    }

    if (!state.personalBestMessageAr.isNullOrBlank()) {
        PersonalBestCard(messageAr = state.personalBestMessageAr)
    }

    // Show quick comprehension questions on the final round of the story
    if (isLastRound && story.questions.isNotEmpty()) {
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
            ComprehensionQuestionCard(
                questionIndex = qIdx,
                question = q,
                solved = qIdx in state.questionSolved,
                pickedOptionIndex = state.selectedOptionByQ[qIdx],
                speakingComprehensionKey = state.speakingComprehensionKey,
                onSelectAnswer = { oIdx -> onSelectAnswer(qIdx, oIdx) },
                onToggleSpeakItem = onToggleSpeakComprehension
            )
        }
    }

    if (!isHumanFlow && state.settings.aiEnabled && state.settings.hasApiKey) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = LearnerBlueContainer.copy(alpha = 0.55f)),
            border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("ملحوظة المدرّب", style = MaterialTheme.typography.titleMedium, color = LearnerBlue)
                if (state.isLoadingCoach) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("جاري إعداد التوصية...", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (!state.coachFeedback.isNullOrBlank()) {
                    Text(state.coachFeedback, style = MaterialTheme.typography.bodyLarge, color = DeepNavy)
                } else if (!state.coachFeedbackError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.coachFeedbackError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = DeepNavy,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = onRetryCoach) { Text("أعِد المحاولة") }
                    }
                } else {
                    RoundCoachNoteRequestButton(onClick = onRequestCoach)
                }
            }
        }
    }

    if (!isLastRound && round != null) {
        Button(
            onClick = onNextRound,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("start_next_round_button")
        ) {
            Text(
                "الجولة التالية (${round.roundIndex + 2} من ${round.totalRounds})",
                style = MaterialTheme.typography.titleMedium
            )
        }
    }

    OutlinedButton(
        onClick = onDone,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("finish_round_home_button")
    ) {
        Text("العودة إلى المسار", style = MaterialTheme.typography.titleMedium)
    }
}
