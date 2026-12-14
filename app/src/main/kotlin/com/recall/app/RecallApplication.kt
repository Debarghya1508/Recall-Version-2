package com.recall.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.media.MediaIngestionCoordinator
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.SearchRepository
import dagger.hilt.android.HiltAndroidApp
import java.util.concurrent.Executors
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@HiltAndroidApp
class RecallApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var ingestionCoordinator: MediaIngestionCoordinator

    @Inject
    lateinit var mediaAutoSyncManager: MediaAutoSyncManager

    @Inject
    lateinit var searchRepository: SearchRepository

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    private val appScope by lazy { CoroutineScope(SupervisorJob() + ioDispatcher) }

    override val workManagerConfiguration: Configuration
        get() = Configuration
            .Builder()
            .setWorkerFactory(workerFactory)
            .setExecutor(Executors.newFixedThreadPool(2))
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context, percent = 0.20)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("recall_image_cache"))
                .maxSizeBytes(64L * 1024L * 1024L)
                .build()
        }
        .crossfade(true)
        .build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            // Fast binary vector warmup runs immediately off main so search is ready, while heavy
            // WorkManager recovery, backfill, and MediaStore sync sweeps yield past the first UI frame.
            searchRepository.warmupVectorIndex()
            delay(STARTUP_SWEEP_DELAY_MS)
            ingestionCoordinator.recoverInterruptedJobs()
            ingestionCoordinator.enqueueStaleEmbeddingReindex()
            ingestionCoordinator.enqueueUnclassifiedBackfill()
            ingestionCoordinator.enqueueEntityBackfill()
            mediaAutoSyncManager.ensureAutoSyncScheduled()
            mediaAutoSyncManager.syncNow()
        }
    }

    private companion object {
        const val STARTUP_SWEEP_DELAY_MS = 2_200L
    }
}
