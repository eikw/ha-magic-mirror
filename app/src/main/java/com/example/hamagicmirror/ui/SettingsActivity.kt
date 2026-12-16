package com.example.hamagicmirror.ui

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import com.example.hamagicmirror.R
import com.example.hamagicmirror.config.MirrorPreferences
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode

class SettingsActivity : Activity() {

    private lateinit var prefs: MirrorPreferences
    private lateinit var inputDeviceName: EditText
    private lateinit var inputEncryptionKey: EditText
    private lateinit var inputHaUrl: EditText
    private lateinit var inputHaToken: EditText
    private lateinit var inputWidgets: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        prefs = MirrorPreferences(this)
        inputDeviceName = findViewById(R.id.inputDeviceName)
        inputEncryptionKey = findViewById(R.id.inputEncryptionKey)
        inputHaUrl = findViewById(R.id.inputHaUrl)
        inputHaToken = findViewById(R.id.inputHaToken)
        inputWidgets = findViewById(R.id.inputWidgets)

        inputDeviceName.setText(prefs.deviceName)
        inputEncryptionKey.setText(prefs.getOrCreateEncryptionKey())
        inputHaUrl.setText(prefs.haUrl)
        inputHaToken.setText(prefs.haToken)
        inputWidgets.setText(formatWidgets(prefs.getWidgets()))

        findViewById<Button>(R.id.btnCancel).setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            prefs.deviceName = inputDeviceName.text.toString()
            prefs.setEncryptionKey(inputEncryptionKey.text.toString())
            prefs.haUrl = inputHaUrl.text.toString()
            prefs.haToken = inputHaToken.text.toString()
            prefs.setWidgets(parseWidgetLines(inputWidgets.text.toString()))
            finish()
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
