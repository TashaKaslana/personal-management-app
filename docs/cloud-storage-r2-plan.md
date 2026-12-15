# Cloud Storage (Cloudflare R2 via S3 Presigned URLs) Architecture & Implementation Plan

> **Scope:** Replace device-local media file paths with **Cloudflare R2** (S3-compatible object storage) using **server-signed presigned PUT/GET URLs** across the Spring Boot API (`backend`) and Android client (`frontend`). Covers **user avatars** (preserving external Google OAuth avatar URLs), **note inline images** (`NoteBlock.Image`), **note/panel background theme images** (`NoteTheme`), and an **optional audio attachment track** (`NoteBlock.Audio`) built on the exact same storage pipeline, while preserving offline-first Room caching, `SyncEngine`, and Automerge CRDT live collaboration.

---

## 1. Architecture Decisions

| Decision | Choice | Rationale |
| :--- | :--- | :--- |
| **Storage Provider & Protocol** | **Cloudflare R2** via **AWS SDK for Java v2 (`software.amazon.awssdk:s3`)** | R2 exposes an S3-compatible API with zero egress fees, ideal for mobile media reads. AWS SDK v2 provides `S3Presigner` and `S3Client` with custom endpoint override (`https://<ACCOUNT_ID>.r2.cloudflarestorage.com`) and region `auto`. |
| **Transfer Pattern** | **Direct-to-R2 Presigned PUT (upload) & Presigned GET (download)** | Binary bytes never transit the Spring Boot server, keeping API memory/bandwidth low while the backend retains full authentication, authorization, quota, and MIME validation. |
| **Bucket Visibility** | **Private R2 Bucket** | No public bucket URLs are exposed. Every read requires a short-lived presigned GET URL gated by JWT auth and note/user access checks. |
| **Canonical Media Reference** | **`media://<mediaId>` URI scheme** (with client-generated UUIDs) | Presigned URLs expire (10–60 min) and local paths (`/data/user/0/...`) break across devices and collaborators. Storing `media://<uuid>` in `notes.content`, `notes.background_color`, `notes.crdt_state`, and `users.avatar_url` keeps database rows and Automerge CRDT history stable and portable without rewriting notes after upload. |
| **Google Avatar Compatibility** | **Hybrid `avatar_url`: `https://...` (external) OR `media://<uuid>` (R2)** | Existing Google Sign-In profile URLs (`https://lh3.googleusercontent.com/...`) continue to work untouched; user-uploaded avatars use `media://<uuid>` backed by R2. |
| **Offline-First Sync Order** | **New `SyncDomain.MEDIA(25)`** (between `NOTE(20)` and `USER(40)`) | A note created offline with an image pushes `NOTE(20)` first so `noteId` exists on the backend for ownership verification, then `MEDIA(25)` uploads the binary to R2. Avatars upload in `MEDIA(25)` before `USER(40)` syncs profile state. |
| **Backend Module Boundary** | **New `media/` domain module** + `MediaStorageClient` interface | Follows `backend/AGENTS.md` modular-monolith rules (no cross-domain `infrastructure/` imports). Wrapping S3 behind `MediaStorageClient` keeps unit and Testcontainers tests fast and completely offline. |
| **Frontend Image Loading** | **Coil 3 (`coil-compose` + `coil-network-okhttp`)** with a custom `MediaUriFetcher` | Replaces synchronous `BitmapFactory.decodeFile` on the UI thread with async downsampling, memory/disk caching, and lifecycle-aware cancellation. A custom `Fetcher` on the singleton `ImageLoader` resolves `media://<id>` via `MediaRepository` while Coil natively handles Google `https://` avatars and legacy local paths. |
| **Audio Support** | **Backend ready Day 1 (`NOTE_AUDIO`); Frontend UI in Phase 5** | Supporting `audio/*` MIME types, object key prefix, and size limits in the backend `media` module costs almost nothing upfront, while Android recording/playback (`NoteBlock.Audio`) is structured as Phase 5 on the same `MediaRepository` pipeline. |

---

## 2. Current Codebase Audit (Baseline)

