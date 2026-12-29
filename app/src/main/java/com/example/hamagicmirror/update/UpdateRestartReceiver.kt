package com.example.hamagicmirror.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.hamagicmirror.ui.MirrorActivity

class UpdateRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Log.i("UpdateRestartReceiver", "App updated — restarting MirrorActivity")
        val launchIntent = Intent(context, MirrorActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            context.startActivity(launchIntent)
        } catch (e: Exception) {
            Log.w("UpdateRestartReceiver", "Failed to restart MirrorActivity", e)
        }
    }
}
