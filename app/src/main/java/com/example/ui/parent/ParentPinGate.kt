package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CorrectionRed
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurface

@Composable
internal fun PinGateContent(
    isPinSet: Boolean,
    error: String?,
    onSubmitPin: (String, String?) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    Card(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .padding(24.dp),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (isPinSet) "أدخل رمز وليّ الأمر" else "تعيين رمز وليّ الأمر (4 أرقام)",
                style = MaterialTheme.typography.titleLarge,
                color = DeepNavy
            )
            Text(
                text = if (isPinSet) {
                    "هذه المنطقة مخصّصة لمتابعة التقدّم وضبط الإعدادات."
                } else {
                    "اختر رمزًا من 4 أرقام لحماية إعدادات وليّ الأمر."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MutedNavy
            )

            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin = it },
                label = { Text("الرمز (4 أرقام)") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("parent_pin_input")
            )

            if (!isPinSet) {
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) confirmPin = it },
                    label = { Text("تأكيد الرمز") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_pin_confirm_input")
                )
            }

            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CorrectionRed
                )
            }

            Button(
                onClick = { onSubmitPin(pin, if (isPinSet) null else confirmPin) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("parent_pin_submit")
            ) {
                Text(if (isPinSet) "دخول" else "حفظ الرمز والدخول")
            }
        }
    }
}

