package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.entities.TagEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.CreateTagRequest
import com.example.personal_management_app.data.remote.TagDto
import com.example.personal_management_app.data.repositories.payload
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sync handler for [SyncDomain.TAG] (priority = 10).
 * Runs before [NoteSyncHandler] (priority = 20) so offline-created tags exist on the server
 * and have their server-assigned IDs in Room before notes referencing them are pushed.
 */
@Singleton
class TagSyncHandler @Inject constructor(
    private val db: AppDatabase,
    private val api: BackendApi
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.TAG

    private val tagDao = db.tagDao()
    private val syncQueueDao = db.syncQueueDao()

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        return when (task.operation) {
            SyncOperation.CREATE -> pushCreate(userId, task)
            SyncOperation.UPDATE -> pushUpdate(userId, task)
            SyncOperation.DELETE,
            SyncOperation.DELETE_FOREVER -> pushDelete(task)
            else -> SyncTaskResult.Success
        }
    }

    override suspend fun pull(userId: String) {
        val remote = api.tag.getTagsByUserId(userId).payload()
        val remoteById = linkedMapOf<String, TagDto>()
        remote.forEach { dto -> dto.id?.let { remoteById[it] = dto } }

        db.runInTransaction {
            val dirtyQueueIds = syncQueueDao.getPendingEntityIds(userId, SyncDomain.TAG).toSet()
            val localAll = tagDao.getTagsByUserId(userId)
            val localById = localAll.associateBy { it.id }

            for ((id, dto) in remoteById) {
                val local = localById[id]
                // Never overwrite any local tag that still has unsynced local changes.
                if (local != null && (local.syncState != SyncState.SYNCED || id in dirtyQueueIds)) {
                    continue
                }
                tagDao.insertTag(dto.toEntity(userId))
            }

            for (local in localAll) {
                if (local.syncState == SyncState.PENDING_CREATE) {
                    continue
                }
                if (local.syncState == SyncState.SYNCED &&
                    local.id !in dirtyQueueIds &&
                    local.id !in remoteById
                ) {
                    tagDao.deleteTagById(local.id)
                }
            }
        }
    }

    private suspend fun pushCreate(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = tagDao.getTagById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success

        // TODO(backend): Support optional client-generated UUID / Idempotency-Key on POST /tags
        // so retries never create duplicates and localId -> serverId remapping is unnecessary.
        val response = api.tag.createTag(CreateTagRequest(name = local.name, color = local.color))

        if (response.code() == 409) {
            // Tag with this name already exists on server (e.g. created on another device or retried).
            val existingResp = api.tag.getTagByName(local.name)
            if (existingResp.isSuccessful && existingResp.body()?.data != null) {
                val adopted = existingResp.payload()
                adoptServerTag(userId, local, adopted)
                return SyncTaskResult.Success
            }
            classifyHttpError(existingResp)?.let { return it }
            return SyncTaskResult.PermanentFailure("Nhãn '${local.name}' đã tồn tại trên máy chủ")
        }

        classifyHttpError(response)?.let { return it }

        val createdDto = response.payload()
        adoptServerTag(userId, local, createdDto)
        return SyncTaskResult.Success
    }

    private suspend fun pushUpdate(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = tagDao.getTagById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success

        val response = api.tag.updateTag(
            local.id,
            CreateTagRequest(name = local.name, color = local.color)
        )

        return when {
            response.isSuccessful && response.body()?.success != false -> {
                val synced = response.payload().toEntity(userId)
                tagDao.insertTag(synced)
                SyncTaskResult.Success
            }

            response.code() == 404 -> {
                // Tag was deleted remotely while edited offline -> recreate it cleanly.
                pushCreate(userId, task)
            }

            else -> classifyHttpError(response)
                ?: SyncTaskResult.PermanentFailure("Cập nhật nhãn thất bại (${response.code()})")
        }
    }

    private suspend fun pushDelete(task: SyncQueueEntity): SyncTaskResult {
        val response = api.tag.deleteTag(task.entityId)
        return when {
            response.isSuccessful || response.code() == 404 -> {
                tagDao.deleteTagById(task.entityId)
                SyncTaskResult.Success
            }

            else -> classifyHttpError(response)
                ?: SyncTaskResult.PermanentFailure("Xóa nhãn thất bại (${response.code()})")
        }
    }

    private fun adoptServerTag(userId: String, local: TagEntity, serverDto: TagDto) {
        val serverId = requireNotNull(serverDto.id) { "TagDto missing id" }
        val synced = serverDto.toEntity(userId)
        db.runInTransaction {
            if (serverId != local.id) {
                tagDao.deleteTagById(local.id)
                syncQueueDao.remapEntityId(
                    userId = userId,
                    domain = SyncDomain.TAG,
                    oldEntityId = local.id,
                    newEntityId = serverId
                )
            }
            tagDao.insertTag(synced)
        }
    }

    private fun TagDto.toEntity(uid: String) = TagEntity(
        id = requireNotNull(id) { "TagDto missing id" },
        userId = uid,
        name = requireNotNull(name) { "TagDto missing name" },
        color = color ?: DEFAULT_TAG_COLOR,
        syncState = SyncState.SYNCED
    )

    private companion object {
        const val DEFAULT_TAG_COLOR = "0xFF64B5F6"
    }
}
