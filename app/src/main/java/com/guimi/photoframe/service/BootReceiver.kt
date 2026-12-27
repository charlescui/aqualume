package com.guimi.photoframe.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.guimi.photoframe.data.FrameSettings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val settings = FrameSettings(context)
            if (settings.current.autoStartOnBoot) {
                runCatching { PhotoFrameService.start(context) }
            }
        }
    }
}
