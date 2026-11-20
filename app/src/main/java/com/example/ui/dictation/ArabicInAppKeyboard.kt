package com.example.ui.dictation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.example.ui.theme.CalmAmber
import com.example.ui.theme.CalmAmberContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.StoryArabicFontFamily
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmOffWhite
import com.example.ui.theme.WarmSurface

/**
 * Dedicated in-app Arabic keyboard for Stage-3 dictation.
 * - Large touch targets (>= 48dp height)
 * - Hamza forms and tricky endings (أ إ آ ء ؤ ئ ة ى) directly on the first row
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
    val hamzaRow = listOf("أ", "إ", "آ", "ء", "ؤ", "ئ", "ة", "ى")
    val row2 = listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح")
    val row3 = listOf("ج", "د", "ش", "س", "ي", "ب", "ل", "ا", "ت", "ن")
    val row4 = listOf("م", "ك", "ط", "ذ", "ز", "ر", "و", "ظ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("in_app_arabic_keyboard"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Hamza forms & ة/ى
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            hamzaRow.forEach { key ->
                KeyboardKeyButton(
                    label = key,
                    isAccent = true,
                    enabled = enabled,
                    onClick = { onKeyTap(key) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kb_key_$key")
                )
            }
        }

        // Row 2
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            row2.forEach { key ->
                KeyboardKeyButton(
                    label = key,
                    isAccent = false,
                    enabled = enabled,
                    onClick = { onKeyTap(key) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kb_key_$key")
                )
            }
        }

        // Row 3
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            row3.forEach { key ->
                KeyboardKeyButton(
                    label = key,
                    isAccent = false,
                    enabled = enabled,
                    onClick = { onKeyTap(key) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kb_key_$key")
                )
            }
        }

        // Row 4 + Backspace
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            row4.forEach { key ->
                KeyboardKeyButton(
                    label = key,
                    isAccent = false,
                    enabled = enabled,
                    onClick = { onKeyTap(key) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kb_key_$key")
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = CalmAmberContainer,
                border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.4f)),
                modifier = Modifier
                    .weight(1.4f)
                    .height(50.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled) { onBackspace() }
                    .testTag("kb_backspace")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "⌫",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = CalmAmber
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Action row: Clear & Submit
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onClear,
                enabled = enabled && canSubmit,
                modifier = Modifier
                    .weight(0.35f)
                    .height(52.dp)
                    .testTag("kb_clear")
            ) {
                Text("مسح", style = MaterialTheme.typography.titleMedium)
            }
            Button(
                onClick = onSubmit,
                enabled = enabled && canSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = LearnerBlue),
                modifier = Modifier
                    .weight(0.65f)
                    .height(52.dp)
                    .testTag("kb_submit")
            ) {
                Text("تحقّق", style = MaterialTheme.typography.titleMedium)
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
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontFamily = StoryArabicFontFamily,
                fontSize = 21.sp,
                fontWeight = if (isAccent) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isAccent) LearnerBlue else DeepNavy
            )
        }
    }
}
