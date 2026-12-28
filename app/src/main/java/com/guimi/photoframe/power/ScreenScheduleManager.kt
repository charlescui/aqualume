package com.guimi.photoframe.power

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.guimi.photoframe.MainActivity
import com.guimi.photoframe.data.FrameSettingsData
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Schedules exact AlarmManager alarms for recurring screen-off / wake-up boundaries
 * and one-shot sleep countdowns so wake-up fires reliably even during Android Doze sleep.
 */
object ScreenScheduleManager {

    private const val TAG = "ScreenScheduleManager"
    const val ACTION_SCHEDULED_SCREEN_OFF = "com.guimi.photoframe.action.SCHEDULED_SCREEN_OFF"
    const val ACTION_SCHEDULED_WAKE_UP = "com.guimi.photoframe.action.SCHEDULED_WAKE_UP"
    const val ACTION_COUNTDOWN_SCREEN_OFF = "com.guimi.photoframe.action.COUNTDOWN_SCREEN_OFF"

    private const val REQ_SCHEDULE_TRANSITION = 4101
    private const val REQ_COUNTDOWN_OFF = 4102
    private const val REQ_ALARM_SHOW_INTENT = 4103

    fun rescheduleAll(context: Context, settings: FrameSettingsData) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = System.currentTimeMillis()

        // 1. Recurring schedule transition alarm
        cancelAlarm(appCtx, am, ACTION_SCHEDULED_SCREEN_OFF, REQ_SCHEDULE_TRANSITION)
        cancelAlarm(appCtx, am, ACTION_SCHEDULED_WAKE_UP, REQ_SCHEDULE_TRANSITION)
        val next = ScreenOffScheduleCalculator.nextScheduleTransition(settings, now)
        if (next != null) {
            val action = if (next.type == ScreenTransitionType.SCREEN_OFF) {
                ACTION_SCHEDULED_SCREEN_OFF
            } else {
                ACTION_SCHEDULED_WAKE_UP
            }
            scheduleExact(appCtx, am, action, REQ_SCHEDULE_TRANSITION, next.triggerAtMs, useAlarmClock = next.type == ScreenTransitionType.WAKE_UP)
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(next.triggerAtMs))
            Log.i(TAG, "Scheduled next ${next.type} alarm at $fmt")
        }

        // 2. One-shot countdown sleep alarm
        cancelAlarm(appCtx, am, ACTION_COUNTDOWN_SCREEN_OFF, REQ_COUNTDOWN_OFF)
        if (settings.countdownOffAtMs > now) {
            scheduleExact(appCtx, am, ACTION_COUNTDOWN_SCREEN_OFF, REQ_COUNTDOWN_OFF, settings.countdownOffAtMs, useAlarmClock = false)
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(settings.countdownOffAtMs))
            Log.i(TAG, "Scheduled countdown screen-off alarm at $fmt")
        }
    }

    private fun scheduleExact(
        context: Context,
        am: AlarmManager,
        action: String,
        requestCode: Int,
        triggerAtMs: Long,
        useAlarmClock: Boolean
    ) {
        val intent = Intent(context, ScreenScheduleReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }

        runCatching {
            if (useAlarmClock && canExact) {
                val showIntent = PendingIntent.getActivity(
                    context,
                    REQ_ALARM_SHOW_INTENT,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, showIntent), pi)
            } else if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }.onFailure { err ->
            Log.w(TAG, "Exact alarm fallback to inexact for $action: ${err.message}")
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi) }
        }
    }

    private fun cancelAlarm(context: Context, am: AlarmManager, action: String, requestCode: Int) {
        val intent = Intent(context, ScreenScheduleReceiver::class.java).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }
}
