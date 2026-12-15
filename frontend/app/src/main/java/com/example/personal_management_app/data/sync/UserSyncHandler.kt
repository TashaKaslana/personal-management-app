package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.entities.MediaUploadState
import com.example.personal_management_app.data.local.entities.UserEntity
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.media.MediaRef
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.UpdateAvatarRequest
import com.example.personal_management_app.data.remote.UpdateUserRequest
import com.example.personal_management_app.data.remote.UserDto
import com.example.personal_management_app.data.repositories.payload
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sync handler for [SyncDomain.USER] (priority = 40).
 * Pushes offline profile updates (name, username) and pulls the latest user profile from server.
 */
@Singleton
class UserSyncHandler @Inject constructor(
    private val db: AppDatabase,
    private val api: BackendApi
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.USER

    private val userDao = db.userDao()
    private val localMediaDao = db.localMediaDao()
    private val syncQueueDao = db.syncQueueDao()

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        if (task.operation != SyncOperation.UPDATE) {
            return SyncTaskResult.Success
        }

        val local = userDao.getUserById(task.entityId)?.takeIf { it.id == userId }
            ?: return SyncTaskResult.Success

        val response = api.user.updateUser(
            userId,
            UpdateUserRequest(
                name = local.name,
                username = local.username
            )
        )
        classifyHttpError(response)?.let { return it }

        var updatedDto = response.payload()

        val shouldSyncAvatar = (local.avatar == null || MediaRef.isMediaRef(local.avatar)) &&
            local.avatar != updatedDto.avatarUrl
        if (shouldSyncAvatar) {
            val mediaId = MediaRef.extractMediaId(local.avatar)
            if (mediaId != null) {
                val localMedia = localMediaDao.getById(mediaId)
                if (localMedia != null && localMedia.uploadState in setOf(
                        MediaUploadState.PENDING_UPLOAD,
                        MediaUploadState.UPLOADING
                    )
                ) {
                    return SyncTaskResult.RetryableError("Waiting for avatar media $mediaId upload to finish")
                }
                if (localMedia != null && localMedia.uploadState == MediaUploadState.FAILED) {
                    return SyncTaskResult.PermanentFailure("Avatar media $mediaId upload failed")
                }
            }
            val avatarResponse = api.user.updateUserAvatar(
                userId,
                UpdateAvatarRequest(avatarUrl = local.avatar)
            )
            classifyHttpError(avatarResponse)?.let { return it }
            updatedDto = avatarResponse.payload()
        }

        userDao.insertUser(updatedDto.toEntity(existing = local))
        return SyncTaskResult.Success
    }

    override suspend fun pull(userId: String) {
        val local = userDao.getUserById(userId)
        val dirtyQueueIds = syncQueueDao.getPendingEntityIds(userId, SyncDomain.USER)

        // Never overwrite unsynced local profile edits.
        if (local != null && (local.syncState != SyncState.SYNCED || userId in dirtyQueueIds)) {
            return
        }

        val remoteDto = api.user.getUserById(userId).payload()
        userDao.insertUser(remoteDto.toEntity(existing = local))
    }

    private fun UserDto.toEntity(existing: UserEntity?): UserEntity {
        val resolvedId = requireNotNull(id) { "UserDto missing id" }
        return UserEntity(
            id = resolvedId,
            email = email ?: existing?.email.orEmpty(),
            password = existing?.password.orEmpty(),
            name = name ?: existing?.name.orEmpty(),
            username = username ?: existing?.username.orEmpty(),
            avatar = avatarUrl,
            hasPassword = hasPassword,
            role = role?.name ?: existing?.role ?: "Student",
            createdAt = createdAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: existing?.createdAt
                ?: System.currentTimeMillis(),
            updatedAt = updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: System.currentTimeMillis(),
            deletedAt = deletedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            syncState = SyncState.SYNCED
        )
    }
}
