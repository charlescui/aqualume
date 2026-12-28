package com.guimi.photoframe.analytics

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Generates and persists a stable, privacy-safe unique Device ID (`aql_<12hex>`)
 * so every installed APK instance can be cleanly distinguished and analyzed in Aliyun ARMS RUM.
 */
object DeviceIdentity {

    private const val PREFS = "aqualume_device_identity"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_FIRST_INSTALL_AT = "first_install_at"

    @Volatile
    private var cachedDeviceId: String? = null

    @SuppressLint("HardwareIds")
    fun getOrCreateDeviceId(context: Context): String {
        cachedDeviceId?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.startsWith("aql_") && it.length >= 12 }
        if (existing != null) {
            cachedDeviceId = existing
            return existing
        }

        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()

        val generated = deriveStableDeviceId(androidId, UUID.randomUUID().toString())
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_DEVICE_ID, generated)
            .apply()
        if (!prefs.contains(KEY_FIRST_INSTALL_AT)) {
            prefs.edit().putLong(KEY_FIRST_INSTALL_AT, now).apply()
        }
        cachedDeviceId = generated
        return generated
    }

    fun getFirstInstallTime(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getLong(KEY_FIRST_INSTALL_AT, 0L)
        if (existing > 0L) return existing
        val now = System.currentTimeMillis()
        prefs.edit().putLong(KEY_FIRST_INSTALL_AT, now).apply()
        return now
    }

    fun isFirstLaunch(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !prefs.contains(KEY_DEVICE_ID)
    }

    /**
     * Pure deterministic helper: hashes ANDROID_ID (when valid and non-emulator-default)
     * into a compact `aql_<12hex>` token, or falls back to hashing a generated UUID.
     */
    fun deriveStableDeviceId(androidId: String?, fallbackSeed: String): String {
        val normalized = androidId?.trim().orEmpty()
        val usableAndroidId = normalized.length >= 8 &&
            !normalized.equals("9774d56d682e549c", ignoreCase = true) &&
            !normalized.all { it == '0' }
        val seed = if (usableAndroidId) "aqualume:aid:$normalized" else "aqualume:uuid:$fallbackSeed"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        val hex = digest.take(6).joinToString("") { "%02x".format(Locale.US, it) }
        return "aql_$hex"
    }

    fun buildDeviceProfile(context: Context): Map<String, Any> {
        val dm = context.resources.displayMetrics
        val w = minOf(dm.widthPixels, dm.heightPixels)
        val h = maxOf(dm.widthPixels, dm.heightPixels)
        return linkedMapOf(
            "device_id" to getOrCreateDeviceId(context),
            "manufacturer" to (Build.MANUFACTURER ?: "unknown"),
            "brand" to (Build.BRAND ?: "unknown"),
            "model" to (Build.MODEL ?: "unknown"),
            "device_label" to "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            "android_version" to (Build.VERSION.RELEASE ?: "unknown"),
            "sdk_int" to Build.VERSION.SDK_INT,
            "screen_resolution" to "${w}x${h}",
            "screen_density_dpi" to dm.densityDpi,
            "first_install_at" to getFirstInstallTime(context)
        )
    }
}
