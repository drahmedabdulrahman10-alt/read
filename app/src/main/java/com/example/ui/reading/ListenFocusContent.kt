package com.example.ui.reading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.reading.ArabicTextUtils
import com.example.ui.components.StoryIllustrationCard
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.StoryArabicFontFamily
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurface

internal fun isWordCurrentlySpeaking(rawWord: String, speakingWord: String?): Boolean {
    if (speakingWord.isNullOrBlank()) return false
    return ArabicTextUtils.cleanWordForSpeech(rawWord) == speakingWord
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListenStepContent(
    state: ReadingUiState,
    onSelectSentence: (Int) -> Unit,
    onTapWord: (Int, Int, String) -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onToggleSlow: () -> Unit,
    onNext: () -> Unit
) {
    val story = state.story ?: return
    val textSizeSp = state.settings.storyTextSizeSp
    val focusedFontSizeSp = textSizeSp + 4f
    val dimmedFontSizeSp = (textSizeSp - 4f).coerceAtLeast(18f)
    val focusedIdx = if (state.roundSentences.isEmpty()) {
        0
    } else {
        state.listenSentenceIdx.coerceIn(0, state.roundSentences.lastIndex)
    }

    StoryIllustrationCard(
        level = story.level,
        title = story.title,
        cachedImageFile = state.illustrationFile,
        bundledCoverUri = state.bundledCoverUri
    )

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
                text = "استمع للجملة أو اضغط على أي كلمة لسماع نطقها:",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
            state.roundSentences.forEachIndexed { sIdx, sentence ->
                if (sIdx == focusedIdx) {
                    val activeNarrationSentence = state.isPlayingModel && state.listenSentenceIdx == sIdx
                    val words = remember(sentence.text) {
                        ArabicTextUtils.tokenizeSentenceChips(sentence.text)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LearnerBlueContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("listen_sentence_focused_$sIdx")
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        ) {
                            words.forEachIndexed { wIdx, word ->
                                val activeWord = (activeNarrationSentence && state.listenWordIdx == wIdx) ||
                                    isWordCurrentlySpeaking(word, state.speakingWord)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (activeWord) LearnerBlueContainer else Color.Transparent,
                                    border = if (activeWord) BorderStroke(2.dp, LearnerBlue) else null,
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onTapWord(sIdx, wIdx, word) }
                                        .testTag("listen_word_${sIdx}_$wIdx")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = word,
                                            fontFamily = StoryArabicFontFamily,
                                            fontSize = focusedFontSizeSp.sp,
                                            lineHeight = (focusedFontSizeSp * 1.85f).sp,
                                            color = if (activeWord) LearnerBlue else DeepNavy,
                                            fontWeight = if (activeWord) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectSentence(sIdx) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .alpha(0.45f)
                            .testTag("listen_sentence_dimmed_$sIdx")
                    ) {
                        Text(
                            text = sentence.text,
                            fontFamily = StoryArabicFontFamily,
                            fontSize = dimmedFontSizeSp.sp,
                            lineHeight = (dimmedFontSizeSp * 1.7f).sp,
                            color = DeepNavy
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
                .height(52.dp)
                .testTag("listen_play_button")
        ) {
            Icon(
                imageVector = if (state.isPlayingModel) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (state.isPlayingModel) "إيقاف" else "استمع")
        }

        OutlinedButton(
            onClick = onToggleSlow,
            modifier = Modifier
                .height(52.dp)
                .testTag("listen_slower_button"),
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
            .height(54.dp)
            .testTag("listen_next_to_read")
    ) {
        Text("الانتقال إلى «اقرأ»", style = MaterialTheme.typography.titleMedium)
    }
}
