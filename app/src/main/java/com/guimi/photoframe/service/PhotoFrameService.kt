package com.guimi.photoframe.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.guimi.photoframe.MainActivity
import com.guimi.photoframe.PhotoFrameApp
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.server.AirPrintServer
import com.guimi.photoframe.server.MdnsResponder
import com.guimi.photoframe.server.PhotoHttpServer
import com.guimi.photoframe.util.NetworkUtils
import com.guimi.photoframe.util.SystemScreensaverHelper

/**
 * Persistent foreground service keeping HTTP Web album, AirPrint IPP receiver,
 * and mDNS Bonjour responder alive even when the display switches to other apps.
 */
class PhotoFrameService : Service() {

    companion object {
        private const val TAG = "PhotoFrameService"
        private const val CHANNEL_ID = "guimi_photo_frame_service"
        private const val NOTIF_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, PhotoFrameService::class.java)
            context.startForegroundService(intent)
        }
    }

    private var httpServer: PhotoHttpServer? = null
    private var airPrintServer: AirPrintServer? = null
    private var mdnsResponder: MdnsResponder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        val app = application as PhotoFrameApp
        httpServer = PhotoHttpServer(
            context = this,
            repository = app.mediaRepository,
            settings = app.settings,
            controlBus = app.remoteControlBus,
            bailianSettings = app.bailianSettings,
            aigcService = app.aigcService
        ).also { it.start() }

        airPrintServer = AirPrintServer(
            context = this,
            repository = app.mediaRepository
        ).also { it.start() }

        mdnsResponder = MdnsResponder(this).also { it.start() }

        // Reinforce system screensaver registration shortly after boot in case vendor boot receiver overwrites it
        SystemScreensaverHelper.reinforceIfPreferred(this)
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { SystemScreensaverHelper.reinforceIfPreferred(this) }
        }, 12_000L)

        // Ensure scheduled screen-off & auto-wake alarms are always armed
        runCatching { com.guimi.photoframe.power.ScreenScheduleManager.rescheduleAll(this, app.settings.current) }

        val ip = NetworkUtils.getLocalIpv4Address()
        ArmsAnalytics.trackServiceStarted(
            hasWifiIp = ip.isNotBlank() && ip != "127.0.0.1",
            screensaverReinforced = SystemScreensaverHelper.isOurDreamSelected(this)
        )
        Log.i(TAG, "PhotoFrameService started: web=${NetworkUtils.getWebUrl()} mdns=${NetworkUtils.getMdnsWebUrl()}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        mdnsResponder?.stop()
        airPrintServer?.stop()
        httpServer?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "闺蜜机相册隔空传图服务",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持局域网传图网页、快捷指令与 AirPrint 隔空收图在线"
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("闺蜜机相册服务运行中")
            .setContentText("扫码传图 ${NetworkUtils.getWebUrl()} · AirPrint 在线")
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