### Backend (`backend/`)
* **Stack:** Spring Boot 4.1.1, Java 25, PostgreSQL, Flyway (`V1`–`V7`), Spring Security (stateless JWT), Quartz, Automerge `0.0.9`, Firebase Admin SDK `9.12.0`.
* **No media/storage module exists yet:** No S3/R2 dependency in `backend/build.gradle`, no storage config in `backend/src/main/resources/application.properties`, and no media metadata table in Flyway.
* **`V2__create_notes_and_tags.sql` & `Note.java`:**
  * `notes.content` is `JSONB` (stores `NoteContentDocument` verbatim — supports `NoteBlock.Image` and future `NoteBlock.Audio` without schema changes).
  * **Important gap:** `notes.background_color` is `VARCHAR(32)` (`@Column(name = "background_color", length = 32)`). Custom image themes (`"image:media://<uuid>"` = 50 chars) exceed 32 characters and must be widened to `TEXT` (or `VARCHAR(128)`).
* **`V7__add_firebase_auth.sql` & `User.java`:**
  * `users.avatar_url` is already `TEXT` (`length = Integer.MAX_VALUE`), ready for both Google URLs and `media://<uuid>`.
  * **Gap:** `UpdateUserRequest` only accepts `(name, username, email, roleName)` and `UserController` has no endpoint to update or clear `avatarUrl`.
* **`SecurityConfig.java`:**
  * Currently authenticates `/notes/**` and permits other routes. Must explicitly require `.authenticated()` for `/media/**` (and `/users/*/avatar`).
* **`NoteMembershipService.java` & `NoteCrdtProjector.java`:**
  * `NoteMembershipService` already exposes `contains`, `hasRole`, and `findRole` (`EDITOR` / `VIEWER`), which the new `media` module can use (alongside note ownership) to authorize presigned upload/download requests for shared notes.
  * `NoteCrdtProjector` already projects `TYPE_IMAGE = "Image"` with `KEY_URI = "uri"` and `KEY_BACKGROUND_COLOR = "backgroundColor"` — storing `media://<uuid>` works seamlessly with CRDT sync; optional `TYPE_AUDIO = "Audio"` can be added in Phase 5.

### Frontend (`frontend/`)
* **Stack:** Kotlin, Jetpack Compose, Hilt, Retrofit + Kotlinx Serialization, OkHttp `5.5.1`, Room v8 (`AppDatabase.kt`), WorkManager + HiltWork, Automerge `0.0.9`.
* **`Utils.kt`:**
  * `copyUriToNoteImageStorage()` copies picked images to `filesDir/note_images/note_<uuid>.<ext>` and returns the device-local absolute path.
  * `copyUriToAvatarStorage()` copies picked avatars to `filesDir/avatars/avatar_<userId>_<uuid>.<ext>`.
  * `downloadAvatarToStorage()` downloads external `https://` Google avatars into `filesDir/avatars/` for offline display.
  * `loadAvatarBitmap()` only decodes local paths / `content://` URIs.
* **`ProfileViewModel.kt`, `UserRepository.kt`, & `UserSyncHandler.kt`:**
  * `ProfileViewModel.uploadAvatar()` and `removeAvatar()` only mutate local Room (`userDao.updateAvatar`) and local files — avatars are never uploaded to the server (`UserSyncHandler.kt` explicitly notes: *"Preserve local avatar file path when present until server avatar upload is implemented"*).
* **`NoteRenderer.kt` & `NoteTheme.kt`:**
  * `NoteBlock.Image(id, uri)` and `NoteThemeDialog` (`"image:<path>"`) embed device-local file paths directly into note JSON and CRDT state, breaking images on other devices and for collaborators.
  * `NoteImageBlock` and `NoteThemeImage` call `BitmapFactory.decodeFile(uri)` synchronously on the composition thread and cannot resolve remote or `media://` references.
* **`BackendApi.kt`:**
  * Its `OkHttpClient` attaches `Authorization: Bearer <jwt>` to every Retrofit call. Presigned R2 PUT/GET requests **must** use a separate plain `OkHttpClient` (no `Authorization` header, otherwise R2 rejects the SigV4 signature).
