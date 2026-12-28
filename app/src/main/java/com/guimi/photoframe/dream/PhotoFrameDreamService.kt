package com.guimi.photoframe.dream

import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.util.Log
import android.view.KeyEvent
import android.view.LayoutInflater
import com.guimi.photoframe.PhotoFrameApp
import com.guimi.photoframe.R
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.power.ScreenOffScheduleCalculator
import com.guimi.photoframe.power.ScreenPowerController
import com.guimi.photoframe.service.PhotoFrameService
import com.guimi.photoframe.ui.PhotoFrameStageController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Native Android DreamService (System Standby Screensaver) for Hisense X8 Pro.
 * Automatically activates after idle screen_off_timeout without ever interrupting
 * foreground video playback or apps holding FLAG_KEEP_SCREEN_ON.
 * Respects scheduled screen-off: dims and invokes finish() to hand off cleanly to OS hardware sleep.
 */
class PhotoFrameDreamService : DreamService() {

    companion object {
        private const val TAG = "PhotoFrameDreamService"
    }

    private val dreamScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var controller: PhotoFrameStageController? = null
    private var dreamStartMs: Long = 0L

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Log.i(TAG, "DreamService attached to window")

        val app = application as PhotoFrameApp
        val now = System.currentTimeMillis()
        val playback = app.remoteControlBus.playbackState.value
        val decision = ScreenOffScheduleCalculator.evaluate(
            settings = app.settings.current,
            nowMillis = now,
            manualScreenOff = false,
            tempWakeUntilMs = playback.tempWakeUntilMs
        )

        isInteractive = true
        isFullscreen = true
        isScreenBright = !decision.shouldBeScreenOff

        // Ensure background HTTP + AirPrint + mDNS servers are running even after reboot
        runCatching { PhotoFrameService.start(this) }

        val root = LayoutInflater.from(this).inflate(R.layout.activity_main, null, false)
        setContentView(root)

        val win = window ?: return
        controller = PhotoFrameStageController(
            context = this,
            app = app,
            window = win,
            rootView = root,
            scope = dreamScope,
            isDreamMode = true,
            onRequestOrientation = null,
            onExitRequested = {
                Log.i(TAG, "User exited standby screensaver -> waking up to previous screen")
                wakeUp()
            },
            onScreenOffChanged = { enterOff ->
                isScreenBright = !enterOff
                if (enterOff) {
                    Log.i(TAG, "DreamService entering scheduled screen-off -> handing off to OS sleep via finish()")
                    mainHandler.postDelayed({
                        runCatching { finish() }
                    }, 450L)
                }
            },
            onRequestEnableDeviceAdmin = {
                runCatching {
                    val intent = ScreenPowerController.createEnableDeviceAdminIntent(this).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                    wakeUp()
                }
            }
        ).also { it.start() }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val app = application as PhotoFrameApp
        val playback = app.remoteControlBus.playbackState.value
        val decision = ScreenOffScheduleCalculator.evaluate(
            settings = app.settings.current,
            nowMillis = System.currentTimeMillis(),
            manualScreenOff = false,
            tempWakeUntilMs = playback.tempWakeUntilMs
        )
        if (decision.shouldBeScreenOff) {
            Log.i(TAG, "Dream started inside active screen-off window (${decision.reason}) -> sleeping immediately")
            isScreenBright = false
            ScreenPowerController.tryLockScreenNow(this)
            mainHandler.postDelayed({ runCatching { finish() } }, 250L)
            return
        }

        dreamStartMs = System.currentTimeMillis()
        val orient = if (resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels) "LANDSCAPE" else "PORTRAIT"
        ArmsAnalytics.trackScreenSession("screensaver", "enter", orient)
        // Optional daily AIGC masterpiece refresh when user opted in
        app.aigcService.triggerDailyScreensaverCurationIfDue()
        Log.i(TAG, "Dreaming started")
        controller?.onResume()
    }

    override fun onDreamingStopped() {
        val durSec = if (dreamStartMs > 0L) ((System.currentTimeMillis() - dreamStartMs) / 1000L).coerceAtLeast(1L) else 0L
        val orient = if (resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels) "LANDSCAPE" else "PORTRAIT"
        if (dreamStartMs > 0L) {
            ArmsAnalytics.trackScreenSession("screensaver", "exit", orient, durSec)
        }
        Log.i(TAG, "Dreaming stopped")
        controller?.onPause()
        super.onDreamingStopped()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.onConfigurationChanged()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP &&
            (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE)
        ) {
            wakeUp()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDetachedFromWindow() {
        Log.i(TAG, "DreamService detached from window")
        mainHandler.removeCallbacksAndMessages(null)
        controller?.destroy()
        controller = null
        dreamScope.cancel()
        super.onDetachedFromWindow()
    }
}
