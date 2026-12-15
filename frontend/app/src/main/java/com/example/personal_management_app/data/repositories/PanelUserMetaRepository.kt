package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.entities.PanelUserMetaEntity
import com.example.personal_management_app.data.local.dao.PanelUserMetaDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PanelUserMetaRepository @Inject constructor(
    private val dao: PanelUserMetaDao,
    private val sessionManager: SessionManager
) {
    private val currentUserId: String?
        get() = sessionManager.sessionState.value?.userId

    fun observeByNote(noteId: String): Flow<List<PanelUserMetaEntity>> {
        val uid = currentUserId ?: return flowOf(emptyList())
        return dao.observeByNote(uid, noteId)
    }

    fun observeAllForCurrentUser(): Flow<List<PanelUserMetaEntity>> {
        val uid = currentUserId ?: return flowOf(emptyList())
        return dao.observeAllByUser(uid)
    }

    fun observeRemindersForCurrentUser(): Flow<List<PanelUserMetaEntity>> {
        val uid = currentUserId ?: return flowOf(emptyList())
        return dao.observeRemindersByUser(uid)
    }

    fun getByNote(noteId: String): List<PanelUserMetaEntity> {
        val uid = currentUserId ?: return emptyList()
        return dao.getByNote(uid, noteId)
    }

    fun get(noteId: String, panelId: String): PanelUserMetaEntity? {
        val uid = currentUserId ?: return null
        return dao.get(uid, noteId, panelId)
    }

    fun getRemindersForCurrentUser(): List<PanelUserMetaEntity> {
        val uid = currentUserId ?: return emptyList()
        return dao.getRemindersByUser(uid)
    }

    fun setReminder(noteId: String, panelId: String, reminder: NoteReminder?) {
        val uid = currentUserId ?: return
        val existing = dao.get(uid, noteId, panelId)
        val tags = existing?.tags ?: emptyList()
        if (reminder == null && tags.isEmpty()) {
            dao.delete(uid, noteId, panelId)
        } else {
            dao.upsert(
                PanelUserMetaEntity(
                    userId = uid,
                    noteId = noteId,
                    panelId = panelId,
                    tags = tags,
                    reminder = reminder,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun toggleTag(noteId: String, panelId: String, tagName: String) {
        val uid = currentUserId ?: return
        val existing = dao.get(uid, noteId, panelId)
        val currentTags = existing?.tags ?: emptyList()
        val nextTags = if (tagName in currentTags) {
            currentTags.filterNot { it == tagName }
        } else {
            currentTags + tagName
        }
        val reminder = existing?.reminder
        if (reminder == null && nextTags.isEmpty()) {
            dao.delete(uid, noteId, panelId)
        } else {
            dao.upsert(
                PanelUserMetaEntity(
                    userId = uid,
                    noteId = noteId,
                    panelId = panelId,
                    tags = nextTags,
                    reminder = reminder,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun deletePanelMeta(noteId: String, panelId: String) {
        val uid = currentUserId ?: return
        dao.delete(uid, noteId, panelId)
    }

    fun deleteNoteMeta(noteId: String) {
        val uid = currentUserId ?: return
        dao.deleteByNote(uid, noteId)
    }

    fun pruneMissingPanels(noteId: String, validPanelIds: Set<String>): List<String> {
        val uid = currentUserId ?: return emptyList()
        val orphaned = dao.getByNote(uid, noteId).filter { it.panelId !in validPanelIds }
        orphaned.forEach { dao.delete(uid, noteId, it.panelId) }
        return orphaned.map { it.panelId }
    }

    fun renameTagForCurrentUser(oldName: String, newName: String) {
        val uid = currentUserId ?: return
        if (oldName == newName) return
        dao.getAllByUser(uid)
            .filter { oldName in it.tags }
            .forEach { meta ->
                val renamed = meta.tags.map { if (it == oldName) newName else it }.distinct()
                dao.upsert(meta.copy(tags = renamed, updatedAt = System.currentTimeMillis()))
            }
    }

    fun removeTagForCurrentUser(tagName: String) {
        val uid = currentUserId ?: return
        dao.getAllByUser(uid)
            .filter { tagName in it.tags }
            .forEach { meta ->
                val nextTags = meta.tags.filterNot { it == tagName }
                if (nextTags.isEmpty() && meta.reminder == null) {
                    dao.delete(uid, meta.noteId, meta.panelId)
                } else {
                    dao.upsert(meta.copy(tags = nextTags, updatedAt = System.currentTimeMillis()))
                }
            }
    }
}