* **`SyncTypes.kt` & `SyncEngine.kt`:**
  * `SyncDomain` currently defines `TAG(10)`, `NOTE(20)`, `SETTING(30)`, `USER(40)`, `FEEDBACK(50)`. Adding `MEDIA(25)` plugs directly into the existing `SyncEngine` + WorkManager pipeline.

---

## 3. End-to-End Flows

### 3.1 Upload Flow (Offline-First Image / Avatar / Optional Audio)

```mermaid
sequenceDiagram
    actor User
    participant UI as Compose UI (NoteEdit / Profile)
    participant Repo as MediaRepository + Room
    participant Sync as SyncEngine (MediaSyncHandler)
    participant API as Spring Boot (/media)
    participant R2 as Cloudflare R2 (Private Bucket)

    User->>UI: Pick image (or record audio)
    UI->>Repo: stageLocalMedia(uri, scope, noteId?)
    Repo->>Repo: Generate mediaId (UUID), compress/copy to filesDir/media_cache/<mediaId>.<ext>
    Repo->>Repo: Insert local_media (PENDING_UPLOAD) + enqueue SyncDomain.MEDIA
    Repo-->>UI: Return canonical ref "media://<mediaId>" (renders immediately from local cache)
    UI->>UI: Save "media://<mediaId>" in NoteBlock / NoteTheme / UserEntity

    Note over Sync,R2: Immediately if online, or later via WorkManager when back online
    Sync->>API: POST /media/presign-upload { id, scope, noteId?, mimeType, sizeBytes }
    API->>API: Auth + note/user access check + MIME/size validation + insert media_assets (PENDING)
    API-->>Sync: 200 OK { mediaId, uploadUrl, requiredHeaders, expiresAt }
    Sync->>R2: PUT <uploadUrl> (plain OkHttp, Content-Type + Content-Length, NO Bearer token)
    R2-->>Sync: 200 OK (ETag)
    Sync->>API: POST /media/{mediaId}/confirm
    API->>R2: HeadObject(objectKey) -> verify exists & size
    API->>API: Update media_assets status = READY (+ update users.avatar_url if AVATAR)
    API-->>Sync: 200 OK { mediaId, status: READY }
    Sync->>Repo: Mark local_media = SYNCED
```

### 3.2 Download & Display Flow (Another Device or Live Collaborator)

```mermaid
sequenceDiagram
    actor Collaborator
    participant UI as NoteImageBlock / NoteThemeImage / Avatar
    participant Repo as MediaRepository + Disk Cache
    participant API as Spring Boot (/media)
    participant R2 as Cloudflare R2

    Collaborator->>UI: Render "media://<mediaId>" (or Google "https://...")
    UI->>Repo: resolveMediaFile("media://<mediaId>")
    alt Local cache hit (filesDir/media_cache/<mediaId>.*)
        Repo-->>UI: Return local File immediately (offline-ready)
    else Cache miss
        Repo->>API: GET /media/{mediaId}/presign-download (or batch POST /media/presign-downloads)
        API->>API: Verify JWT + note membership (OWNER/EDITOR/VIEWER) or avatar access
        API-->>Repo: 200 OK { downloadUrl, expiresAt, mimeType }
        Repo->>R2: GET <downloadUrl> (plain OkHttp, NO Bearer token)
        R2-->>Repo: 200 OK (binary bytes)
        Repo->>Repo: Write atomically to filesDir/media_cache/<mediaId>.<ext>
        Repo-->>UI: Return local File -> Coil 3 renders / MediaPlayer plays audio
    end
```

---

## 4. Cloudflare R2 Prerequisites

Before testing against a real R2 bucket:

