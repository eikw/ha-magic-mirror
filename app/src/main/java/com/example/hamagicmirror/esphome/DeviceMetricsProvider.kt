package com.example.hamagicmirror.esphome

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Debug

data class DeviceMetrics(
    val appRamMb: Float,
    val availableRamMb: Float,
    val wifiRssiDbm: Float?,
    val batteryPercent: Float?
)

class DeviceMetricsProvider(private val context: Context) {

    fun collect(): DeviceMetrics {
        val appRamMb = (Debug.getPss() / 1024f)

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val availableRamMb = if (am != null) {
            am.getMemoryInfo(memInfo)
            (memInfo.availMem / (1024f * 1024f))
        } else {
            0f
        }

        val wifiRssiDbm = try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val rssi = wm?.connectionInfo?.rssi ?: -127
            if (rssi in -120..-1) rssi.toFloat() else null
        } catch (_: Exception) {
            null
        }

        val batteryPercent = try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100f / scale) else null
        } catch (_: Exception) {
            null
        }

        return DeviceMetrics(
            appRamMb = appRamMb,
            availableRamMb = availableRamMb,
            wifiRssiDbm = wifiRssiDbm,
            batteryPercent = batteryPercent
        )
    }
}
