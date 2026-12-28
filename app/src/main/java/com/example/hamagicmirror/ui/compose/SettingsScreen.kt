package com.example.hamagicmirror.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorTheme

@Immutable
data class SettingsUiState(
    val deviceName: String = "",
    val encryptionKey: String = "",
    val haUrl: String = "",
    val haToken: String = "",
    val widgetsText: String = ""
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onDeviceNameChange: (String) -> Unit,
    onEncryptionKeyChange: (String) -> Unit,
    onHaUrlChange: (String) -> Unit,
    onHaTokenChange: (String) -> Unit,
    onWidgetsTextChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = MirrorColors.TextPrimary,
        unfocusedTextColor = MirrorColors.TextPrimary,
        focusedBorderColor = MirrorColors.TextPrimary,
        unfocusedBorderColor = MirrorColors.Border,
        cursorColor = MirrorColors.TextPrimary,
        focusedPlaceholderColor = MirrorColors.TextMuted,
        unfocusedPlaceholderColor = MirrorColors.TextMuted
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MirrorColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Text(
            text = "ESPHome (Gerätesteuerung)",
            color = MirrorColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(8.dp))
        SettingsLabel("Gerätename (mDNS / Port 6053)")
        OutlinedTextField(
            value = state.deviceName,
            onValueChange = onDeviceNameChange,
            placeholder = { Text("ha-magic-mirror") },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))
        SettingsLabel("ESPHome Encryption Key (32-Byte Base64)")
        OutlinedTextField(
            value = state.encryptionKey,
            onValueChange = onEncryptionKeyChange,
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Home Assistant WebSocket",
            color = MirrorColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(8.dp))
        SettingsLabel("HA URL (z. B. ws://homeassistant.local:8123/api/websocket)")
        OutlinedTextField(
            value = state.haUrl,
            onValueChange = onHaUrlChange,
            placeholder = { Text("http://192.168.1.10:8123") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))
        SettingsLabel("Long-Lived Access Token")
        OutlinedTextField(
            value = state.haToken,
            onValueChange = onHaTokenChange,
            placeholder = { Text("eyJhbGciOiJIUzI1NiIs...") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))
        SettingsLabel("Widgets (1 pro Zeile: entity_id | label | mdi:icon | ZONE)")
        Text(
            text = "Zonen: TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER",
            color = MirrorColors.TextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
        )
        OutlinedTextField(
            value = state.widgetsText,
            onValueChange = onWidgetsTextChange,
            placeholder = { Text("sensor.outside_temp | Außen | mdi:thermometer | TOP_RIGHT") },
            minLines = 4,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            OutlinedButton(
                onClick = onCancel,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MirrorColors.TextPrimary)
            ) {
                Text("Abbrechen")
            }
            Spacer(modifier = Modifier.width(12.dp))
            Button(
                onClick = onSave,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MirrorColors.TextPrimary,
                    contentColor = MirrorColors.Background
                )
            ) {
                Text("Speichern")
            }
        }
    }
}

@Composable
private fun SettingsLabel(text: String) {
    Text(
        text = text,
        color = MirrorColors.TextSecondary,
        fontSize = 13.sp,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Preview(name = "Settings Screen", widthDp = 640, heightDp = 760)
@Composable
private fun SettingsScreenPreview() {
    MirrorTheme {
        SettingsScreen(
            state = SettingsUiState(
                deviceName = "ha-magic-mirror",
                haUrl = "http://192.168.1.10:8123",
                widgetsText = "sensor.outside_temp | Außen | mdi:thermometer | TOP_RIGHT | AUTO"
            ),
            onDeviceNameChange = {},
            onEncryptionKeyChange = {},
            onHaUrlChange = {},
            onHaTokenChange = {},
            onWidgetsTextChange = {},
            onCancel = {},
            onSave = {}
        )
    }
}
