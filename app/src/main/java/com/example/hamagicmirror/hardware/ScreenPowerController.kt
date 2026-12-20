package com.example.hamagicmirror.hardware

import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * Controls the physical display backlight hardware via sysfs (`bl_power` and `brightness`).
 * Keeps the Android Activity and all background services (ESPHome, HA WebSocket, Web UI)
 * alive while completely cutting power to the screen backlight.
 */
object ScreenPowerController {
    private const val TAG = "ScreenPowerController"
    private const val BACKLIGHT_DIR = "/sys/class/backlight/backlight"
    private const val BL_POWER_ON = 0
    private const val BL_POWER_OFF = 4
    private const val MIN_ON_BRIGHTNESS = 10

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "screen-power-ctrl").apply { isDaemon = true }
    }

    @Volatile
    private var cachedMaxBrightness: Int = 255

    @Volatile
    private var maxBrightnessLoaded: Boolean = false

    fun setScreenPower(on: Boolean, brightness: Float) {
        val clamped = brightness.coerceIn(0.01f, 1.0f)
        executor.execute {
            val baseDir = resolveBacklightDir()
            if (baseDir == null) {
                Log.w(TAG, "No backlight sysfs interface found")
                return@execute
            }

            val maxBrightness = getMaxBrightness(baseDir)
            val blPowerPath = "$baseDir/bl_power"
            val brightnessPath = "$baseDir/brightness"

            val command = if (on) {
                val level = (clamped * maxBrightness).toInt().coerceIn(MIN_ON_BRIGHTNESS, maxBrightness)
                "echo $level > $brightnessPath && echo $BL_POWER_ON > $blPowerPath"
            } else {
                "echo $BL_POWER_OFF > $blPowerPath && echo 0 > $brightnessPath"
            }

            try {
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
                val exitCode = process.waitFor()
                if (exitCode != 0) {
                    val stderr = process.errorStream.bufferedReader().use { it.readText().trim() }
                    Log.w(TAG, "su command failed (exit=$exitCode): $stderr")
                } else {
                    Log.i(TAG, "Hardware screen power set to on=$on (brightness=$clamped)")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to toggle hardware screen power via su", e)
            }
        }
    }

    private fun resolveBacklightDir(): String? {
        val defaultDir = File(BACKLIGHT_DIR)
        if (defaultDir.exists()) return defaultDir.absolutePath

        val parent = File("/sys/class/backlight")
        val first = parent.listFiles()?.firstOrNull { File(it, "brightness").exists() }
        return first?.absolutePath
    }

    private fun getMaxBrightness(baseDir: String): Int {
        if (maxBrightnessLoaded) return cachedMaxBrightness
        return try {
            val value = File("$baseDir/max_brightness").readText().trim().toIntOrNull()
            if (value != null && value > 0) {
                cachedMaxBrightness = value
            }
            maxBrightnessLoaded = true
            cachedMaxBrightness
        } catch (_: Exception) {
            cachedMaxBrightness
        }
    }
}
