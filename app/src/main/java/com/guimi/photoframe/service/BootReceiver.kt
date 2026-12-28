package com.guimi.photoframe.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.guimi.photoframe.data.FrameSettings
import com.guimi.photoframe.power.ScreenScheduleManager

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val settings = FrameSettings(context)
        when (action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (settings.current.autoStartOnBoot) {
                    runCatching { PhotoFrameService.start(context) }
                }
                runCatching { ScreenScheduleManager.rescheduleAll(context, settings.current) }
            }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                runCatching { ScreenScheduleManager.rescheduleAll(context, settings.current) }
            }
        }
    }
}
