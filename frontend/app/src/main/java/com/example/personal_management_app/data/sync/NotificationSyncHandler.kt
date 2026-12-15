package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.entities.NotificationEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.NotificationDto
import com.example.personal_management_app.data.remote.RegisterDeviceTokenRequest
import com.example.personal_management_app.data.repositories.payload
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first sync handler for [SyncDomain.NOTIFICATION] (priority = 15, before NOTE pull).
 * Flushes queued notification/consent actions (mark read, mark all read, delete, accept/decline
 * invite, leave shared note, register FCM token) and pulls the user's notification inbox.
 */
@Singleton
class NotificationSyncHandler @Inject constructor(
    private val db: AppDatabase,
    private val api: BackendApi
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.NOTIFICATION

    private val notificationDao = db.notificationDao()
    private val noteDao = db.noteDao()
    private val syncQueueDao = db.syncQueueDao()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        if (task.operation == SyncOperation.DELETE) {
            val response = api.notification.deleteNotification(task.entityId)
            if (response.code() == 404) {
                notificationDao.deleteById(task.entityId, userId)
                return SyncTaskResult.Success
            }
            classifyHttpError(response)?.let { return it }
            notificationDao.deleteById(task.entityId, userId)
            return SyncTaskResult.Success
        }

        val payload = task.payloadJson
            ?.let { runCatching { json.decodeFromString<NotificationSyncPayload>(it) }.getOrNull() }
            ?: return SyncTaskResult.Success

        return when (payload.action) {
            NotificationSyncAction.MARK_READ -> pushMarkRead(userId, task.entityId)
            NotificationSyncAction.MARK_ALL_READ -> pushMarkAllRead(userId)
            NotificationSyncAction.ACCEPT_INVITE -> pushInviteDecision(userId, task.entityId, payload.noteId, accept = true)
            NotificationSyncAction.DECLINE_INVITE -> pushInviteDecision(userId, task.entityId, payload.noteId, accept = false)
            NotificationSyncAction.LEAVE_NOTE -> pushLeaveNote(userId, payload.noteId)
            NotificationSyncAction.REGISTER_TOKEN -> pushRegisterToken(payload)
            else -> SyncTaskResult.Success
        }
    }

    private suspend fun pushMarkRead(userId: String, notificationId: String): SyncTaskResult {
        val response = api.notification.markAsRead(notificationId)
        if (response.code() == 404) {
            notificationDao.deleteById(notificationId, userId)
            return SyncTaskResult.Success
        }
        classifyHttpError(response)?.let { return it }
        notificationDao.markRead(notificationId, userId, System.currentTimeMillis(), SyncState.SYNCED)
        return SyncTaskResult.Success
    }

    private suspend fun pushMarkAllRead(userId: String): SyncTaskResult {
        val response = api.notification.markAllAsRead()
        classifyHttpError(response)?.let { return it }
        notificationDao.markAllRead(userId, System.currentTimeMillis(), SyncState.SYNCED)
        return SyncTaskResult.Success
    }

    private suspend fun pushInviteDecision(
        userId: String,
        notificationId: String,
        noteId: String?,
        accept: Boolean
    ): SyncTaskResult {
        if (noteId.isNullOrBlank()) return SyncTaskResult.Success

        val statusCode: Int
        val httpError: SyncTaskResult?
        if (accept) {
            val response = api.noteCollaborator.acceptInvitation(noteId)
            statusCode = response.code()
            httpError = classifyHttpError(response)
        } else {
            val response = api.noteCollaborator.declineInvitation(noteId)
            statusCode = response.code()
            httpError = classifyHttpError(response)
        }

        if (statusCode in setOf(403, 404, 409, 410)) {
            notificationDao.updateActionStatus(
                id = notificationId,
                userId = userId,
                actionStatus = "EXPIRED",
                now = System.currentTimeMillis(),
                syncState = SyncState.SYNCED
            )
            return SyncTaskResult.ResolvedWithEvents(
                listOf(
                    SyncEvent.NotificationActionExpired(
                        notificationId = notificationId,
                        message = "Lời mời không còn hiệu lực"
                    )
                )
            )
        }

        httpError?.let { return it }

        notificationDao.updateActionStatus(
            id = notificationId,
            userId = userId,
            actionStatus = if (accept) "ACCEPTED" else "DECLINED",
            now = System.currentTimeMillis(),
            syncState = SyncState.SYNCED
        )
        return SyncTaskResult.Success
    }

    private suspend fun pushLeaveNote(userId: String, noteId: String?): SyncTaskResult {
        if (noteId.isNullOrBlank()) return SyncTaskResult.Success
        val response = api.noteCollaborator.leaveNote(noteId)
        if (response.code() == 404) {
            noteDao.deleteNoteById(noteId)
            return SyncTaskResult.Success
        }
        classifyHttpError(response)?.let { return it }
        noteDao.deleteNoteById(noteId)
        return SyncTaskResult.Success
    }

    private suspend fun pushRegisterToken(payload: NotificationSyncPayload): SyncTaskResult {
        val token = payload.token?.takeIf { it.isNotBlank() } ?: return SyncTaskResult.Success
        val response = api.notification.registerDevice(
            RegisterDeviceTokenRequest(
                token = token,
                deviceId = payload.deviceId,
                platform = "ANDROID",
                deviceName = payload.deviceName
            )
        )
        classifyHttpError(response)?.let { return it }
        return SyncTaskResult.Success
    }

    override suspend fun pull(userId: String) {
        val remote = api.notification.getNotifications(page = 0, size = 50).payload()
        val remoteById = linkedMapOf<String, NotificationDto>()
        remote.forEach { dto -> remoteById[dto.id] = dto }

        db.runInTransaction {
            val dirtyIds = syncQueueDao.getPendingEntityIds(userId, SyncDomain.NOTIFICATION).toSet()
            val localAll = notificationDao.getByUser(userId)
            val localById = localAll.associateBy { it.id }

            for ((id, dto) in remoteById) {
                val local = localById[id]
                if (local != null && (local.syncState != SyncState.SYNCED || id in dirtyIds)) {
                    continue
                }
                notificationDao.upsert(dto.toEntity(userId, fallbackCreatedAt = local?.createdAt ?: System.currentTimeMillis()))
            }

            for (local in localAll) {
                if (local.syncState == SyncState.SYNCED &&
                    local.id !in dirtyIds &&
                    local.id !in remoteById
                ) {
                    notificationDao.deleteById(local.id, userId)
                }
            }
        }
    }

    private fun NotificationDto.toEntity(userId: String, fallbackCreatedAt: Long) = NotificationEntity(
        id = id,
        userId = recipientId ?: userId,
        actorId = actorId,
        type = type,
        category = category,
        title = title,
        body = body,
        referenceType = referenceType,
        referenceId = referenceId,
        payloadJson = payload?.toString() ?: "{}",
        actionStatus = actionStatus,
        isRead = read,
        readAt = parseTimestampMillis(readAt),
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
