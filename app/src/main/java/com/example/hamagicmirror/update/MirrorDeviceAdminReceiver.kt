package com.example.hamagicmirror.update

import android.app.admin.DeviceAdminReceiver

/**
 * Optional Device Admin / Device Owner receiver allowing silent APK updates
 * after running:
 *   adb shell dpm set-device-owner com.example.hamagicmirror/.update.MirrorDeviceAdminReceiver
 */
class MirrorDeviceAdminReceiver : DeviceAdminReceiver()
