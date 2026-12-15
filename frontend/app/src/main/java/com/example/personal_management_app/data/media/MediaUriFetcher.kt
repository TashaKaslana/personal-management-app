package com.example.personal_management_app.data.media

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.example.personal_management_app.data.repositories.MediaRepository
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.IOException

/**
 * Custom Coil 3 [Fetcher] that resolves canonical `media://<uuid>` URIs via [MediaRepository]
 * (local disk cache hit or presigned GET download from Cloudflare R2).
 */
class MediaUriFetcher(
    private val mediaUri: String,
    private val mediaRepository: MediaRepository
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val file = mediaRepository.resolveLocalFile(mediaUri)
            ?: throw IOException("Unable to resolve media asset: $mediaUri")
        return SourceFetchResult(
            source = ImageSource(
                file = file.toOkioPath(),
                fileSystem = FileSystem.SYSTEM
            ),
            mimeType = MediaRef.mimeForExtension(file.extension),
            dataSource = DataSource.DISK
        )
    }

    class Factory(
        private val mediaRepository: MediaRepository
    ) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != "media") return null
            return MediaUriFetcher(data.toString(), mediaRepository)
        }
    }
}
