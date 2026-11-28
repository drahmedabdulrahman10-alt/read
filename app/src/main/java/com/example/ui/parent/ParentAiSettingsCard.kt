package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CalmAmber
import com.example.ui.theme.CalmAmberContainer
import com.example.ui.theme.CalmGreen
import com.example.ui.theme.CalmGreenContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurface

@Composable
internal fun ParentAiSettingsCard(
    state: ParentUiState,
    highlightAiOnboarding: Boolean,
    onToggleAi: (Boolean) -> Unit,
    onToggleChildDataConsent: (Boolean) -> Unit,
    onSaveAndEnable: (String) -> Unit
) {
    var apiKeyInput by remember { mutableStateOf("") }
    // AI Onboarding & Key (strictly optional, with privacy notice)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_onboarding_card"),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(
            if (highlightAiOnboarding) 2.dp else 1.dp,
            if (highlightAiOnboarding) LearnerBlue else WarmBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "الذكاء الاصطناعي (اختياري)",
                        style = MaterialTheme.typography.titleMedium,
                        color = DeepNavy,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "يعمل التطبيق بالكامل دون مفتاح (بالتعرّف الصوتي على الجهاز والصوت المدمج). عند تفعيل مفتاح Gemini اختياريًا، تُرسَل التسجيلات الصوتية إلى Google للمعالجة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                }
                Switch(
                    checked = state.settings.aiEnabled,
                    onCheckedChange = onToggleAi,
                    enabled = state.settings.hasApiKey,
                    modifier = Modifier.testTag("settings_ai_switch")
                )
            }

            Surface(
                color = if (state.settings.childDataAiConsent) CalmGreenContainer else CalmAmberContainer,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (state.settings.childDataAiConsent) CalmGreen.copy(alpha = 0.4f) else CalmAmber.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("child_data_consent_card")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = CHILD_DATA_CONSENT_NOTICE_AR,
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = CHILD_DATA_CONSENT_SWITCH_LABEL_AR,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = DeepNavy,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = state.settings.childDataAiConsent,
                            onCheckedChange = onToggleChildDataConsent,
                            modifier = Modifier.testTag("child_data_consent_switch")
                        )
                    }
                }
            }

            if (!state.ttsQuotaNoteAr.isNullOrBlank()) {
                Surface(
                    color = CalmAmberContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CalmAmber.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_tts_quota_note")
                ) {
                    Text(
                        text = state.ttsQuotaNoteAr,
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepNavy,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = {
                    Text(if (state.settings.hasApiKey) "تحديث مفتاح Gemini API" else "الصق مفتاح Gemini API هنا")
                },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !state.isTestingConnection,
                modifier = Modifier.fillMaxWidth().testTag("settings_api_key_input")
            )

            Button(
                onClick = {
                    val keyToUse = apiKeyInput
                    apiKeyInput = ""
                    onSaveAndEnable(keyToUse)
                },
                enabled = !state.isTestingConnection && (apiKeyInput.isNotBlank() || state.settings.hasApiKey),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("activate_ai_flow_button")
            ) {
                if (state.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = WarmSurface,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جارٍ اختبار الاتصال والتفعيل…")
                } else {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("حفظ وتفعيل")
                }
            }

            state.aiConnectionMessage?.let { message ->
                Text(
                    text = message,
                    color = if (message.startsWith("✓")) CalmGreen else MutedNavy,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("connection_test_results")
                )
            }
        }
    }

}
