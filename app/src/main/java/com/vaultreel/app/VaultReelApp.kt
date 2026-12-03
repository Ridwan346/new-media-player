package com.vaultreel.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.vaultreel.app.data.security.VaultSessionManager
import com.vaultreel.app.media.VaultThumbnailFetcher
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class VaultReelApp : Application(), ImageLoaderFactory {

    @Inject
    lateinit var vaultThumbnailFetcherFactory: VaultThumbnailFetcher.Factory

    @Inject
    lateinit var vaultSessionManager: VaultSessionManager

    private var cachedImageLoader: ImageLoader? = null

    override fun onCreate() {
        super.onCreate()
        if (::vaultSessionManager.isInitialized) {
            vaultSessionManager.onSessionLockedCallback = {
                // Immediately purge any decrypted private thumbnails from RAM on lock
                cachedImageLoader?.memoryCache?.clear()
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val loader = ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
                add(vaultThumbnailFetcherFactory)
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_public_thumbs"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
        cachedImageLoader = loader
        return loader
    }
}
