package com.guimi.photoframe

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.power.ScreenPowerController
import com.guimi.photoframe.service.PhotoFrameService
import com.guimi.photoframe.ui.PhotoFrameStageController

class MainActivity : AppCompatActivity() {

    private var controller: PhotoFrameStageController? = null
    private var sessionStartMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Allow scheduled morning wake-up alarms to turn the physical screen back on over lockscreen
        setTurnScreenOn(true)
        setShowWhenLocked(true)

        // Default keep-screen-on; PhotoFrameStageController dynamically clears this during scheduled screen-off
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        PhotoFrameService.start(this)

        controller = PhotoFrameStageController(
            context = this,
            app = application as PhotoFrameApp,
            window = window,
            rootView = findViewById(R.id.rootContainer),
            scope = lifecycleScope,
            isDreamMode = false,
            onRequestOrientation = { desired ->
                if (requestedOrientation != desired) {
                    requestedOrientation = desired
                }
            },
            onExitRequested = null,
            onScreenOffChanged = null,
            onRequestEnableDeviceAdmin = {
                runCatching { startActivity(ScreenPowerController.createEnableDeviceAdminIntent(this)) }
            }
        ).also { it.start() }

        handleWakeIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    private fun handleWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(ScreenPowerController.EXTRA_WAKE_FROM_SCHEDULE, false) == true) {
            val trigger = intent.getStringExtra(ScreenPowerController.EXTRA_WAKE_TRIGGER) ?: "scheduled_alarm"
            controller?.wakeFromScreenOff(trigger)
        }
    }

    override fun onResume() {
        super.onResume()
        sessionStartMs = System.currentTimeMillis()
        val orient = if (resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels) "LANDSCAPE" else "PORTRAIT"
        ArmsAnalytics.trackScreenSession("main_app", "enter", orient)
        (application as? PhotoFrameApp)?.aigcService?.triggerDailyScreensaverCurationIfDue()
        controller?.onResume()
    }

    override fun onPause() {
        val durSec = if (sessionStartMs > 0L) ((System.currentTimeMillis() - sessionStartMs) / 1000L).coerceAtLeast(1L) else 0L
        val orient = if (resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels) "LANDSCAPE" else "PORTRAIT"
        ArmsAnalytics.trackScreenSession("main_app", "exit", orient, durSec)
        controller?.onPause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) controller?.hideSystemBars()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.onConfigurationChanged()
    }

    override fun onDestroy() {
        controller?.destroy()
        controller = null
        super.onDestroy()
    }
}
