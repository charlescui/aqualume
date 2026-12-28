package com.guimi.photoframe.power

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.guimi.photoframe.MainActivity

/**
 * Hardware display power helper bridging optional Device Admin lockNow() and wake-up WakeLock.
 */
object ScreenPowerController {

    private const val TAG = "ScreenPowerController"
    const val EXTRA_WAKE_FROM_SCHEDULE = "extra_wake_from_schedule"
    const val EXTRA_WAKE_TRIGGER = "extra_wake_trigger"

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, ScreenOffDeviceAdminReceiver::class.java)

    fun isDeviceAdminActive(context: Context): Boolean = runCatching {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        dpm?.isAdminActive(adminComponent(context)) == true
    }.getOrDefault(false)

    fun createEnableDeviceAdminIntent(context: Context): Intent =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "授权后，水漾相册在定时息屏或一键息屏时可立即关闭硬件屏幕背光（即使插着电源也能彻底省电息屏）。"
            )
        }

    /**
     * Tier 1: Instantly turns off physical backlight via DevicePolicyManager.lockNow() when authorized.
     */
    fun tryLockScreenNow(context: Context): Boolean {
        if (!isDeviceAdminActive(context)) return false
        return runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.lockNow()
            Log.i(TAG, "Tier 1 hardware screen lock executed via DevicePolicyManager")
            true
        }.onFailure { err ->
            Log.w(TAG, "DevicePolicyManager.lockNow failed: ${err.message}")
        }.getOrDefault(false)
    }

    fun isHardwareScreenOn(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isInteractive ?: true
    }.getOrDefault(true)

    /**
     * Wakes the hardware display backlight and optionally brings AquaLume MainActivity back on screen.
     */
    @Suppress("DEPRECATION")
    fun wakeHardwareScreen(
        context: Context,
        launchActivity: Boolean = true,
        trigger: String = "scheduled_alarm"
    ) {
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "AquaLume:ScheduledWake"
                )
                wl.acquire(6_000L)
                Log.i(TAG, "Hardware wake lock acquired (trigger=$trigger)")
            }
        }.onFailure { err ->
            Log.w(TAG, "WakeLock failed: ${err.message}")
        }

        if (launchActivity) {
            runCatching {
                val intent = Intent(context.applicationContext, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                    putExtra(EXTRA_WAKE_FROM_SCHEDULE, true)
                    putExtra(EXTRA_WAKE_TRIGGER, trigger)
                }
                context.applicationContext.startActivity(intent)
            }.onFailure { err ->
                Log.w(TAG, "Could not launch MainActivity on wake: ${err.message}")
            }
        }
    }
}
