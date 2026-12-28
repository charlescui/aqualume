package com.guimi.photoframe.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import org.json.JSONObject

/**
 * Reads and updates Android native DreamService screensaver and idle screen_off_timeout settings.
 * Works seamlessly once WRITE_SETTINGS and WRITE_SECURE_SETTINGS are granted via ADB on the user's device.
 */
object SystemScreensaverHelper {
    private const val TAG = "SystemScreensaver"
    private const val PREFS_NAME = "guimi_frame_settings"
    private const val KEY_WANTS_SCREENSAVER = "user_wants_screensaver_default"
    const val DREAM_COMPONENT = "com.guimi.photoframe/com.guimi.photoframe.dream.PhotoFrameDreamService"
    const val DEFAULT_IDLE_TIMEOUT_MINUTES = 3

    fun canWriteSystemSettings(context: Context): Boolean =
        runCatching { Settings.System.canWrite(context) }.getOrDefault(false)

    fun canWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun isScreensaverEnabled(context: Context): Boolean =
        runCatching { Settings.Secure.getInt(context.contentResolver, "screensaver_enabled", 0) == 1 }
            .getOrDefault(false)

    fun isOurDreamSelected(context: Context): Boolean =
        runCatching {
            val active = Settings.Secure.getString(context.contentResolver, "screensaver_components")
                ?: Settings.Secure.getString(context.contentResolver, "screensaver_default_component")
                ?: ""
            active.contains("com.guimi.photoframe")
        }.getOrDefault(false)

    fun getIdleTimeoutMinutes(context: Context): Int {
        val ms = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_IDLE_TIMEOUT_MINUTES * 60_000)
        }.getOrDefault(DEFAULT_IDLE_TIMEOUT_MINUTES * 60_000)
        return (ms / 60_000).coerceIn(1, 120)
    }

    fun setIdleTimeoutMinutes(context: Context, minutes: Int): Boolean {
        val clamped = minutes.coerceIn(1, 120)
        return try {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, clamped * 60_000)
            Log.i(TAG, "Updated system screen_off_timeout to $clamped min")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed writing screen_off_timeout (grant WRITE_SETTINGS via ADB): ${e.message}")
            false
        }
    }

    fun setScreensaverEnabled(context: Context, enabled: Boolean): Boolean {
        return try {
            val cr = context.contentResolver
            if (enabled) {
                Settings.Secure.putString(cr, "screensaver_components", DREAM_COMPONENT)
                Settings.Secure.putInt(cr, "screensaver_activate_on_sleep", 1)
                Settings.Secure.putInt(cr, "screensaver_activate_on_dock", 1)
                Settings.Secure.putInt(cr, "screensaver_enabled", 1)
            } else {
                Settings.Secure.putInt(cr, "screensaver_enabled", 0)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_WANTS_SCREENSAVER, enabled)
                .apply()
            Log.i(TAG, "Updated system screensaver_enabled=$enabled")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed writing screensaver settings (grant WRITE_SECURE_SETTINGS via ADB): ${e.message}")
            false
        }
    }

    /**
     * Guards against vendor boot receivers (e.g., Hisense frametvalbum) resetting screensaver_components on reboot.
     */
    fun reinforceIfPreferred(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (isScreensaverEnabled(context) && isOurDreamSelected(context)) {
            if (!prefs.getBoolean(KEY_WANTS_SCREENSAVER, false)) {
                prefs.edit().putBoolean(KEY_WANTS_SCREENSAVER, true).apply()
            }
            return
        }
        val userWants = prefs.getBoolean(KEY_WANTS_SCREENSAVER, false)
        if (userWants && canWriteSecureSettings(context)) {
            Log.i(TAG, "Restoring default screensaver after boot/system reset")
            setScreensaverEnabled(context, true)
        }
    }

    fun getStatusJson(context: Context): JSONObject = JSONObject().apply {
        put("enabled", isScreensaverEnabled(context))
        put("isDefault", isOurDreamSelected(context))
        put("timeoutMinutes", getIdleTimeoutMinutes(context))
        put("canWriteSystem", canWriteSystemSettings(context))
        put("canWriteSecure", canWriteSecureSettings(context))
        put("component", DREAM_COMPONENT)
    }
}
