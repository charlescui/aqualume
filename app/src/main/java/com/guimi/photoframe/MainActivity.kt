package com.guimi.photoframe

import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.guimi.photoframe.service.PhotoFrameService
import com.guimi.photoframe.ui.PhotoFrameStageController

class MainActivity : AppCompatActivity() {

    private var controller: PhotoFrameStageController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen always on when manually opened as dedicated photo frame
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
            onExitRequested = null
        ).also { it.start() }
    }

    override fun onResume() {
        super.onResume()
        controller?.onResume()
    }

    override fun onPause() {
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
