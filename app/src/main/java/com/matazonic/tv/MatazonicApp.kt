package com.matazonic.tv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

/** Sets up the artwork cache, so covers load from the box instead of the server after the first time. */
class MatazonicApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        BookAuth.init(this)
        Rooms.init(this)
        // Paired phones are listed in Settings even while the phone remote is switched off.
        RemoteApi.init(this)
    }

    override fun newImageLoader(): ImageLoader {
        val mb = Profiles.artCacheMb(this)
        return ImageLoader.Builder(this)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.20).build() }
            .diskCache(
                if (mb <= 0) null else DiskCache.Builder()
                    .directory(cacheDir.resolve("artwork"))
                    .maxSizeBytes(mb * 1024L * 1024L)
                    .build()
            )
            // Keep artwork even if the server says not to cache it.
            .respectCacheHeaders(false)
            // Fetch many covers at once (the standard limit is 5 per server, which queues a full screen of art).
            .okHttpClient {
                okhttp3.OkHttpClient.Builder()
                    .addInterceptor(BookAuth)
                    .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
                    .connectionPool(okhttp3.ConnectionPool(16, 5, java.util.concurrent.TimeUnit.MINUTES))
                    .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            }
            .crossfade(200)
            .build()
    }
}
