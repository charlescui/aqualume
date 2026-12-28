package com.guimi.photoframe.power

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.guimi.photoframe.PhotoFrameApp
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.data.RemoteCommand

/**
 * Receives AlarmManager screen-off and auto-wake broadcasts even when the display is off or in Doze.
 */
class ScreenScheduleReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ScreenScheduleReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? PhotoFrameApp ?: return
        Log.i(TAG, "Received screen schedule broadcast: $action")

        when (action) {
            ScreenScheduleManager.ACTION_SCHEDULED_SCREEN_OFF -> {
                app.remoteControlBus.send(RemoteCommand.ScreenOffNow(trigger = "scheduled_alarm"))
                // If display is running without our stage visible, attempt hardware lock if Device Admin is active
                if (!app.remoteControlBus.playbackState.value.isScreenOff && ScreenPowerController.isDeviceAdminActive(context)) {
                    ScreenPowerController.tryLockScreenNow(context)
                }
            }
            ScreenScheduleManager.ACTION_COUNTDOWN_SCREEN_OFF -> {
                app.settings.update { it.copy(countdownOffAtMs = 0L) }
                app.remoteControlBus.send(RemoteCommand.ScreenOffNow(trigger = "countdown"))
                if (ScreenPowerController.isDeviceAdminActive(context)) {
                    ScreenPowerController.tryLockScreenNow(context)
                }
            }
            ScreenScheduleManager.ACTION_SCHEDULED_WAKE_UP -> {
                ArmsAnalytics.trackScreenOffState(entered = false, trigger = "scheduled_alarm", tier = "alarm_wake")
                app.remoteControlBus.send(RemoteCommand.WakeScreenNow(trigger = "scheduled_alarm"))
                ScreenPowerController.wakeHardwareScreen(
                    context = context,
                    launchActivity = true,
                    trigger = "scheduled_alarm"
                )
            }
        }

        // Immediately arm the next transition boundary
        ScreenScheduleManager.rescheduleAll(context, app.settings.current)
    }
}
