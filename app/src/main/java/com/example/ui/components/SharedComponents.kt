package com.example.ui.components

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ui.theme.CalmAmber
import com.example.ui.theme.CalmAmberContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurfaceVariant
import java.io.File
import kotlin.math.roundToInt

@Composable
fun UnreviewedBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = CalmAmberContainer,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.35f))
    ) {
        Text(
            text = "لم يُراجَع",
            style = MaterialTheme.typography.labelSmall,
            color = CalmAmber,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun StoryIllustrationCard(
    level: Int,
    title: String,
    cachedImageFile: File?,
    bundledCoverUri: String? = null,
    modifier: Modifier = Modifier
) {
    val gradientColors = when (level) {
        1 -> listOf(LearnerBlueContainer, WarmSurfaceVariant)
        2 -> listOf(Color(0xFFE6EEF8), Color(0xFFEDE7DB))
        else -> listOf(Color(0xFFF3E8D9), Color(0xFFE7EDF5))
    }
    val imageModel: Any? = when {
        !bundledCoverUri.isNullOrBlank() -> bundledCoverUri
        cachedImageFile != null && cachedImageFile.exists() -> cachedImageFile
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(156.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(gradientColors)),
        contentAlignment = Alignment.Center
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = "صورة توضيحية لقصة $title",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoStories,
                    contentDescription = null,
                    tint = LearnerBlue.copy(alpha = 0.75f),
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = DeepNavy.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
fun PermissionRationaleCard(
    title: String,
    rationale: String,
    onRequestClick: () -> Unit,
    onSecondaryClick: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    testTag: String = "grant_permission_button",
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy
            )
            Text(
                text = rationale,
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onRequestClick,
                    modifier = Modifier.testTag(testTag)
                ) {
                    Text("منح الإذن")
                }
                if (onSecondaryClick != null && secondaryLabel != null) {
                    OutlinedButton(onClick = onSecondaryClick) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

data class BarDatum(
    val label: String,
    val value: Float,
    val valueLabel: String,
    val color: Color = LearnerBlue
)

@Composable
fun SimpleBarChart(
    title: String,
    data: List<BarDatum>,
    maxValue: Float? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = DeepNavy
            )
            if (data.isEmpty() || data.all { it.value <= 0f }) {
                Text(
                    text = "لا توجد بيانات مسجّلة بعد.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedNavy,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                val ceiling = (maxValue ?: data.maxOfOrNull { it.value } ?: 1f).coerceAtLeast(1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    data.forEach { item ->
                        val ratio = (item.value / ceiling).coerceIn(0f, 1f)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                text = item.valueLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = DeepNavy,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth(0.68f)
                                    .weight(1f)
                            ) {
                                // Track
                                drawRoundRect(
                                    color = WarmSurfaceVariant,
                                    topLeft = Offset.Zero,
                                    size = size,
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                                val barHeight = (size.height * ratio).coerceAtLeast(
                                    if (item.value > 0f) 10f else 0f
                                )
                                if (barHeight > 0f) {
                                    drawRoundRect(
                                        color = item.color,
                                        topLeft = Offset(0f, size.height - barHeight),
                                        size = Size(size.width, barHeight),
                                        cornerRadius = CornerRadius(12f, 12f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedNavy,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TtsArabicNoticeCard(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tts_arabic_notice_card"),
        color = CalmAmberContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "حزمة الصوت العربي غير مثبّتة في محرّك النطق على هذا الهاتف. اضغط لتنزيل الصوت العربي من خدمات نطق Google.",
                style = MaterialTheme.typography.bodyMedium,
                color = DeepNavy
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        onDismiss()
                        val targetedInstall = Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                            .setPackage("com.google.android.tts")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val genericInstall = Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val ttsSettings = Intent("com.android.settings.TTS_SETTINGS")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val generalSettings = Intent(Settings.ACTION_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                        runCatching { context.startActivity(targetedInstall) }
                            .recoverCatching { context.startActivity(genericInstall) }
                            .recoverCatching { context.startActivity(ttsSettings) }
                            .recoverCatching { context.startActivity(generalSettings) }
                    },
                    modifier = Modifier.testTag("open_tts_settings_button")
                ) {
                    Text("تنزيل الصوت العربي")
                }
                TextButton(onClick = onDismiss) {
                    Text("إخفاء", color = MutedNavy)
                }
            }
        }
    }
}

fun formatPercentAr(ratio: Float): String {
    val pct = (ratio * 100f).roundToInt().coerceIn(0, 100)
    return "$pct%"
}
