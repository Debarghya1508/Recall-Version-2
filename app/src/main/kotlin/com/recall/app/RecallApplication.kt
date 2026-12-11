package com.recall.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.media.MediaIngestionCoordinator
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.SearchRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class RecallApplication :
    Application(),
    Configuration.Provider {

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
            .build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            ingestionCoordinator.recoverInterruptedJobs()
            ingestionCoordinator.enqueueStaleEmbeddingReindex()
            ingestionCoordinator.enqueueUnclassifiedBackfill()
            ingestionCoordinator.enqueueEntityBackfill()
            mediaAutoSyncManager.ensureAutoSyncScheduled()
            mediaAutoSyncManager.syncNow()
            searchRepository.warmupVectorIndex()
        }
    }
}
