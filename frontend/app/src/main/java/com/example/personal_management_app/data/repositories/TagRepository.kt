package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.TagEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.sync.CoalesceOutcome
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TagRepository @Inject constructor(
    private val db: AppDatabase,
    private val syncEngine: SyncEngine,
    private val noteRepository: NoteRepository,
    private val sessionManager: SessionManager
) {
    private val tagDao = db.tagDao()
    private val noteDao = db.noteDao()
    private val panelUserMetaDao = db.panelUserMetaDao()
    private val syncQueueDao = db.syncQueueDao()

    val currentUserId: String?
        get() = sessionManager.sessionState.value?.userId

    @OptIn(ExperimentalCoroutinesApi::class)
    val tags: StateFlow<List<TagEntity>> = sessionManager.sessionState
        .flatMapLatest { session ->
            val uid = session?.userId
            if (uid != null) {
                syncEngine.triggerSync(setOf(SyncDomain.TAG))
                tagDao.getTagsFlowByUserId(uid)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(
            scope = CoroutineScope(Dispatchers.IO),
            started = SharingStarted.Eagerly,
            initialValue = sessionManager.sessionState.value?.userId?.let { tagDao.getTagsByUserId(it) } ?: emptyList()
        )

    fun getList(): List<TagEntity> {
        val uid = currentUserId ?: return emptyList()
        return tagDao.getTagsByUserId(uid)
    }

    suspend fun add(name: String, color: String): TagEntity {
        val uid = currentUserId ?: throw IllegalStateException("Chưa đăng nhập")
        val now = System.currentTimeMillis()
        val tag = TagEntity(
            id = UUID.randomUUID().toString(),
            userId = uid,
            name = name.trim(),
            color = color,
            syncState = SyncState.PENDING_CREATE
        )

        db.runInTransaction {
            tagDao.insertTag(tag)
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.TAG,
                entityId = tag.id,
                operation = SyncOperation.CREATE,
                now = now
            )
        }

        triggerSyncIfOnline()
        return tag
    }

    suspend fun update(id: String, name: String, color: String) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        val newName = name.trim()
        var updated = false

        db.runInTransaction {
            val existing = tagDao.getTagById(id)?.takeIf { it.userId == uid } ?: return@runInTransaction
            val oldName = existing.name
            val nextSyncState = if (existing.syncState == SyncState.PENDING_CREATE) {
                SyncState.PENDING_CREATE
            } else {
                SyncState.PENDING_UPDATE
            }

            tagDao.insertTag(
                existing.copy(
                    name = newName,
                    color = color,
                    syncState = nextSyncState
                )
            )

            // Keep local note & panel tag labels consistent offline; server PUT /tags/{id} updates links automatically.
            if (oldName != newName) {
                noteDao.getAllRaw(uid)
                    .filter { oldName in it.tags }
                    .forEach { note ->
                        val renamedTags = note.tags.map { if (it == oldName) newName else it }.distinct()
                        noteDao.updateNote(note.copy(tags = renamedTags))
                    }
                panelUserMetaDao.getAllByUser(uid)
                    .filter { oldName in it.tags }
                    .forEach { meta ->
                        val renamed = meta.tags.map { if (it == oldName) newName else it }.distinct()
                        panelUserMetaDao.upsert(meta.copy(tags = renamed, updatedAt = now))
                    }
            }

            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.TAG,
                entityId = id,
                operation = SyncOperation.UPDATE,
                now = now
            )
            updated = true
        }

        if (updated) triggerSyncIfOnline()
    }

    fun delete(id: String) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        var outcome: CoalesceOutcome? = null

        db.runInTransaction {
            val existing = tagDao.getTagById(id)?.takeIf { it.userId == uid } ?: return@runInTransaction
            outcome = SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.TAG,
                entityId = id,
                operation = SyncOperation.DELETE,
                now = now
            )
            tagDao.deleteTagById(id)

            // Remove deleted tag label from local notes & panels immediately; server DELETE /tags/{id} cleans links.
            noteDao.getAllRaw(uid)
                .filter { existing.name in it.tags }
                .forEach { note ->
                    noteDao.updateNote(note.copy(tags = note.tags.filterNot { it == existing.name }))
                }
            panelUserMetaDao.getAllByUser(uid)
                .filter { existing.name in it.tags }
                .forEach { meta ->
                    val nextTags = meta.tags.filterNot { it == existing.name }
                    if (nextTags.isEmpty() && meta.reminder == null) {
                        panelUserMetaDao.delete(uid, meta.noteId, meta.panelId)
                    } else {
                        panelUserMetaDao.upsert(meta.copy(tags = nextTags, updatedAt = now))
                    }
                }
        }

        if (outcome != null && outcome != CoalesceOutcome.CancelledLocalOnly) {
            triggerSyncIfOnline()
        }
    }

    fun noteCount(name: String): Int = noteRepository.countByTag(name)

    private fun triggerSyncIfOnline() {
        syncEngine.onTaskEnqueued(setOf(SyncDomain.TAG))
    }
}
