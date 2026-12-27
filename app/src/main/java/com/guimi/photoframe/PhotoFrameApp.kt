package com.guimi.photoframe

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.guimi.photoframe.data.FrameSettings
import com.guimi.photoframe.data.MediaRepository
import com.guimi.photoframe.data.RemoteControlBus

class PhotoFrameApp : Application(), ImageLoaderFactory {

    lateinit var settings: FrameSettings
        private set
    lateinit var mediaRepository: MediaRepository
        private set
    lateinit var remoteControlBus: RemoteControlBus
        private set

    override fun onCreate() {
        super.onCreate()
        settings = FrameSettings(this)
        mediaRepository = MediaRepository(this)
        remoteControlBus = RemoteControlBus()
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
