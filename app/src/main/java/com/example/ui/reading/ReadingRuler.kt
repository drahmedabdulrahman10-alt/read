package com.example.ui.reading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.SentenceItem
import com.example.ui.theme.CalmGreen
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.StoryArabicFontFamily

@Composable
internal fun ReadingRulerToggleRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = enabled,
            onClick = { onToggle(!enabled) },
            leadingIcon = if (enabled) {
                {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                null
            },
            label = { Text("مسطرة القراءة") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = LearnerBlueContainer,
                selectedLabelColor = LearnerBlue
            ),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("reading_ruler_toggle")
        )
    }
}

@Composable
internal fun ReadingRulerSentencesColumn(
    sentences: List<SentenceItem>,
    activeSentenceIdx: Int,
    attemptedSentenceIds: Set<String>,
    rulerEnabled: Boolean,
    textSizeSp: Float,
    onSelectSentence: (Int) -> Unit,
    activeSentenceContent: @Composable () -> Unit
) {
    val otherFontSizeSp = (textSizeSp - 3f).coerceAtLeast(18f)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sentences.forEachIndexed { idx, item ->
            if (idx == activeSentenceIdx) {
                if (rulerEnabled) {
                    Surface(
                        color = LearnerBlueContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, LearnerBlue.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reading_ruler_active_band")
                    ) {
                        Box(modifier = Modifier.padding(12.dp)) {
                            activeSentenceContent()
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        activeSentenceContent()
                    }
                }
            } else {
                val attempted = item.id in attemptedSentenceIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectSentence(idx) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .alpha(if (rulerEnabled) 0.38f else 1f)
                        .testTag("reading_ruler_other_sentence_$idx"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.text,
                        fontFamily = StoryArabicFontFamily,
                        fontSize = otherFontSizeSp.sp,
                        lineHeight = (otherFontSizeSp * 1.7f).sp,
                        color = DeepNavy,
                        modifier = Modifier.weight(1f)
                    )
                    if (attempted) {
                        Text(
                            text = "✓",
                            style = MaterialTheme.typography.labelLarge,
                            color = CalmGreen,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
