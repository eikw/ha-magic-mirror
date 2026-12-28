package com.example.hamagicmirror.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.hamagicmirror.config.MirrorPreferences
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode
import com.example.hamagicmirror.ui.compose.SettingsScreen
import com.example.hamagicmirror.ui.compose.SettingsUiState
import com.example.hamagicmirror.ui.theme.MirrorTheme

class SettingsActivity : ComponentActivity() {

    private lateinit var prefs: MirrorPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = MirrorPreferences(this)
        val initialState = SettingsUiState(
            deviceName = prefs.deviceName,
            encryptionKey = prefs.getOrCreateEncryptionKey(),
            haUrl = prefs.haUrl,
            haToken = prefs.haToken,
            widgetsText = formatWidgets(prefs.getWidgets())
        )

        setContent {
            var state by remember { mutableStateOf(initialState) }
            MirrorTheme {
                SettingsScreen(
                    state = state,
                    onDeviceNameChange = { state = state.copy(deviceName = it) },
                    onEncryptionKeyChange = { state = state.copy(encryptionKey = it) },
                    onHaUrlChange = { state = state.copy(haUrl = it) },
                    onHaTokenChange = { state = state.copy(haToken = it) },
                    onWidgetsTextChange = { state = state.copy(widgetsText = it) },
                    onCancel = { finish() },
                    onSave = {
                        prefs.deviceName = state.deviceName
                        prefs.setEncryptionKey(state.encryptionKey)
                        prefs.haUrl = state.haUrl
                        prefs.haToken = state.haToken
                        prefs.setWidgets(parseWidgetLines(state.widgetsText))
                        finish()
                    }
                )
            }
        }
    }

    private fun formatWidgets(widgets: List<MirrorWidgetConfig>): String {
        return widgets.joinToString("\n") { w ->
            "${w.entityId} | ${w.label} | ${w.iconOverride} | ${w.zone.name} | ${w.displayMode.name}"
        }
    }

    private fun parseWidgetLines(raw: String): List<MirrorWidgetConfig> {
        return raw.lines()
            .mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val parts = trimmed.split("|").map { it.trim() }
                val entityId = parts.getOrNull(0).orEmpty()
                if (entityId.isEmpty()) return@mapNotNull null
                MirrorWidgetConfig(
                    entityId = entityId,
                    label = parts.getOrNull(1).orEmpty(),
                    iconOverride = parts.getOrNull(2).orEmpty(),
                    zone = MirrorZone.fromString(parts.getOrNull(3)),
                    displayMode = WidgetDisplayMode.fromString(parts.getOrNull(4))
                )
            }
    }
}
