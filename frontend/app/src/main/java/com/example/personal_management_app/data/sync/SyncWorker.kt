package com.example.personal_management_app.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.local.sync.SyncQueueDao
import com.example.personal_management_app.data.local.sync.SyncStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Background [CoroutineWorker] that flushes pending outbox tasks and pulls remote changes
 * via [SyncEngine.syncAll] whenever network connectivity is available.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncEngine: SyncEngine,
    private val sessionManager: SessionManager,
    private val syncQueueDao: SyncQueueDao
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val session = sessionManager.sessionState.value ?: return Result.success()

        val ok = syncEngine.syncAll()
        if (ok) return Result.success()

        val hasPending = syncQueueDao
            .getTasksByStatus(session.userId, SyncStatus.PENDING)
            .isNotEmpty()

        return when {
            !hasPending -> Result.success()
            runAttemptCount >= MAX_RETRY_ATTEMPTS -> Result.failure()
            else -> Result.retry()
        }
    }

    companion object {
        const val MAX_RETRY_ATTEMPTS = 5
    }
}
