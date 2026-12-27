package com.guimi.photoframe

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.AlertDialog
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.load
import com.guimi.photoframe.data.DisplayMode
import com.guimi.photoframe.data.FrameSettingsData
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaType
import com.guimi.photoframe.data.OrientationLock
import com.guimi.photoframe.data.PlayOrder
import com.guimi.photoframe.data.PlaybackState
import com.guimi.photoframe.data.RemoteCommand
import com.guimi.photoframe.service.PhotoFrameService
import com.guimi.photoframe.ui.SlideEntry
import com.guimi.photoframe.ui.SlideshowDeck
import com.guimi.photoframe.util.NetworkUtils
import com.guimi.photoframe.util.QrCodeUtil
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var app: PhotoFrameApp
    private val deck = SlideshowDeck()
    private val mainHandler = Handler(Looper.getMainLooper())

    // Views
    private lateinit var rootContainer: View
    private lateinit var bgBlurView: ImageView
    private lateinit var bgScrimView: View
    private lateinit var singlePhotoStage: View
    private lateinit var singlePhotoView: ImageView
    private lateinit var dualPhotoStage: View
    private lateinit var dualLeftFrame: View
    private lateinit var dualRightFrame: View
    private lateinit var dualLeftPhoto: ImageView
    private lateinit var dualRightPhoto: ImageView
    private lateinit var videoStage: View
    private lateinit var playerView: PlayerView
    private lateinit var bottomScrim: View
    private lateinit var clockOverlay: View
    private lateinit var clockTimeText: TextView
    private lateinit var clockDateText: TextView
    private lateinit var cornerQrPill: View
    private lateinit var cornerQrImage: ImageView
    private lateinit var welcomeOverlay: View
    private lateinit var welcomeQrImage: ImageView
    private lateinit var welcomeUrlText: TextView
    private lateinit var welcomeMdnsText: TextView
    private lateinit var incomingBanner: TextView
    private lateinit var controlHud: View
    private lateinit var hudStatusText: TextView
    private lateinit var btnHudPlayPause: TextView
    private lateinit var btnHudMode: TextView
    private lateinit var btnHudOrient: TextView
    private lateinit var btnHudMute: TextView

    // Playback state
    private var exoPlayer: ExoPlayer? = null
    private var isPlaying: Boolean = true
    private var currentSlide: SlideEntry? = null
    private var slideTimerJob: Job? = null
    private var kenBurnsAnim: AnimatorSet? = null
    private var hudVisible: Boolean = false
    private var qrDialog: AlertDialog? = null

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.CHINA)
    private val dateFmt = SimpleDateFormat("M月d日 EEEE", Locale.CHINA)

    private val hideHudRunnable = Runnable { setHudVisible(false) }
    private val hideBannerRunnable = Runnable {
        incomingBanner.animate().alpha(0f).setDuration(300).withEndAction {
            incomingBanner.visibility = View.GONE
        }.start()
    }
    private val clockTickRunnable = object : Runnable {
        override fun run() {
            updateClockText()
            mainHandler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as PhotoFrameApp

        // Keep screen always on and edge-to-edge immersive
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        hideSystemBars()

        bindViews()
        setupAmbientBlurEffect()
        setupRoundedDualFrames()
        setupExoPlayer()
        setupTouchAndHudActions()

        // Start foreground HTTP + AirPrint + mDNS service
        PhotoFrameService.start(this)

        refreshQrAndUrls()
        observeAppState()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        refreshQrAndUrls()
        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.post(clockTickRunnable)
        if (currentSlide is SlideEntry.Video && isPlaying) {
            exoPlayer?.play()
        }
    }

    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(clockTickRunnable)
        exoPlayer?.pause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        slideTimerJob?.cancel()
        kenBurnsAnim?.cancel()
        qrDialog?.dismiss()
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideSystemBars()
        // Smoothly re-layout single <-> dual portrait collage when rotating 闺蜜机
        val preserveId = currentSlide?.ids?.firstOrNull()
        rebuildDeckAndShow(preserveId = preserveId, forceRefresh = true)
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        bgBlurView = findViewById(R.id.bgBlurView)
        bgScrimView = findViewById(R.id.bgScrimView)
        singlePhotoStage = findViewById(R.id.singlePhotoStage)
        singlePhotoView = findViewById(R.id.singlePhotoView)
        dualPhotoStage = findViewById(R.id.dualPhotoStage)
        dualLeftFrame = findViewById(R.id.dualLeftFrame)
        dualRightFrame = findViewById(R.id.dualRightFrame)
        dualLeftPhoto = findViewById(R.id.dualLeftPhoto)
        dualRightPhoto = findViewById(R.id.dualRightPhoto)
        videoStage = findViewById(R.id.videoStage)
        playerView = findViewById(R.id.playerView)
        bottomScrim = findViewById(R.id.bottomScrim)
        clockOverlay = findViewById(R.id.clockOverlay)
        clockTimeText = findViewById(R.id.clockTimeText)
        clockDateText = findViewById(R.id.clockDateText)
        cornerQrPill = findViewById(R.id.cornerQrPill)
        cornerQrImage = findViewById(R.id.cornerQrImage)
        welcomeOverlay = findViewById(R.id.welcomeOverlay)
        welcomeQrImage = findViewById(R.id.welcomeQrImage)
        welcomeUrlText = findViewById(R.id.welcomeUrlText)
        welcomeMdnsText = findViewById(R.id.welcomeMdnsText)
        incomingBanner = findViewById(R.id.incomingBanner)
        controlHud = findViewById(R.id.controlHud)
        hudStatusText = findViewById(R.id.hudStatusText)
        btnHudPlayPause = findViewById(R.id.btnHudPlayPause)
        btnHudMode = findViewById(R.id.btnHudMode)
        btnHudOrient = findViewById(R.id.btnHudOrient)
        btnHudMute = findViewById(R.id.btnHudMute)
    }

    private fun setupAmbientBlurEffect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bgBlurView.setRenderEffect(
                RenderEffect.createBlurEffect(65f, 65f, Shader.TileMode.CLAMP)
            )
        }
    }

    private fun setupRoundedDualFrames() {
        val radiusPx = resources.displayMetrics.density * 18f
        val provider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        dualLeftFrame.outlineProvider = provider
        dualRightFrame.outlineProvider = provider
    }

    private fun setupExoPlayer() {
        val player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        if (isPlaying && deck.size() > 1) {
                            showSlide(deck.next())
                        } else if (isPlaying && deck.size() == 1) {
                            seekTo(0)
                            play()
                        }
                    }
                }
            })
        }
        exoPlayer = player
        playerView.player = player
    }

    private fun setupTouchAndHudActions() {
        rootContainer.setOnClickListener {
            if (app.mediaRepository.items.value.isNotEmpty()) {
                setHudVisible(!hudVisible)
            }
        }
        cornerQrPill.setOnClickListener { showTransferQrDialog() }

        findViewById<View>(R.id.btnHudPrev).setOnClickListener {
            resetHudAutoHide()
            showSlide(deck.previous())
        }
        findViewById<View>(R.id.btnHudNext).setOnClickListener {
            resetHudAutoHide()
            showSlide(deck.next())
        }
        btnHudPlayPause.setOnClickListener {
            resetHudAutoHide()
            togglePlayPause()
        }
        btnHudMode.setOnClickListener {
            resetHudAutoHide()
            val modes = DisplayMode.entries
            val next = modes[(app.settings.current.displayMode.ordinal + 1) % modes.size]
            app.settings.update { it.copy(displayMode = next) }
            showBanner("展示模式：${next.label}")
        }
        btnHudOrient.setOnClickListener {
            resetHudAutoHide()
            val locks = OrientationLock.entries
            val next = locks[(app.settings.current.orientationLock.ordinal + 1) % locks.size]
            app.settings.update { it.copy(orientationLock = next) }
            showBanner("屏幕旋转：${next.label}")
        }
        btnHudMute.setOnClickListener {
            resetHudAutoHide()
            val updated = app.settings.update { it.copy(videoMuted = !it.videoMuted) }
            showBanner(if (updated.videoMuted) "视频已静音" else "视频已开启声音")
        }
        findViewById<View>(R.id.btnHudQr).setOnClickListener {
            setHudVisible(false)
            showTransferQrDialog()
        }
        findViewById<View>(R.id.btnHudSettings).setOnClickListener {
            setHudVisible(false)
            showQuickSettingsDialog()
        }
    }

    private fun observeAppState() {
        lifecycleScope.launch {
            app.settings.state.collectLatest { s ->
                applySettings(s)
            }
        }
        lifecycleScope.launch {
            app.mediaRepository.items.collectLatest { items ->
                val preserveId = currentSlide?.ids?.firstOrNull()
                rebuildDeckAndShow(preserveId = preserveId, forceRefresh = items.isEmpty() || currentSlide == null)
                updateHudLabels()
            }
        }
        lifecycleScope.launch {
            app.mediaRepository.incomingEvents.collect { event ->
                val first = event.items.firstOrNull() ?: return@collect
                val sourceCn = when (event.source) {
                    "shortcut" -> "快捷指令"
                    "airprint" -> "隔空打印"
                    "web" -> "网页传图"
                    else -> "局域网"
                }
                showBanner("✨ 收到 ${event.items.size} 项新内容 · 来自$sourceCn")
                qrDialog?.dismiss()
                rebuildDeckAndShow(preserveId = first.id, forceRefresh = true)
            }
        }
        lifecycleScope.launch {
            app.remoteControlBus.commands.collect { cmd ->
                when (cmd) {
                    RemoteCommand.Next -> showSlide(deck.next())
                    RemoteCommand.Previous -> showSlide(deck.previous())
                    RemoteCommand.TogglePlayPause -> togglePlayPause()
                    is RemoteCommand.ShowItem -> {
                        val slide = deck.jumpToItem(cmd.id)
                        if (slide != null) showSlide(slide)
                    }
                    RemoteCommand.ShowQrDialog -> showTransferQrDialog()
                }
            }
        }
    }

    private fun applySettings(s: FrameSettingsData) {
        // Screen orientation lock
        val desired = when (s.orientationLock) {
            OrientationLock.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            OrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        if (requestedOrientation != desired) {
            requestedOrientation = desired
        }

        // Overlays
        val hasItems = app.mediaRepository.items.value.isNotEmpty()
        clockOverlay.visibility = if (hasItems && s.showClock) View.VISIBLE else View.GONE
        cornerQrPill.visibility = if (hasItems && s.showCornerQr) View.VISIBLE else View.GONE
        bottomScrim.visibility = if (hasItems && (s.showClock || s.showCornerQr)) View.VISIBLE else View.GONE

        // Video volume
        exoPlayer?.volume = if (s.videoMuted) 0f else 1f

        updateHudLabels()

        // Rebuild deck in case playOrder or displayMode changed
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
            dualPhotoStage.visibility = View.GONE
            videoStage.visibility = View.GONE
            clockOverlay.visibility = View.GONE
            cornerQrPill.visibility = View.GONE
            bottomScrim.visibility = View.GONE
            controlHud.visibility = View.GONE
            welcomeOverlay.visibility = View.VISIBLE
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
        when (slide) {
            is SlideEntry.SinglePhoto -> {
                exoPlayer?.stop()
                videoStage.visibility = View.GONE
                dualPhotoStage.visibility = View.GONE
                singlePhotoStage.visibility = View.VISIBLE

                val file = app.mediaRepository.getMediaFile(slide.item)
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
                    bgBlurView.load(file) {
                        size(640)
                        crossfade(500)
                    }
                }

                singlePhotoView.alpha = 0f
                singlePhotoView.scaleX = 1f
                singlePhotoView.scaleY = 1f
                singlePhotoView.load(file) {
                    size(2560)
                    listener(onSuccess = { _, _ ->
                        singlePhotoView.animate().alpha(1f).setDuration(650).start()
                        if (s.kenBurnsEnabled && isPlaying) {
                            startKenBurns(listOf(singlePhotoView), s.slideIntervalSec)
                        }
                    })
                }
                scheduleNextSlide(s.slideIntervalSec * 1000L)
            }

            is SlideEntry.DualPortrait -> {
                exoPlayer?.stop()
                videoStage.visibility = View.GONE
                singlePhotoStage.visibility = View.GONE
                dualPhotoStage.visibility = View.VISIBLE
                bgBlurView.visibility = View.VISIBLE
                bgScrimView.visibility = View.VISIBLE

                val leftFile = app.mediaRepository.getMediaFile(slide.left)
                val rightFile = app.mediaRepository.getMediaFile(slide.right)

                bgBlurView.load(leftFile) {
                    size(640)
                    crossfade(500)
                }

                dualPhotoStage.alpha = 0f
                dualLeftPhoto.scaleX = 1f; dualLeftPhoto.scaleY = 1f
                dualRightPhoto.scaleX = 1f; dualRightPhoto.scaleY = 1f

                dualLeftPhoto.load(leftFile) { size(1800) }
                dualRightPhoto.load(rightFile) {
                    size(1800)
                    listener(onSuccess = { _, _ ->
                        dualPhotoStage.animate().alpha(1f).setDuration(650).start()
                        if (s.kenBurnsEnabled && isPlaying) {
                            startKenBurns(listOf(dualLeftPhoto, dualRightPhoto), s.slideIntervalSec)
                        }
                    })
                }
                scheduleNextSlide(s.slideIntervalSec * 1000L)
            }

            is SlideEntry.Video -> {
                singlePhotoStage.visibility = View.GONE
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

                exoPlayer?.apply {
                    volume = if (s.videoMuted) 0f else 1f
                    setMediaItem(ExoMediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    playWhenReady = isPlaying
                }
                // Cap maximum playback time at 90s so an accidentally long clip won't stall the frame forever
                val capMs = if (slide.item.durationMs > 90_000L) 90_000L else 0L
                if (capMs > 0L) {
                    scheduleNextSlide(capMs)
                }
            }
        }

        publishPlaybackState()
        updateHudLabels()
    }

    private fun shouldCropSinglePhoto(item: MediaItem, mode: DisplayMode): Boolean {
        return when (mode) {
            DisplayMode.FULL_CROP -> true
            DisplayMode.BLUR_FIT -> false
            DisplayMode.SMART_ADAPTIVE -> {
                // Only crop edge-to-edge when photo orientation & ratio closely match the screen
                val dm = resources.displayMetrics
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
        val dur = (durationSec.coerceAtLeast(5) * 1000L) + 1000L
        views.forEachIndexed { idx, view ->
            val startScale = if (idx % 2 == 0) 1.0f else 1.06f
            val endScale = if (idx % 2 == 0) 1.06f else 1.0f
            anims.add(ObjectAnimator.ofFloat(view, View.SCALE_X, startScale, endScale).apply {
                duration = dur
                interpolator = LinearInterpolator()
            })
            anims.add(ObjectAnimator.ofFloat(view, View.SCALE_Y, startScale, endScale).apply {
                duration = dur
                interpolator = LinearInterpolator()
            })
        }
        kenBurnsAnim = AnimatorSet().apply {
            playTogether(anims.toList())
            start()
        }
    }

    private fun scheduleNextSlide(delayMs: Long) {
        slideTimerJob?.cancel()
        if (!isPlaying || deck.size() <= 1) return
        slideTimerJob = lifecycleScope.launch {
            delay(delayMs)
            if (isPlaying) {
                showSlide(deck.next())
            }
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
        showBanner(if (isPlaying) "▶ 已继续轮播" else "⏸ 已暂停轮播")
    }

    private fun setHudVisible(visible: Boolean) {
        hudVisible = visible
        mainHandler.removeCallbacks(hideHudRunnable)
        if (visible) {
            updateHudLabels()
            controlHud.visibility = View.VISIBLE
            controlHud.alpha = 0f
            controlHud.animate().alpha(1f).setDuration(200).start()
            resetHudAutoHide()
        } else {
            controlHud.animate().alpha(0f).setDuration(200).withEndAction {
                controlHud.visibility = View.GONE
            }.start()
        }
    }

    private fun resetHudAutoHide() {
        mainHandler.removeCallbacks(hideHudRunnable)
        mainHandler.postDelayed(hideHudRunnable, 7000L)
    }

    private fun updateHudLabels() {
        val s = app.settings.current
        val count = app.mediaRepository.items.value.size
        hudStatusText.text = "${NetworkUtils.getWebUrl()}  ·  共 $count 项  ·  AirPrint 在线"
        btnHudPlayPause.text = if (isPlaying) "⏸ 暂停" else "▶ 播放"
        btnHudMode.text = when (s.displayMode) {
            DisplayMode.SMART_ADAPTIVE -> "🖼 智能双图"
            DisplayMode.BLUR_FIT -> "🖼 模糊原图"
            DisplayMode.FULL_CROP -> "🖼 全屏裁切"
        }
        btnHudOrient.text = when (s.orientationLock) {
            OrientationLock.AUTO -> "🔄 自动旋转"
            OrientationLock.LANDSCAPE -> "↔ 锁定横屏"
            OrientationLock.PORTRAIT -> "↕ 锁定竖屏"
        }
        btnHudMute.text = if (s.videoMuted) "🔇 静音" else "🔊 有声"
    }

    private fun showBanner(text: String) {
        mainHandler.removeCallbacks(hideBannerRunnable)
        incomingBanner.text = text
        incomingBanner.visibility = View.VISIBLE
        incomingBanner.alpha = 0f
        incomingBanner.animate().alpha(1f).setDuration(220).start()
        mainHandler.postDelayed(hideBannerRunnable, 3800L)
    }

    private fun refreshQrAndUrls() {
        val webUrl = NetworkUtils.getWebUrl()
        val mdnsUrl = NetworkUtils.getMdnsWebUrl()
        welcomeUrlText.text = webUrl
        welcomeMdnsText.text = "或 Safari 访问 $mdnsUrl"
        val bmpLarge = QrCodeUtil.generate(webUrl, 520)
        val bmpSmall = QrCodeUtil.generate(webUrl, 240)
        welcomeQrImage.setImageBitmap(bmpLarge)
        cornerQrImage.setImageBitmap(bmpSmall)
    }

    private fun updateClockText() {
        val now = Date()
        clockTimeText.text = timeFmt.format(now)
        clockDateText.text = dateFmt.format(now)
    }

    private fun isScreenLandscape(): Boolean {
        val dm = resources.displayMetrics
        return dm.widthPixels > dm.heightPixels
    }

    private fun publishPlaybackState() {
        app.remoteControlBus.updatePlaybackState(
            PlaybackState(
                isPlaying = isPlaying,
                currentIds = currentSlide?.ids ?: emptyList(),
                isDualMode = currentSlide is SlideEntry.DualPortrait,
                screenOrientation = if (isScreenLandscape()) "LANDSCAPE" else "PORTRAIT"
            )
        )
    }

    private fun showTransferQrDialog() {
        qrDialog?.dismiss()
        val webUrl = NetworkUtils.getWebUrl()
        val mdnsUrl = NetworkUtils.getMdnsWebUrl()
        val pad = (resources.displayMetrics.density * 20).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad)
        }
        val qrSize = (resources.displayMetrics.density * 240).toInt()
        val qrView = ImageView(this).apply {
            setImageBitmap(QrCodeUtil.generate(webUrl, 600))
            layoutParams = LinearLayout.LayoutParams(qrSize, qrSize)
        }
        val info = TextView(this).apply {
            text = "\n网页传图 / 安装快捷指令：\n$webUrl\n或 $mdnsUrl\n\nAirPrint 零配置直传：\niPhone 相册 → 分享 → 打印 → 选择「闺蜜机相册」"
            textSize = 15f
            gravity = Gravity.CENTER
            setLineSpacing(4f, 1.15f)
        }
        container.addView(qrView)
        container.addView(info)

        qrDialog = AlertDialog.Builder(this)
            .setTitle("iPhone 隔空传图")
            .setView(container)
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun showQuickSettingsDialog() {
        val s = app.settings.current
        val options = arrayOf(
            "切换展示模式（当前：${s.displayMode.label}）",
            "切换轮播间隔（当前：${s.slideIntervalSec} 秒）",
            "切换播放顺序（当前：${s.playOrder.label}）",
            "切换横竖屏锁定（当前：${s.orientationLock.label}）",
            "${if (s.showClock) "隐藏" else "显示"}左下角时间日期",
            "${if (s.showCornerQr) "隐藏" else "显示"}右下角传图二维码",
            "${if (s.kenBurnsEnabled) "关闭" else "开启"} Ken Burns 动态缩放",
            "${if (s.videoMuted) "开启" else "关闭"}短视频播放声音"
        )
        AlertDialog.Builder(this)
            .setTitle("相册设置（也可在手机网页调整）")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val modes = DisplayMode.entries
                        val next = modes[(s.displayMode.ordinal + 1) % modes.size]
                        app.settings.update { it.copy(displayMode = next) }
                        showBanner("展示模式：${next.label}")
                    }
                    1 -> {
                        val intervals = listOf(5, 8, 12, 20, 30, 60)
                        val nextIdx = (intervals.indexOf(s.slideIntervalSec) + 1) % intervals.size
                        val nextVal = intervals[nextIdx]
                        app.settings.update { it.copy(slideIntervalSec = nextVal) }
                        showBanner("轮播间隔：${nextVal} 秒")
                    }
                    2 -> {
                        val orders = PlayOrder.entries
                        val next = orders[(s.playOrder.ordinal + 1) % orders.size]
                        app.settings.update { it.copy(playOrder = next) }
                        showBanner("播放顺序：${next.label}")
                    }
                    3 -> {
                        val locks = OrientationLock.entries
                        val next = locks[(s.orientationLock.ordinal + 1) % locks.size]
                        app.settings.update { it.copy(orientationLock = next) }
                        showBanner("屏幕方向：${next.label}")
                    }
                    4 -> app.settings.update { it.copy(showClock = !it.showClock) }
                    5 -> app.settings.update { it.copy(showCornerQr = !it.showCornerQr) }
                    6 -> app.settings.update { it.copy(kenBurnsEnabled = !it.kenBurnsEnabled) }
                    7 -> app.settings.update { it.copy(videoMuted = !it.videoMuted) }
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }
}
