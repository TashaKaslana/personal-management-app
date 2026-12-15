package com.example.personal_management_app.data.sync

import com.example.personal_management_app.core.di.MediaModule
import com.example.personal_management_app.data.local.dao.LocalMediaDao
import com.example.personal_management_app.data.local.entities.MediaUploadState
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.PresignUploadRequest
import com.example.personal_management_app.data.repositories.payload
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Sync handler for [SyncDomain.MEDIA] (priority = 25).
 * Runs after [SyncDomain.NOTE] (20) so offline-created notes exist on the server before
 * note-scoped media uploads, and before [SyncDomain.USER] (40) so avatar uploads complete
 * before profile sync updates `users.avatar_url`.
 */
@Singleton
class MediaSyncHandler @Inject constructor(
    private val localMediaDao: LocalMediaDao,
    private val api: BackendApi,
    @Named(MediaModule.R2_OKHTTP_QUALIFIER) private val r2OkHttpClient: OkHttpClient
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.MEDIA

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        return when (task.operation) {
            SyncOperation.CREATE, SyncOperation.UPDATE -> pushUpload(userId, task.entityId)
            SyncOperation.DELETE -> pushDelete(task.entityId)
            else -> SyncTaskResult.Success
        }
    }

    override suspend fun pull(userId: String) {
        // Media binaries are pulled lazily on display / batch-prefetched per note.
    }

    private suspend fun pushUpload(userId: String, mediaId: String): SyncTaskResult {
        val entity = localMediaDao.getById(mediaId) ?: return SyncTaskResult.Success
        if (entity.userId != userId || entity.uploadState == MediaUploadState.SYNCED) {
            return SyncTaskResult.Success
        }

        val file = File(entity.localPath)
        if (!file.exists() || file.length() <= 0L) {
            localMediaDao.updateUploadState(mediaId, MediaUploadState.FAILED, System.currentTimeMillis())
            return SyncTaskResult.PermanentFailure("Local media file missing for $mediaId")
        }

        localMediaDao.updateUploadState(mediaId, MediaUploadState.UPLOADING, System.currentTimeMillis())

        // 1. Request presigned PUT URL from backend
        val presignResponse = api.media.presignUpload(
            PresignUploadRequest(
                id = entity.mediaId,
                scope = entity.scope,
                noteId = entity.noteId,
                mimeType = entity.mimeType,
                sizeBytes = file.length()
            )
        )
        classifyHttpError(presignResponse)?.let { err ->
            resetStateAfterError(mediaId, err)
            return err
        }
        val presigned = presignResponse.payload()

        // 2. Upload raw bytes directly to Cloudflare R2 (NO Authorization: Bearer header)
        val putResult = uploadToR2(presigned.uploadUrl, presigned.requiredHeaders, file, entity.mimeType)
        if (putResult != null) {
            resetStateAfterError(mediaId, putResult)
            return putResult
        }

        // 3. Confirm upload with backend (triggers HeadObject verification)
        val confirmResponse = api.media.confirmUpload(mediaId)
        classifyHttpError(confirmResponse)?.let { err ->
            resetStateAfterError(mediaId, err)
            return err
        }

        localMediaDao.updateUploadState(mediaId, MediaUploadState.SYNCED, System.currentTimeMillis())
        return SyncTaskResult.Success
    }

    private suspend fun pushDelete(mediaId: String): SyncTaskResult {
        val response = api.media.deleteMedia(mediaId)
        if (response.code() == 404) {
            localMediaDao.deleteById(mediaId)
            return SyncTaskResult.Success
        }
        classifyHttpError(response)?.let { return it }
        localMediaDao.deleteById(mediaId)
        return SyncTaskResult.Success
    }

    private fun uploadToR2(
        uploadUrl: String,
        requiredHeaders: Map<String, String>,
        file: File,
        mimeType: String
    ): SyncTaskResult? {
        val requestBuilder = Request.Builder()
            .url(uploadUrl)
            .put(file.asRequestBody(mimeType.toMediaType()))

        requiredHeaders.forEach { (key, value) ->
            // OkHttp's FileRequestBody sets Content-Type and Content-Length automatically;
            // apply any other signed headers explicitly.
            if (!key.equals("Content-Length", ignoreCase = true) &&
                !key.equals("Content-Type", ignoreCase = true)
            ) {
                requestBuilder.header(key, value)
            }
        }

        return try {
            r2OkHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                when {
                    response.isSuccessful -> null
                    response.code >= 500 || response.code == 408 || response.code == 429 || response.code == 403 ->
                        SyncTaskResult.RetryableError("R2 upload failed with HTTP ${response.code}")
                    else -> SyncTaskResult.PermanentFailure("R2 upload rejected with HTTP ${response.code}")
                }
            }
        } catch (ex: IOException) {
            SyncTaskResult.RetryableError("Network error uploading media to R2: ${ex.message}")
        }
    }

    private fun resetStateAfterError(mediaId: String, error: SyncTaskResult) {
        val nextState = when (error) {
            is SyncTaskResult.PermanentFailure -> MediaUploadState.FAILED
            else -> MediaUploadState.PENDING_UPLOAD
        }
        localMediaDao.updateUploadState(mediaId, nextState, System.currentTimeMillis())
    }
}
