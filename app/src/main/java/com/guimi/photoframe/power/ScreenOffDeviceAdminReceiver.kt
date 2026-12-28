package com.guimi.photoframe.power

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Optional minimal Device Admin receiver (force-lock only) allowing instant 0-second hardware
 * backlight turn-off even when the floor display is plugged into AC power.
 * Never required — AquaLume gracefully falls back to OS sleep / DreamService finish / blackout.
 */
class ScreenOffDeviceAdminReceiver : DeviceAdminReceiver() {
    companion object {
        private const val TAG = "ScreenOffDeviceAdmin"
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Hardware instant screen-off Device Admin enabled")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.i(TAG, "Hardware instant screen-off Device Admin disabled")
    }
}
