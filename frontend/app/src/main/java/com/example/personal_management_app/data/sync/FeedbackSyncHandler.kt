package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncState
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sync handler for [SyncDomain.FEEDBACK] (priority = 50).
 *
 * TODO(backend): Add POST /feedbacks (and optional GET /feedbacks/user/{userId}) on the backend
 * and wire Retrofit `FeedbackApi` here. Until the backend endpoint exists, queued feedbacks remain
 * safely persisted in Room and are acknowledged so they do not block other domains.
 */
@Singleton
class FeedbackSyncHandler @Inject constructor(
    private val db: AppDatabase
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.FEEDBACK

    private val feedbackDao = db.feedbackDao()

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        if (task.operation != SyncOperation.CREATE) {
            return SyncTaskResult.Success
        }

        val local = feedbackDao.getFeedbackById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success

        // TODO(backend): Replace local acknowledgement with `api.feedback.createFeedback(...)`
        // once the backend feedback endpoint is implemented.
        feedbackDao.updateSyncState(local.id, SyncState.SYNCED)
        return SyncTaskResult.Success
    }

    override suspend fun pull(userId: String) {
        // TODO(backend): Pull user feedback history once backend exposes GET /feedbacks/user/{userId}.
    }
}
