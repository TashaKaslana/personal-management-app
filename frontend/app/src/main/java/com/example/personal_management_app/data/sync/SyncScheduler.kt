package com.example.personal_management_app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface SyncScheduler {
    /**
     * Enqueues a unique background sync job constrained to [NetworkType.CONNECTED]
     * with exponential backoff, so pending outbox tasks survive process death.
     */
    fun enqueueBackgroundSync()

    /** Cancels any pending background sync job (e.g. on logout). */
    fun cancelBackgroundSync()
}

object NoOpSyncScheduler : SyncScheduler {
    override fun enqueueBackgroundSync() = Unit
    override fun cancelBackgroundSync() = Unit
}

@Singleton
class WorkManagerSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) : SyncScheduler {

    override fun enqueueBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag(SYNC_WORK_TAG)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_SYNC_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    override fun cancelBackgroundSync() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_SYNC_WORK_NAME)
    }

    companion object {
        const val UNIQUE_SYNC_WORK_NAME = "personal_management_sync_work"
        const val SYNC_WORK_TAG = "sync_work"
    }
}
