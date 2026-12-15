package com.example.personal_management_app.data.repositories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.personal_management_app.core.di.MediaModule
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.entities.LocalMediaEntity
import com.example.personal_management_app.data.local.entities.MediaScopeValues
import com.example.personal_management_app.data.local.entities.MediaUploadState
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.media.MediaRef
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.BatchPresignDownloadRequest
import com.example.personal_management_app.data.remote.PresignDownloadResponse
import com.example.personal_management_app.data.sync.SyncEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class MediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val api: BackendApi,
    private val sessionManager: SessionManager,
    private val syncEngine: SyncEngine,
    @Named(MediaModule.R2_OKHTTP_QUALIFIER) private val r2OkHttpClient: OkHttpClient
) {
    private val localMediaDao = db.localMediaDao()
    private val syncQueueDao = db.syncQueueDao()

    private val downloadLocks = ConcurrentHashMap<String, Mutex>()
    private val prefetchedUrls = ConcurrentHashMap<String, CachedPresignedDownload>()

    private data class CachedPresignedDownload(
        val downloadUrl: String,
        val mimeType: String,
        val expiresAtEpochMs: Long
    )

    private val cacheDir: File
        get() = File(context.filesDir, MEDIA_CACHE_DIR).apply { mkdirs() }

    /**
     * Copies and downsamples a picked image into local cache (`filesDir/media_cache/<mediaId>.jpg`),
     * records a `PENDING_UPLOAD` row in Room, enqueues `SyncDomain.MEDIA`, and returns the canonical
     * `media://<mediaId>` URI immediately for offline-first rendering.
     */
    suspend fun stageImage(
        sourceUri: Uri,
        scope: String,
        noteId: String? = null,
        triggerSync: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        val userId = sessionManager.sessionState.value?.userId ?: return@withContext null
        val mediaId = UUID.randomUUID().toString()
        val maxDimension = if (scope == MediaScopeValues.AVATAR) MAX_AVATAR_PX else MAX_NOTE_IMAGE_PX

        val target = File(cacheDir, "$mediaId.jpg")
        val written = decodeAndCompressImage(sourceUri, target, maxDimension)
        if (!written || !target.exists() || target.length() <= 0L) {
            target.delete()
            return@withContext null
        }

        persistAndEnqueue(
            mediaId = mediaId,
            userId = userId,
            noteId = noteId,
            scope = scope,
            mimeType = "image/jpeg",
            file = target,
            triggerSync = triggerSync
        )
        MediaRef.toMediaRef(mediaId)
    }

    /**
     * Stages an already-local file (e.g. legacy note image migration or recorded audio)
     * into `filesDir/media_cache/` and enqueues it for R2 upload.
     */
    suspend fun stageExistingFile(
        sourceFile: File,
        scope: String,
        noteId: String? = null,
        mimeType: String? = null
    ): String? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null
        val userId = sessionManager.sessionState.value?.userId ?: return@withContext null
        val mediaId = UUID.randomUUID().toString()
        val resolvedMime = mimeType ?: MediaRef.mimeForExtension(sourceFile.extension)
        val ext = MediaRef.extensionForMime(resolvedMime)
        val target = File(cacheDir, "$mediaId.$ext")

        runCatching {
            sourceFile.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }.onFailure {
            target.delete()
            return@withContext null
        }

        persistAndEnqueue(
            mediaId = mediaId,
            userId = userId,
            noteId = noteId,
            scope = scope,
            mimeType = resolvedMime,
            file = target
        )
        MediaRef.toMediaRef(mediaId)
    }

    /**
     * Stages a recorded or picked audio file into `filesDir/media_cache/` and enqueues it
     * for R2 upload under [MediaScopeValues.NOTE_AUDIO].
     */
    suspend fun stageAudioFile(
        sourceFile: File,
        noteId: String? = null,
        mimeType: String = "audio/mp4"
    ): String? = stageExistingFile(
        sourceFile = sourceFile,
        scope = MediaScopeValues.NOTE_AUDIO,
        noteId = noteId,
        mimeType = mimeType
    )

    /**
     * Resolves a streaming-ready [Uri] for audio playback WITHOUT downloading the full file:
     * - Returns a local `file://` URI immediately if already cached on disk (uploader / offline).
     * - Otherwise returns a short-lived Cloudflare R2 presigned GET `https://` URI so Media3
     *   ExoPlayer can stream directly via HTTP Range requests.
     */
    suspend fun resolvePlaybackUri(uriOrRef: String?): Uri? = withContext(Dispatchers.IO) {
        if (uriOrRef.isNullOrBlank()) return@withContext null

        val mediaId = MediaRef.extractMediaId(uriOrRef)
        if (mediaId == null) {
            if (uriOrRef.startsWith("http://", ignoreCase = true) ||
                uriOrRef.startsWith("https://", ignoreCase = true) ||
                uriOrRef.startsWith("content://", ignoreCase = true)
            ) {
                return@withContext Uri.parse(uriOrRef)
            }
            val path = uriOrRef.removePrefix("file://")
            val file = File(path)
            return@withContext if (file.exists() && file.length() > 0L) Uri.fromFile(file) else null
        }

        findCachedFile(mediaId)?.let { cached ->
            return@withContext Uri.fromFile(cached)
        }

        val presigned = getValidPrefetched(mediaId) ?: fetchPresignedDownloadWithRetry(mediaId)
            ?: return@withContext null
        Uri.parse(presigned.downloadUrl)
    }

    /**
     * Batch-prefetches presigned download URLs for all `media://<id>` references in a note
     * that are not yet cached on disk.
     */
    suspend fun prefetchNoteMedia(backgroundColor: String?, contentJson: String?) = withContext(Dispatchers.IO) {
        val ids = MediaRef.extractMediaIdsFromNote(backgroundColor, contentJson)
            .filter { findCachedFile(it) == null && getValidPrefetched(it) == null }
        if (ids.isEmpty()) return@withContext

        ids.chunked(MAX_BATCH_PRESIGN_SIZE).forEach { chunk ->
            runCatching {
                val response = api.media.presignDownloads(BatchPresignDownloadRequest(chunk))
                if (response.isSuccessful) {
                    val items = response.body()?.data?.items.orEmpty()
                    items.forEach { cachePresignedDownload(it) }
                }
            }
        }
    }

    /**
     * Resolves a `media://<id>` reference (or legacy local file path) to a readable local [File].
     * On cache miss for a `media://` ref, fetches a presigned GET URL from the backend and downloads
     * the binary directly from Cloudflare R2 into `filesDir/media_cache/`.
     */
    suspend fun resolveLocalFile(uriOrRef: String?): File? = withContext(Dispatchers.IO) {
        if (uriOrRef.isNullOrBlank()) return@withContext null

        val mediaId = MediaRef.extractMediaId(uriOrRef)
        if (mediaId == null) {
            val localPath = if (uriOrRef.startsWith("file://")) {
                Uri.parse(uriOrRef).path ?: uriOrRef.removePrefix("file://")
            } else {
                uriOrRef
            }
            val file = File(localPath)
            return@withContext if (file.exists() && file.length() > 0L) file else null
        }

        findCachedFile(mediaId)?.let { cached ->
            cached.setLastModified(System.currentTimeMillis())
            return@withContext cached
        }

        val lock = downloadLocks.computeIfAbsent(mediaId) { Mutex() }
        lock.withLock {
            findCachedFile(mediaId)?.let { cached ->
                cached.setLastModified(System.currentTimeMillis())
                return@withContext cached
            }
            downloadFromR2(mediaId)
        }
    }

    fun findCachedFile(mediaId: String): File? {
        localMediaDao.getById(mediaId)?.let { row ->
            val file = File(row.localPath)
            if (file.exists() && file.length() > 0L) return file
        }
        return cacheDir.listFiles()?.firstOrNull { file ->
            !file.name.endsWith(".tmp") &&
                file.name.startsWith("$mediaId.") &&
                file.length() > 0L
        }
    }

    private suspend fun downloadFromR2(mediaId: String): File? {
        val presigned = getValidPrefetched(mediaId) ?: fetchPresignedDownloadWithRetry(mediaId)
            ?: return null

        val ext = MediaRef.extensionForMime(presigned.mimeType)
        val tmpFile = File(cacheDir, "$mediaId.$ext.tmp")
        val finalFile = File(cacheDir, "$mediaId.$ext")

        return runCatching {
            val request = Request.Builder()
                .url(presigned.downloadUrl)
                .get()
                .build()
            r2OkHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    prefetchedUrls.remove(mediaId)
                    return@runCatching null
                }
                response.body.byteStream().use { input ->
                    tmpFile.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (tmpFile.length() <= 0L) {
                tmpFile.delete()
                return@runCatching null
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            evictCacheIfNeeded()
            finalFile
        }.onFailure {
            tmpFile.delete()
        }.getOrNull()
    }

    private suspend fun fetchPresignedDownloadWithRetry(mediaId: String): CachedPresignedDownload? {
        for (attempt in PENDING_RETRY_DELAYS_MS.indices) {
            val response = runCatching { api.media.presignDownload(mediaId) }.getOrNull()
                ?: return null
            if (response.isSuccessful) {
                val data = response.body()?.data ?: return null
                return cachePresignedDownload(data)
            }
            // 409 Conflict indicates collaborator's upload is still PENDING on R2
            if (response.code() == 409 && attempt < PENDING_RETRY_DELAYS_MS.lastIndex) {
                delay(PENDING_RETRY_DELAYS_MS[attempt])
                continue
            }
            return null
        }
        return null
    }

    private fun cachePresignedDownload(dto: PresignDownloadResponse): CachedPresignedDownload {
        val expiresAtMs = runCatching { Instant.parse(dto.expiresAt).toEpochMilli() }
            .getOrElse { System.currentTimeMillis() + DEFAULT_URL_CACHE_MS }
        val cached = CachedPresignedDownload(
            downloadUrl = dto.downloadUrl,
            mimeType = dto.mimeType,
            expiresAtEpochMs = expiresAtMs
        )
        prefetchedUrls[dto.mediaId] = cached
        return cached
    }

    private fun getValidPrefetched(mediaId: String): CachedPresignedDownload? {
        val cached = prefetchedUrls[mediaId] ?: return null
        if (cached.expiresAtEpochMs - URL_EXPIRY_SKEW_MS <= System.currentTimeMillis()) {
            prefetchedUrls.remove(mediaId)
            return null
        }
        return cached
    }

    private fun persistAndEnqueue(
        mediaId: String,
        userId: String,
        noteId: String?,
        scope: String,
        mimeType: String,
        file: File,
        triggerSync: Boolean = true
    ) {
        val now = System.currentTimeMillis()
        db.runInTransaction {
            localMediaDao.upsert(
                LocalMediaEntity(
                    mediaId = mediaId,
                    userId = userId,
                    noteId = noteId,
                    scope = scope,
                    mimeType = mimeType,
                    sizeBytes = file.length(),
                    localPath = file.absolutePath,
                    uploadState = MediaUploadState.PENDING_UPLOAD,
                    createdAt = now,
                    updatedAt = now
                )
            )
            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = userId,
                domain = SyncDomain.MEDIA,
                entityId = mediaId,
                operation = SyncOperation.CREATE,
                now = now
            )
        }
        if (triggerSync) {
            syncEngine.onTaskEnqueued(setOf(SyncDomain.MEDIA))
        }
    }

    private fun decodeAndCompressImage(sourceUri: Uri, target: File, maxDimension: Int): Boolean {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = context.contentResolver.openInputStream(sourceUri)
                ?: return@runCatching false
            boundsStream.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }

            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) {
                // Fallback to direct copy if BitmapFactory couldn't decode bounds (e.g. HEIC)
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                return@runCatching target.length() > 0L
            }

            var inSampleSize = 1
            while ((width / inSampleSize) > maxDimension * 2 || (height / inSampleSize) > maxDimension * 2) {
                inSampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            val decoded = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            } ?: return@runCatching false

            val scaled = scaleDownIfNeeded(decoded, maxDimension)
            try {
                target.outputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }
            } finally {
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()
            }
            target.length() > 0L
        }.getOrDefault(false)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun evictCacheIfNeeded() {
        runCatching {
            val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?: return
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes <= MAX_CACHE_BYTES) return

            val protectedPaths = localMediaDao.getPendingLocalPaths().toSet()
            val candidates = files
                .filter { it.absolutePath !in protectedPaths }
                .sortedBy { it.lastModified() }

            for (file in candidates) {
                if (totalBytes <= CACHE_EVICT_TARGET_BYTES) break
                val size = file.length()
                if (file.delete()) {
                    totalBytes -= size
                }
            }
        }
    }

    companion object {
        private const val MEDIA_CACHE_DIR = "media_cache"
        private const val MAX_AVATAR_PX = 512
        private const val MAX_NOTE_IMAGE_PX = 2048
        private const val JPEG_QUALITY = 85
        private const val MAX_BATCH_PRESIGN_SIZE = 50
        private const val DEFAULT_URL_CACHE_MS = 15 * 60 * 1000L
        private const val URL_EXPIRY_SKEW_MS = 60 * 1000L
        private const val MAX_CACHE_BYTES = 250L * 1024 * 1024
        private const val CACHE_EVICT_TARGET_BYTES = 180L * 1024 * 1024
        private val PENDING_RETRY_DELAYS_MS = longArrayOf(800L, 1500L, 2500L)
    }
}
