package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.crdt.CrdtFeatureFlags
import com.example.personal_management_app.data.crdt.NoteCrdtDocument
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.entities.ReminderRepeat
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.realtime.LiveNoteConflictEngine
import com.example.personal_management_app.data.realtime.NoteSnapshot
import com.example.personal_management_app.data.realtime.ThreeWayMergeResult
import com.example.personal_management_app.data.remote.ApiResponse
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.CreateNoteRequest
import com.example.personal_management_app.data.remote.NoteCrdtSyncRequest
import com.example.personal_management_app.data.remote.NoteDto
import com.example.personal_management_app.data.remote.NoteTextStyleDto
import com.example.personal_management_app.data.remote.SetArchiveStatusRequest
import com.example.personal_management_app.data.remote.SetNoteTagsRequest
import com.example.personal_management_app.data.remote.SetPinStatusRequest
import com.example.personal_management_app.data.remote.SetReminderRequest
import com.example.personal_management_app.data.remote.UpdateNoteRequest
import com.example.personal_management_app.data.repositories.checkSuccess
import com.example.personal_management_app.data.repositories.payload
import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.loadTitleSpans
import com.example.personal_management_app.ui.components.note.saveNoteContent
import com.example.personal_management_app.ui.screen.reminder.ReminderScheduler
import kotlinx.serialization.json.Json
import retrofit2.Response
import java.time.Instant
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoteSyncHandler @Inject constructor(
    private val db: AppDatabase,
    private val api: BackendApi,
    private val scheduler: ReminderScheduler
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.NOTE

    private val noteDao = db.noteDao()
    private val tagDao = db.tagDao()
    private val syncQueueDao = db.syncQueueDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        return when (task.operation) {
            SyncOperation.CREATE -> pushCreate(userId, task)
            SyncOperation.UPDATE -> pushUpdate(userId, task)
            SyncOperation.PIN -> pushPin(userId, task)
            SyncOperation.ARCHIVE -> pushArchive(userId, task)
            SyncOperation.REMINDER -> pushReminder(userId, task)
            SyncOperation.DELETE -> pushDelete(userId, task)
            SyncOperation.RESTORE -> pushRestore(userId, task)
            SyncOperation.DELETE_FOREVER -> pushDeleteForever(task)
            SyncOperation.EMPTY_TRASH -> pushEmptyTrash()
        }
    }

    override suspend fun pull(userId: String) {
        // Full pull of active + trashed notes so remote deletions can be reconciled cleanly.
        // NoteApi.getAllNotes(updatedAfter) & getTrashItems(updatedAfter) are wired and ready
        // once tombstone IDs are added for incremental delta sync.
        val activeRemote = api.note.getAllNotes().payload()
        val trashRemote = api.note.getTrashItems().payload()

        val remoteById = linkedMapOf<String, NoteDto>()
        activeRemote.forEach { dto -> dto.id?.let { remoteById[it] = dto } }
        trashRemote.forEach { dto -> dto.id?.let { remoteById[it] = dto } }

        val removedNotes = mutableListOf<NoteEntity>()
        val upsertedNotes = mutableListOf<NoteEntity>()

        db.runInTransaction {
            val dirtyQueueIds = syncQueueDao.getPendingEntityIds(userId, SyncDomain.NOTE).toSet()
            val localAll = noteDao.getAllRaw(userId)
            val localById = localAll.associateBy { it.id }

            for ((id, dto) in remoteById) {
                val local = localById[id]
                // Never overwrite any local note that still has unsynced local changes.
                if (local != null && (local.syncState != SyncState.SYNCED || id in dirtyQueueIds)) {
                    continue
                }
                val preservedCrdtState = if (local != null && local.serverVersion == dto.version) {
                    local.crdtState
                } else {
                    null
                }
                val synced = dto.toEntity(
                    uid = userId,
                    isConflictCopy = local?.isConflictCopy ?: false,
                    crdtState = preservedCrdtState
                )
                noteDao.insertNote(synced)
                upsertedNotes.add(synced)
            }

            for (local in localAll) {
                if (local.syncState == SyncState.PENDING_CREATE) {
                    continue
                }
                if (local.syncState == SyncState.SYNCED &&
                    local.id !in dirtyQueueIds &&
                    local.id !in remoteById
                ) {
                    noteDao.deleteNoteById(local.id)
                    removedNotes.add(local)
                }
            }
        }

        removedNotes.forEach { scheduler.cancel(it.id) }
        scheduler.sync(upsertedNotes)
    }

    private suspend fun pushCreate(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = noteDao.getNoteById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success

        val body = CreateNoteRequest(
            id = local.id,
            title = local.title,
            content = local.content,
            titleStyle = local.titleStyle.toDto(),
            contentStyle = local.contentStyle.toDto(),
            backgroundColor = local.backgroundColor,
            pinned = local.isPinned,
            reminderAt = local.reminder?.atMillis?.let { Instant.ofEpochMilli(it).toString() },
            reminderRepeat = local.reminder?.repeat?.name?.uppercase(),
            tagIds = resolveTagIds(userId, local)
        )

        val response = api.note.createNote(body, idempotencyKey = local.id)
        classifyError(response)?.let { return it }

        var createdDto = response.payload()
        val createdId = requireNotNull(createdDto.id) { "Server returned note without id" }

        if (local.archivedAt != null) {
            val archiveResp = api.note.setNoteArchived(
                createdId,
                SetArchiveStatusRequest(archived = true, version = createdDto.version)
            )
            if (archiveResp.isSuccessful && archiveResp.body()?.data != null) {
                createdDto = archiveResp.payload()
            }
        }

        val syncedEntity = createdDto.toEntity(
            uid = userId,
            isConflictCopy = local.isConflictCopy
        )

        db.runInTransaction {
            if (createdId != local.id) {
                noteDao.deleteNoteById(local.id)
                syncQueueDao.remapEntityId(
                    userId = userId,
                    domain = SyncDomain.NOTE,
                    oldEntityId = local.id,
                    newEntityId = createdId
                )
            }
            noteDao.insertNote(syncedEntity)
        }

        if (createdId != local.id) {
            scheduler.cancel(local.id)
        }
        scheduler.apply(syncedEntity)
        return SyncTaskResult.Success
    }

    private suspend fun pushUpdate(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = noteDao.getNoteById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success

        if (local.serverVersion == null) {
            return pushCreate(userId, task)
        }

        if (CrdtFeatureFlags.useCrdtCollab) {
            return pushCrdtUpdate(userId, local)
        }

        val versionToSend = local.serverVersion
        val response = sendUpdateRequest(userId, local, versionToSend)

        return when {
            response.isSuccessful -> {
                val synced = response.payload().toEntity(userId, isConflictCopy = false)
                noteDao.insertNote(synced)
                scheduler.apply(synced)
                SyncTaskResult.Success
            }

            response.code() == 409 -> handleVersionConflict(userId, task, local)
            response.code() == 404 -> rescueNoteAsCopy(
                userId = userId,
                local = local,
                eventFactory = { originalId, copyId, title ->
                    SyncEvent.NoteRestoredAsCopy(originalId, copyId, title)
                }
            )
            response.code() == 403 -> rescueNoteAsCopy(
                userId = userId,
                local = local,
                eventFactory = { originalId, copyId, title ->
                    SyncEvent.NoteAccessRevokedCopyCreated(originalId, copyId, title)
                }
            )

            else -> classifyError(response) ?: SyncTaskResult.PermanentFailure("Update failed (${response.code()})")
        }
    }

    /**
     * Phase D CRDT sync path: pushes binary Automerge state/changes to `POST /notes/{id}/crdt/sync`.
     * Content conflicts are merged losslessly on the server (no 409 Conflict Copies);
     * only 403 (access revoked) and 404 (deleted remotely) rescue local edits into a personal copy.
     */
    private suspend fun pushCrdtUpdate(userId: String, local: NoteEntity): SyncTaskResult {
        val localCrdtBytes = ensureLocalCrdtBytes(local)
        val request = NoteCrdtSyncRequest(
            changesBase64 = Base64.getEncoder().encodeToString(localCrdtBytes)
        )
        val response = api.note.syncNoteCrdt(local.id, request)

        return when {
            response.isSuccessful -> {
                val syncRes = response.payload()
                val synced = mergeServerCrdtResponse(local, localCrdtBytes, syncRes.version, syncRes.serverDeltaBase64, syncRes.title, syncRes.content)
                noteDao.insertNote(synced)
                scheduler.apply(synced)
                // Keep per-user tags synchronized alongside CRDT content updates (Option B)
                runCatching {
                    api.note.setNoteTags(local.id, SetNoteTagsRequest(resolveTagIds(userId, local)))
                }
                SyncTaskResult.Success
            }

            response.code() == 404 -> rescueNoteAsCopy(
                userId = userId,
                local = local,
                eventFactory = { originalId, copyId, title ->
                    SyncEvent.NoteRestoredAsCopy(originalId, copyId, title)
                }
            )

            response.code() == 403 -> rescueNoteAsCopy(
                userId = userId,
                local = local,
                eventFactory = { originalId, copyId, title ->
                    SyncEvent.NoteAccessRevokedCopyCreated(originalId, copyId, title)
                }
            )

            else -> classifyError(response) ?: SyncTaskResult.PermanentFailure("CRDT sync failed (${response.code()})")
        }
    }

    private fun ensureLocalCrdtBytes(local: NoteEntity): ByteArray {
        val existing = local.crdtState
        if (existing != null && existing.isNotEmpty()) {
            return existing
        }
        val contentDoc = NoteContentDocument(
            version = 2,
            titleSpans = loadTitleSpans(local.content),
            blocks = loadNoteContent(local.content)
        )
        return NoteCrdtDocument.fromContentDocument(
            title = local.title,
            contentDocument = contentDoc,
            titleStyle = local.titleStyle,
            contentStyle = local.contentStyle,
            backgroundColor = local.backgroundColor
        ).use { it.save() }
    }

    internal fun mergeServerCrdtResponse(
        local: NoteEntity,
        localCrdtBytes: ByteArray,
        serverVersion: Long,
        serverDeltaBase64: String?,
        fallbackTitle: String?,
        fallbackContent: String?
    ): NoteEntity {
        val serverBytes = serverDeltaBase64
            ?.takeIf { it.isNotBlank() }
            ?.let { encoded -> runCatching { Base64.getDecoder().decode(encoded.trim()) }.getOrNull() }

        if (serverBytes != null && serverBytes.isNotEmpty()) {
            return NoteCrdtDocument.load(localCrdtBytes).use { doc ->
                val projection = doc.applyRemoteDelta(serverBytes)
                val mergedBytes = doc.save()
                val projectedContent = saveNoteContent(projection.blocks, projection.titleSpans)
                local.copy(
                    title = projection.title,
                    titleStyle = projection.titleStyle,
                    content = projectedContent,
                    contentStyle = projection.contentStyle,
                    backgroundColor = projection.backgroundColor,
                    serverVersion = serverVersion,
                    syncState = SyncState.SYNCED,
                    updatedAtLocal = System.currentTimeMillis(),
                    isConflictCopy = false,
                    crdtState = mergedBytes
                )
            }
        }

        return local.copy(
            title = fallbackTitle ?: local.title,
            content = fallbackContent ?: local.content,
            serverVersion = serverVersion,
            syncState = SyncState.SYNCED,
            updatedAtLocal = System.currentTimeMillis(),
            isConflictCopy = false,
            crdtState = localCrdtBytes
        )
    }

    private suspend fun handleVersionConflict(
        userId: String,
        task: SyncQueueEntity,
        local: NoteEntity
    ): SyncTaskResult {
        val remoteResp = api.note.getNoteById(local.id)
        if (remoteResp.code() == 404) {
            return rescueNoteAsCopy(userId, local) { originalId, copyId, title ->
                SyncEvent.NoteRestoredAsCopy(originalId, copyId, title)
            }
        }
        if (remoteResp.code() == 403) {
            return rescueNoteAsCopy(userId, local) { originalId, copyId, title ->
                SyncEvent.NoteAccessRevokedCopyCreated(originalId, copyId, title)
            }
        }
        classifyError(remoteResp)?.let { return it }

        val remote = remoteResp.payload().toEntity(userId, isConflictCopy = false)

        // Case 3: Identical content (e.g. another device/collaborator only toggled pin/archive/reminder)
        // Rebase serverVersion and retry PUT once without creating a conflict copy.
        if (NoteConflictResolver.hasSameContent(local, remote) && remote.serverVersion != null) {
            val rebasedLocal = local.copy(serverVersion = remote.serverVersion)
            val retryResp = sendUpdateRequest(userId, rebasedLocal, remote.serverVersion)
            if (retryResp.isSuccessful) {
                val synced = retryResp.payload().toEntity(userId, isConflictCopy = false)
                noteDao.insertNote(synced)
                scheduler.apply(synced)
                return SyncTaskResult.Success
            }
            if (retryResp.code() != 409) {
                classifyError(retryResp)?.let { return it }
            }
        }

        // Case 3b: Non-overlapping block-level edits -> 3-way block merge and retry PUT once
        val basePayload = task.payloadJson?.let {
            runCatching { json.decodeFromString<BaseNoteSnapshotPayload>(it) }.getOrNull()
        }
        if (basePayload != null && remote.serverVersion != null) {
            val baseSnap = NoteSnapshot(
                title = basePayload.title,
                contentJson = basePayload.content,
                backgroundColor = basePayload.backgroundColor,
                version = task.baseVersion ?: local.serverVersion ?: 0L
            )
            val localSnap = NoteSnapshot(
                title = local.title,
                contentJson = local.content,
                backgroundColor = local.backgroundColor,
                version = local.serverVersion ?: 0L
            )
            val remoteSnap = NoteSnapshot(
                title = remote.title,
                contentJson = remote.content,
                backgroundColor = remote.backgroundColor,
                version = remote.serverVersion
            )
            val mergeResult = LiveNoteConflictEngine.threeWayMerge(baseSnap, localSnap, remoteSnap)
            if (mergeResult is ThreeWayMergeResult.CleanMerge) {
                val mergedEntity = local.copy(
                    title = mergeResult.merged.title,
                    content = mergeResult.merged.contentJson,
                    backgroundColor = mergeResult.merged.backgroundColor,
                    serverVersion = remote.serverVersion
                )
                val retryResp = sendUpdateRequest(userId, mergedEntity, remote.serverVersion)
                if (retryResp.isSuccessful) {
                    val synced = retryResp.payload().toEntity(userId, isConflictCopy = false)
                    noteDao.insertNote(synced)
                    scheduler.apply(synced)
                    return SyncTaskResult.Success
                }
                if (retryResp.code() != 409) {
                    classifyError(retryResp)?.let { return it }
                }
            }
        }

        // Case 4: Conflicting content — preserve server version on original ID + save local edits as Conflict Copy.
        val conflictCopy = NoteConflictResolver.buildConflictCopy(local, userId)
        db.runInTransaction {
            noteDao.insertNote(remote)
            noteDao.insertNote(conflictCopy)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTE,
                entityId = conflictCopy.id,
                operation = SyncOperation.CREATE,
                baseVersion = null
            )
        }
        scheduler.apply(remote)
        scheduler.apply(conflictCopy)

        return SyncTaskResult.ResolvedWithEvents(
            listOf(
                SyncEvent.NoteConflictCopyCreated(
                    originalId = local.id,
                    copyId = conflictCopy.id,
                    title = conflictCopy.title
                )
            )
        )
    }

    private fun rescueNoteAsCopy(
        userId: String,
        local: NoteEntity,
        eventFactory: (originalId: String, copyId: String, title: String) -> SyncEvent
    ): SyncTaskResult {
        val copy = NoteConflictResolver.buildRescuedCopy(local, userId)
        db.runInTransaction {
            noteDao.deleteNoteById(local.id)
            syncQueueDao.deleteForEntity(userId, SyncDomain.NOTE, local.id)
            noteDao.insertNote(copy)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.NOTE,
                entityId = copy.id,
                operation = SyncOperation.CREATE,
                baseVersion = null
            )
        }
        scheduler.cancel(local.id)
        scheduler.apply(copy)

        return SyncTaskResult.ResolvedWithEvents(
            listOf(eventFactory(local.id, copy.id, copy.title))
        )
    }

    private suspend fun pushPin(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = noteDao.getNoteById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success
        val pinned = task.payloadJson
            ?.let { runCatching { json.decodeFromString<PinPayload>(it).pinned }.getOrNull() }
            ?: local.isPinned

        val response = api.note.setNotePinned(
            task.entityId,
            SetPinStatusRequest(pinned = pinned, version = local.serverVersion)
        )
        return handleLifecycleResponse(userId, task, local, response) { latestVersion ->
            api.note.setNotePinned(
                task.entityId,
                SetPinStatusRequest(pinned = pinned, version = latestVersion)
            )
        }
    }

    private suspend fun pushArchive(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = noteDao.getNoteById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success
        val archived = task.payloadJson
            ?.let { runCatching { json.decodeFromString<ArchivePayload>(it).archived }.getOrNull() }
            ?: (local.archivedAt != null)

        val response = api.note.setNoteArchived(
            task.entityId,
            SetArchiveStatusRequest(archived = archived, version = local.serverVersion)
        )
        return handleLifecycleResponse(userId, task, local, response) { latestVersion ->
            api.note.setNoteArchived(
                task.entityId,
                SetArchiveStatusRequest(archived = archived, version = latestVersion)
            )
        }
    }

    private suspend fun pushReminder(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val local = noteDao.getNoteById(task.entityId)?.takeIf { it.userId == userId }
            ?: return SyncTaskResult.Success
        val reminder = task.payloadJson
            ?.let { runCatching { json.decodeFromString<ReminderPayload>(it).reminder }.getOrNull() }
            ?: local.reminder

        val response = sendReminderRequest(task.entityId, reminder, local.serverVersion)
        return handleLifecycleResponse(userId, task, local, response) { latestVersion ->
            sendReminderRequest(task.entityId, reminder, latestVersion)
        }
    }

    private suspend fun sendReminderRequest(
        noteId: String,
        reminder: NoteReminder?,
        version: Long?
    ): Response<ApiResponse<NoteDto>> {
        return if (reminder == null) {
            api.noteReminder.clearNoteReminder(noteId, version = version)
        } else {
            api.noteReminder.setNoteReminder(
                noteId,
                SetReminderRequest(
                    at = Instant.ofEpochMilli(reminder.atMillis).toString(),
                    repeat = reminder.repeat.name.uppercase(),
                    version = version
                )
            )
        }
    }

    private suspend fun handleLifecycleResponse(
        userId: String,
        task: SyncQueueEntity,
        local: NoteEntity,
        initialResponse: Response<ApiResponse<NoteDto>>,
        retryWithVersion: suspend (Long?) -> Response<ApiResponse<NoteDto>>
    ): SyncTaskResult {
        var response = initialResponse

        // Backend enforces optimistic locking on pin/archive/reminder when version is supplied.
        // On 409 Conflict, fetch latest remote version and retry the metadata mutation once.
        if (response.code() == 409) {
            val remoteResp = api.note.getNoteById(local.id)
            if (remoteResp.isSuccessful) {
                val latestVersion = remoteResp.payload().version
                response = retryWithVersion(latestVersion)
            } else if (remoteResp.code() == 403 || remoteResp.code() == 404) {
                response = remoteResp
            } else {
                classifyError(remoteResp)?.let { return it }
            }
        }

        return when {
            response.isSuccessful -> {
                val dto = response.payload()
                val hasMoreTasks = syncQueueDao
                    .getPendingForEntity(userId, SyncDomain.NOTE, task.entityId)
                    .any { it.id != task.id }
                if (hasMoreTasks) {
                    noteDao.updateSyncMetadata(
                        noteId = local.id,
                        syncState = local.syncState,
                        serverVersion = dto.version ?: local.serverVersion
                    )
                } else {
                    val synced = dto.toEntity(userId, isConflictCopy = local.isConflictCopy)
                    noteDao.insertNote(synced)
                    scheduler.apply(synced)
                }
                SyncTaskResult.Success
            }

            response.code() == 403 -> rescueNoteAsCopy(userId, local) { originalId, copyId, title ->
                SyncEvent.NoteAccessRevokedCopyCreated(originalId, copyId, title)
            }

            response.code() == 404 -> {
                noteDao.deleteNoteById(local.id)
                scheduler.cancel(local.id)
                SyncTaskResult.Success
            }

            else -> classifyError(response) ?: SyncTaskResult.PermanentFailure("Sync failed (${response.code()})")
        }
    }

    private suspend fun pushDelete(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val response = api.note.deleteNote(task.entityId)
        return when {
            response.isSuccessful || response.code() == 404 -> {
                val local = noteDao.getNoteById(task.entityId)?.takeIf { it.userId == userId }
                if (local != null) {
                    noteDao.updateSyncMetadata(
                        noteId = local.id,
                        syncState = SyncState.SYNCED,
                        serverVersion = local.serverVersion
                    )
                }
                scheduler.cancel(task.entityId)
                SyncTaskResult.Success
            }

            response.code() == 403 -> {
                noteDao.deleteNoteById(task.entityId)
                scheduler.cancel(task.entityId)
                SyncTaskResult.Success
            }

            else -> classifyError(response) ?: SyncTaskResult.PermanentFailure("Delete failed (${response.code()})")
        }
    }

    private suspend fun pushRestore(userId: String, task: SyncQueueEntity): SyncTaskResult {
        val response = api.note.restoreNote(task.entityId)
        return when {
            response.isSuccessful -> {
                val synced = response.payload().toEntity(userId, isConflictCopy = false)
                noteDao.insertNote(synced)
                scheduler.apply(synced)
                SyncTaskResult.Success
            }

            response.code() in setOf(403, 404) -> {
                noteDao.deleteNoteById(task.entityId)
                scheduler.cancel(task.entityId)
                SyncTaskResult.Success
            }

            else -> classifyError(response) ?: SyncTaskResult.PermanentFailure("Restore failed (${response.code()})")
        }
    }

    private suspend fun pushDeleteForever(task: SyncQueueEntity): SyncTaskResult {
        val response = api.note.deleteNotePermanently(task.entityId)
        return when {
            response.isSuccessful || response.code() in setOf(403, 404) -> {
                noteDao.deleteNoteById(task.entityId)
                scheduler.cancel(task.entityId)
                SyncTaskResult.Success
            }

            else -> classifyError(response)
                ?: SyncTaskResult.PermanentFailure("Permanent delete failed (${response.code()})")
        }
    }

    private suspend fun pushEmptyTrash(): SyncTaskResult {
        val response = api.note.emptyTrash()
        classifyError(response)?.let { return it }
        response.checkSuccess()
        return SyncTaskResult.Success
    }

    private suspend fun sendUpdateRequest(
        userId: String,
        note: NoteEntity,
        version: Long
    ): Response<ApiResponse<NoteDto>> {
        val body = UpdateNoteRequest(
            title = note.title,
            content = note.content,
            titleStyle = note.titleStyle.toDto(),
            contentStyle = note.contentStyle.toDto(),
            backgroundColor = note.backgroundColor,
            pinned = note.isPinned,
            reminderAt = note.reminder?.atMillis?.let { Instant.ofEpochMilli(it).toString() },
            reminderRepeat = note.reminder?.repeat?.name?.uppercase(),
            tagIds = resolveTagIds(userId, note),
            version = version
        )
        return api.note.updateNote(note.id, body)
    }

    private fun resolveTagIds(userId: String, note: NoteEntity): List<String> {
        return note.tags.mapNotNull { name ->
            tagDao.getTagByName(userId, name)?.id
        }
    }

    private fun <T> classifyError(response: Response<ApiResponse<T>>): SyncTaskResult? {
        if (response.isSuccessful) {
            if (response.body()?.success == false) {
                return SyncTaskResult.PermanentFailure(response.body()?.message ?: "Máy chủ từ chối yêu cầu")
            }
            return null
        }
        return when {
            response.code() == 401 -> SyncTaskResult.AuthError("Phiên đăng nhập đã hết hạn")
            response.code() >= 500 -> SyncTaskResult.RetryableError("Lỗi máy chủ (${response.code()})")
            else -> SyncTaskResult.PermanentFailure("Lỗi HTTP ${response.code()}")
        }
    }

    private fun NoteTextStyleDto?.toStyle() = NoteTextStyle(
        fontSize = this?.fontSize ?: 16f,
        bold = this?.bold ?: false,
        italic = this?.italic ?: false,
        underline = this?.underline ?: false
    )

    private fun NoteTextStyle.toDto() = NoteTextStyleDto(fontSize, bold, italic, underline)

    private fun NoteDto.toEntity(
        uid: String,
        isConflictCopy: Boolean,
        crdtState: ByteArray? = null
    ) = NoteEntity(
        id = requireNotNull(id) { "NoteDto missing id" },
        userId = uid,
        ownerId = createdBy ?: uid,
        accessRole = accessRole ?: if (createdBy == null || createdBy == uid) "OWNER" else "VIEWER",
        collaboratorCount = collaboratorCount ?: 0,
        title = title.orEmpty(),
        titleStyle = titleStyle.toStyle(),
        content = content.orEmpty(),
        contentStyle = contentStyle.toStyle(),
        tags = tags.orEmpty().mapNotNull { it.name },
        backgroundColor = backgroundColor ?: "0xFFFFF8D6",
        isPinned = pinned == true,
        archivedAt = archivedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
        deletedAt = deletedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
        reminder = reminderAt?.let { at ->
            runCatching {
                NoteReminder(
                    atMillis = Instant.parse(at).toEpochMilli(),
                    repeat = ReminderRepeat.entries.firstOrNull {
                        it.name.equals(reminderRepeat, ignoreCase = true)
                    } ?: ReminderRepeat.Once
                )
            }.getOrNull()
        },
        serverVersion = version,
        syncState = SyncState.SYNCED,
        updatedAtLocal = System.currentTimeMillis(),
        isConflictCopy = isConflictCopy,
        crdtState = crdtState
    )
}
