package com.guimi.photoframe.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.load
import com.guimi.photoframe.PhotoFrameApp
import com.guimi.photoframe.R
import com.guimi.photoframe.ai.AigcStyleCatalog
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.data.DisplayMode
import com.guimi.photoframe.data.FrameSettingsData
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaType
import com.guimi.photoframe.data.OrientationLock
import com.guimi.photoframe.data.PlayOrder
import com.guimi.photoframe.data.PlaybackState
import com.guimi.photoframe.data.RemoteCommand
import com.guimi.photoframe.data.TransitionEffect
import com.guimi.photoframe.power.ScreenOffScheduleCalculator
import com.guimi.photoframe.power.ScreenPowerController
import com.guimi.photoframe.util.NetworkUtils
import com.guimi.photoframe.util.QrCodeUtil
import com.guimi.photoframe.util.SystemScreensaverHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * Shared 4K editorial gallery stage controller powering both MainActivity
 * and PhotoFrameDreamService (native system standby screensaver).
 */
class PhotoFrameStageController(
    private val context: Context,
    private val app: PhotoFrameApp,
    private val window: Window,
    private val rootView: View,
    private val scope: CoroutineScope,
    private val isDreamMode: Boolean,
    private val onRequestOrientation: ((Int) -> Unit)? = null,
    private val onExitRequested: (() -> Unit)? = null,
    private val onScreenOffChanged: ((Boolean) -> Unit)? = null,
    private val onRequestEnableDeviceAdmin: (() -> Unit)? = null
) {

    private val deck = SlideshowDeck()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var gestureDetector: GestureDetector

    // Typography typefaces
    private val fontRegular by lazy { ResourcesCompat.getFont(context, R.font.jakarta_400) }
    private val fontMedium by lazy { ResourcesCompat.getFont(context, R.font.jakarta_500) }
    private val fontSemiBold by lazy { ResourcesCompat.getFont(context, R.font.jakarta_600) }

    // Views
    private val rootContainer: View = rootView.findViewById(R.id.rootContainer)
    private val bgBlurView: ImageView = rootView.findViewById(R.id.bgBlurView)
    private val bgScrimView: View = rootView.findViewById(R.id.bgScrimView)
    private val singlePhotoStage: View = rootView.findViewById(R.id.singlePhotoStage)
    private val singlePhotoView: ImageView = rootView.findViewById(R.id.singlePhotoView)
    private val framedPhotoStage: View = rootView.findViewById(R.id.framedPhotoStage)
    private val framedCard: LinearLayout = rootView.findViewById(R.id.framedCard)
    private val framedPhotoView: ImageView = rootView.findViewById(R.id.framedPhotoView)
    private val framedCaptionText: TextView = rootView.findViewById(R.id.framedCaptionText)
    private val framedDateText: TextView = rootView.findViewById(R.id.framedDateText)
    private val dualPhotoStage: LinearLayout = rootView.findViewById(R.id.dualPhotoStage)
    private val dualFirstFrame: View = rootView.findViewById(R.id.dualFirstFrame)
    private val dualSecondFrame: View = rootView.findViewById(R.id.dualSecondFrame)
    private val dualFirstPhoto: ImageView = rootView.findViewById(R.id.dualFirstPhoto)
    private val dualSecondPhoto: ImageView = rootView.findViewById(R.id.dualSecondPhoto)
    private val dualSpacer: View = rootView.findViewById(R.id.dualSpacer)
    private val videoStage: View = rootView.findViewById(R.id.videoStage)
    private val playerView: PlayerView = rootView.findViewById(R.id.playerView)
    private val bottomScrim: View = rootView.findViewById(R.id.bottomScrim)
    private val floatingCaptionPill: TextView = rootView.findViewById(R.id.floatingCaptionPill)
    private val clockOverlay: View = rootView.findViewById(R.id.clockOverlay)
    private val clockTimeText: TextView = rootView.findViewById(R.id.clockTimeText)
    private val clockDateText: TextView = rootView.findViewById(R.id.clockDateText)
    private val cornerQrPill: View = rootView.findViewById(R.id.cornerQrPill)
    private val cornerQrImage: ImageView = rootView.findViewById(R.id.cornerQrImage)
    private val doubleTapHeartView: ImageView = rootView.findViewById(R.id.doubleTapHeartView)
    private val welcomeOverlay: View = rootView.findViewById(R.id.welcomeOverlay)
    private val welcomeContentCard: LinearLayout = rootView.findViewById(R.id.welcomeContentCard)
    private val welcomeInfoCol: LinearLayout = rootView.findViewById(R.id.welcomeInfoCol)
    private val welcomeQrCol: LinearLayout = rootView.findViewById(R.id.welcomeQrCol)
    private val welcomeQrImage: ImageView = rootView.findViewById(R.id.welcomeQrImage)
    private val welcomeUrlText: TextView = rootView.findViewById(R.id.welcomeUrlText)
    private val welcomeMdnsText: TextView = rootView.findViewById(R.id.welcomeMdnsText)
    private val welcomeExitDreamBtn: View = rootView.findViewById(R.id.welcomeExitDreamBtn)
    private val nightStandbyOverlay: View = rootView.findViewById(R.id.nightStandbyOverlay)
    private val nightClockTime: TextView = rootView.findViewById(R.id.nightClockTime)
    private val nightClockDate: TextView = rootView.findViewById(R.id.nightClockDate)
    private val incomingBanner: TextView = rootView.findViewById(R.id.incomingBanner)
    private val topExitDreamPill: View = rootView.findViewById(R.id.topExitDreamPill)
    private val controlHud: View = rootView.findViewById(R.id.controlHud)
    private val hudStatusText: TextView = rootView.findViewById(R.id.hudStatusText)
    private val btnHudPlayPause: ImageView = rootView.findViewById(R.id.btnHudPlayPause)
    private val btnHudFav: ImageView = rootView.findViewById(R.id.btnHudFav)
    private val txtHudMode: TextView = rootView.findViewById(R.id.txtHudMode)
    private val txtHudTransition: TextView = rootView.findViewById(R.id.txtHudTransition)
    private val txtHudOrient: TextView = rootView.findViewById(R.id.txtHudOrient)
    private val btnHudMute: ImageView = rootView.findViewById(R.id.btnHudMute)
    private val btnHudExitDream: View = rootView.findViewById(R.id.btnHudExitDream)

    // Bespoke In-Canvas Frosted Glass Modals
    private val qrModalOverlay: View = rootView.findViewById(R.id.qrModalOverlay)
    private val qrModalImage: ImageView = rootView.findViewById(R.id.qrModalImage)
    private val qrModalUrlText: TextView = rootView.findViewById(R.id.qrModalUrlText)
    private val qrModalMdnsText: TextView = rootView.findViewById(R.id.qrModalMdnsText)
    private val settingsDrawerOverlay: View = rootView.findViewById(R.id.settingsDrawerOverlay)
    private val settingsDrawerPanel: View = rootView.findViewById(R.id.settingsDrawerPanel)
    private val settingsDrawerContent: LinearLayout = rootView.findViewById(R.id.settingsDrawerContent)
    private val screenOffOverlay: View = rootView.findViewById(R.id.screenOffOverlay)

    // Playback & Ambient State
    private var exoPlayer: ExoPlayer? = null
    private var isPlaying: Boolean = true
    private var manualNightStandby: Boolean = false
    private var nightOverrideWakeUntilMs: Long = 0L
    private var isCurrentlyInNightStandby: Boolean = false
    private var manualScreenOff: Boolean = false
    private var screenOffOverrideWakeUntilMs: Long = 0L
    private var isCurrentlyInScreenOff: Boolean = false
    private var currentScreenOffReason: String = ""
    private var preScreenOffPendingReason: String? = null
    private var preScreenOffCountdownSec: Int = 0
    private var currentSlide: SlideEntry? = null
    private var slideTimerJob: Job? = null
    private var kenBurnsAnim: AnimatorSet? = null
    private var hudVisible: Boolean = false
    private var lastDirectionForward: Boolean = true
    private var lastRequestedOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    private var connectivityManager: ConnectivityManager? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.postDelayed({ refreshQrAndUrls(); updateHudLabels() }, 1200L)
        }
        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
            mainHandler.post { refreshQrAndUrls(); updateHudLabels() }
        }
    }

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.CHINA)
    private val dateFmt = SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
    private val photoDateFmt = SimpleDateFormat("yyyy.MM.dd", Locale.CHINA)

    private val hideHudRunnable = Runnable { setHudVisible(false) }
    private val hideBannerRunnable = Runnable {
        incomingBanner.animate().alpha(0f).setDuration(300).withEndAction {
            incomingBanner.visibility = View.GONE
        }.start()
    }
    private val clockTickRunnable = object : Runnable {
        override fun run() {
            updateClockAndNightState()
            mainHandler.postDelayed(this, 10_000L)
        }
    }
    private val preScreenOffTickRunnable: Runnable = object : Runnable {
        override fun run() {
            val reason = preScreenOffPendingReason ?: return
            if (preScreenOffCountdownSec <= 1) {
                preScreenOffPendingReason = null
                preScreenOffCountdownSec = 0
                if (reason == "countdown") {
                    app.settings.update { it.copy(countdownOffAtMs = 0L) }
                    manualScreenOff = true
                }
                applyScreenOffUi(enterScreenOff = true, reason = reason)
            } else {
                preScreenOffCountdownSec -= 1
                showPreScreenOffBanner(preScreenOffCountdownSec, reason)
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    fun start() {
        rootContainer.keepScreenOn = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        setupAmbientBlurEffect()
        setupRoundedFrames()
        setupExoPlayer()
        setupGesturesAndHudActions()
        applyResponsiveWelcomeLayout()

        btnHudExitDream.visibility = if (isDreamMode) View.VISIBLE else View.GONE
        welcomeExitDreamBtn.visibility = if (isDreamMode) View.VISIBLE else View.GONE
        topExitDreamPill.visibility = View.GONE

        registerNetworkMonitor()
        refreshQrAndUrls()
        observeAppState()

        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.post(clockTickRunnable)
    }

    fun onResume() {
        hideSystemBars()
        refreshQrAndUrls()
        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.post(clockTickRunnable)
        if (currentSlide is SlideEntry.Video && isPlaying && !isCurrentlyInNightStandby && !isCurrentlyInScreenOff) {
            exoPlayer?.play()
        }
    }

    fun onPause() {
        mainHandler.removeCallbacks(clockTickRunnable)
        exoPlayer?.pause()
    }

    fun onConfigurationChanged() {
        hideSystemBars()
        applyResponsiveWelcomeLayout()
        ArmsAnalytics.trackOrientationRotated(if (isScreenLandscape()) "LANDSCAPE" else "PORTRAIT", isDreamMode)
        val preserveId = currentSlide?.ids?.firstOrNull()
        rebuildDeckAndShow(preserveId = preserveId, forceRefresh = true)
    }

    fun hideSystemBars() {
        runCatching {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    fun destroy() {
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        mainHandler.removeCallbacksAndMessages(null)
        slideTimerJob?.cancel()
        kenBurnsAnim?.cancel()
        exoPlayer?.release()
        exoPlayer = null
    }

    private fun registerNetworkMonitor() {
        connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { connectivityManager?.registerDefaultNetworkCallback(networkCallback) }
    }

    private fun setupAmbientBlurEffect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bgBlurView.setRenderEffect(
                RenderEffect.createBlurEffect(76f, 76f, Shader.TileMode.CLAMP)
            )
        }
    }

    private fun setupRoundedFrames() {
        val density = context.resources.displayMetrics.density
        val radiusPx = density * 14f
        val provider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        dualFirstFrame.outlineProvider = provider
        dualSecondFrame.outlineProvider = provider

        val iconRadiusPx = density * 14f
        rootView.findViewById<View>(R.id.welcomeBrandIcon).outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, iconRadiusPx)
            }
        }
    }

    private fun setupExoPlayer() {
        val player = ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED && !isCurrentlyInNightStandby) {
                        if (isPlaying && deck.size() > 1) {
                            lastDirectionForward = true
                            showSlide(deck.next())
                        } else if (isPlaying && deck.size() == 1) {
                            seekTo(0)
                            play()
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (isPlaying && deck.size() > 1) {
                        mainHandler.postDelayed({
                            lastDirectionForward = true
                            showSlide(deck.next())
                        }, 800L)
                    }
                }
            })
        }
        exoPlayer = player
        playerView.player = player
    }

    private fun setupGesturesAndHudActions() {
        gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isCurrentlyInNightStandby) {
                    wakeFromNightStandby()
                    return true
                }
                if (app.mediaRepository.items.value.isNotEmpty()) {
                    setHudVisible(!hudVisible)
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isCurrentlyInNightStandby) {
                    wakeFromNightStandby()
                    return true
                }
                toggleCurrentFavorite(showBigHeart = true)
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (isCurrentlyInNightStandby || app.mediaRepository.items.value.isEmpty() || e1 == null) {
                    return false
                }
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > abs(dy) && abs(dx) > 90f && abs(velocityX) > 200f) {
                    if (dx < 0) {
                        lastDirectionForward = true
                        ArmsAnalytics.trackGestureSwipe("next", isDreamMode)
                        showSlide(deck.next())
                    } else {
                        lastDirectionForward = false
                        ArmsAnalytics.trackGestureSwipe("prev", isDreamMode)
                        showSlide(deck.previous())
                    }
                    return true
                }
                return false
            }
        })

        rootContainer.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            true
        }

        nightStandbyOverlay.setOnClickListener { wakeFromNightStandby() }
        screenOffOverlay.setOnClickListener { wakeFromScreenOff("user_touch") }
        incomingBanner.setOnClickListener {
            if (preScreenOffPendingReason != null) {
                snoozePreScreenOff()
            }
        }
        cornerQrPill.setOnClickListener { openQrModal() }
        topExitDreamPill.setOnClickListener { onExitRequested?.invoke() }
        btnHudExitDream.setOnClickListener { onExitRequested?.invoke() }
        welcomeExitDreamBtn.setOnClickListener { onExitRequested?.invoke() }

        // Close overlays by tapping scrim or close button
        qrModalOverlay.setOnClickListener { closeQrModal() }
        rootView.findViewById<View>(R.id.btnCloseQrModal).setOnClickListener { closeQrModal() }
        settingsDrawerOverlay.setOnClickListener { closeSettingsDrawer() }
        rootView.findViewById<View>(R.id.btnCloseSettingsDrawer).setOnClickListener { closeSettingsDrawer() }

        rootView.findViewById<View>(R.id.btnHudPrev).setOnClickListener {
            resetHudAutoHide()
            lastDirectionForward = false
            showSlide(deck.previous())
        }
        rootView.findViewById<View>(R.id.btnHudNext).setOnClickListener {
            resetHudAutoHide()
            lastDirectionForward = true
            showSlide(deck.next())
        }
        btnHudPlayPause.setOnClickListener {
            resetHudAutoHide()
            togglePlayPause()
        }
        btnHudFav.setOnClickListener {
            resetHudAutoHide()
            toggleCurrentFavorite(showBigHeart = true)
        }
        rootView.findViewById<View>(R.id.btnHudMode).setOnClickListener {
            resetHudAutoHide()
            val modes = DisplayMode.entries
            val next = modes[(app.settings.current.displayMode.ordinal + 1) % modes.size]
            app.settings.update { it.copy(displayMode = next) }
            ArmsAnalytics.trackGallerySettingChange("displayMode", next.name, "4k_hud")
            showBanner("展示风格 · ${next.label}")
        }
        rootView.findViewById<View>(R.id.btnHudTransition).setOnClickListener {
            resetHudAutoHide()
            val effects = TransitionEffect.entries
            val next = effects[(app.settings.current.transitionEffect.ordinal + 1) % effects.size]
            app.settings.update { it.copy(transitionEffect = next) }
            ArmsAnalytics.trackGallerySettingChange("transitionEffect", next.name, "4k_hud")
            showBanner("转场动效 · ${next.label}")
        }
        rootView.findViewById<View>(R.id.btnHudOrient).setOnClickListener {
            resetHudAutoHide()
            val locks = OrientationLock.entries
            val next = locks[(app.settings.current.orientationLock.ordinal + 1) % locks.size]
            app.settings.update { it.copy(orientationLock = next) }
            ArmsAnalytics.trackGallerySettingChange("orientationLock", next.name, "4k_hud")
            showBanner("屏幕旋转 · ${next.label}")
        }
        btnHudMute.setOnClickListener {
            resetHudAutoHide()
            val updated = app.settings.update { it.copy(videoMuted = !it.videoMuted) }
            ArmsAnalytics.trackGallerySettingChange("videoMuted", updated.videoMuted.toString(), "4k_hud")
            showBanner(if (updated.videoMuted) "短视频已静音" else "短视频已开启声音")
        }
        rootView.findViewById<View>(R.id.btnHudNight).setOnClickListener {
            setHudVisible(false)
            toggleNightStandby()
        }
        rootView.findViewById<View>(R.id.btnHudQr).setOnClickListener {
            setHudVisible(false)
            openQrModal()
        }
        rootView.findViewById<View>(R.id.btnHudSettings).setOnClickListener {
            setHudVisible(false)
            openSettingsDrawer()
        }
    }

    private fun applyResponsiveWelcomeLayout() {
        val isLand = isScreenLandscape()
        val dp = context.resources.displayMetrics.density
        if (isLand) {
            welcomeContentCard.orientation = LinearLayout.HORIZONTAL
            welcomeInfoCol.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
            welcomeInfoCol.gravity = Gravity.START
            welcomeQrCol.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (44 * dp).toInt()
                topMargin = 0
            }
        } else {
            welcomeContentCard.orientation = LinearLayout.VERTICAL
            welcomeInfoCol.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            welcomeInfoCol.gravity = Gravity.CENTER_HORIZONTAL
            welcomeQrCol.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = 0
                topMargin = (28 * dp).toInt()
            }
        }
    }

    private fun observeAppState() {
        scope.launch {
            app.settings.state.collectLatest { s ->
                applySettings(s)
                if (settingsDrawerOverlay.visibility == View.VISIBLE) {
                    populateSettingsDrawer()
                }
            }
        }
        scope.launch {
            app.mediaRepository.items.collectLatest { items ->
                val preserveId = currentSlide?.ids?.firstOrNull()
                rebuildDeckAndShow(preserveId = preserveId, forceRefresh = items.isEmpty() || currentSlide == null)
                updateHudLabels()
            }
        }
        scope.launch {
            app.mediaRepository.incomingEvents.collect { event ->
                val first = event.items.firstOrNull() ?: return@collect
                val sourceCn = when (event.source) {
                    "shortcut" -> "快捷指令"
                    "airprint" -> "隔空打印"
                    "web" -> "网页传图"
                    "aigc_art" -> "水漾 AI 画境"
                    "aigc_video" -> "AI 魔法微动"
                    "aigc_morph" -> "AI 时光变画"
                    else -> "局域网"
                }
                if (isCurrentlyInScreenOff) {
                    // Stay silently asleep when family uploads photos overnight; update deck for morning wake-up
                    lastDirectionForward = true
                    rebuildDeckAndShow(preserveId = first.id, forceRefresh = true)
                    return@collect
                }
                if (isCurrentlyInNightStandby) wakeFromNightStandby()
                val msg = if (first.isAiGenerated) {
                    "新画境已就绪 · ${first.aiStyleName.ifBlank { sourceCn }}"
                } else {
                    "收到 ${event.items.size} 项新内容 · 来自$sourceCn"
                }
                showBanner(msg)
                closeQrModal()
                lastDirectionForward = true
                rebuildDeckAndShow(preserveId = first.id, forceRefresh = true)
            }
        }
        scope.launch {
            app.aigcService.activeJob.collectLatest { job ->
                if (job != null && job.status == "RUNNING") {
                    showBanner("AI 创作中 · ${job.title}")
                }
            }
        }
        scope.launch {
            app.remoteControlBus.commands.collect { cmd ->
                when (cmd) {
                    RemoteCommand.Next -> {
                        if (isCurrentlyInScreenOff) wakeFromScreenOff("remote_web")
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        lastDirectionForward = true
                        showSlide(deck.next())
                    }
                    RemoteCommand.Previous -> {
                        if (isCurrentlyInScreenOff) wakeFromScreenOff("remote_web")
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        lastDirectionForward = false
                        showSlide(deck.previous())
                    }
                    RemoteCommand.TogglePlayPause -> {
                        if (isCurrentlyInScreenOff) wakeFromScreenOff("remote_web")
                        togglePlayPause()
                    }
                    RemoteCommand.ToggleNightStandby -> {
                        if (isCurrentlyInScreenOff) wakeFromScreenOff("remote_web")
                        toggleNightStandby()
                    }
                    is RemoteCommand.ShowItem -> {
                        if (isCurrentlyInScreenOff) wakeFromScreenOff("remote_web")
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        val slide = deck.jumpToItem(cmd.id)
                        if (slide != null) showSlide(slide)
                    }
                    RemoteCommand.ShowQrDialog -> {
                        if (isCurrentlyInScreenOff) wakeFromScreenOff("remote_web")
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        openQrModal()
                    }
                    is RemoteCommand.ScreenOffNow -> {
                        val isImmediate = cmd.trigger != "scheduled_alarm"
                        enterScreenOff(trigger = cmd.trigger, immediate = isImmediate)
                    }
                    is RemoteCommand.WakeScreenNow -> {
                        wakeFromScreenOff(trigger = cmd.trigger)
                    }
                    is RemoteCommand.SetSleepCountdown -> {
                        applySleepCountdownMinutes(cmd.minutes, trigger = "remote_web")
                    }
                }
            }
        }
    }

    private fun applySettings(s: FrameSettingsData) {
        val desired = when (s.orientationLock) {
            OrientationLock.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            OrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        if (onRequestOrientation != null && lastRequestedOrientation != desired) {
            lastRequestedOrientation = desired
            onRequestOrientation.invoke(desired)
        }

        val hasItems = app.mediaRepository.items.value.isNotEmpty()
        clockOverlay.visibility = if (hasItems && s.showClock) View.VISIBLE else View.GONE
        cornerQrPill.visibility = if (hasItems && s.showCornerQr) View.VISIBLE else View.GONE
        bottomScrim.visibility = if (hasItems && (s.showClock || s.showCornerQr)) View.VISIBLE else View.GONE

        exoPlayer?.volume = if (s.videoMuted) 0f else 1f
        updateClockAndNightState()
        updateHudLabels()

        val preserveId = currentSlide?.ids?.firstOrNull()
        rebuildDeckAndShow(preserveId = preserveId, forceRefresh = true)
    }

    private fun rebuildDeckAndShow(preserveId: String?, forceRefresh: Boolean) {
        val items = app.mediaRepository.items.value
        val s = app.settings.current
        val isLand = isScreenLandscape()

        if (items.isEmpty()) {
            currentSlide = null
            slideTimerJob?.cancel()
            exoPlayer?.stop()
            singlePhotoStage.visibility = View.GONE
            framedPhotoStage.visibility = View.GONE
            dualPhotoStage.visibility = View.GONE
            videoStage.visibility = View.GONE
            clockOverlay.visibility = View.GONE
            cornerQrPill.visibility = View.GONE
            bottomScrim.visibility = View.GONE
            floatingCaptionPill.visibility = View.GONE
            controlHud.visibility = View.GONE
            topExitDreamPill.visibility = View.GONE
            welcomeOverlay.visibility = View.VISIBLE
            applyResponsiveWelcomeLayout()
            refreshQrAndUrls()
            publishPlaybackState()
            return
        }

        welcomeOverlay.visibility = View.GONE
        clockOverlay.visibility = if (s.showClock) View.VISIBLE else View.GONE
        cornerQrPill.visibility = if (s.showCornerQr) View.VISIBLE else View.GONE
        bottomScrim.visibility = if (s.showClock || s.showCornerQr) View.VISIBLE else View.GONE

        val slide = deck.rebuild(items, s.playOrder, s.displayMode, isLand, preserveId)
        if (forceRefresh || slide?.ids != currentSlide?.ids) {
            showSlide(slide)
        } else {
            publishPlaybackState()
        }
    }

    private fun showSlide(slide: SlideEntry?) {
        slideTimerJob?.cancel()
        kenBurnsAnim?.cancel()
        currentSlide = slide
        if (slide == null) {
            publishPlaybackState()
            return
        }

        val s = app.settings.current
        floatingCaptionPill.visibility = View.GONE

        when (slide) {
            is SlideEntry.SinglePhoto -> {
                exoPlayer?.stop()
                videoStage.visibility = View.GONE
                dualPhotoStage.visibility = View.GONE

                val file = app.mediaRepository.getMediaFile(slide.item)
                val isFramed = s.displayMode == DisplayMode.GALLERY_MAT || s.displayMode == DisplayMode.POLAROID_STORY

                if (isFramed) {
                    singlePhotoStage.visibility = View.GONE
                    framedPhotoStage.visibility = View.VISIBLE
                    if (s.displayMode == DisplayMode.GALLERY_MAT) {
                        // Museum gallery mat sits on calm architectural charcoal wall
                        bgBlurView.visibility = View.GONE
                        bgScrimView.visibility = View.GONE
                    } else {
                        bgBlurView.visibility = View.VISIBLE
                        bgScrimView.visibility = View.VISIBLE
                        bgBlurView.load(file) { size(640); crossfade(500) }
                    }

                    configureFramedCardStyle(slide.item, s.displayMode, s.showCaption)
                    framedPhotoView.load(file) {
                        size(2200)
                        listener(onSuccess = { _, _ ->
                            animateStageEntrance(framedPhotoStage, s.transitionEffect)
                        })
                    }
                } else {
                    framedPhotoStage.visibility = View.GONE
                    singlePhotoStage.visibility = View.VISIBLE

                    val useFullCrop = shouldCropSinglePhoto(slide.item, s.displayMode)
                    singlePhotoView.scaleType = if (useFullCrop) {
                        ImageView.ScaleType.CENTER_CROP
                    } else {
                        ImageView.ScaleType.FIT_CENTER
                    }
                    if (useFullCrop) {
                        bgBlurView.visibility = View.GONE
                        bgScrimView.visibility = View.GONE
                    } else {
                        bgBlurView.visibility = View.VISIBLE
                        bgScrimView.visibility = View.VISIBLE
                        bgBlurView.load(file) { size(640); crossfade(500) }
                    }

                    if (s.showCaption && slide.item.caption.isNotBlank()) {
                        floatingCaptionPill.text = slide.item.caption
                        floatingCaptionPill.visibility = View.VISIBLE
                    }

                    singlePhotoView.scaleX = 1f
                    singlePhotoView.scaleY = 1f
                    singlePhotoView.load(file) {
                        size(2560)
                        listener(onSuccess = { _, _ ->
                            animateStageEntrance(singlePhotoStage, s.transitionEffect)
                            if (s.kenBurnsEnabled && isPlaying && !isCurrentlyInNightStandby) {
                                startKenBurns(listOf(singlePhotoView), s.slideIntervalSec)
                            }
                        })
                    }
                }
                scheduleNextSlide(s.slideIntervalSec * 1000L)
            }

            is SlideEntry.DualPortrait -> showDualSlide(slide.left, slide.right, isHorizontalPair = true, s = s)
            is SlideEntry.DualLandscape -> showDualSlide(slide.top, slide.bottom, isHorizontalPair = false, s = s)

            is SlideEntry.Video -> {
                singlePhotoStage.visibility = View.GONE
                framedPhotoStage.visibility = View.GONE
                dualPhotoStage.visibility = View.GONE
                videoStage.visibility = View.VISIBLE

                val file = app.mediaRepository.getMediaFile(slide.item)
                val thumb = app.mediaRepository.getThumbnailFile(slide.item.id)
                val cropVideo = s.displayMode == DisplayMode.FULL_CROP
                playerView.resizeMode = if (cropVideo) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }

                if (!cropVideo && thumb != null) {
                    bgBlurView.visibility = View.VISIBLE
                    bgScrimView.visibility = View.VISIBLE
                    bgBlurView.load(thumb) { size(640); crossfade(400) }
                } else {
                    bgBlurView.visibility = View.GONE
                    bgScrimView.visibility = View.GONE
                }

                if (s.showCaption && slide.item.caption.isNotBlank()) {
                    floatingCaptionPill.text = slide.item.caption
                    floatingCaptionPill.visibility = View.VISIBLE
                }

                animateStageEntrance(videoStage, TransitionEffect.FADE)
                exoPlayer?.apply {
                    volume = if (s.videoMuted) 0f else 1f
                    setMediaItem(ExoMediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    playWhenReady = isPlaying && !isCurrentlyInNightStandby
                }
                val capMs = if (slide.item.durationMs > 90_000L) 90_000L else 0L
                if (capMs > 0L) scheduleNextSlide(capMs)
            }
        }

        publishPlaybackState()
        updateHudLabels()
    }

    private fun showDualSlide(
        first: MediaItem,
        second: MediaItem,
        isHorizontalPair: Boolean,
        s: FrameSettingsData
    ) {
        exoPlayer?.stop()
        videoStage.visibility = View.GONE
        singlePhotoStage.visibility = View.GONE
        framedPhotoStage.visibility = View.GONE
        dualPhotoStage.visibility = View.VISIBLE
        bgBlurView.visibility = View.VISIBLE
        bgScrimView.visibility = View.VISIBLE

        val dp = context.resources.displayMetrics.density
        if (isHorizontalPair) {
            dualPhotoStage.orientation = LinearLayout.HORIZONTAL
            dualFirstFrame.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            dualSecondFrame.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            dualSpacer.layoutParams = LinearLayout.LayoutParams((18 * dp).toInt(), 1)
        } else {
            dualPhotoStage.orientation = LinearLayout.VERTICAL
            dualFirstFrame.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            dualSecondFrame.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            dualSpacer.layoutParams = LinearLayout.LayoutParams(1, (18 * dp).toInt())
        }

        val firstFile = app.mediaRepository.getMediaFile(first)
        val secondFile = app.mediaRepository.getMediaFile(second)
        bgBlurView.load(firstFile) { size(640); crossfade(500) }

        dualFirstPhoto.scaleX = 1f; dualFirstPhoto.scaleY = 1f
        dualSecondPhoto.scaleX = 1f; dualSecondPhoto.scaleY = 1f
        dualFirstPhoto.load(firstFile) { size(1900) }
        dualSecondPhoto.load(secondFile) {
            size(1900)
            listener(onSuccess = { _, _ ->
                animateStageEntrance(dualPhotoStage, s.transitionEffect)
                if (s.kenBurnsEnabled && isPlaying && !isCurrentlyInNightStandby) {
                    startKenBurns(listOf(dualFirstPhoto, dualSecondPhoto), s.slideIntervalSec)
                }
            })
        }
        scheduleNextSlide(s.slideIntervalSec * 1000L)
    }

    private fun configureFramedCardStyle(item: MediaItem, mode: DisplayMode, showCaption: Boolean) {
        val dp = context.resources.displayMetrics.density
        val isLand = isScreenLandscape()
        if (mode == DisplayMode.POLAROID_STORY) {
            framedCard.setBackgroundResource(R.drawable.bg_polaroid_card)
            val padSide = (24 * dp).toInt()
            val padBottom = (34 * dp).toInt()
            framedCard.setPadding(padSide, padSide, padSide, padBottom)
            framedCard.rotation = if (Random.nextBoolean()) 1.2f else -1.2f
            val stagePadH = if (isLand) (160 * dp).toInt() else (48 * dp).toInt()
            val stagePadV = if (isLand) (46 * dp).toInt() else (118 * dp).toInt()
            framedPhotoStage.setPadding(stagePadH, stagePadV, stagePadH, stagePadV)
            framedPhotoView.scaleType = ImageView.ScaleType.CENTER_CROP
        } else {
            framedCard.setBackgroundResource(R.drawable.bg_gallery_mat)
            val matPad = (38 * dp).toInt()
            framedCard.setPadding(matPad, matPad, matPad, (26 * dp).toInt())
            framedCard.rotation = 0f
            val stagePadH = if (isLand) (108 * dp).toInt() else (40 * dp).toInt()
            val stagePadV = if (isLand) (44 * dp).toInt() else (92 * dp).toInt()
            framedPhotoStage.setPadding(stagePadH, stagePadV, stagePadH, stagePadV)
            framedPhotoView.scaleType = ImageView.ScaleType.FIT_CENTER
        }

        framedDateText.text = photoDateFmt.format(Date(item.takenAt))
        framedCaptionText.text = when {
            showCaption && item.caption.isNotBlank() -> item.caption
            item.isFavorite -> "Curated Memory"
            else -> "AquaLume"
        }
    }

    private fun animateStageEntrance(target: View, configuredEffect: TransitionEffect) {
        target.animate().cancel()
        val effect = if (configuredEffect == TransitionEffect.RANDOM) {
            val pool = listOf(
                TransitionEffect.FADE,
                TransitionEffect.SLIDE,
                TransitionEffect.ZOOM_FADE,
                TransitionEffect.DEPTH_CARD
            )
            pool[Random.nextInt(pool.size)]
        } else {
            configuredEffect
        }

        val dir = if (lastDirectionForward) 1f else -1f
        val isLand = isScreenLandscape()
        target.translationX = 0f
        target.translationY = 0f
        target.scaleX = 1f
        target.scaleY = 1f
        target.alpha = 0f

        when (effect) {
            TransitionEffect.FADE -> {
                target.animate().alpha(1f).setDuration(720).setInterpolator(DecelerateInterpolator()).start()
            }
            TransitionEffect.SLIDE -> {
                if (isLand) target.translationX = 130f * dir else target.translationY = 130f * dir
                target.animate().alpha(1f).translationX(0f).translationY(0f)
                    .setDuration(700).setInterpolator(DecelerateInterpolator(1.7f)).start()
            }
            TransitionEffect.ZOOM_FADE -> {
                target.scaleX = 1.06f; target.scaleY = 1.06f
                target.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(800).setInterpolator(DecelerateInterpolator(1.5f)).start()
            }
            TransitionEffect.DEPTH_CARD -> {
                target.scaleX = 0.94f; target.scaleY = 0.94f
                target.translationX = 64f * dir
                target.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f)
                    .setDuration(740).setInterpolator(DecelerateInterpolator(1.7f)).start()
            }
            TransitionEffect.RANDOM -> target.animate().alpha(1f).setDuration(680).start()
        }
    }

    private fun shouldCropSinglePhoto(item: MediaItem, mode: DisplayMode): Boolean {
        return when (mode) {
            DisplayMode.FULL_CROP -> true
            DisplayMode.BLUR_FIT, DisplayMode.GALLERY_MAT, DisplayMode.POLAROID_STORY -> false
            DisplayMode.SMART_ADAPTIVE -> {
                val dm = context.resources.displayMetrics
                val screenRatio = dm.widthPixels.toFloat() / dm.heightPixels.toFloat().coerceAtLeast(1f)
                val photoRatio = item.width.toFloat() / item.height.toFloat().coerceAtLeast(1f)
                val sameSide = (screenRatio >= 1f) == (photoRatio >= 1f)
                val ratioDiff = maxOf(screenRatio / photoRatio, photoRatio / screenRatio)
                sameSide && ratioDiff <= 1.24f
            }
        }
    }

    private fun startKenBurns(views: List<ImageView>, durationSec: Int) {
        kenBurnsAnim?.cancel()
        val anims = mutableListOf<ObjectAnimator>()
        val dur = (durationSec.coerceAtLeast(5) * 1000L) + 1200L
        views.forEachIndexed { idx, view ->
            val startScale = if (idx % 2 == 0) 1.0f else 1.055f
            val endScale = if (idx % 2 == 0) 1.055f else 1.0f
            anims.add(ObjectAnimator.ofFloat(view, View.SCALE_X, startScale, endScale).apply {
                duration = dur; interpolator = LinearInterpolator()
            })
            anims.add(ObjectAnimator.ofFloat(view, View.SCALE_Y, startScale, endScale).apply {
                duration = dur; interpolator = LinearInterpolator()
            })
        }
        kenBurnsAnim = AnimatorSet().apply { playTogether(anims.toList()); start() }
    }

    private fun scheduleNextSlide(delayMs: Long) {
        slideTimerJob?.cancel()
        if (!isPlaying || isCurrentlyInNightStandby || deck.size() <= 1) return
        slideTimerJob = scope.launch {
            delay(delayMs)
            if (isPlaying && !isCurrentlyInNightStandby) {
                lastDirectionForward = true
                showSlide(deck.next())
            }
        }
    }

    private fun toggleCurrentFavorite(showBigHeart: Boolean) {
        val primary = currentSlide?.primaryItem ?: return
        val updated = app.mediaRepository.toggleFavorite(primary.id) ?: return
        ArmsAnalytics.trackFavoriteToggle(
            isFavorite = updated.isFavorite,
            mediaType = updated.mediaType.name,
            isAiArt = updated.isAiGenerated,
            trigger = if (showBigHeart) "4k_double_tap" else "4k_hud"
        )
        updateHudLabels()
        showBanner(if (updated.isFavorite) "已加入家庭精选收藏" else "已取消精选收藏")
        if (showBigHeart && updated.isFavorite) {
            doubleTapHeartView.visibility = View.VISIBLE
            doubleTapHeartView.alpha = 0f
            doubleTapHeartView.scaleX = 0.4f; doubleTapHeartView.scaleY = 0.4f
            doubleTapHeartView.animate()
                .alpha(0.95f).scaleX(1.08f).scaleY(1.08f)
                .setDuration(260).setInterpolator(OvershootInterpolator(1.6f))
                .withEndAction {
                    doubleTapHeartView.animate()
                        .alpha(0f).scaleX(1.28f).scaleY(1.28f)
                        .setStartDelay(420).setDuration(280)
                        .withEndAction { doubleTapHeartView.visibility = View.GONE }
                        .start()
                }
                .start()
        }
    }

    private fun togglePlayPause() {
        isPlaying = !isPlaying
        if (currentSlide is SlideEntry.Video) {
            if (isPlaying) exoPlayer?.play() else exoPlayer?.pause()
        } else {
            if (isPlaying) {
                scheduleNextSlide(app.settings.current.slideIntervalSec * 1000L)
            } else {
                slideTimerJob?.cancel()
                kenBurnsAnim?.pause()
            }
        }
        publishPlaybackState()
        updateHudLabels()
        showBanner(if (isPlaying) "已继续轮播" else "已暂停轮播")
    }

    private fun toggleNightStandby() {
        if (isCurrentlyInNightStandby) {
            wakeFromNightStandby()
        } else {
            manualNightStandby = true
            nightOverrideWakeUntilMs = 0L
            applyNightStandbyUi(true)
        }
    }

    private fun wakeFromNightStandby() {
        manualNightStandby = false
        nightOverrideWakeUntilMs = System.currentTimeMillis() + 30 * 60 * 1000L
        applyNightStandbyUi(false)
        showBanner("已唤醒电子相册")
    }

    private fun isWithinNightHours(s: FrameSettingsData): Boolean {
        if (!s.nightModeEnabled) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (s.nightStartHour > s.nightEndHour) {
            hour >= s.nightStartHour || hour < s.nightEndHour
        } else if (s.nightStartHour < s.nightEndHour) {
            hour in s.nightStartHour until s.nightEndHour
        } else false
    }

    fun wakeFromScreenOff(trigger: String = "manual") {
        cancelPreScreenOffCountdown()
        val wasOff = isCurrentlyInScreenOff
        manualScreenOff = false
        val now = System.currentTimeMillis()
        val s = app.settings.current
        if (trigger == "scheduled_alarm") {
            screenOffOverrideWakeUntilMs = 0L
        } else if (ScreenOffScheduleCalculator.isWithinScheduleWindow(s, now)) {
            screenOffOverrideWakeUntilMs = now + ScreenOffScheduleCalculator.TEMP_WAKE_OVERRIDE_MS
        }
        if (wasOff || screenOffOverlay.visibility == View.VISIBLE) {
            applyScreenOffUi(enterScreenOff = false, reason = trigger)
            val msg = if (screenOffOverrideWakeUntilMs > now) {
                "已临时亮屏 · 30 分钟后恢复定时息屏"
            } else {
                "已唤醒电子相册"
            }
            showBanner(msg)
        } else {
            publishPlaybackState()
        }
    }

    private fun enterScreenOff(trigger: String, immediate: Boolean) {
        cancelPreScreenOffCountdown()
        if (trigger == "manual" || trigger == "countdown") {
            manualScreenOff = true
        }
        if (trigger == "countdown") {
            app.settings.update { it.copy(countdownOffAtMs = 0L) }
        }
        screenOffOverrideWakeUntilMs = 0L
        if (immediate || isCurrentlyInNightStandby || isDreamMode) {
            applyScreenOffUi(enterScreenOff = true, reason = trigger)
        } else {
            startPreScreenOffCountdown(trigger)
        }
    }

    private fun applySleepCountdownMinutes(minutes: Int, trigger: String) {
        cancelPreScreenOffCountdown()
        val targetMs = if (minutes > 0) System.currentTimeMillis() + minutes.coerceIn(1, 720) * 60_000L else 0L
        val updated = app.settings.update { it.copy(countdownOffAtMs = targetMs) }
        ArmsAnalytics.trackScreenOffScheduleUpdated(
            enabled = updated.screenOffEnabled,
            startTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffStartMinute),
            endTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffEndMinute),
            daysMask = updated.screenOffDaysMask,
            countdownMin = minutes.coerceAtLeast(0),
            trigger = trigger
        )
        if (minutes > 0) {
            showBanner("已设定 ${if (minutes >= 60 && minutes % 60 == 0) "${minutes / 60} 小时" else "${minutes} 分钟"}后自动息屏")
        } else {
            showBanner("已取消息屏倒计时")
        }
    }

    private fun startPreScreenOffCountdown(reason: String) {
        if (preScreenOffPendingReason != null || isCurrentlyInScreenOff) return
        preScreenOffPendingReason = reason
        preScreenOffCountdownSec = 10
        showPreScreenOffBanner(preScreenOffCountdownSec, reason)
        mainHandler.removeCallbacks(preScreenOffTickRunnable)
        mainHandler.postDelayed(preScreenOffTickRunnable, 1_000L)
    }

    private fun cancelPreScreenOffCountdown() {
        preScreenOffPendingReason = null
        preScreenOffCountdownSec = 0
        mainHandler.removeCallbacks(preScreenOffTickRunnable)
    }

    private fun snoozePreScreenOff() {
        val reason = preScreenOffPendingReason
        cancelPreScreenOffCountdown()
        if (reason == "countdown") {
            app.settings.update { it.copy(countdownOffAtMs = System.currentTimeMillis() + ScreenOffScheduleCalculator.TEMP_WAKE_OVERRIDE_MS) }
        } else {
            screenOffOverrideWakeUntilMs = System.currentTimeMillis() + ScreenOffScheduleCalculator.TEMP_WAKE_OVERRIDE_MS
        }
        showBanner("已推迟 30 分钟后息屏")
        publishPlaybackState()
    }

    private fun showPreScreenOffBanner(secLeft: Int, reason: String) {
        mainHandler.removeCallbacks(hideBannerRunnable)
        val label = if (reason == "countdown") "倒计时即将息屏" else "即将进入定时息屏"
        incomingBanner.text = "$label（${secLeft}秒）· 轻触此处可推迟 30 分钟"
        incomingBanner.visibility = View.VISIBLE
        incomingBanner.alpha = 1f
        incomingBanner.translationY = 0f
    }

    private fun updateClockAndNightState() {
        val nowMs = System.currentTimeMillis()
        val now = Date(nowMs)
        val timeStr = timeFmt.format(now)
        val dateStr = dateFmt.format(now)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..10 -> "早安"
            in 11..13 -> "午安"
            in 14..17 -> "午后时光"
            in 18..22 -> "温馨夜晚"
            else -> "夜深晚安"
        }
        clockTimeText.text = timeStr
        clockDateText.text = "$dateStr · $greeting"
        nightClockTime.text = timeStr
        nightClockDate.text = dateStr

        val s = app.settings.current
        // Priority 1: Scheduled / Countdown / Manual Screen-Off (strictly takes precedence over Night Clock)
        val screenDecision = ScreenOffScheduleCalculator.evaluate(
            settings = s,
            nowMillis = nowMs,
            manualScreenOff = manualScreenOff,
            tempWakeUntilMs = screenOffOverrideWakeUntilMs
        )
        if (screenDecision.shouldBeScreenOff) {
            if (!isCurrentlyInScreenOff) {
                if (screenDecision.reason == "manual" || isCurrentlyInNightStandby || isDreamMode) {
                    if (screenDecision.countdownExpired) {
                        app.settings.update { it.copy(countdownOffAtMs = 0L) }
                        manualScreenOff = true
                    }
                    applyScreenOffUi(enterScreenOff = true, reason = screenDecision.reason)
                } else {
                    startPreScreenOffCountdown(screenDecision.reason)
                }
            }
            return
        } else {
            cancelPreScreenOffCountdown()
            if (isCurrentlyInScreenOff) {
                applyScreenOffUi(enterScreenOff = false, reason = "schedule_ended")
            }
        }

        // Priority 2: Night Ambience Clock (coexists harmoniously outside screen-off hours)
        val scheduledNight = isWithinNightHours(s) && nowMs > nightOverrideWakeUntilMs
        val shouldStandby = manualNightStandby || (scheduledNight && app.mediaRepository.items.value.isNotEmpty())
        if (shouldStandby != isCurrentlyInNightStandby) {
            applyNightStandbyUi(shouldStandby)
        }
    }

    private fun applyScreenOffUi(enterScreenOff: Boolean, reason: String) {
        isCurrentlyInScreenOff = enterScreenOff
        currentScreenOffReason = if (enterScreenOff) reason else ""

        if (enterScreenOff) {
            // Stop playback and clear keep-screen-on flags so OS can sleep the display
            slideTimerJob?.cancel()
            kenBurnsAnim?.pause()
            exoPlayer?.pause()
            setHudVisible(false)
            closeSettingsDrawer()
            closeQrModal()
            incomingBanner.visibility = View.GONE
            if (isCurrentlyInNightStandby) {
                isCurrentlyInNightStandby = false
                nightStandbyOverlay.visibility = View.GONE
            }

            rootContainer.keepScreenOn = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = window.attributes
            lp.screenBrightness = 0.0f
            window.attributes = lp

            screenOffOverlay.visibility = View.VISIBLE
            screenOffOverlay.alpha = 0f
            screenOffOverlay.animate().alpha(1f).setDuration(380).start()

            // Tier 1: Hardware instant backlight off via optional Device Admin
            val lockedByAdmin = ScreenPowerController.tryLockScreenNow(context)
            val tier = when {
                lockedByAdmin -> "device_admin"
                isDreamMode -> "dream_finish"
                else -> "blackout_os_timeout"
            }
            ArmsAnalytics.trackScreenOffState(entered = true, trigger = reason, tier = tier)
            if (!lockedByAdmin) {
                // Tier 2: DreamService sets isScreenBright = false & invokes finish()
                onScreenOffChanged?.invoke(true)
            }
        } else {
            onScreenOffChanged?.invoke(false)
            rootContainer.keepScreenOn = true
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = window.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp

            screenOffOverlay.animate().alpha(0f).setDuration(260).withEndAction {
                screenOffOverlay.visibility = View.GONE
            }.start()

            ArmsAnalytics.trackScreenOffState(entered = false, trigger = reason, tier = "active")

            // If we woke during Night Clock hours (and not explicitly overridden), seamlessly hand off
            val s = app.settings.current
            val nowMs = System.currentTimeMillis()
            val shouldNight = manualNightStandby ||
                (isWithinNightHours(s) && nowMs > nightOverrideWakeUntilMs && app.mediaRepository.items.value.isNotEmpty() && reason == "schedule_ended")
            if (shouldNight) {
                applyNightStandbyUi(true)
            } else {
                if (currentSlide is SlideEntry.Video && isPlaying) {
                    exoPlayer?.play()
                } else if (isPlaying) {
                    scheduleNextSlide(s.slideIntervalSec * 1000L)
                }
            }
        }
        publishPlaybackState()
    }

    private fun applyNightStandbyUi(enterNight: Boolean) {
        isCurrentlyInNightStandby = enterNight
        ArmsAnalytics.trackNightStandbyToggle(enterNight, if (manualNightStandby) "manual" else "scheduled")
        val lp = window.attributes
        lp.screenBrightness = if (enterNight) 0.08f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp

        if (enterNight) {
            slideTimerJob?.cancel()
            exoPlayer?.pause()
            setHudVisible(false)
            closeSettingsDrawer()
            closeQrModal()
            nightStandbyOverlay.visibility = View.VISIBLE
            nightStandbyOverlay.alpha = 0f
            nightStandbyOverlay.animate().alpha(1f).setDuration(500).start()
        } else {
            nightStandbyOverlay.animate().alpha(0f).setDuration(350).withEndAction {
                nightStandbyOverlay.visibility = View.GONE
            }.start()
            if (currentSlide is SlideEntry.Video && isPlaying) {
                exoPlayer?.play()
            } else if (isPlaying) {
                scheduleNextSlide(app.settings.current.slideIntervalSec * 1000L)
            }
        }
        publishPlaybackState()
    }

    private fun setHudVisible(visible: Boolean) {
        hudVisible = visible
        mainHandler.removeCallbacks(hideHudRunnable)
        val s = app.settings.current
        val hasItems = app.mediaRepository.items.value.isNotEmpty()
        if (visible) {
            updateHudLabels()
            controlHud.visibility = View.VISIBLE
            controlHud.alpha = 0f
            controlHud.translationY = 18f
            controlHud.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
            if (isDreamMode) {
                topExitDreamPill.visibility = View.VISIBLE
                topExitDreamPill.alpha = 0f
                topExitDreamPill.animate().alpha(1f).setDuration(200).start()
            }
            clockOverlay.animate().alpha(0f).setDuration(180).start()
            cornerQrPill.animate().alpha(0f).setDuration(180).start()
            resetHudAutoHide()
        } else {
            controlHud.animate().alpha(0f).translationY(12f).setDuration(200).withEndAction {
                controlHud.visibility = View.GONE
            }.start()
            if (isDreamMode) {
                topExitDreamPill.animate().alpha(0f).setDuration(180).withEndAction {
                    topExitDreamPill.visibility = View.GONE
                }.start()
            }
            if (hasItems && s.showClock) clockOverlay.animate().alpha(1f).setDuration(240).start()
            if (hasItems && s.showCornerQr) cornerQrPill.animate().alpha(1f).setDuration(240).start()
        }
    }

    private fun resetHudAutoHide() {
        mainHandler.removeCallbacks(hideHudRunnable)
        mainHandler.postDelayed(hideHudRunnable, 7500L)
    }

    private fun updateHudLabels() {
        val s = app.settings.current
        val count = app.mediaRepository.items.value.size
        val favCount = app.mediaRepository.items.value.count { it.isFavorite }
        val modePrefix = if (isDreamMode) "待机屏保 · " else ""
        hudStatusText.text = "$modePrefix${NetworkUtils.getWebUrl()}  ·  共 $count 项（精选 $favCount）"
        btnHudPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        val curFav = currentSlide?.primaryItem?.isFavorite == true
        btnHudFav.setImageResource(if (curFav) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline)
        txtHudMode.text = s.displayMode.shortLabel
        txtHudTransition.text = s.transitionEffect.shortLabel
        txtHudOrient.text = s.orientationLock.shortLabel
        btnHudMute.setImageResource(if (s.videoMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_on)
    }

    private fun showBanner(text: String) {
        mainHandler.removeCallbacks(hideBannerRunnable)
        incomingBanner.text = text
        incomingBanner.visibility = View.VISIBLE
        incomingBanner.alpha = 0f
        incomingBanner.translationY = -12f
        incomingBanner.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        mainHandler.postDelayed(hideBannerRunnable, 3400L)
    }

    private fun refreshQrAndUrls() {
        val webUrl = NetworkUtils.getWebUrl()
        val mdnsUrl = NetworkUtils.getMdnsWebUrl()
        welcomeUrlText.text = webUrl
        welcomeMdnsText.text = "或 Safari 访问 $mdnsUrl"
        qrModalUrlText.text = webUrl
        qrModalMdnsText.text = "或 Safari 访问 $mdnsUrl"
        val bmpLarge = QrCodeUtil.generate(webUrl, 520)
        val bmpSmall = QrCodeUtil.generate(webUrl, 240)
        welcomeQrImage.setImageBitmap(bmpLarge)
        qrModalImage.setImageBitmap(bmpLarge)
        cornerQrImage.setImageBitmap(bmpSmall)
    }

    private fun isScreenLandscape(): Boolean {
        val dm = context.resources.displayMetrics
        return dm.widthPixels > dm.heightPixels
    }

    private fun publishPlaybackState() {
        val layoutTag = when (currentSlide) {
            is SlideEntry.DualPortrait -> "DUAL_PORTRAIT"
            is SlideEntry.DualLandscape -> "DUAL_LANDSCAPE"
            is SlideEntry.Video -> "VIDEO"
            is SlideEntry.SinglePhoto -> app.settings.current.displayMode.name
            null -> "EMPTY"
        }
        app.remoteControlBus.updatePlaybackState(
            PlaybackState(
                isPlaying = isPlaying,
                currentIds = currentSlide?.ids ?: emptyList(),
                layoutTag = layoutTag,
                isDualMode = currentSlide is SlideEntry.DualPortrait || currentSlide is SlideEntry.DualLandscape,
                isNightStandby = isCurrentlyInNightStandby,
                isScreenOff = isCurrentlyInScreenOff,
                screenOffReason = currentScreenOffReason,
                tempWakeUntilMs = screenOffOverrideWakeUntilMs,
                screenOrientation = if (isScreenLandscape()) "LANDSCAPE" else "PORTRAIT"
            )
        )
    }

    // ==================== Bespoke In-Canvas Frosted Glass Modals ====================

    private fun openQrModal() {
        refreshQrAndUrls()
        qrModalOverlay.visibility = View.VISIBLE
        qrModalOverlay.alpha = 0f
        qrModalOverlay.animate().alpha(1f).setDuration(200).start()
    }

    private fun closeQrModal() {
        if (qrModalOverlay.visibility != View.VISIBLE) return
        qrModalOverlay.animate().alpha(0f).setDuration(180).withEndAction {
            qrModalOverlay.visibility = View.GONE
        }.start()
    }

    private fun openSettingsDrawer() {
        populateSettingsDrawer()
        settingsDrawerOverlay.visibility = View.VISIBLE
        settingsDrawerOverlay.alpha = 0f
        settingsDrawerPanel.translationX = 120f
        settingsDrawerOverlay.animate().alpha(1f).setDuration(220).start()
        settingsDrawerPanel.animate().translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    private fun closeSettingsDrawer() {
        if (settingsDrawerOverlay.visibility != View.VISIBLE) return
        settingsDrawerPanel.animate().translationX(100f).setDuration(200).start()
        settingsDrawerOverlay.animate().alpha(0f).setDuration(200).withEndAction {
            settingsDrawerOverlay.visibility = View.GONE
        }.start()
    }

    private fun populateSettingsDrawer() {
        val s = app.settings.current
        val saverOn = SystemScreensaverHelper.isScreensaverEnabled(context)
        val idleMin = SystemScreensaverHelper.getIdleTimeoutMinutes(context)
        settingsDrawerContent.removeAllViews()

        addDrawerSection("DISPLAY · 轮播展示美学")
        addDrawerChips(
            "展示风格",
            DisplayMode.entries.map { it.shortLabel to (it == s.displayMode) }
        ) { idx ->
            val picked = DisplayMode.entries[idx]
            app.settings.update { it.copy(displayMode = picked) }
        }
        addDrawerChips(
            "画面转场",
            TransitionEffect.entries.map { it.shortLabel to (it == s.transitionEffect) }
        ) { idx ->
            val picked = TransitionEffect.entries[idx]
            app.settings.update { it.copy(transitionEffect = picked) }
        }
        val intervals = listOf(5 to "5秒", 8 to "8秒", 12 to "12秒", 20 to "20秒", 30 to "30秒", 60 to "1分钟", 180 to "3分钟")
        addDrawerChips(
            "轮播间隔",
            intervals.map { (sec, label) -> label to (sec == s.slideIntervalSec) }
        ) { idx ->
            app.settings.update { it.copy(slideIntervalSec = intervals[idx].first) }
        }
        addDrawerChips(
            "播放顺序",
            PlayOrder.entries.map { it.label to (it == s.playOrder) }
        ) { idx ->
            app.settings.update { it.copy(playOrder = PlayOrder.entries[idx]) }
        }
        addDrawerChips(
            "屏幕方向",
            OrientationLock.entries.map { it.shortLabel to (it == s.orientationLock) }
        ) { idx ->
            app.settings.update { it.copy(orientationLock = OrientationLock.entries[idx]) }
        }

        addDrawerSection("STANDBY · 系统默认待机屏保")
        addDrawerToggleRow(
            title = "闲置自动进入水漾屏保",
            subtitle = "看视频/通话绝不打断，拔电待机同样支持",
            checked = saverOn
        ) { next ->
            val ok = SystemScreensaverHelper.setScreensaverEnabled(context, next)
            ArmsAnalytics.trackScreensaverConfigChange(next, idleMin, "4k_drawer")
            if (!ok) showBanner("请先运行 ADB 授权脚本开启系统屏保权限")
            populateSettingsDrawer()
        }
        val idleChoices = listOf(1, 2, 3, 5, 10, 15, 30, 60)
        addDrawerChips(
            "无操作进入屏保时间",
            idleChoices.map { min -> "${min}分钟" to (min == idleMin) }
        ) { idx ->
            val ok = SystemScreensaverHelper.setIdleTimeoutMinutes(context, idleChoices[idx])
            if (ok) {
                ArmsAnalytics.trackScreensaverConfigChange(saverOn, idleChoices[idx], "4k_drawer")
                showBanner("待机屏保时间已设为 ${idleChoices[idx]} 分钟")
            } else {
                showBanner("需要 ADB 授权系统设置写入权限")
            }
            populateSettingsDrawer()
        }

        // AIGC Bailian Atelier section on 4K screen
        val aiCfg = app.bailianSettings.current
        addDrawerSection("AI ATELIER · 百炼水漾画境")
        if (aiCfg.isConfigured) {
            val activePhoto = currentSlide?.primaryItem?.takeIf { it.mediaType == MediaType.PHOTO }
            if (activePhoto != null) {
                val quickStyles = AigcStyleCatalog.artStyles.take(6)
                addDrawerChips(
                    "为当前照片一键变画",
                    quickStyles.map { it.name to false }
                ) { idx ->
                    val style = quickStyles[idx]
                    val (_, err) = app.aigcService.startArtRestyleJob(activePhoto.id, style.id, trigger = "4k_drawer")
                    closeSettingsDrawer()
                    showBanner(err ?: "百炼画师正在创作「${style.name}」...")
                }
                addDrawerChips(
                    "1080P 动态壁画 & 首尾帧入画",
                    listOf("万相 3.0 魔法微动" to false, "现实入画 · 莫奈油画" to false, "现实入画 · 宫崎骏" to false)
                ) { idx ->
                    val (_, err) = when (idx) {
                        0 -> app.aigcService.startLivingPhotoJob(activePhoto.id, "gentle_breeze", trigger = "4k_drawer")
                        1 -> app.aigcService.startRealityToArtMorphJob(activePhoto.id, "monet_oil", trigger = "4k_drawer")
                        else -> app.aigcService.startRealityToArtMorphJob(activePhoto.id, "ghibli_summer", trigger = "4k_drawer")
                    }
                    closeSettingsDrawer()
                    showBanner(err ?: "通义万相 3.0 正在渲染 1080P 动态画境...")
                }
            }
            addDrawerToggleRow(
                title = "屏保每日自动焕新一张画境",
                subtitle = "Qwen-Image 3.0 Pro 2K 重绘 + Qwen4-Max 配文，每日限 1 张",
                checked = aiCfg.autoDailyScreensaverAi
            ) { next ->
                app.bailianSettings.update { it.copy(autoDailyScreensaverAi = next) }
                ArmsAnalytics.trackBailianConfigSaved(
                    hasCustomEndpoint = aiCfg.baseUrl != com.guimi.photoframe.ai.BailianPayloadBuilder.DEFAULT_BASE_URL,
                    verified = true,
                    autoDailyEnabled = next
                )
                populateSettingsDrawer()
            }
        } else {
            addDrawerInfoNote("未配置百炼 API Key：用手机扫码打开网页 →「画境」粘贴 API Key，即可解锁 AI 艺术重绘、魔法微动与首尾帧入画。")
        }

        addDrawerSection("POWER · 定时息屏与节能")
        val offStartLabel = ScreenOffScheduleCalculator.formatMinuteOfDay(s.screenOffStartMinute)
        val offEndLabel = ScreenOffScheduleCalculator.formatMinuteOfDay(s.screenOffEndMinute)
        val offDaysLabel = ScreenOffScheduleCalculator.formatDaysMaskLabel(s.screenOffDaysMask)
        addDrawerToggleRow(
            title = "定时自动息屏",
            subtitle = if (s.screenOffEnabled) {
                "$offStartLabel – $offEndLabel · $offDaysLabel（与夜间时钟不冲突）"
            } else {
                "默认不息屏 · 开启后按设定时段自动息屏与亮屏"
            },
            checked = s.screenOffEnabled
        ) { next ->
            val updated = app.settings.update { it.copy(screenOffEnabled = next) }
            ArmsAnalytics.trackScreenOffScheduleUpdated(
                enabled = updated.screenOffEnabled,
                startTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffStartMinute),
                endTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffEndMinute),
                daysMask = updated.screenOffDaysMask,
                countdownMin = 0,
                trigger = "4k_drawer"
            )
            showBanner(if (next) "已开启定时息屏：$offStartLabel – $offEndLabel" else "已关闭定时息屏（保持常亮）")
            populateSettingsDrawer()
        }
        val schedulePresets = listOf(
            Triple(23 * 60, 7 * 60, "23:00–07:00"),
            Triple(22 * 60 + 30, 7 * 60 + 30, "22:30–07:30"),
            Triple(0, 8 * 60, "00:00–08:00"),
            Triple(9 * 60, 18 * 60, "09:00–18:00")
        )
        addDrawerChips(
            "息屏时段（手机端可精细调分）",
            schedulePresets.map { (st, ed, label) -> label to (s.screenOffStartMinute == st && s.screenOffEndMinute == ed) }
        ) { idx ->
            val (st, ed, label) = schedulePresets[idx]
            val updated = app.settings.update { it.copy(screenOffEnabled = true, screenOffStartMinute = st, screenOffEndMinute = ed) }
            ArmsAnalytics.trackScreenOffScheduleUpdated(
                enabled = true,
                startTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffStartMinute),
                endTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffEndMinute),
                daysMask = updated.screenOffDaysMask,
                countdownMin = 0,
                trigger = "4k_drawer"
            )
            showBanner("定时息屏时段已设为 $label")
            populateSettingsDrawer()
        }
        val dayPresets = listOf(
            ScreenOffScheduleCalculator.MASK_ALL_DAYS to "每天",
            ScreenOffScheduleCalculator.MASK_WEEKDAYS to "工作日",
            ScreenOffScheduleCalculator.MASK_WEEKENDS to "周末"
        )
        addDrawerChips(
            "重复周期",
            dayPresets.map { (mask, label) -> label to (s.screenOffDaysMask == mask) }
        ) { idx ->
            val (mask, label) = dayPresets[idx]
            app.settings.update { it.copy(screenOffDaysMask = mask) }
            showBanner("定时息屏重复周期：$label")
            populateSettingsDrawer()
        }
        val remainingMin = if (s.countdownOffAtMs > System.currentTimeMillis()) {
            (((s.countdownOffAtMs - System.currentTimeMillis()) + 59_999L) / 60_000L).toInt()
        } else 0
        val countdownOptions = listOf(0 to "不倒计时", 15 to "15分钟", 30 to "30分钟", 60 to "1小时", 120 to "2小时")
        addDrawerChips(
            if (remainingMin > 0) "倒计时息屏（剩余约 ${remainingMin} 分钟）" else "倒计时息屏",
            countdownOptions.map { (mins, label) ->
                val selected = (mins == 0 && remainingMin == 0) || (mins > 0 && remainingMin in (mins - 2)..mins)
                label to selected
            }
        ) { idx ->
            applySleepCountdownMinutes(countdownOptions[idx].first, trigger = "4k_drawer")
            populateSettingsDrawer()
        }
        val adminActive = ScreenPowerController.isDeviceAdminActive(context)
        addDrawerChips(
            "快捷电源操作",
            listOf(
                "立即息屏" to false,
                (if (adminActive) "硬件真息屏 · 已授权" else "授权硬件 0 秒真息屏") to adminActive
            )
        ) { idx ->
            if (idx == 0) {
                closeSettingsDrawer()
                enterScreenOff(trigger = "manual", immediate = true)
            } else if (!adminActive) {
                closeSettingsDrawer()
                onRequestEnableDeviceAdmin?.invoke()
            } else {
                showBanner("硬件瞬时息屏已授权，息屏将立即关闭背光")
            }
        }

        addDrawerSection("AMBIENCE · 氛围与贴心选项")
        addDrawerToggleRow("夜间护眼定时时钟", "${s.nightStartHour}:00 – ${s.nightEndHour}:00 自动降亮待机", s.nightModeEnabled) { next ->
            app.settings.update { it.copy(nightModeEnabled = next) }
        }
        addDrawerToggleRow("显示左下角时钟与问候", "采用等宽纤细体数字排版", s.showClock) { next ->
            app.settings.update { it.copy(showClock = next) }
        }
        addDrawerToggleRow("显示回忆配文", "拍立得与画廊卡纸模式优雅展示", s.showCaption) { next ->
            app.settings.update { it.copy(showCaption = next) }
        }
        addDrawerToggleRow("显示右下角传图角标", "关闭后画面更纯粹，轻触随时呼出", s.showCornerQr) { next ->
            app.settings.update { it.copy(showCornerQr = next) }
        }
        addDrawerToggleRow("Ken Burns 轻柔推拉", "照片缓慢微动，更具画廊氛围", s.kenBurnsEnabled) { next ->
            app.settings.update { it.copy(kenBurnsEnabled = next) }
        }
        addDrawerToggleRow("短视频默认静音", "关闭后轮播视频自动播放声音", s.videoMuted) { next ->
            app.settings.update { it.copy(videoMuted = next) }
        }

        addDrawerInfoNote("设备编号 · ${ArmsAnalytics.getDeviceId()}   ·   AquaLume v${com.guimi.photoframe.BuildConfig.VERSION_NAME}")
    }

    private fun addDrawerInfoNote(text: String) {
        val dp = context.resources.displayMetrics.density
        val tv = TextView(context).apply {
            this.text = text
            typeface = fontRegular
            textSize = 11.5f
            setLineSpacing(4f * dp, 1f)
            setTextColor(context.getColor(R.color.text_muted))
            setPadding(0, (10 * dp).toInt(), 0, (6 * dp).toInt())
        }
        settingsDrawerContent.addView(tv)
    }

    private fun addDrawerSection(title: String) {
        val dp = context.resources.displayMetrics.density
        val tv = TextView(context).apply {
            text = title
            typeface = fontSemiBold
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(context.getColor(R.color.aqua_primary))
            setPadding(0, (18 * dp).toInt(), 0, (10 * dp).toInt())
        }
        settingsDrawerContent.addView(tv)
    }

    private fun addDrawerChips(
        label: String,
        items: List<Pair<String, Boolean>>,
        onPick: (Int) -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        val lbl = TextView(context).apply {
            text = label
            typeface = fontMedium
            textSize = 13.5f
            setTextColor(context.getColor(R.color.text_primary))
            setPadding(0, (6 * dp).toInt(), 0, (8 * dp).toInt())
        }
        settingsDrawerContent.addView(lbl)

        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        items.forEachIndexed { idx, (textLabel, selected) ->
            val chip = TextView(context).apply {
                text = textLabel
                typeface = if (selected) fontSemiBold else fontRegular
                textSize = 12.5f
                setTextColor(context.getColor(if (selected) R.color.aqua_light else R.color.text_secondary))
                setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_normal)
                setPadding((14 * dp).toInt(), (9 * dp).toInt(), (14 * dp).toInt(), (9 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * dp).toInt() }
                setOnClickListener { onPick(idx) }
            }
            row.addView(chip)
        }
        scroll.addView(row)
        settingsDrawerContent.addView(scroll)
    }

    private fun addDrawerToggleRow(
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            setOnClickListener { onToggle(!checked) }
        }
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val t1 = TextView(context).apply {
            text = title
            typeface = fontMedium
            textSize = 14f
            setTextColor(context.getColor(R.color.text_primary))
        }
        val t2 = TextView(context).apply {
            text = subtitle
            typeface = fontRegular
            textSize = 11.5f
            setTextColor(context.getColor(R.color.text_secondary))
            setPadding(0, (2 * dp).toInt(), 0, 0)
        }
        textCol.addView(t1)
        textCol.addView(t2)

        val pill = TextView(context).apply {
            text = if (checked) "已开启" else "已关闭"
            typeface = fontSemiBold
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(context.getColor(if (checked) R.color.aqua_on_primary else R.color.text_secondary))
            setBackgroundResource(if (checked) R.drawable.bg_hud_btn_active else R.drawable.bg_chip_normal)
            setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
        }

        row.addView(textCol)
        row.addView(pill)
        settingsDrawerContent.addView(row)
    }
}
