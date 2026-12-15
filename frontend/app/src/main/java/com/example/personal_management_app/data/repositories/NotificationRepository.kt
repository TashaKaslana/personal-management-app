package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.NotificationEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.sync.NotificationSyncAction
import com.example.personal_management_app.data.sync.NotificationSyncPayload
import com.example.personal_management_app.data.sync.SyncEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationRepository @Inject constructor(
    private val db: AppDatabase,
    private val syncEngine: SyncEngine,
    private val sessionManager: SessionManager
) {
    private val notificationDao = db.notificationDao()
    private val noteDao = db.noteDao()
    private val syncQueueDao = db.syncQueueDao()
    private val json = Json { ignoreUnknownKeys = true }

    fun observeNotifications(userId: String?): Flow<List<NotificationEntity>> {
        if (userId.isNullOrBlank()) return flowOf(emptyList())
        return notificationDao.observeByUser(userId)
    }

    fun observeUnreadCount(userId: String?): Flow<Int> {
        if (userId.isNullOrBlank()) return flowOf(0)
        return notificationDao.observeUnreadCount(userId)
    }

    fun upsertFromPush(notification: NotificationEntity) {
        notificationDao.upsert(notification)
    }

    fun refresh() {
        if (sessionManager.sessionState.value == null) return
        syncEngine.triggerSync(setOf(SyncDomain.NOTIFICATION))
    }

    fun markAsRead(notificationId: String) {
        val userId = sessionManager.sessionState.value?.userId ?: return
        val now = System.currentTimeMillis()
        db.runInTransaction {
            notificationDao.markRead(notificationId, userId, now, SyncState.PENDING_UPDATE)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTIFICATION,
                entityId = notificationId,
                operation = SyncOperation.UPDATE,
                payloadJson = json.encodeToString(
                    NotificationSyncPayload(action = NotificationSyncAction.MARK_READ)
                ),
                now = now
            )
        }
        syncEngine.onTaskEnqueued(setOf(SyncDomain.NOTIFICATION))
    }

    fun markAllAsRead() {
        val userId = sessionManager.sessionState.value?.userId ?: return
        val now = System.currentTimeMillis()
        db.runInTransaction {
            notificationDao.markAllRead(userId, now, SyncState.PENDING_UPDATE)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTIFICATION,
                entityId = ENTITY_ALL,
                operation = SyncOperation.UPDATE,
                payloadJson = json.encodeToString(
                    NotificationSyncPayload(action = NotificationSyncAction.MARK_ALL_READ)
                ),
                now = now
            )
        }
        syncEngine.onTaskEnqueued(setOf(SyncDomain.NOTIFICATION))
    }

    fun deleteNotification(notificationId: String) {
        val userId = sessionManager.sessionState.value?.userId ?: return
        val now = System.currentTimeMillis()
        db.runInTransaction {
            notificationDao.deleteById(notificationId, userId)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTIFICATION,
                entityId = notificationId,
                operation = SyncOperation.DELETE,
                now = now
            )
        }
        syncEngine.onTaskEnqueued(setOf(SyncDomain.NOTIFICATION))
    }

    fun respondToInvite(notificationId: String, noteId: String, accept: Boolean) {
        val userId = sessionManager.sessionState.value?.userId ?: return
        val now = System.currentTimeMillis()
        val action = if (accept) NotificationSyncAction.ACCEPT_INVITE else NotificationSyncAction.DECLINE_INVITE
        val status = if (accept) "ACCEPTED" else "DECLINED"

        db.runInTransaction {
            notificationDao.updateActionStatus(notificationId, userId, status, now, SyncState.PENDING_UPDATE)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTIFICATION,
                entityId = notificationId,
                operation = SyncOperation.UPDATE,
                payloadJson = json.encodeToString(
                    NotificationSyncPayload(action = action, noteId = noteId)
                ),
                now = now
            )
        }

        // Pull NOTE right after NOTIFICATION push when accepting so the shared note appears immediately
        val domains = if (accept) setOf(SyncDomain.NOTIFICATION, SyncDomain.NOTE) else setOf(SyncDomain.NOTIFICATION)
        syncEngine.onTaskEnqueued(domains)
    }

    fun leaveSharedNote(noteId: String) {
        val userId = sessionManager.sessionState.value?.userId ?: return
        val now = System.currentTimeMillis()
        db.runInTransaction {
            noteDao.deleteNoteById(noteId)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTIFICATION,
                entityId = "leave:$noteId",
                operation = SyncOperation.UPDATE,
                payloadJson = json.encodeToString(
                    NotificationSyncPayload(action = NotificationSyncAction.LEAVE_NOTE, noteId = noteId)
                ),
                now = now
            )
        }
        syncEngine.onTaskEnqueued(setOf(SyncDomain.NOTIFICATION))
    }

    fun enqueueDeviceTokenRegistration(token: String, deviceId: String?, deviceName: String?) {
        val userId = sessionManager.sessionState.value?.userId ?: return
        val now = System.currentTimeMillis()
        db.runInTransaction {
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTIFICATION,
                entityId = ENTITY_FCM_TOKEN,
                operation = SyncOperation.UPDATE,
                payloadJson = json.encodeToString(
                    NotificationSyncPayload(
                        action = NotificationSyncAction.REGISTER_TOKEN,
                        token = token,
                        deviceId = deviceId,
                        deviceName = deviceName
                    )
                ),
                now = now
            )
        }
        syncEngine.onTaskEnqueued(setOf(SyncDomain.NOTIFICATION))
    }

    companion object {
        const val ENTITY_ALL = "__all_notifications__"
        const val ENTITY_FCM_TOKEN = "__fcm_device_token__"
    }
}
