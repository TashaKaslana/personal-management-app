package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.CollaboratorDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoteCollaboratorRepository @Inject constructor(
    private val api: BackendApi,
    private val db: AppDatabase
) {
    private val noteDao = db.noteDao()

    suspend fun listCollaborators(noteId: String): Result<List<CollaboratorDto>> = runCatching {
        val list = api.noteCollaborator.collaborators(noteId).payload()
        updateLocalCollaboratorCount(noteId, list.count { it.status == "ACCEPTED" })
        list
    }

    suspend fun inviteByIdentifier(
        noteId: String,
        emailOrUsername: String,
        role: String
    ): Result<List<CollaboratorDto>> = runCatching {
        val trimmed = emailOrUsername.trim()
        require(trimmed.isNotEmpty()) { "Vui lòng nhập email hoặc tên đăng nhập" }

        val userResponse = if (trimmed.contains("@")) {
            api.user.getUserByEmail(trimmed)
        } else {
            api.user.getUserByUsername(trimmed)
        }
        val user = userResponse.payload()
        val targetUserId = requireNotNull(user.id) { "Không tìm thấy người dùng" }

        api.noteCollaborator.setCollaborator(noteId, targetUserId, role).checkSuccess()
        val updated = api.noteCollaborator.collaborators(noteId).payload()
        updateLocalCollaboratorCount(noteId, updated.count { it.status == "ACCEPTED" })
        updated
    }

    suspend fun updateRole(
        noteId: String,
        userId: String,
        role: String
    ): Result<List<CollaboratorDto>> = runCatching {
        api.noteCollaborator.setCollaborator(noteId, userId, role).checkSuccess()
        val updated = api.noteCollaborator.collaborators(noteId).payload()
        updateLocalCollaboratorCount(noteId, updated.count { it.status == "ACCEPTED" })
        updated
    }

    suspend fun removeCollaborator(
        noteId: String,
        userId: String
    ): Result<List<CollaboratorDto>> = runCatching {
        api.noteCollaborator.removeCollaborator(noteId, userId).checkSuccess()
        val updated = api.noteCollaborator.collaborators(noteId).payload()
        updateLocalCollaboratorCount(noteId, updated.count { it.status == "ACCEPTED" })
        updated
    }

    private fun updateLocalCollaboratorCount(noteId: String, count: Int) {
        val existing = noteDao.getNoteById(noteId) ?: return
        if (existing.collaboratorCount != count) {
            noteDao.insertNote(existing.copy(collaboratorCount = count))
        }
    }
}
