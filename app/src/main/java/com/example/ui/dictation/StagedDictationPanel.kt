package com.example.ui.dictation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.dictation.DictationStage
import com.example.domain.dictation.DictationTargetWord
import com.example.domain.dictation.StagedDictationEngine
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
import com.example.ui.theme.WarmSurfaceVariant

sealed interface StagedFeedback {
    data class Correct(val word: String) : StagedFeedback
    data class RetryOnce(val correctWord: String, val ruleAr: String) : StagedFeedback
    data class MoveOnAfterRetry(val correctWord: String, val ruleAr: String) : StagedFeedback
}

data class StagedDictationState(
    val targets: List<DictationTargetWord> = emptyList(),
    val currentTargetIndex: Int = 0,
    val currentStage: DictationStage = DictationStage.CHOOSE_LETTER,
    val stage2PickedIndices: List<Int> = emptyList(),
    val stage3Typed: String = "",
    val retryUsedForCurrentStage: Boolean = false,
    val feedback: StagedFeedback? = null,
    val correctCount: Int = 0,
    val isFinished: Boolean = false
) {
    val currentTarget: DictationTargetWord?
        get() = targets.getOrNull(currentTargetIndex)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StagedDictationPanel(
    state: StagedDictationState,
    textSizeSp: Float,
    slowMode: Boolean,
    onSpeakSentence: (DictationTargetWord) -> Unit,
    onSpeakWord: (String) -> Unit,
    onSpeakTargetWord: ((DictationTargetWord) -> Unit)? = null,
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
    modifier: Modifier = Modifier
) {
    val target = state.currentTarget ?: return
    val sentenceTokens = remember(target.sentenceText, target.wordIndex) {
        StagedDictationEngine.blankSentenceTokens(target.sentenceText, target.wordIndex)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Stage & word progress bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "كلمة ${state.currentTargetIndex + 1} من ${state.targets.size}",
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy,
                fontWeight = FontWeight.SemiBold
            )
            Surface(
                color = LearnerBlueContainer,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = "المرحلة ${state.currentStage.number} من 3 · ${state.currentStage.labelAr}",
                    style = MaterialTheme.typography.labelLarge,
                    color = LearnerBlue,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Sentence with target word blanked + listen controls
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            border = BorderStroke(1.dp, WarmBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    sentenceTokens.forEach { (word, isBlank) ->
                        if (isBlank) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = LearnerBlueContainer,
                                border = BorderStroke(1.5.dp, LearnerBlue),
                                modifier = Modifier
                                    .clickable {
                                        onSpeakTargetWord?.invoke(target) ?: onSpeakWord(target.rawWord)
                                    }
                                    .testTag("staged_sentence_blank")
                            ) {
                                Text(
                                    text = "________",
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = textSizeSp.sp,
                                    color = LearnerBlue,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                )
                            }
                        } else {
                            Text(
                                text = word,
                                fontFamily = StoryArabicFontFamily,
                                fontSize = textSizeSp.sp,
                                lineHeight = (textSizeSp * 1.8f).sp,
                                color = DeepNavy,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onSpeakSentence(target) },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("staged_listen_sentence_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("استمع للجملة")
                    }
                    OutlinedButton(
                        onClick = onToggleSlow,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (slowMode) LearnerBlueContainer else WarmSurface
                        ),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Filled.SlowMotionVideo, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (slowMode) "أبطأ ✓" else "أبطأ")
                    }
                }
            }
        }

        // Feedback banner (calm amber/blue/green — never red flood)
        val fb = state.feedback
        if (fb != null) {
            when (fb) {
                is StagedFeedback.Correct -> {
                    Surface(
                        color = CalmGreenContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CalmGreen.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staged_feedback_correct")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CalmGreen)
                                Text(
                                    text = "أحسنت! «${fb.word}»",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CalmGreen,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = onAdvance,
                                colors = ButtonDefaults.buttonColors(containerColor = CalmGreen),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("staged_advance_button")
                            ) {
                                Text("التالي", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
                is StagedFeedback.RetryOnce -> {
                    Surface(
                        color = CalmAmberContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staged_feedback_retry")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "الشكل الصحيح: ${fb.correctWord}",
                                fontFamily = StoryArabicFontFamily,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = DeepNavy
                            )
                            Text(
                                text = fb.ruleAr,
                                style = MaterialTheme.typography.bodyMedium,
                                color = DeepNavy
                            )
                            Button(
                                onClick = onRetryStage,
                                colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("staged_retry_button")
                            ) {
                                Text("جرّب مرة أخرى بهدوء")
                            }
                        }
                    }
                }
                is StagedFeedback.MoveOnAfterRetry -> {
                    Surface(
                        color = LearnerBlueContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staged_feedback_move_on")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "الشكل الصحيح: ${fb.correctWord}",
                                fontFamily = StoryArabicFontFamily,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = DeepNavy
                            )
                            Text(
                                text = "لا بأس، سنتدرّب عليها لاحقًا. ${fb.ruleAr}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedNavy
                            )
                            Button(
                                onClick = onAdvance,
                                colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("staged_advance_button")
                            ) {
                                Text("التالي")
                            }
                        }
                    }
                }
            }
            return@Column
        }

        // Stage-specific interactive area
        when (state.currentStage) {
            DictationStage.CHOOSE_LETTER -> {
                Stage1ChooseLetterCard(
                    target = target,
                    onPickOption = onStage1Pick
                )
            }

            DictationStage.ARRANGE_TILES -> {
                val displayShuffledTiles = remember(target) {
                    if (target.stage2ShuffledDisplayTiles.size == target.stage2ShuffledTiles.size) {
                        target.stage2ShuffledDisplayTiles
                    } else {
                        val canonicalDisplay = StagedDictationEngine.formatTilesWithTatweel(target.stage2CanonicalTiles)
                        val remainingPairs = target.stage2CanonicalTiles.zip(canonicalDisplay).toMutableList()
                        target.stage2ShuffledTiles.map { rawTile ->
                            val matchIdx = remainingPairs.indexOfFirst { it.first == rawTile }
                            if (matchIdx >= 0) remainingPairs.removeAt(matchIdx).second else rawTile
                        }
                    }
                }
                val assembledWord = remember(state.stage2PickedIndices, target.stage2ShuffledTiles) {
                    state.stage2PickedIndices.joinToString("") { idx ->
                        target.stage2ShuffledTiles.getOrNull(idx).orEmpty()
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    border = BorderStroke(1.dp, WarmBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "رتّب المقاطع لتكوين الكلمة (من اليمين إلى اليسار):",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedNavy
                        )

                        // Continuous joined Arabic word preview + removable picked tiles
                        Surface(
                            color = WarmOffWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, LearnerBlue.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 76.dp)
                        ) {
                            if (state.stage2PickedIndices.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "اضغط على المقاطع بالأسفل بالترتيب",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MutedNavy
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = assembledWord,
                                        fontFamily = StoryArabicFontFamily,
                                        fontSize = 36.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = LearnerBlue,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("stage2_assembled_word")
                                    )

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        state.stage2PickedIndices.forEachIndexed { pos, tileIdx ->
                                            val tileText = displayShuffledTiles.getOrNull(tileIdx)
                                                ?: target.stage2ShuffledTiles.getOrNull(tileIdx).orEmpty()
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = LearnerBlueContainer,
                                                border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .heightIn(min = 42.dp)
                                                    .widthIn(min = 50.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { onStage2RemovePicked(pos) }
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Text(
                                                        text = tileText,
                                                        fontFamily = StoryArabicFontFamily,
                                                        fontSize = 21.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = LearnerBlue
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Available tiles bank (showing connecting tatweel forms)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            target.stage2ShuffledTiles.forEachIndexed { idx, rawTile ->
                                val used = idx in state.stage2PickedIndices
                                val displayTile = displayShuffledTiles.getOrElse(idx) { rawTile }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (used) WarmSurfaceVariant else WarmSurface,
                                    border = BorderStroke(
                                        1.5.dp,
                                        if (used) WarmBorder else DeepNavy.copy(alpha = 0.28f)
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 54.dp)
                                        .widthIn(min = 66.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !used) { onStage2PickTile(idx) }
                                        .testTag("stage2_tile_$idx")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = displayTile,
                                            fontFamily = StoryArabicFontFamily,
                                            fontSize = 26.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (used) MutedNavy.copy(alpha = 0.4f) else DeepNavy
                                        )
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = onStage2Submit,
                            enabled = state.stage2PickedIndices.size == target.stage2ShuffledTiles.size,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("stage2_submit_button")
                        ) {
                            Text("تحقّق من الترتيب", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }

            DictationStage.TYPE_WORD -> {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    border = BorderStroke(1.dp, WarmBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "اكتب الكلمة باستخدام لوحة التطبيق:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedNavy
                        )
                        // Non-IME display box (no system keyboard, no autocorrect, no suggestions)
                        Surface(
                            color = WarmOffWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, LearnerBlue.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .testTag("stage3_typed_box")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = state.stage3Typed.ifBlank { "…" },
                                    fontFamily = StoryArabicFontFamily,
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.stage3Typed.isBlank()) MutedNavy else LearnerBlue,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        ArabicInAppKeyboard(
                            onKeyTap = onStage3Key,
                            onBackspace = onStage3Backspace,
                            onClear = onStage3Clear,
                            onSubmit = onStage3Submit,
                            canSubmit = state.stage3Typed.isNotBlank()
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun Stage1ChooseLetterCard(
    target: DictationTargetWord,
    onPickOption: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val (prefix, suffix) = remember(target) {
        StagedDictationEngine.buildStage1MaskedParts(target)
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "اختر الحرف الصحيح لإكمال الكلمة:",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
            Text(
                text = "$prefix ___ $suffix".trim(),
                fontFamily = StoryArabicFontFamily,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = DeepNavy,
                textAlign = TextAlign.Center
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                target.stage1Options.forEach { option ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WarmOffWhite,
                        border = BorderStroke(1.5.dp, LearnerBlue.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(62.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onPickOption(option) }
                            .testTag("stage1_option_$option")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = option,
                                fontFamily = StoryArabicFontFamily,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = LearnerBlue
                            )
                        }
                    }
                }
            }
        }
    }
}
