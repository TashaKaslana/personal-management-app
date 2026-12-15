package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.FeedbackEntity
import com.example.personal_management_app.data.entities.FeedbackType
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.sync.SyncEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FeedbackRepository @Inject constructor(
    private val db: AppDatabase,
    private val syncEngine: SyncEngine,
    private val sessionManager: SessionManager
) {
    private val feedbackDao = db.feedbackDao()
    private val syncQueueDao = db.syncQueueDao()

    val currentUserId: String?
        get() = sessionManager.sessionState.value?.userId

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getFeedbacksFlow(): Flow<List<FeedbackEntity>> = sessionManager.sessionState.flatMapLatest { session ->
        val uid = session?.userId
        if (uid != null) {
            feedbackDao.getFeedbacksFlow(uid)
        } else {
            flowOf(emptyList())
        }
    }

    suspend fun submitFeedback(
        type: String,
        content: String,
        deviceInfo: String?
    ): Boolean {
        val authenticatedUid = currentUserId
        val uid = authenticatedUid ?: "anonymous"
        val now = System.currentTimeMillis()
        val feedback = FeedbackEntity(
            userId = uid,
            feedbackType = FeedbackType.fromRaw(type).name,
            content = content,
            deviceInfo = deviceInfo,
            createdAt = now,
            syncState = SyncState.PENDING_CREATE
        )

        db.runInTransaction {
            feedbackDao.insertFeedback(feedback)
            if (authenticatedUid != null) {
                SyncQueueCoalescer.enqueue(
                    dao = syncQueueDao,
                    userId = authenticatedUid,
                    domain = SyncDomain.FEEDBACK,
                    entityId = feedback.id,
                    operation = SyncOperation.CREATE,
                    now = now
                )
            }
        }

        if (authenticatedUid != null) {
            syncEngine.onTaskEnqueued(setOf(SyncDomain.FEEDBACK))
        }
        return true
    }
}
