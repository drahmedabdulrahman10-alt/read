package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.domain.model.GeminiModelsConfig
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurface

@Composable
internal fun LabModelsSettingsCard(
    modelsConfig: GeminiModelsConfig,
    resolvedModels: List<com.example.data.ai.ResolvedModelUsage>,
    onSaveModels: (GeminiModelsConfig) -> Unit
) {
    var showModelsSection by remember { mutableStateOf(false) }
    val models = modelsConfig
    var transcriptionModel by remember(models.transcriptionModel) { mutableStateOf(models.transcriptionModel) }
    var coachModel by remember(models.coachModel) { mutableStateOf(models.coachModel) }
    var visionModel by remember(models.visionModel) { mutableStateOf(models.visionModel) }
    var imageModel by remember(models.imageModel) { mutableStateOf(models.imageModel) }
    var ttsModel by remember(models.ttsModel) { mutableStateOf(models.ttsModel) }
    var ttsVoice by remember(models.ttsVoice) { mutableStateOf(models.ttsVoice) }

    val currentEditedConfig = GeminiModelsConfig(
        transcriptionModel = transcriptionModel,
        coachModel = coachModel,
        visionModel = visionModel,
        imageModel = imageModel,
        ttsModel = ttsModel,
        ttsVoice = ttsVoice
    )

    // Editable Gemini Model IDs
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showModelsSection = !showModelsSection },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("إعدادات الموديلات (للمطوّر)", style = MaterialTheme.typography.titleMedium, color = DeepNavy)
                Icon(
                    imageVector = if (showModelsSection) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null
                )
            }
            if (resolvedModels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = LearnerBlueContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_actual_models_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "النماذج المُستخدمة فعليًا:",
                            style = MaterialTheme.typography.labelLarge,
                            color = LearnerBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                        resolvedModels.forEach { usage ->
                            val line = when {
                                usage.didFallback ->
                                    "• ${usage.roleLabelAr}: ${usage.actualModel} (بديل تلقائي عن ${usage.configuredModel})"
                                GeminiModelsConfig.isAutoFastFlash(usage.configuredModel) ->
                                    "• ${usage.roleLabelAr}: ${usage.actualModel} (تلقائي)"
                                else ->
                                    "• ${usage.roleLabelAr}: ${usage.actualModel}"
                            }
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = DeepNavy
                            )
                        }
                    }
                }
            }
            if (showModelsSection) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "القيمة «auto» تختار أسرع نموذج Flash مستقر تلقائيًا من قائمة حسابك. اكتب اسم نموذج صريح (مثل gemini-4-hydrogen) فقط إذا رغبت في تحديده يدويًا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedNavy
                    )
                    OutlinedTextField(
                        value = transcriptionModel,
                        onValueChange = { transcriptionModel = it },
                        label = { Text("نموذج تفريغ الصوت") },
                        placeholder = { Text("auto (أسرع Flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = coachModel,
                        onValueChange = { coachModel = it },
                        label = { Text("نموذج المدرّب الذكي") },
                        placeholder = { Text("auto (أسرع Flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = visionModel,
                        onValueChange = { visionModel = it },
                        label = { Text("نموذج قراءة الورق (Vision)") },
                        placeholder = { Text("auto (أسرع Flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = imageModel,
                        onValueChange = { imageModel = it },
                        label = { Text("نموذج رسومات القصص") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ttsModel,
                        onValueChange = { ttsModel = it },
                        label = { Text("نموذج النطق الصوتي (TTS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ttsVoice,
                        onValueChange = { ttsVoice = it },
                        label = { Text("صوت النطق (TTS Voice)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSaveModels(currentEditedConfig)
                            }
                        ) {
                            Text("حفظ النماذج")
                        }
                        OutlinedButton(
                            onClick = {
                                val def = GeminiModelsConfig()
                                transcriptionModel = def.transcriptionModel
                                coachModel = def.coachModel
                                visionModel = def.visionModel
                                imageModel = def.imageModel
                                ttsModel = def.ttsModel
                                ttsVoice = def.ttsVoice
                                onSaveModels(def)
                            }
                        ) {
                            Text("الافتراضي")
                        }
                    }
                }
            }
        }
    }

}
