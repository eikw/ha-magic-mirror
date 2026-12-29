package com.example.hamagicmirror.config

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode
import com.example.hamagicmirror.model.WidgetTheme
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID

class MirrorPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var deviceName: String
        get() = prefs.getString(KEY_DEVICE_NAME, DEFAULT_DEVICE_NAME).orEmpty()
            .ifBlank { DEFAULT_DEVICE_NAME }
        set(value) = prefs.edit().putString(KEY_DEVICE_NAME, value.trim()).apply()

    var esphomePort: Int
        get() = prefs.getInt(KEY_ESPHOME_PORT, DEFAULT_ESPHOME_PORT)
        set(value) = prefs.edit().putInt(KEY_ESPHOME_PORT, value).apply()

    var haUrl: String
        get() = prefs.getString(KEY_HA_URL, "").orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_HA_URL, value.trim()).apply()

    var haToken: String
        get() = prefs.getString(KEY_HA_TOKEN, "").orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_HA_TOKEN, value.trim()).apply()

    var displayEnabled: Boolean
        get() = prefs.getBoolean(KEY_DISPLAY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_DISPLAY_ENABLED, value).apply()

    var screenPowerEnabled: Boolean
        get() = prefs.getBoolean(KEY_SCREEN_POWER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SCREEN_POWER_ENABLED, value).apply()

    var brightness: Float
        get() = prefs.getFloat(KEY_BRIGHTNESS, 1.0f).coerceIn(0.01f, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_BRIGHTNESS, value.coerceIn(0.01f, 1.0f)).apply()

    var clockVisible: Boolean
        get() = prefs.getBoolean(KEY_CLOCK_VISIBLE, true)
        set(value) = prefs.edit().putBoolean(KEY_CLOCK_VISIBLE, value).apply()

    var clockZone: MirrorZone
        get() = MirrorZone.fromString(prefs.getString(KEY_CLOCK_ZONE, MirrorZone.TOP_LEFT.name))
        set(value) = prefs.edit().putString(KEY_CLOCK_ZONE, value.name).apply()

    var pixelShiftEnabled: Boolean
        get() = prefs.getBoolean(KEY_PIXEL_SHIFT, true)
        set(value) = prefs.edit().putBoolean(KEY_PIXEL_SHIFT, value).apply()

    var touchModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_TOUCH_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_TOUCH_MODE, value).apply()

    var monochromeModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_MONOCHROME_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_MONOCHROME_MODE, value).apply()

    var widgetTheme: WidgetTheme
        get() = WidgetTheme.fromString(prefs.getString(KEY_WIDGET_THEME, WidgetTheme.CLASSIC.name))
        set(value) = prefs.edit().putString(KEY_WIDGET_THEME, value.name).apply()

    var fontScale: Float
        get() = prefs.getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.7f, 1.5f)
        set(value) = prefs.edit().putFloat(KEY_FONT_SCALE, value.coerceIn(0.7f, 1.5f)).apply()

    var messageTimeoutSeconds: Int
        get() = prefs.getInt(KEY_MESSAGE_TIMEOUT_SEC, 30).coerceIn(0, 3600)
        set(value) = prefs.edit().putInt(KEY_MESSAGE_TIMEOUT_SEC, value.coerceIn(0, 3600)).apply()

    var messagePosition: String
        get() = if (prefs.getString(KEY_MESSAGE_POSITION, "TOP").equals("BOTTOM", ignoreCase = true)) "BOTTOM" else "TOP"
        set(value) = prefs.edit().putString(
            KEY_MESSAGE_POSITION,
            if (value.trim().equals("BOTTOM", ignoreCase = true)) "BOTTOM" else "TOP"
        ).apply()

    /**
     * Generates and persists a stable pseudo-MAC address for ESPHome device identification.
     */
    fun getOrCreateMacAddress(): String {
        val existing = prefs.getString(KEY_MAC_ADDRESS, null)
        if (!existing.isNullOrBlank()) return existing
        val uuid = UUID.randomUUID().toString().replace("-", "")
        val mac = (0 until 6).joinToString(":") { i ->
            uuid.substring(i * 2, i * 2 + 2).uppercase()
        }
        prefs.edit().putString(KEY_MAC_ADDRESS, mac).apply()
        return mac
    }

    /**
     * Generates and persists a 32-byte Base64 ESPHome Noise encryption key.
     */
    fun getOrCreateEncryptionKey(): String {
        val existing = prefs.getString(KEY_ENCRYPTION_KEY, null)
        if (!existing.isNullOrBlank()) return existing
        val raw = ByteArray(32)
        SecureRandom().nextBytes(raw)
        val encoded = Base64.encodeToString(raw, Base64.NO_WRAP)
        prefs.edit().putString(KEY_ENCRYPTION_KEY, encoded).apply()
        return encoded
    }

    fun setEncryptionKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isNotEmpty()) {
            prefs.edit().putString(KEY_ENCRYPTION_KEY, trimmed).apply()
        }
    }

    var activeProfile: String
        get() = prefs.getString(KEY_ACTIVE_PROFILE, DEFAULT_PROFILE).orEmpty()
            .ifBlank { DEFAULT_PROFILE }
        set(value) {
            val normalized = normalizeProfileName(value)
            prefs.edit().putString(KEY_ACTIVE_PROFILE, normalized).apply()
        }

    fun getProfiles(): List<String> = DEFAULT_PROFILES

    fun getWidgets(): List<MirrorWidgetConfig> = getWidgetsForProfile(activeProfile)

    fun setWidgets(widgets: List<MirrorWidgetConfig>) = setWidgetsForProfile(activeProfile, widgets)

    fun getWidgetsForProfile(profile: String): List<MirrorWidgetConfig> {
        val normalized = normalizeProfileName(profile)
        val profileKey = KEY_WIDGETS_PREFIX + normalized
        val raw = prefs.getString(profileKey, null)
            ?: (if (normalized == DEFAULT_PROFILE) prefs.getString(KEY_WIDGETS, null) else null)
            ?: return emptyList()
        return parseWidgetsJson(raw)
    }

    fun setWidgetsForProfile(profile: String, widgets: List<MirrorWidgetConfig>) {
        val normalized = normalizeProfileName(profile)
        val arr = JSONArray()
        for (w in widgets) {
            if (w.entityId.isBlank()) continue
            val obj = JSONObject()
                .put("entityId", w.entityId.trim())
                .put("label", w.label.trim())
                .put("iconOverride", w.iconOverride.trim())
                .put("zone", w.zone.name)
                .put("displayMode", w.displayMode.name)
            if (w.options.isNotEmpty()) {
                val optsObj = JSONObject()
                for ((k, v) in w.options) {
                    if (k.isNotBlank() && v.isNotEmpty()) optsObj.put(k.trim(), v)
                }
                obj.put("options", optsObj)
            }
            arr.put(obj)
        }
        val json = arr.toString()
        val editor = prefs.edit().putString(KEY_WIDGETS_PREFIX + normalized, json)
        if (normalized == DEFAULT_PROFILE) {
            editor.putString(KEY_WIDGETS, json)
        }
        editor.apply()
    }

    fun isHaConfigured(): Boolean = haUrl.isNotBlank() && haToken.isNotBlank()

    companion object {
        private const val PREFS_NAME = "ha_magic_mirror_prefs"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_ESPHOME_PORT = "esphome_port"
        private const val KEY_HA_URL = "ha_url"
        private const val KEY_HA_TOKEN = "ha_token"
        private const val KEY_WIDGETS = "widgets"
        private const val KEY_WIDGETS_PREFIX = "widgets_profile_"
        private const val KEY_ACTIVE_PROFILE = "active_layout_profile"
        private const val KEY_DISPLAY_ENABLED = "display_enabled"
        private const val KEY_SCREEN_POWER_ENABLED = "screen_power_enabled"
        private const val KEY_BRIGHTNESS = "brightness"
        private const val KEY_CLOCK_VISIBLE = "clock_visible"
        private const val KEY_CLOCK_ZONE = "clock_zone"
        private const val KEY_PIXEL_SHIFT = "pixel_shift_enabled"
        private const val KEY_TOUCH_MODE = "touch_mode_enabled"
        private const val KEY_MONOCHROME_MODE = "monochrome_mode_enabled"
        private const val KEY_WIDGET_THEME = "widget_theme"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_MESSAGE_TIMEOUT_SEC = "message_timeout_sec"
        private const val KEY_MESSAGE_POSITION = "message_position"
        private const val KEY_MAC_ADDRESS = "mac_address"
        private const val KEY_ENCRYPTION_KEY = "esphome_encryption_key"

        const val DEFAULT_DEVICE_NAME = "ha-magic-mirror"
        const val DEFAULT_ESPHOME_PORT = 6053
        const val DEFAULT_PROFILE = "Alltag"
        val DEFAULT_PROFILES = listOf("Alltag", "Morgen", "Nacht")

        fun normalizeProfileName(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            return DEFAULT_PROFILES.firstOrNull { it.equals(trimmed, ignoreCase = true) }
                ?: DEFAULT_PROFILE
        }

        fun parseWidgetsJson(raw: String): List<MirrorWidgetConfig> {
            return try {
                val arr = JSONArray(raw)
                val list = ArrayList<MirrorWidgetConfig>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val entityId = obj.optString("entityId", "").trim()
                    if (entityId.isEmpty()) continue
                    val optsObj = obj.optJSONObject("options")
                    val optsMap = LinkedHashMap<String, String>()
                    if (optsObj != null) {
                        val keys = optsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (!optsObj.isNull(k)) {
                                val v = optsObj.optString(k, "")
                                if (v.isNotEmpty()) optsMap[k] = v
                            }
                        }
                    }
                    list.add(
                        MirrorWidgetConfig(
                            entityId = entityId,
                            label = obj.optString("label", "").trim(),
                            iconOverride = obj.optString("iconOverride", "").trim(),
                            zone = MirrorZone.fromString(obj.optString("zone", "TOP_RIGHT")),
                            displayMode = WidgetDisplayMode.fromString(obj.optString("displayMode", "AUTO")),
                            options = optsMap
                        )
                    )
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
