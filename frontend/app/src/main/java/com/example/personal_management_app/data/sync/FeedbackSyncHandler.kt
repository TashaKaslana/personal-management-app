package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.entities.FeedbackEntity
import com.example.personal_management_app.data.entities.FeedbackType
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.CreateFeedbackRequest
import com.example.personal_management_app.data.remote.FeedbackDto
import com.example.personal_management_app.data.repositories.payload
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sync handler for [SyncDomain.FEEDBACK] (priority = 50).
 * Pushes locally queued feedbacks to POST /feedbacks (idempotent via client-generated UUID)
 * and pulls the user's feedback history from GET /feedbacks/user/{userId}.
 */
@Singleton
class FeedbackSyncHandler @Inject constructor(
    private val db: AppDatabase,
    private val api: BackendApi
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.FEEDBACK

    private val feedbackDao = db.feedbackDao()
    private val syncQueueDao = db.syncQueueDao()

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        if (task.operation != SyncOperation.CREATE) {
            return SyncTaskResult.Success
        }

        val local = feedbackDao.getFeedbackById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success

        val normalizedType = FeedbackType.fromRaw(local.feedbackType).name
        val response = api.feedback.createFeedback(
            CreateFeedbackRequest(
                id = local.id,
                feedbackType = normalizedType,
                content = local.content,
                deviceInfo = local.deviceInfo
            )
        )

        classifyHttpError(response)?.let { return it }

        val createdDto = response.payload()
        val synced = createdDto.toEntity(userId = userId, fallbackCreatedAt = local.createdAt)
        db.runInTransaction {
            if (synced.id != local.id) {
                feedbackDao.deleteFeedbackById(local.id)
            }
            feedbackDao.insertFeedback(synced)
        }
        return SyncTaskResult.Success
    }

    override suspend fun pull(userId: String) {
        val remote = api.feedback.getFeedbacksByUserId(userId).payload()
        val remoteById = linkedMapOf<String, FeedbackDto>()
        remote.forEach { dto -> dto.id?.let { remoteById[it] = dto } }

        db.runInTransaction {
            val dirtyQueueIds = syncQueueDao.getPendingEntityIds(userId, SyncDomain.FEEDBACK).toSet()
            val localAll = feedbackDao.getFeedbacks(userId)
            val localById = localAll.associateBy { it.id }

            for ((id, dto) in remoteById) {
                val local = localById[id]
                if (local != null && (local.syncState != SyncState.SYNCED || id in dirtyQueueIds)) {
                    continue
                }
                feedbackDao.insertFeedback(
                    dto.toEntity(
                        userId = userId,
                        fallbackCreatedAt = local?.createdAt ?: System.currentTimeMillis()
                    )
                )
            }

            for (local in localAll) {
                if (local.syncState == SyncState.PENDING_CREATE) {
                    continue
                }
                if (local.syncState == SyncState.SYNCED &&
                    local.id !in dirtyQueueIds &&
                    local.id !in remoteById
                ) {
                    feedbackDao.deleteFeedbackById(local.id)
                }
            }
        }
    }

    private fun FeedbackDto.toEntity(userId: String, fallbackCreatedAt: Long) = FeedbackEntity(
        id = requireNotNull(id) { "FeedbackDto missing id" },
        userId = this.userId ?: userId,
        feedbackType = FeedbackType.fromRaw(feedbackType).name,
        content = content.orEmpty(),
        deviceInfo = deviceInfo,
        createdAt = parseTimestampMillis(createdAt) ?: fallbackCreatedAt,
        syncState = SyncState.SYNCED
    )

    private fun parseTimestampMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(raw).toEpochMilli() }
            .getOrNull()
    }
}
