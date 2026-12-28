package com.guimi.photoframe.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.AlertDialog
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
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
import com.guimi.photoframe.data.DisplayMode
import com.guimi.photoframe.data.FrameSettingsData
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.OrientationLock
import com.guimi.photoframe.data.PlayOrder
import com.guimi.photoframe.data.PlaybackState
import com.guimi.photoframe.data.RemoteCommand
import com.guimi.photoframe.data.TransitionEffect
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
 * Shared 4K adaptive photo & video stage controller powering both:
 * 1. MainActivity (manual app launch)
 * 2. PhotoFrameDreamService (native Android standby screensaver on Hisense X8 Pro)
 */
class PhotoFrameStageController(
    private val context: Context,
    private val app: PhotoFrameApp,
    private val window: Window,
    private val rootView: View,
    private val scope: CoroutineScope,
    private val isDreamMode: Boolean,
    private val onRequestOrientation: ((Int) -> Unit)? = null,
    private val onExitRequested: (() -> Unit)? = null
) {

    private val deck = SlideshowDeck()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var gestureDetector: GestureDetector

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

    // Playback & Ambient State
    private var exoPlayer: ExoPlayer? = null
    private var isPlaying: Boolean = true
    private var manualNightStandby: Boolean = false
    private var nightOverrideWakeUntilMs: Long = 0L
    private var isCurrentlyInNightStandby: Boolean = false
    private var currentSlide: SlideEntry? = null
    private var slideTimerJob: Job? = null
    private var kenBurnsAnim: AnimatorSet? = null
    private var hudVisible: Boolean = false
    private var qrDialog: AlertDialog? = null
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

    fun start() {
        hideSystemBars()
        setupAmbientBlurEffect()
        setupRoundedFrames()
        setupExoPlayer()
        setupGesturesAndHudActions()
        applyResponsiveWelcomeLayout()

        // Show exit-to-home controls only when running as system standby Dream screensaver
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
        if (currentSlide is SlideEntry.Video && isPlaying && !isCurrentlyInNightStandby) {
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
        qrDialog?.dismiss()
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
                RenderEffect.createBlurEffect(68f, 68f, Shader.TileMode.CLAMP)
            )
        }
    }

    private fun setupRoundedFrames() {
        val density = context.resources.displayMetrics.density
        val radiusPx = density * 18f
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
                        showSlide(deck.next())
                    } else {
                        lastDirectionForward = false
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
        cornerQrPill.setOnClickListener { showTransferQrDialog() }
        topExitDreamPill.setOnClickListener { onExitRequested?.invoke() }
        btnHudExitDream.setOnClickListener { onExitRequested?.invoke() }
        welcomeExitDreamBtn.setOnClickListener { onExitRequested?.invoke() }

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
            showBanner("展示模式：${next.label}")
        }
        rootView.findViewById<View>(R.id.btnHudTransition).setOnClickListener {
            resetHudAutoHide()
            val effects = TransitionEffect.entries
            val next = effects[(app.settings.current.transitionEffect.ordinal + 1) % effects.size]
            app.settings.update { it.copy(transitionEffect = next) }
            showBanner("转场效果：${next.label}")
        }
        rootView.findViewById<View>(R.id.btnHudOrient).setOnClickListener {
            resetHudAutoHide()
            val locks = OrientationLock.entries
            val next = locks[(app.settings.current.orientationLock.ordinal + 1) % locks.size]
            app.settings.update { it.copy(orientationLock = next) }
            showBanner("屏幕旋转：${next.label}")
        }
        btnHudMute.setOnClickListener {
            resetHudAutoHide()
            val updated = app.settings.update { it.copy(videoMuted = !it.videoMuted) }
            showBanner(if (updated.videoMuted) "视频轮播已静音" else "视频轮播已开启声音")
        }
        rootView.findViewById<View>(R.id.btnHudNight).setOnClickListener {
            setHudVisible(false)
            toggleNightStandby()
        }
        rootView.findViewById<View>(R.id.btnHudQr).setOnClickListener {
            setHudVisible(false)
            showTransferQrDialog()
        }
        rootView.findViewById<View>(R.id.btnHudSettings).setOnClickListener {
            setHudVisible(false)
            showQuickSettingsDialog()
        }
    }

    private fun applyResponsiveWelcomeLayout() {
        val isLand = isScreenLandscape()
        val dp = context.resources.displayMetrics.density
        if (isLand) {
            welcomeContentCard.orientation = LinearLayout.HORIZONTAL
            welcomeInfoCol.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f)
            welcomeInfoCol.gravity = Gravity.START
            welcomeQrCol.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (36 * dp).toInt()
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
                topMargin = (24 * dp).toInt()
            }
        }
    }

    private fun observeAppState() {
        scope.launch {
            app.settings.state.collectLatest { s ->
                applySettings(s)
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
                    else -> "局域网"
                }
                if (isCurrentlyInNightStandby) wakeFromNightStandby()
                showBanner("收到 ${event.items.size} 项新内容 · 来自$sourceCn")
                qrDialog?.dismiss()
                lastDirectionForward = true
                rebuildDeckAndShow(preserveId = first.id, forceRefresh = true)
            }
        }
        scope.launch {
            app.remoteControlBus.commands.collect { cmd ->
                when (cmd) {
                    RemoteCommand.Next -> {
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        lastDirectionForward = true
                        showSlide(deck.next())
                    }
                    RemoteCommand.Previous -> {
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        lastDirectionForward = false
                        showSlide(deck.previous())
                    }
                    RemoteCommand.TogglePlayPause -> togglePlayPause()
                    RemoteCommand.ToggleNightStandby -> toggleNightStandby()
                    is RemoteCommand.ShowItem -> {
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        val slide = deck.jumpToItem(cmd.id)
                        if (slide != null) showSlide(slide)
                    }
                    RemoteCommand.ShowQrDialog -> {
                        if (isCurrentlyInNightStandby) wakeFromNightStandby()
                        showTransferQrDialog()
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
                    bgBlurView.visibility = View.VISIBLE
                    bgScrimView.visibility = View.VISIBLE
                    bgBlurView.load(file) { size(640); crossfade(500) }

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
            dualSpacer.layoutParams = LinearLayout.LayoutParams((20 * dp).toInt(), 1)
        } else {
            dualPhotoStage.orientation = LinearLayout.VERTICAL
            dualFirstFrame.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            dualSecondFrame.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            dualSpacer.layoutParams = LinearLayout.LayoutParams(1, (20 * dp).toInt())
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
            framedCard.rotation = if (Random.nextBoolean()) 1.4f else -1.4f
            val stagePadH = if (isLand) (150 * dp).toInt() else (46 * dp).toInt()
            val stagePadV = if (isLand) (42 * dp).toInt() else (110 * dp).toInt()
            framedPhotoStage.setPadding(stagePadH, stagePadV, stagePadH, stagePadV)
            framedPhotoView.scaleType = ImageView.ScaleType.CENTER_CROP
        } else {
            framedCard.setBackgroundResource(R.drawable.bg_gallery_mat)
            val matPad = (34 * dp).toInt()
            framedCard.setPadding(matPad, matPad, matPad, (24 * dp).toInt())
            framedCard.rotation = 0f
            val stagePadH = if (isLand) (90 * dp).toInt() else (36 * dp).toInt()
            val stagePadV = if (isLand) (38 * dp).toInt() else (76 * dp).toInt()
            framedPhotoStage.setPadding(stagePadH, stagePadV, stagePadH, stagePadV)
            framedPhotoView.scaleType = ImageView.ScaleType.FIT_CENTER
        }

        framedDateText.text = photoDateFmt.format(Date(item.takenAt))
        framedCaptionText.text = when {
            showCaption && item.caption.isNotBlank() -> item.caption
            item.isFavorite -> "家庭精选时刻"
            else -> "水漾时光"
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
                target.animate().alpha(1f).setDuration(700).setInterpolator(DecelerateInterpolator()).start()
            }
            TransitionEffect.SLIDE -> {
                if (isLand) target.translationX = 140f * dir else target.translationY = 140f * dir
                target.animate().alpha(1f).translationX(0f).translationY(0f)
                    .setDuration(680).setInterpolator(DecelerateInterpolator(1.6f)).start()
            }
            TransitionEffect.ZOOM_FADE -> {
                target.scaleX = 1.07f; target.scaleY = 1.07f
                target.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(780).setInterpolator(DecelerateInterpolator(1.5f)).start()
            }
            TransitionEffect.DEPTH_CARD -> {
                target.scaleX = 0.93f; target.scaleY = 0.93f
                target.translationX = 70f * dir
                target.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f)
                    .setDuration(720).setInterpolator(DecelerateInterpolator(1.7f)).start()
            }
            TransitionEffect.RANDOM -> target.animate().alpha(1f).setDuration(650).start()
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
            val startScale = if (idx % 2 == 0) 1.0f else 1.06f
            val endScale = if (idx % 2 == 0) 1.06f else 1.0f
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
        updateHudLabels()
        showBanner(if (updated.isFavorite) "已加入家庭精选收藏" else "已取消精选收藏")
        if (showBigHeart && updated.isFavorite) {
            doubleTapHeartView.visibility = View.VISIBLE
            doubleTapHeartView.alpha = 0f
            doubleTapHeartView.scaleX = 0.4f; doubleTapHeartView.scaleY = 0.4f
            doubleTapHeartView.animate()
                .alpha(0.95f).scaleX(1.1f).scaleY(1.1f)
                .setDuration(260).setInterpolator(OvershootInterpolator(1.6f))
                .withEndAction {
                    doubleTapHeartView.animate()
                        .alpha(0f).scaleX(1.3f).scaleY(1.3f)
                        .setStartDelay(450).setDuration(300)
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

    private fun updateClockAndNightState() {
        val now = Date()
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
        val scheduledNight = isWithinNightHours(s) && System.currentTimeMillis() > nightOverrideWakeUntilMs
        val shouldStandby = manualNightStandby || (scheduledNight && app.mediaRepository.items.value.isNotEmpty())
        if (shouldStandby != isCurrentlyInNightStandby) {
            applyNightStandbyUi(shouldStandby)
        }
    }

    private fun applyNightStandbyUi(enterNight: Boolean) {
        isCurrentlyInNightStandby = enterNight
        val lp = window.attributes
        lp.screenBrightness = if (enterNight) 0.08f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp

        if (enterNight) {
            slideTimerJob?.cancel()
            exoPlayer?.pause()
            setHudVisible(false)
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
            controlHud.animate().alpha(1f).setDuration(200).start()
            if (isDreamMode) {
                topExitDreamPill.visibility = View.VISIBLE
                topExitDreamPill.alpha = 0f
                topExitDreamPill.animate().alpha(1f).setDuration(200).start()
            }
            clockOverlay.animate().alpha(0f).setDuration(180).start()
            cornerQrPill.animate().alpha(0f).setDuration(180).start()
            resetHudAutoHide()
        } else {
            controlHud.animate().alpha(0f).setDuration(200).withEndAction {
                controlHud.visibility = View.GONE
            }.start()
            if (isDreamMode) {
                topExitDreamPill.animate().alpha(0f).setDuration(200).withEndAction {
                    topExitDreamPill.visibility = View.GONE
                }.start()
            }
            if (hasItems && s.showClock) clockOverlay.animate().alpha(1f).setDuration(220).start()
            if (hasItems && s.showCornerQr) cornerQrPill.animate().alpha(1f).setDuration(220).start()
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
        hudStatusText.text = "$modePrefix${NetworkUtils.getWebUrl()} · 共 $count 项（精选 $favCount）· 左右滑切图 · 双击收藏"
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
        incomingBanner.animate().alpha(1f).setDuration(220).start()
        mainHandler.postDelayed(hideBannerRunnable, 3600L)
    }

    private fun refreshQrAndUrls() {
        val webUrl = NetworkUtils.getWebUrl()
        val mdnsUrl = NetworkUtils.getMdnsWebUrl()
        welcomeUrlText.text = webUrl
        welcomeMdnsText.text = "或 Safari 访问 $mdnsUrl"
        welcomeQrImage.setImageBitmap(QrCodeUtil.generate(webUrl, 520))
        cornerQrImage.setImageBitmap(QrCodeUtil.generate(webUrl, 240))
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
                screenOrientation = if (isScreenLandscape()) "LANDSCAPE" else "PORTRAIT"
            )
        )
    }

    private fun showTransferQrDialog() {
        qrDialog?.dismiss()
        val webUrl = NetworkUtils.getWebUrl()
        val mdnsUrl = NetworkUtils.getMdnsWebUrl()
        val pad = (context.resources.displayMetrics.density * 22).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad)
        }
        val qrSize = (context.resources.displayMetrics.density * 240).toInt()
        val qrView = ImageView(context).apply {
            setImageBitmap(QrCodeUtil.generate(webUrl, 600))
            layoutParams = LinearLayout.LayoutParams(qrSize, qrSize)
            setBackgroundResource(R.drawable.bg_qr_card)
            val qrPad = (context.resources.displayMetrics.density * 10).toInt()
            setPadding(qrPad, qrPad, qrPad, qrPad)
        }
        val info = TextView(context).apply {
            text = "\n网页传图 / 安装 iPhone 快捷指令：\n$webUrl\n或 $mdnsUrl\n\nAirPrint 零配置直传：\niPhone 照片 → 分享 → 打印 → 选择「闺蜜机相册」"
            textSize = 15f
            setTextColor(context.getColor(R.color.text_primary))
            gravity = Gravity.CENTER
            setLineSpacing(4f, 1.2f)
        }
        container.addView(qrView)
        container.addView(info)

        qrDialog = AlertDialog.Builder(context, R.style.Theme_GuimiDialog)
            .setTitle("水漾时光 · 隔空传图")
            .setView(container)
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun showQuickSettingsDialog() {
        val s = app.settings.current
        val saverOn = SystemScreensaverHelper.isScreensaverEnabled(context)
        val idleMin = SystemScreensaverHelper.getIdleTimeoutMinutes(context)
        val options = arrayOf(
            "系统待机自动屏保（当前：${if (saverOn) "已开启" else "已关闭"}）",
            "无操作进入屏保时间（当前：$idleMin 分钟）",
            "轮播展示风格（当前：${s.displayMode.label}）",
            "画面转场动效（当前：${s.transitionEffect.label}）",
            "轮播切换间隔（当前：${s.slideIntervalSec} 秒）",
            "播放顺序筛选（当前：${s.playOrder.label}）",
            "横竖屏方向（当前：${s.orientationLock.label}）",
            "夜间护眼定时待机（${if (s.nightModeEnabled) "已开 ${s.nightStartHour}:00-${s.nightEndHour}:00" else "已关闭"}）",
            "${if (s.showClock) "隐藏" else "显示"}左下角时间与问候",
            "${if (s.showCaption) "隐藏" else "显示"}照片回忆配文",
            "${if (s.showCornerQr) "隐藏" else "显示"}右下角传图二维码",
            "${if (s.kenBurnsEnabled) "关闭" else "开启"} Ken Burns 轻柔推拉",
            "${if (s.videoMuted) "开启" else "关闭"}短视频播放声音"
        )
        AlertDialog.Builder(context, R.style.Theme_GuimiDialog)
            .setTitle("相册与系统屏保设置")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val ok = SystemScreensaverHelper.setScreensaverEnabled(context, !saverOn)
                        showBanner(if (ok) (if (!saverOn) "已开启系统待机屏保" else "已关闭系统待机屏保") else "需要 ADB 授权系统屏保权限")
                    }
                    1 -> {
                        val mins = listOf(1, 2, 3, 5, 10, 15, 30, 60)
                        val idx = (mins.indexOf(idleMin) + 1) % mins.size
                        val nextMin = mins[idx]
                        val ok = SystemScreensaverHelper.setIdleTimeoutMinutes(context, nextMin)
                        showBanner(if (ok) "已设为无操作 $nextMin 分钟自动进屏保" else "需要 ADB 授权系统设置写入权限")
                    }
                    2 -> {
                        val list = DisplayMode.entries
                        val next = list[(s.displayMode.ordinal + 1) % list.size]
                        app.settings.update { it.copy(displayMode = next) }
                        showBanner("展示模式：${next.label}")
                    }
                    3 -> {
                        val list = TransitionEffect.entries
                        val next = list[(s.transitionEffect.ordinal + 1) % list.size]
                        app.settings.update { it.copy(transitionEffect = next) }
                        showBanner("转场动效：${next.label}")
                    }
                    4 -> {
                        val intervals = listOf(5, 8, 12, 20, 30, 60, 180)
                        val nextVal = intervals[(intervals.indexOf(s.slideIntervalSec) + 1) % intervals.size]
                        app.settings.update { it.copy(slideIntervalSec = nextVal) }
                        showBanner("轮播间隔：${nextVal} 秒")
                    }
                    5 -> {
                        val list = PlayOrder.entries
                        val next = list[(s.playOrder.ordinal + 1) % list.size]
                        app.settings.update { it.copy(playOrder = next) }
                        showBanner("播放顺序：${next.label}")
                    }
                    6 -> {
                        val list = OrientationLock.entries
                        val next = list[(s.orientationLock.ordinal + 1) % list.size]
                        app.settings.update { it.copy(orientationLock = next) }
                        showBanner("屏幕旋转：${next.label}")
                    }
                    7 -> {
                        val next = app.settings.update { it.copy(nightModeEnabled = !it.nightModeEnabled) }
                        showBanner(if (next.nightModeEnabled) "已开启夜间护眼待机（23:00-07:00）" else "已关闭夜间定时待机")
                    }
                    8 -> app.settings.update { it.copy(showClock = !it.showClock) }
                    9 -> app.settings.update { it.copy(showCaption = !it.showCaption) }
                    10 -> app.settings.update { it.copy(showCornerQr = !it.showCornerQr) }
                    11 -> app.settings.update { it.copy(kenBurnsEnabled = !it.kenBurnsEnabled) }
                    12 -> app.settings.update { it.copy(videoMuted = !it.videoMuted) }
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }
}
