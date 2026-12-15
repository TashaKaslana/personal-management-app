package com.example.personal_management_app.data.repositories

import android.content.Context
import com.example.personal_management_app.data.entities.ProfileEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.entities.UserEntity
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.media.MediaRef
import com.example.personal_management_app.data.remote.*
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.dtos.AuthResult
import com.example.personal_management_app.utils.downloadAvatarToStorage
import com.example.personal_management_app.utils.isRemoteUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val api: BackendApi,
    private val syncEngine: SyncEngine
) {
    private val userDao = db.userDao()
    private val syncQueueDao = db.syncQueueDao()

    suspend fun login(email: String, password: String): AuthResult {
        val response = api.auth.login(LoginRequest(email.trim(), password))
        if (response.code() == 401) return AuthResult.WrongCredentials
        return cacheSession(response.payload())
    }

    suspend fun register(name: String, email: String, password: String): AuthResult {
        val response = api.auth.register(RegisterRequest(name.trim(), email.trim(), password))
        if (response.code() == 409) return AuthResult.EmailTaken
        return cacheSession(response.payload())
    }

    suspend fun loginWithFirebase(idToken: String): AuthResult {
        val response = api.auth.loginWithFirebase(FirebaseLoginRequest(idToken.trim()))
        if (response.code() == 401) return AuthResult.SocialAuthFailed()
        return cacheSession(response.payload())
    }

    private suspend fun cacheSession(auth: AuthResponse): AuthResult {
        val user = cacheUser(auth.user ?: throw IOException("Missing user in auth response"))
        val token = auth.token ?: throw IOException("Missing session token")
        return AuthResult.Success(user.toProfileEntity(), token)
    }

    private suspend fun cacheUser(dto: UserDto): UserEntity {
        val id = dto.id ?: throw IOException("Missing user id")
        val existingAvatar = userDao.getUserById(id)?.avatar
        val hasLocalAvatar = !existingAvatar.isNullOrBlank() &&
            !isRemoteUrl(existingAvatar) &&
            (existingAvatar.startsWith("content://") || File(existingAvatar.removePrefix("file://")).exists())

        val resolvedAvatar = when {
            MediaRef.isMediaRef(dto.avatarUrl) -> dto.avatarUrl
            isRemoteUrl(dto.avatarUrl) -> dto.avatarUrl
            hasLocalAvatar -> existingAvatar
            else -> dto.avatarUrl ?: existingAvatar
        }

        val user = UserEntity(
            id = id,
            email = dto.email.orEmpty(),
            password = "",
            name = dto.name.orEmpty(),
            username = dto.username.orEmpty(),
            avatar = resolvedAvatar,
            hasPassword = dto.hasPassword,
            role = dto.role?.name.orEmpty(),
            createdAt = dto.createdAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: System.currentTimeMillis(),
            updatedAt = dto.updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: System.currentTimeMillis(),
            syncState = SyncState.SYNCED
        )
        userDao.insertUser(user)
        return user
    }

    suspend fun changePassword(userId: String, currentPassword: String, newPassword: String): Boolean {
        api.user.updateUserPassword(
            userId,
            ChangePasswordRequest(currentPassword, newPassword)
        ).payload()
        return true
    }

    fun getProfile(userId: String): ProfileEntity? {
        return userDao.getUserById(userId)?.toProfileEntity()
    }

    fun getProfileFlow(userId: String): Flow<ProfileEntity?> {
        return userDao.getUserFlow(userId).map { it?.toProfileEntity() }
    }

    fun updateProfile(
        userId: String,
        newName: String,
        newUsername: String
    ): Boolean {
        val now = System.currentTimeMillis()
        var found = false

        db.runInTransaction {
            val existing = userDao.getUserById(userId) ?: return@runInTransaction
            userDao.insertUser(
                existing.copy(
                    name = newName.trim(),
                    username = newUsername.trim(),
                    updatedAt = now,
                    syncState = SyncState.PENDING_UPDATE
                )
            )
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.USER,
                entityId = userId,
                operation = SyncOperation.UPDATE,
                now = now
            )
            found = true
        }

        if (found) {
            syncEngine.onTaskEnqueued(setOf(SyncDomain.USER))
        }
        return found
    }

    fun updateAvatar(userId: String, avatarPath: String?): Boolean {
        val now = System.currentTimeMillis()
        var found = false

        db.runInTransaction {
            val existing = userDao.getUserById(userId) ?: return@runInTransaction
            userDao.insertUser(
                existing.copy(
                    avatar = avatarPath,
                    updatedAt = now,
                    syncState = SyncState.PENDING_UPDATE
                )
            )
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.USER,
                entityId = userId,
                operation = SyncOperation.UPDATE,
                now = now
            )
            found = true
        }

        if (found) {
            val domains = if (avatarPath != null && MediaRef.isMediaRef(avatarPath)) {
                setOf(SyncDomain.MEDIA, SyncDomain.USER)
            } else {
                setOf(SyncDomain.USER)
            }
            syncEngine.onTaskEnqueued(domains)
        }
        return found
    }
}
