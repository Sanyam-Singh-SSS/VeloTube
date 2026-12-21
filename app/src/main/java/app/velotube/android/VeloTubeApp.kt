package app.velotube.android

import android.app.Application
import android.util.Log
import app.velotube.android.data.PreferencesStore
import app.velotube.android.data.YouTubeRepository
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import io.reactivex.plugins.RxJavaPlugins

class VeloTubeApp : Application(), ImageLoaderFactory {

    lateinit var preferencesStore: PreferencesStore
        private set

    lateinit var repository: YouTubeRepository
        private set

    override fun onCreate() {
        super.onCreate()

        // Prevent undeliverable RxJava2 errors from crashing the app
        RxJavaPlugins.setErrorHandler { err ->
            Log.w("VeloTubeRx", "Suppressed Rx error: ${err.message}")
        }

        // Initialize SmartTube MediaServiceCore global preferences context
        runCatching {
            GlobalPreferences.instance(this)
            GlobalPreferences.sInstance?.setPreferredDnsType(GlobalPreferences.DNS_TYPE_IPV4)
        }.onFailure {
            Log.w("VeloTubeApp", "GlobalPreferences init warning: ${it.message}")
        }

        preferencesStore = PreferencesStore(this)
        repository = YouTubeRepository(preferencesStore)

        // Warm up SmartTube visitorData & sign-in service on a background thread for fast guest feeds
        Thread {
            runCatching {
                com.liskovsoft.youtubeapi.service.YouTubeServiceManager.instance().warmUpCacheIfNeeded()
            }.onFailure {
                Log.w("VeloTubeApp", "WarmUp warning: ${it.message}")
            }
        }.start()
    }

    override fun newImageLoader(): ImageLoader {
        // Low-end phone friendly caching: bounded RAM & disk cache, RGB_565 allowed automatically
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(96L * 1024L * 1024L)
                    .build()
            }
            .crossfade(180)
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .build()
    }
}
