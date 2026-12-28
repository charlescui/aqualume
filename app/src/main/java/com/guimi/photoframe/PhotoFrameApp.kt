package com.guimi.photoframe

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.guimi.photoframe.ai.BailianAigcService
import com.guimi.photoframe.ai.BailianSettings
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.data.FrameSettings
import com.guimi.photoframe.data.MediaRepository
import com.guimi.photoframe.data.MediaType
import com.guimi.photoframe.data.RemoteControlBus
import com.guimi.photoframe.util.SystemScreensaverHelper

class PhotoFrameApp : Application(), ImageLoaderFactory {

    lateinit var settings: FrameSettings
        private set
    lateinit var mediaRepository: MediaRepository
        private set
    lateinit var remoteControlBus: RemoteControlBus
        private set
    lateinit var bailianSettings: BailianSettings
        private set
    lateinit var aigcService: BailianAigcService
        private set

    override fun onCreate() {
        super.onCreate()
        settings = FrameSettings(this)
        mediaRepository = MediaRepository(this)
        remoteControlBus = RemoteControlBus()
        bailianSettings = BailianSettings(this)
        aigcService = BailianAigcService(this, bailianSettings, mediaRepository)

        val items = mediaRepository.items.value
        ArmsAnalytics.init(
            context = this,
            photoCount = items.count { it.mediaType == MediaType.PHOTO },
            videoCount = items.count { it.mediaType == MediaType.VIDEO },
            aiArtCount = items.count { it.isAiGenerated },
            displayMode = settings.current.displayMode.name,
            isScreensaverDefault = SystemScreensaverHelper.isOurDreamSelected(this),
            screensaverTimeoutMin = SystemScreensaverHelper.getIdleTimeoutMinutes(this),
            bailianConfigured = bailianSettings.current.isConfigured
        )
    }

    fun syncAnalyticsProfile() {
        val items = mediaRepository.items.value
        ArmsAnalytics.refreshUserProfile(
            photoCount = items.count { it.mediaType == MediaType.PHOTO },
            videoCount = items.count { it.mediaType == MediaType.VIDEO },
            aiArtCount = items.count { it.isAiGenerated },
            displayMode = settings.current.displayMode.name,
            isScreensaverDefault = SystemScreensaverHelper.isOurDreamSelected(this),
            screensaverTimeoutMin = SystemScreensaverHelper.getIdleTimeoutMinutes(this),
            bailianConfigured = bailianSettings.current.isConfigured
        )
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}