1. **Create R2 Bucket** in [Cloudflare Dashboard -> R2](https://dash.cloudflare.com/):
   * Bucket name: e.g. `personal-management-media-dev` (and separate prod bucket later).
   * Keep **Public Development URL** and **Custom Domain** **disabled** (bucket stays private).
2. **Create R2 API Token:**
   * Go to **R2 -> Manage R2 API Tokens -> Create API Token**.
   * Permissions: **Object Read & Write**, scoped strictly to the target bucket.
   * Record:
     * `R2_ACCOUNT_ID`
     * `R2_ACCESS_KEY_ID`
     * `R2_SECRET_ACCESS_KEY`
     * `R2_BUCKET_NAME`
3. **Configure `backend/.env`** (never committed to Git):
   ```properties
   R2_ENABLED=true
   R2_ACCOUNT_ID=<cloudflare-account-id>
   R2_ACCESS_KEY_ID=<r2-access-key-id>
   R2_SECRET_ACCESS_KEY=<r2-secret-access-key>
   R2_BUCKET_NAME=personal-management-media-dev
   R2_PRESIGN_PUT_TTL_SECONDS=600
   R2_PRESIGN_GET_TTL_SECONDS=1800
   ```
4. **Optional R2 Lifecycle Rule:**
   * Configure an R2 bucket rule to abort incomplete multipart uploads after 1 day (belt-and-suspenders alongside the backend Quartz cleanup job).
   * *Note:* Android OkHttp does not enforce browser CORS, so R2 CORS rules are only needed if a web client is added later.

---

## 5. Detailed Implementation Plan

### Phase 1: Backend — Database Migration, R2 Config & `media/` Module

1. **Dependency (`backend/build.gradle`)** *(approved)*:
   * Add AWS SDK v2 BOM + S3 client:
     * `implementation platform('software.amazon.awssdk:bom:2.31.x')` (latest stable)
     * `implementation 'software.amazon.awssdk:s3'`
2. **Configuration (`backend/src/main/resources/application.properties`):**
   ```properties
   # Cloud Storage (Cloudflare R2 via S3 API)
   app.storage.r2.enabled=${R2_ENABLED:false}
   app.storage.r2.account-id=${R2_ACCOUNT_ID:}
   app.storage.r2.endpoint=${R2_ENDPOINT:}
   app.storage.r2.access-key-id=${R2_ACCESS_KEY_ID:}
   app.storage.r2.secret-access-key=${R2_SECRET_ACCESS_KEY:}
   app.storage.r2.bucket=${R2_BUCKET_NAME:}
   app.storage.r2.presign-put-ttl-seconds=${R2_PRESIGN_PUT_TTL_SECONDS:600}
   app.storage.r2.presign-get-ttl-seconds=${R2_PRESIGN_GET_TTL_SECONDS:1800}
   ```
   * Derive default endpoint `https://${accountId}.r2.cloudflarestorage.com` when `endpoint` is blank (allows overriding with LocalStack/MinIO in local dev if desired).
   * Configure `S3Client` and `S3Presigner` with `Region.of("auto")`, `S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build()`.
3. **Flyway Migration (`backend/src/main/resources/db/migration/V8__add_media_storage.sql`):**
   * Widen `notes.background_color` from `VARCHAR(32)` to `TEXT` (and update `@Column(name = "background_color", length = Integer.MAX_VALUE)` in `Note.java`).
   * Create `media_assets` table:
     * `id UUID PRIMARY KEY`
     * `owner_id UUID NOT NULL REFERENCES users(id)`
     * `note_id UUID REFERENCES notes(id) ON DELETE SET NULL` (preserves row so Quartz can delete the R2 object when a note is permanently purged)
     * `scope VARCHAR(24) NOT NULL` (`AVATAR`, `NOTE_IMAGE`, `NOTE_THEME`, `NOTE_AUDIO`)
     * `object_key TEXT NOT NULL UNIQUE`
     * `mime_type VARCHAR(128) NOT NULL`
     * `size_bytes BIGINT NOT NULL`
     * `status VARCHAR(16) NOT NULL` (`PENDING`, `READY`, `DELETED`)
     * `etag VARCHAR(128)`
     * `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`, `deleted_at TIMESTAMPTZ`
     * Indexes on `(owner_id)`, `(note_id)`, `(status, created_at)`.
4. **New Backend Domain Module (`com.example.personal_management_app.media`):**
   * `enums/MediaScope.java`: `AVATAR`, `NOTE_IMAGE`, `NOTE_THEME`, `NOTE_AUDIO`.
   * `enums/MediaStatus.java`: `PENDING`, `READY`, `DELETED`.
   * `config/R2StorageProperties.java` & `config/R2StorageConfig.java`.
   * `service/MediaStorageClient.java` (interface) + `infrastructure/storage/R2MediaStorageClient.java` (AWS SDK v2 implementation) + no-op/stub fallback when `app.storage.r2.enabled=false`.
   * `service/MediaService.java`:
     * **Validation Rules:**
       * `AVATAR`: `image/jpeg`, `image/png`, `image/webp`; max **5 MB**.
       * `NOTE_IMAGE` / `NOTE_THEME`: `image/jpeg`, `image/png`, `image/webp`, `image/heic`; max **15 MB**.
       * `NOTE_AUDIO` *(optional)*: `audio/mp4`, `audio/mpeg`, `audio/ogg`, `audio/wav`, `audio/webm`; max **25 MB**.
     * **Deterministic Object Keys:**
       * `avatars/{ownerId}/{mediaId}.{ext}`
       * `notes/{noteId}/images/{mediaId}.{ext}`
       * `notes/{noteId}/themes/{mediaId}.{ext}`
       * `notes/{noteId}/audio/{mediaId}.{ext}`
     * **Authorization Rules** (calling `NoteService` / `NoteMembershipService` public APIs — never cross-domain `infrastructure/`):
       * Upload `AVATAR`: authenticated user only (`ownerId = currentUserId`).
       * Upload `NOTE_*`: `noteId` required; caller must be note `OWNER` or `EDITOR` (`VIEWER` -> `403 Forbidden`).
       * Download `AVATAR`: any authenticated user (allows rendering collaborator avatars in shared notes).
       * Download `NOTE_*`: caller must be note `OWNER`, `EDITOR`, or `VIEWER`.
       * Delete media: `ownerId == currentUserId` OR note `OWNER`.
     * **Idempotency:** If `presign-upload` is retried with an existing client-generated `id` owned by the same user in `PENDING` state, re-issue a fresh presigned PUT URL instead of failing with a duplicate PK error.
   * `controller/MediaController.java` (`/media`):
     * `POST /media/presign-upload` -> `{ id?, scope, noteId?, mimeType, sizeBytes }` -> returns `{ mediaId, mediaRef ("media://<id>"), uploadUrl, requiredHeaders, expiresAt }`.
     * `POST /media/{id}/confirm` -> runs `HeadObject` on R2 to verify upload & actual size/ETag, marks `READY`.
     * `GET /media/{id}/presign-download` -> returns `{ mediaId, downloadUrl, mimeType, sizeBytes, expiresAt }` (returns `409 Conflict` or `202` if still `PENDING` so clients can retry).
     * `POST /media/presign-downloads` -> batch presign (up to 50 `mediaIds` per call) so opening a note with many images takes a single API round-trip.
     * `DELETE /media/{id}` -> marks `DELETED` and deletes object from R2 (best-effort; Quartz cleans up on transient failure).
   * `controller/UserController.java` & `UserService.java`:
     * Add `PUT /users/{id}/avatar` (`{ "avatarUrl": "media://<id>" }` or `null` to remove) restricted to `id == currentUserId` (validates `avatarUrl` is either `null` or a `READY` `AVATAR` media asset owned by `currentUserId`, and marks the previous R2 avatar as `DELETED` for cleanup).
   * `SecurityConfig.java`:
     * Add `.requestMatchers("/media/**", "/users/*/avatar").authenticated()`.
   * `job/MediaCleanupJob.java` (Quartz):
     * Daily cleanup of stale `PENDING` rows (> 24h), `DELETED` rows, and orphaned `NOTE_*` rows where `note_id IS NULL` (permanently deleted notes), deleting the corresponding R2 objects.

---

### Phase 2: Frontend — Coil 3, Local Media Cache, `MediaApi`, & `MediaRepository`

1. **Dependencies (`frontend/gradle/libs.versions.toml` & `frontend/app/build.gradle.kts`)** *(approved)*:
   * Add Coil 3:
     * `io.coil-kt.coil3:coil-compose`
     * `io.coil-kt.coil3:coil-network-okhttp`
   * Configure a Hilt-provided singleton `ImageLoader` (registered via `SingletonImageLoader.Factory` on the `Application` class) using:
     * Plain `@Named("r2OkHttp")` `OkHttpClient` (never attaches backend JWTs to external/R2 image requests).
     * Custom `MediaUriFetcher.Factory` that intercepts `media://<mediaId>` URIs, delegates to `MediaRepository.resolveLocalFile(uri)`, and returns a `SourceFetchResult` from the cached local file.
2. **Remote API (`frontend/.../data/remote/`):**
   * Add `MediaApi.kt` and DTOs in `ApiModels.kt`:
     * `PresignUploadRequest`, `PresignUploadResponse`
     * `ConfirmMediaResponse`
     * `PresignDownloadResponse`, `BatchPresignDownloadRequest`, `BatchPresignDownloadResponse`
     * `UpdateAvatarRequest` + `PUT users/{id}/avatar` in `UserApi.kt`
   * Expose `val media: MediaApi` on `BackendApi.kt`.
   * Provide a **plain `OkHttpClient`** (e.g., `@Named("r2OkHttp")` in Hilt DI) **without** the `Authorization: Bearer` interceptor for direct R2 PUT/GET transfers (with generous read/write timeouts, e.g., 60s).
3. **Room Schema (`AppDatabase.kt` v8 -> v9):**
   * Add `LocalMediaEntity` (`local_media` table) & `LocalMediaDao`:
     * `mediaId: String` (PK, UUID)
     * `userId: String`
     * `noteId: String?`
     * `scope: String` (`AVATAR`, `NOTE_IMAGE`, `NOTE_THEME`, `NOTE_AUDIO`)
     * `mimeType: String`
     * `sizeBytes: Long`
     * `localPath: String` (inside `filesDir/media_cache/<mediaId>.<ext>`)
     * `uploadState: String` (`PENDING_UPLOAD`, `UPLOADING`, `SYNCED`, `FAILED`)
     * `createdAt: Long`, `updatedAt: Long`
   * Add Room `MIGRATION_8_9` in `DatabaseModule.kt` so existing users keep their local data.
4. **`MediaRepository.kt`:**
   * **URI helpers:** `MEDIA_URI_PREFIX = "media://"`, `isMediaRef(uri)`, `extractMediaId(uri)`.
   * **`stageImage(uri, scope, noteId?)`:**
     * Generates `mediaId = UUID.randomUUID().toString()`.
     * Decodes/resizes on `Dispatchers.IO` (max 512px for `AVATAR`, max 2048px for `NOTE_IMAGE`/`NOTE_THEME`; JPEG/WebP quality ~85%) and writes to `filesDir/media_cache/<mediaId>.jpg`.
     * Inserts `LocalMediaEntity(PENDING_UPLOAD)` and enqueues `SyncQueueCoalescer.enqueue(..., domain = SyncDomain.MEDIA, entityId = mediaId, operation = SyncOperation.CREATE)`.
     * Returns `"media://$mediaId"` immediately.
   * **`resolveLocalFile(uriOrRef)`:**
     * If `uriOrRef` is a legacy local path (`/data/...` or `file://`) -> return `File` if exists (backwards compatibility).
     * If `uriOrRef` is external `https://...` (e.g., Google avatar) -> check/download via `downloadAvatarToStorage` cache.
     * If `uriOrRef` is `media://<mediaId>`:
       1. Check `filesDir/media_cache/<mediaId>.*` -> return immediately on cache hit.
       2. On miss, coalesce concurrent requests for the same `mediaId`, request `GET /media/{mediaId}/presign-download` (or use prefetched batch cache), download via plain OkHttp to a `.tmp` file, atomically rename into `filesDir/media_cache/<mediaId>.<ext>`, and return `File`.
       3. Maintain a bounded disk cache (e.g., LRU eviction when `media_cache/` exceeds 250 MB, skipping any `PENDING_UPLOAD` files).
   * **`prefetchNoteMedia(note)`:**
     * Extracts all `media://<id>` refs from `note.backgroundColor` and `NoteContentDocument.blocks` and calls `POST /media/presign-downloads` in one batch when opening a note.
5. **`MediaSyncHandler.kt` & `SyncTypes.kt`:**
   * Add `MEDIA(25)` to `SyncDomain`.
   * Register `MediaSyncHandler` in Hilt `SyncModule`.
   * `pushTask`: reads `LocalMediaEntity`, calls `POST /media/presign-upload` -> plain OkHttp `PUT` to R2 -> `POST /media/{id}/confirm` -> marks `LocalMediaEntity.uploadState = SYNCED`.
   * Transient network errors return `SyncTaskResult.RetryableFailure` so `SyncEngine` + WorkManager retry with backoff automatically.

---

### Phase 3: Frontend — Wire Avatars, Note Images & Note Themes

1. **User Avatars (`ProfileViewModel.kt`, `UserRepository.kt`, `UserSyncHandler.kt`, `ProfileAvatarSection.kt`):**
   * `ProfileViewModel.uploadAvatar()` calls `mediaRepository.stageImage(uri, MediaScope.AVATAR)` -> gets `"media://<id>"` -> saves `"media://<id>"` in `UserEntity.avatar` and enqueues `SyncDomain.USER` (`UPDATE`).
   * `ProfileViewModel.removeAvatar()` sets `UserEntity.avatar = null` and enqueues `SyncDomain.USER` (`UPDATE`); `UserSyncHandler` calls `PUT /users/{id}/avatar` with `avatarUrl = null`.
   * `UserSyncHandler.pushTask()` syncs `avatarUrl` via `PUT /users/{id}/avatar` whenever `local.avatar` is `null` or `media://<id>` (after `MEDIA(25)` has already uploaded the file to R2).
   * `UserSyncHandler.pull()` & `UserRepository.cacheUser()`:
     * If `dto.avatarUrl` is `https://...` (Google) -> store directly or keep offline cache; Coil 3 loads and caches it automatically.
     * If `dto.avatarUrl` is `media://<id>` -> store `media://<id>` and render via Coil 3 `AsyncImage` (backed by `MediaUriFetcher`).
   * Update `ProfileAvatarSection` (and any avatar consumers like header/drawer/collaborator rows) to render with Coil 3 `AsyncImage` instead of synchronous `loadAvatarBitmap`.
2. **Note Inline Images (`NoteEditScreen.kt`, `NoteEditViewModel.kt`, `NoteRenderer.kt`):**
   * Replace `copyUriToNoteImageStorage()` with `mediaRepository.stageImage(uri, MediaScope.NOTE_IMAGE, noteId)`.
   * Insert `NoteBlock.Image(id = newNoteBlockId(), uri = "media://<mediaId>")` into CRDT/blocks.
   * Update `NoteImageBlock` in `NoteRenderer.kt`:
     * Render via Coil 3 `SubcomposeAsyncImage` / `AsyncImage(model = uri, ...)` which resolves `media://<id>` through `MediaUriFetcher` on `Dispatchers.IO`.
     * Show a subtle loading shimmer/indicator while downloading from R2 (with short retry when a collaborator's upload is still `PENDING`), and a broken-image placeholder on permanent error.
3. **Note & Panel Theme Images (`NoteTheme.kt`):**
   * Replace `copyUriToNoteImageStorage()` in `NoteThemeDialog` with `mediaRepository.stageImage(uri, MediaScope.NOTE_THEME, noteId)` -> encodes `"image:media://<mediaId>"`.
   * Update `NoteThemeImage` to render via Coil 3 `AsyncImage(model = uri, contentScale = ContentScale.Crop, ...)` (replacing synchronous `BitmapFactory.decodeFile`).
4. **Legacy Local-Path Migration (Best-Effort):**
   * When editing or syncing an existing local note that still contains `/data/user/0/...` paths in `NoteBlock.Image.uri` or `backgroundColor`, `NoteSyncHandler` can transparently stage those existing files into `MediaRepository` and rewrite their refs to `media://<mediaId>` before pushing, so old notes automatically migrate to R2.

---

### Phase 4: Verification & Testing

* **Backend Tests (`./gradlew test`):**
  * `MediaServiceTest` (unit tests with mocked `MediaStorageClient`): MIME allowlist rejection, size limit rejection, `AVATAR` vs `NOTE_*` authorization (`OWNER` / `EDITOR` / `VIEWER` / unauthorized user), idempotent `presign-upload` retry, `confirm` `HeadObject` verification.
  * `MediaControllerIntegrationTest` (Testcontainers PostgreSQL + stub `MediaStorageClient`): full `/media/presign-upload` -> `/media/{id}/confirm` -> `/media/{id}/presign-download` -> `/media/presign-downloads` -> `DELETE /media/{id}`, plus `PUT /users/{id}/avatar` and `V8__add_media_storage.sql` migration verifying long `notes.background_color` values.
  * `MediaCleanupJobTest`: verifies stale `PENDING` and orphaned `NOTE_*` assets are cleaned up.
* **Frontend Tests (`./gradlew testDebugUnitTest`):**
  * `MediaSyncHandlerTest` & `SyncEngineTest`: verifies `NOTE(20)` runs before `MEDIA(25)` and `MEDIA(25)` runs before `USER(40)`, and verifies retry behavior on transient R2 errors.
  * `MediaRepositoryTest`: verifies `media://` parsing, local cache hit/miss, and Google `https://` avatar passthrough.
* **Manual End-to-End Verification (Real R2 Dev Bucket):**
  1. Upload avatar on Device A -> verify R2 object under `avatars/{userId}/{mediaId}.jpg` -> log in on Device B -> avatar renders.
  2. Google Sign-In user -> Google `https://` avatar still renders -> replacing it with a custom photo switches to `media://<id>` in R2.
  3. Create note offline with inline image + custom theme image -> reconnect -> verify note syncs, images upload to R2, and Device B (or a collaborator in live CRDT session) renders both images.
  4. Verify `VIEWER` collaborator can download note images (`200`) but cannot presign-upload (`403`).

---

### Phase 5 (Optional): Audio Attachments (`NoteBlock.Audio`)

Because Phase 1–2 already support `MediaScope.NOTE_AUDIO` and `audio/*` MIME types (`audio/mp4`, `audio/mpeg`, `audio/ogg`, `audio/wav`, `audio/webm`, up to 25 MB), adding voice/audio notes later is isolated to the note block & UI layer:

1. **Shared Note & CRDT Schema:**
   * Add `NoteBlock.Audio(override val id: String, val uri: String, val durationMs: Long = 0L, val title: String = "")` to `NoteRenderer.kt`.
   * Add `TYPE_AUDIO = "Audio"` + `KEY_DURATION_MS` / `KEY_TITLE` projection to `NoteCrdtDocument.kt` (frontend) and `NoteCrdtProjector.java` (backend).
2. **Android Recording & Playback:**
   * Add `<uses-permission android:name="android.permission.RECORD_AUDIO" />` to `AndroidManifest.xml` with runtime permission prompt.
   * Record using Android `MediaRecorder` (`MPEG_4` + `AAC`, `.m4a`, `audio/mp4`) directly into `filesDir/media_cache/<mediaId>.m4a`, then stage via `MediaRepository.stageAudio(...)` -> returns `"media://<mediaId>"`.
   * Play from the resolved local cached file using Android `MediaPlayer` (zero new dependencies) inside a compact `NoteAudioBlock` composable (play/pause, seek bar, duration).
3. **Optional Dependency Alternative:**
   * If streaming long audio before full download is ever desired, `androidx.media3:media3-exoplayer` can play the presigned GET URL directly while caching in the background.

---

## 6. Approved Dependencies & Pre-Implementation Checklist

* **Backend Dependency (Approved):** `software.amazon.awssdk:bom` + `software.amazon.awssdk:s3` in `backend/build.gradle`.
* **Frontend Dependency (Approved):** Coil 3 (`io.coil-kt.coil3:coil-compose` + `io.coil-kt.coil3:coil-network-okhttp`) in `frontend/gradle/libs.versions.toml` and `frontend/app/build.gradle.kts`, with a custom `MediaUriFetcher` for `media://<id>`.
* **Audio Scope (Included as Phase 5):** Backend supports `NOTE_AUDIO` (`audio/*`) from Phase 1; Android `NoteBlock.Audio` recording & playback is included as Phase 5.
* **Live R2 Testing Prerequisite:** Create the private Cloudflare R2 dev bucket & scoped API token and populate `R2_*` keys in `backend/.env` (Section 4) before running live end-to-end verification.
