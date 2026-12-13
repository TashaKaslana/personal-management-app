package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.CoalesceOutcome
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.sync.ArchivePayload
import com.example.personal_management_app.data.sync.BaseNoteSnapshotPayload
import com.example.personal_management_app.data.sync.PinPayload
import com.example.personal_management_app.data.sync.ReminderPayload
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.ui.screen.reminder.ReminderScheduler
import com.example.personal_management_app.utils.matchesQuery
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class NoteRepository @Inject constructor(
    private val db: AppDatabase,
    private val syncEngine: SyncEngine,
    private val scheduler: ReminderScheduler,
    private val sessionManager: SessionManager
) {
    private val noteDao = db.noteDao()
    private val syncQueueDao = db.syncQueueDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val currentUserId: String?
        get() = sessionManager.sessionState.value?.userId

    fun getNotesFlow(): Flow<List<NoteEntity>> = sessionManager.sessionState.flatMapLatest { session ->
        if (session == null) {
            flowOf(emptyList())
        } else {
            syncEngine.triggerSync(setOf(SyncDomain.NOTE))
            noteDao.getNotesFlowByUserId(session.userId)
        }
    }

    fun getTrashFlow(): Flow<List<NoteEntity>> = sessionManager.sessionState.flatMapLatest { session ->
        session?.let { noteDao.getTrashNotesFlow(it.userId) } ?: flowOf(emptyList())
    }

    fun observeById(id: String): Flow<NoteEntity?> = noteDao.getNoteByIdFlow(id)

    internal suspend fun refresh(uid: String) {
        if (currentUserId == uid) {
            syncEngine.syncNow(setOf(SyncDomain.NOTE))
        }
    }

    fun insert(note: NoteEntity) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        val entity = note.copy(
            userId = uid,
            ownerId = uid,
            accessRole = "OWNER",
            collaboratorCount = 0,
            serverVersion = null,
            syncState = SyncState.PENDING_CREATE,
            updatedAtLocal = now
        )
        db.runInTransaction {
            noteDao.insertNote(entity)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = entity.id,
                operation = SyncOperation.CREATE,
                baseVersion = null,
                now = now
            )
        }
        scheduler.apply(entity)
        triggerSyncIfOnline()
    }

    suspend fun saveDraft(note: NoteEntity, isNew: Boolean) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        lateinit var saved: NoteEntity

        db.runInTransaction {
            val existing = noteDao.getNoteById(note.id)?.takeIf { it.userId == uid }
            if (isNew || existing == null) {
                saved = note.copy(
                    userId = uid,
                    ownerId = uid,
                    accessRole = "OWNER",
                    collaboratorCount = 0,
                    serverVersion = null,
                    syncState = SyncState.PENDING_CREATE,
                    updatedAtLocal = now
                )
                noteDao.insertNote(saved)
                SyncQueueCoalescer.enqueue(
                    dao = syncQueueDao,
                    userId = uid,
                    domain = SyncDomain.NOTE,
                    entityId = saved.id,
                    operation = SyncOperation.CREATE,
                    baseVersion = null,
                    now = now
                )
            } else {
                val nextSyncState = if (existing.syncState == SyncState.PENDING_CREATE) {
                    SyncState.PENDING_CREATE
                } else {
                    SyncState.PENDING_UPDATE
                }
                saved = note.copy(
                    userId = uid,
                    ownerId = existing.ownerId.ifBlank { uid },
                    accessRole = existing.accessRole,
                    collaboratorCount = existing.collaboratorCount,
                    serverVersion = existing.serverVersion,
                    syncState = nextSyncState,
                    updatedAtLocal = now,
                    isConflictCopy = existing.isConflictCopy,
                    crdtState = note.crdtState ?: existing.crdtState
                )
                noteDao.insertNote(saved)
                val baseSnapshotJson = if (existing.syncState == SyncState.SYNCED) {
                    json.encodeToString(
                        BaseNoteSnapshotPayload(
                            title = existing.title,
                            content = existing.content,
                            backgroundColor = existing.backgroundColor
                        )
                    )
                } else {
                    null
                }
                SyncQueueCoalescer.enqueue(
                    dao = syncQueueDao,
                    userId = uid,
                    domain = SyncDomain.NOTE,
                    entityId = saved.id,
                    operation = SyncOperation.UPDATE,
                    payloadJson = baseSnapshotJson,
                    baseVersion = existing.serverVersion,
                    now = now
                )
            }
        }

        scheduler.apply(saved)
        triggerSyncIfOnline()
    }

    fun update(note: NoteEntity) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        lateinit var saved: NoteEntity

        db.runInTransaction {
            val existing = noteDao.getNoteById(note.id)?.takeIf { it.userId == uid }
            val nextSyncState = when (existing?.syncState) {
                null, SyncState.PENDING_CREATE -> SyncState.PENDING_CREATE
                else -> SyncState.PENDING_UPDATE
            }
            val operation = if (nextSyncState == SyncState.PENDING_CREATE) {
                SyncOperation.CREATE
            } else {
                SyncOperation.UPDATE
            }
            saved = note.copy(
                userId = uid,
                ownerId = existing?.ownerId?.ifBlank { uid } ?: uid,
                accessRole = existing?.accessRole ?: note.accessRole,
                collaboratorCount = existing?.collaboratorCount ?: note.collaboratorCount,
                serverVersion = existing?.serverVersion,
                syncState = nextSyncState,
                updatedAtLocal = now,
                isConflictCopy = existing?.isConflictCopy ?: note.isConflictCopy,
                crdtState = note.crdtState ?: existing?.crdtState
            )
            noteDao.insertNote(saved)
            val baseSnapshotJson = if (operation == SyncOperation.UPDATE && existing?.syncState == SyncState.SYNCED) {
                json.encodeToString(
                    BaseNoteSnapshotPayload(
                        title = existing.title,
                        content = existing.content,
                        backgroundColor = existing.backgroundColor
                    )
                )
            } else {
                null
            }
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = saved.id,
                operation = operation,
                payloadJson = baseSnapshotJson,
                baseVersion = existing?.serverVersion,
                now = now
            )
        }

        scheduler.apply(saved)
        triggerSyncIfOnline()
    }

    fun getList(): MutableList<NoteEntity> =
        currentUserId?.let { noteDao.getNotesByUserId(it).toMutableList() } ?: mutableListOf()

    fun getTrashItems(query: String = ""): List<NoteEntity> =
        currentUserId?.let { noteDao.getTrashNotes(it) }.orEmpty()
            .filter { query.isBlank() || it.matchesQuery(query) }

    fun get(noteId: String): NoteEntity? =
        noteDao.getNoteById(noteId)?.takeIf { it.userId == currentUserId }

    fun countByTag(name: String): Int = getList().count { name in it.tags }

    fun pin(noteId: String, status: Boolean) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var updated = false

        db.runInTransaction {
            val existing = noteDao.getNoteById(noteId)?.takeIf { it.userId == uid } ?: return@runInTransaction
            val nextSyncState = if (existing.syncState == SyncState.PENDING_CREATE) {
                SyncState.PENDING_CREATE
            } else {
                SyncState.PENDING_UPDATE
            }
            noteDao.updateNote(
                existing.copy(
                    isPinned = status,
                    syncState = nextSyncState,
                    updatedAtLocal = now
                )
            )
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = noteId,
                operation = SyncOperation.PIN,
                payloadJson = json.encodeToString(PinPayload(status)),
                baseVersion = existing.serverVersion,
                now = now
            )
            updated = true
        }

        if (updated) triggerSyncIfOnline()
    }

    fun setArchived(noteId: String, archivedAt: Long?) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var updatedNote: NoteEntity? = null

        db.runInTransaction {
            val existing = noteDao.getNoteById(noteId)?.takeIf { it.userId == uid } ?: return@runInTransaction
            val nextSyncState = if (existing.syncState == SyncState.PENDING_CREATE) {
                SyncState.PENDING_CREATE
            } else {
                SyncState.PENDING_UPDATE
            }
            val next = existing.copy(
                archivedAt = archivedAt,
                syncState = nextSyncState,
                updatedAtLocal = now
            )
            noteDao.updateNote(next)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = noteId,
                operation = SyncOperation.ARCHIVE,
                payloadJson = json.encodeToString(ArchivePayload(archivedAt != null)),
                baseVersion = existing.serverVersion,
                now = now
            )
            updatedNote = next
        }

        updatedNote?.let {
            scheduler.apply(it)
            triggerSyncIfOnline()
        }
    }

    fun setReminder(noteId: String, reminder: NoteReminder?) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var updatedNote: NoteEntity? = null

        db.runInTransaction {
            val existing = noteDao.getNoteById(noteId)?.takeIf { it.userId == uid } ?: return@runInTransaction
            val nextSyncState = if (existing.syncState == SyncState.PENDING_CREATE) {
                SyncState.PENDING_CREATE
            } else {
                SyncState.PENDING_UPDATE
            }
            val next = existing.copy(
                reminder = reminder,
                syncState = nextSyncState,
                updatedAtLocal = now
            )
            noteDao.updateNote(next)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = noteId,
                operation = SyncOperation.REMINDER,
                payloadJson = json.encodeToString(ReminderPayload(reminder)),
                baseVersion = existing.serverVersion,
                now = now
            )
            updatedNote = next
        }

        updatedNote?.let {
            scheduler.apply(it)
            triggerSyncIfOnline()
        }
    }

    fun delete(noteId: String) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var outcome: CoalesceOutcome? = null

        db.runInTransaction {
            val existing = noteDao.getNoteById(noteId)?.takeIf { it.userId == uid } ?: return@runInTransaction
            val result = SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = noteId,
                operation = SyncOperation.DELETE,
                baseVersion = existing.serverVersion,
                now = now
            )
            outcome = result
            if (result == CoalesceOutcome.CancelledLocalOnly) {
                noteDao.deleteNoteById(noteId)
            } else {
                noteDao.updateNote(
                    existing.copy(
                        deletedAt = now,
                        archivedAt = null,
                        isPinned = false,
                        syncState = SyncState.PENDING_DELETE,
                        updatedAtLocal = now
                    )
                )
            }
        }

        if (outcome != null) {
            scheduler.cancel(noteId)
            if (outcome != CoalesceOutcome.CancelledLocalOnly) {
                triggerSyncIfOnline()
            }
        }
    }

    fun restore(noteId: String) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var restoredNote: NoteEntity? = null
        var shouldTriggerSync = false

        db.runInTransaction {
            val existing = noteDao.getNoteById(noteId)?.takeIf { it.userId == uid } ?: return@runInTransaction
            val outcome = SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = noteId,
                operation = SyncOperation.RESTORE,
                baseVersion = existing.serverVersion,
                now = now
            )
            val remainingTasks = syncQueueDao.getPendingForEntity(uid, SyncDomain.NOTE, noteId)
            val nextSyncState = when {
                outcome == CoalesceOutcome.CancelledPendingDelete && remainingTasks.isEmpty() -> SyncState.SYNCED
                else -> SyncState.PENDING_UPDATE
            }
            val next = existing.copy(
                deletedAt = null,
                syncState = nextSyncState,
                updatedAtLocal = now
            )
            noteDao.updateNote(next)
            restoredNote = next
            shouldTriggerSync = outcome != CoalesceOutcome.CancelledPendingDelete || remainingTasks.isNotEmpty()
        }

        restoredNote?.let {
            scheduler.apply(it)
            if (shouldTriggerSync) triggerSyncIfOnline()
        }
    }

    fun deleteForever(noteId: String) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var outcome: CoalesceOutcome? = null

        db.runInTransaction {
            val existing = noteDao.getNoteById(noteId)?.takeIf { it.userId == uid }
            outcome = SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = noteId,
                operation = SyncOperation.DELETE_FOREVER,
                baseVersion = existing?.serverVersion,
                now = now
            )
            noteDao.deleteNoteById(noteId)
        }

        scheduler.cancel(noteId)
        if (outcome != CoalesceOutcome.CancelledLocalOnly) {
            triggerSyncIfOnline()
        }
    }

    fun emptyTrash() {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var trashedIds: List<String> = emptyList()

        db.runInTransaction {
            val trashed = noteDao.getTrashNotes(uid)
            trashedIds = trashed.map { it.id }
            trashed.forEach { note ->
                if (note.syncState == SyncState.PENDING_CREATE) {
                    syncQueueDao.deleteForEntity(uid, SyncDomain.NOTE, note.id)
                }
            }
            noteDao.emptyTrash(uid)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.NOTE,
                entityId = EMPTY_TRASH_ENTITY_ID,
                operation = SyncOperation.EMPTY_TRASH,
                now = now
            )
        }

        trashedIds.forEach(scheduler::cancel)
        triggerSyncIfOnline()
    }

    private fun triggerSyncIfOnline() {
        syncEngine.onTaskEnqueued(setOf(SyncDomain.NOTE))
    }

    companion object {
        const val EMPTY_TRASH_ENTITY_ID = "__trash__"
    }
}
