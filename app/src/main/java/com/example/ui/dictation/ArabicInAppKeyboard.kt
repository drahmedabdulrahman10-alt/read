package com.example.ui.dictation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.unit.sp
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.StoryArabicFontFamily
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurface

/** Standard Android Arabic order, split without duplicating letters or accent keys. */
internal fun arabicKeyboardRows(maxKeysPerRow: Int = 8): List<List<String>> {
    val rowSize = maxKeysPerRow.coerceIn(1, 8)
    return listOf(
        "ض ص ث ق ف غ ع ه خ ح ج د",
        "ش س ي ب ل ا ت ن م ك ط",
        "ئ ء ؤ ر لا ى ة و ز ظ ذ",
        "أ إ آ"
    ).flatMap { it.split(" ").chunked(rowSize) }
}

/**
 * Dedicated in-app Arabic keyboard for Stage-3 dictation.
 * - Large touch targets (>= 40dp wide, 52dp tall)
 * - Hamza forms and tricky endings (أ إ آ ء ؤ ئ ة ى) directly available
 * - Zero system keyboard, zero autocorrect, zero suggestions
 */
@Composable
fun ArabicInAppKeyboard(
    onKeyTap: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    canSubmit: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val accents = setOf("أ", "إ", "آ", "ء", "ؤ", "ئ", "ة", "ى")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("in_app_arabic_keyboard"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // Reduce the row length on compact phones instead of shrinking keys below 40dp.
            val keysPerRow = ((maxWidth.value + 4f) / 44f).toInt().coerceIn(1, 8)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                arabicKeyboardRows(keysPerRow).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        row.forEach { key ->
                            KeyboardKeyButton(
                                label = key,
                                isAccent = key in accents,
                                enabled = enabled,
                                onClick = { onKeyTap(key) },
                                modifier = Modifier.weight(1f).testTag("kb_key_$key")
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Action row: Backspace, Clear & Submit
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KeyboardKeyButton(
                label = "⌫",
                isAccent = true,
                enabled = enabled,
                onClick = onBackspace,
                modifier = Modifier.weight(0.25f).testTag("kb_backspace")
            )
            OutlinedButton(
                onClick = onClear,
                enabled = enabled && canSubmit,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .weight(0.25f)
                    .widthIn(min = 40.dp)
                    .height(52.dp)
                    .testTag("kb_clear")
            ) {
                Text("مسح", style = MaterialTheme.typography.titleMedium, fontSize = 24.sp)
            }
            Button(
                onClick = onSubmit,
                enabled = enabled && canSubmit,
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                modifier = Modifier
                    .weight(0.5f)
                    .widthIn(min = 40.dp)
                    .height(52.dp)
                    .testTag("kb_submit")
            ) {
                Text("تحقّق", style = MaterialTheme.typography.titleMedium, fontSize = 24.sp)
            }
        }
    }
}

@Composable
private fun KeyboardKeyButton(
    label: String,
    isAccent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isAccent) LearnerBlueContainer else WarmSurface,
        border = BorderStroke(
            1.dp,
            if (isAccent) LearnerBlue.copy(alpha = 0.35f) else WarmBorder
        ),
        modifier = modifier
            .widthIn(min = 40.dp)
            .height(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontFamily = StoryArabicFontFamily,
                fontSize = 24.sp,
                fontWeight = if (isAccent) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isAccent) LearnerBlue else DeepNavy
            )
        }
    }
}
