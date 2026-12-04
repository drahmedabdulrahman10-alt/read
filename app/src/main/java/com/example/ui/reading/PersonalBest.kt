package com.example.ui.reading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ComprehensionQuestion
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
import kotlin.math.roundToInt

/**
 * Pure, self-referenced personal-best message for a story's reading speed (WCPM).
 * - First recorded speed on this story ([previousBestWcpm] == null or <= 0f): calm first-record message.
 * - Faster than [previousBestWcpm] by >= 1 WCPM: calm celebratory gain message.
 * - Equal, slower, or < 1 WCPM gain: returns null (never shows a negative/slower comparison).
 */
fun formatPersonalBestMessageAr(
    currentWcpm: Float?,
    previousBestWcpm: Float?
): String? {
    if (currentWcpm == null || !currentWcpm.isFinite()) return null
    val currentRounded = currentWcpm.roundToInt()
    if (currentRounded < 1) return null

    val previous = previousBestWcpm?.takeIf { it.isFinite() && it > 0f }
    if (previous == null) {
        return "ده أول رقم ليك في القصة دي: $currentRounded كلمة في الدقيقة"
    }

    val diff = currentWcpm - previous
    if (diff < 1f) {
        return null
    }
    val fasterBy = diff.roundToInt().coerceAtLeast(1)
    return "أسرع من المرة اللي فاتت بـ $fasterBy كلمة في الدقيقة 🎉"
}

@Composable
internal fun PersonalBestCard(
    messageAr: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = LearnerBlueContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("personal_best_card")
    ) {
        Text(
            text = messageAr,
            style = MaterialTheme.typography.titleMedium,
            color = DeepNavy,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
internal fun TeacherNoteRequestButton(
    sentenceId: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = LearnerBlueContainer.copy(alpha = 0.45f),
            contentColor = LearnerBlue
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag("request_teacher_note_$sentenceId")
    ) {
        Text(
            text = "ملاحظة المعلّم 💡",
            style = MaterialTheme.typography.labelLarge,
            color = LearnerBlue,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun RoundCoachNoteRequestButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = LearnerBlueContainer.copy(alpha = 0.45f),
            contentColor = LearnerBlue
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag("request_round_coach_note")
    ) {
        Text(
            text = "ملاحظة المعلّم 💡",
            style = MaterialTheme.typography.labelLarge,
            color = LearnerBlue,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun ComprehensionQuestionCard(
    questionIndex: Int,
    question: ComprehensionQuestion,
    solved: Boolean,
    pickedOptionIndex: Int?,
    speakingComprehensionKey: String?,
    onSelectAnswer: (Int) -> Unit,
    onToggleSpeakItem: (itemKey: String, text: String, slotIndex: Int) -> Unit
) {
    val qKey = "comp_q_$questionIndex"
    val qSpeaking = speakingComprehensionKey == qKey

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
                    text = "${questionIndex + 1}. ${question.question}",
                    style = MaterialTheme.typography.titleMedium,
                    color = DeepNavy,
                    modifier = Modifier.weight(1f)
                )
                if (solved) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "إجابة صحيحة",
                        tint = CalmGreen
                    )
                }
                IconButton(
                    onClick = {
                        onToggleSpeakItem(qKey, question.question, questionIndex * 20)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("comp_question_speaker_$questionIndex")
                ) {
                    Icon(
                        imageVector = if (qSpeaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (qSpeaking) "إيقاف قراءة السؤال" else "اسمع السؤال",
                        tint = if (qSpeaking) LearnerBlue else MutedNavy
                    )
                }
            }

            question.options.forEachIndexed { oIdx, option ->
                val optKey = "comp_q_${questionIndex}_opt_$oIdx"
                val optSpeaking = speakingComprehensionKey == optKey
                val isSelected = pickedOptionIndex == oIdx
                val isCorrect = solved && oIdx == question.correctIndex
                val isWrongTry = isSelected && !isCorrect

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !solved) { onSelectAnswer(oIdx) },
                    color = when {
                        isCorrect -> CalmGreenContainer
                        isWrongTry -> CalmAmberContainer
                        else -> WarmOffWhite
                    },
                    border = BorderStroke(
                        1.dp,
                        when {
                            isCorrect -> CalmGreen
                            isWrongTry -> CalmAmber
                            else -> WarmBorder
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyLarge,
                            color = DeepNavy,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 8.dp)
                        )
                        IconButton(
                            onClick = {
                                onToggleSpeakItem(
                                    optKey,
                                    option,
                                    questionIndex * 20 + oIdx + 1
                                )
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("comp_option_speaker_${questionIndex}_$oIdx")
                        ) {
                            Icon(
                                imageVector = if (optSpeaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (optSpeaking) "إيقاف قراءة الخيار" else "اسمع الخيار",
                                tint = if (optSpeaking) LearnerBlue else MutedNavy
                            )
                        }
                    }
                }
            }
        }
    }
}
