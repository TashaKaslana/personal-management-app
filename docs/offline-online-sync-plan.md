# Offline-Online Sync Architecture & Implementation Plan

> **Scope:** Design a reusable, domain-agnostic offline-online sync engine for the Android app (`frontend`), starting with the **Note** domain (including collaboration support) and structured to scale cleanly to `Tag`, `Setting`, `User/Profile`, and `Feedback`.

---

## 1. Architecture Decisions

| Decision | Choice | Rationale |
| :--- | :--- | :--- |
| **Write Strategy** | **Local-First (Outbox Pattern)** | Single code path (no race conditions between online & offline paths). Writes always commit atomically to Room + `sync_queue`, and immediately trigger a flush when online. |
| **Collaboration Compatibility** | **Optimistic Locking (`@Version`) + Conflict Copy** | Works cleanly with collaborators: when online, outbox flushes sub-second; when offline or concurrent edits occur, backend returns `409 Conflict` (`StaleNoteVersionException`), and the client preserves both versions via a Conflict Copy + user notification. |
| **Backend Changes** | **Deferred to another branch (`TODO(backend)`)** | Frontend will be built against the target contract (client-UUID / idempotency on create) with explicit `TODO(backend)` markers so nothing is forgotten when implementing the backend branch. |
| **Background Sync** | **In-app first, `WorkManager` as Final Component** | Start with `ConnectivityManager.NetworkCallback` + in-app `SyncEngine` triggered on reconnect/session start. Add `WorkManager` in the final phase for killed-app durability. |

### Why Local-First Works Well with Collaboration
1. **Online feels real-time**: Every local mutation triggers an immediate outbox flush when connected, so collaborators still receive updates right away and `409 Conflict` is caught immediately.
2. **Offline is never blocked**: Users can create, edit, pin, archive, set reminders, or delete notes with zero network errors; all changes persist in Room and queue with their `baseVersion`.
3. **Zero lost edits on concurrent changes**: Because the backend enforces JPA `@Version` on `PUT /notes/{id}`, a stale offline edit can never silently overwrite a collaborator's newer edit.
4. **Role-aware handling**: Backend `NoteService` distinguishes `OWNER` vs `EDITOR` collaborators. If a collaborator's access is revoked (`403`) while they edited offline, the sync handler rescues their edits into a personal copy instead of dropping them.

---

## 2. Current Codebase Audit (Baseline)

### Backend (`backend/`)
* `Note.java`: Has `@Version private long version`, `createdAt`, `updatedAt`, `archivedAt`, `deletedAt`, `reminderAt`, `pinned`.
* `NoteDto.java`: Exposes `version`.
* `UpdateNoteRequest.java`: Requires `@NotNull @PositiveOrZero Long version`.
* `NoteService.java`: Checks `request.getVersion() != note.getVersion()` on `updateNote` and throws `StaleNoteVersionException` -> `NoteSpecificExceptionHandler` returns **HTTP 409 Conflict**.
* `NoteService.java`: Lifecycle mutations (`setPinned`, `setArchived`, `setReminder`, `clearReminder`, `deleteNote`, `restoreNote`) do not require a `version` in the request body, **but they still increment `@Version` in PostgreSQL** when saving `Note`.

### Frontend (`frontend/`)
* `NoteEntity.kt`: Missing `serverVersion`, `syncState`, and local metadata.
* `NoteRepository.kt`:
  * Stores `versions` in an **in-memory `mutableMapOf<String, Long>()`** (lost on process death).
  * Uses **ad-hoc `SharedPreferences("pending_note_deletes")`** for pending deletes, pending reminders, and synced IDs — not transactional with Room and not reusable across domains.
  * `saveDraft`, `pin`, `archive`, `restore`, `deleteForever`, `emptyTrash` fail with `IOException` when offline.
* `NoteApi.kt`:
  * **Existing bug to fix**: `getNotesByUserId` has `@GET("notes")` with `@Path("userId") userId: String` (missing `{userId}` in path; backend has `@GetMapping("/user/{userId}")` and `@GetMapping`).
* `AppDatabase.kt`: Room v3 (`NoteEntity`, `TagEntity`, `UserEntity`, `FeedbackEntity`).

---

## 3. Core Sync Architecture (Domain-Agnostic)

```mermaid
flowchart TD
    UI["Compose UI / ViewModel"] --> Repo["Domain Repository (e.g. NoteRepository)"]
    Repo -->|"Single Room Transaction"| DB[("Room DB: Domain Table + sync_queue")]
    DB -->|"Flow<List<Entity>>"| UI
    Repo -->|"If online, trigger"| Engine["SyncEngine (Mutex-serialized)"]
    Net["ConnectivityObserver (NetworkCallback)"] -->|"Offline -> Online"| Engine
    Session["SessionManager"] -->|"Login / App Start"| Engine
    Engine -->|"Dispatch by domain"| NoteH["NoteSyncHandler"]
    Engine -->|"Future domains"| OtherH["Tag / Setting / Profile Handlers"]
    NoteH <--> API["BackendApi (Retrofit)"]
    NoteH -->|"SyncEvent (Conflict / Error)"| UI
```

### 3.1 `ConnectivityObserver`
* Wraps Android `ConnectivityManager.registerDefaultNetworkCallback(...)`.
* Exposes `val isOnline: StateFlow<Boolean>` (checks `NET_CAPABILITY_INTERNET` and `NET_CAPABILITY_VALIDATED`).
* Emits transitions so `SyncEngine` automatically triggers a sync pass whenever the device moves from offline -> online.

### 3.2 `SyncQueueEntity` & `SyncQueueDao` (Room Outbox Table)
Add `sync_queue` table to `AppDatabase` (bump DB version to `4`):

| Column | Type | Purpose |
| :--- | :--- | :--- |
| `id` | `Long` (PK, autoGenerate) | FIFO ordering of queued operations |
| `userId` | `String` | Isolates queues per authenticated user |
| `domain` | `String` (`SyncDomain`: `NOTE`, `TAG`, `SETTING`, `USER`, `FEEDBACK`) | Routes task to the right `DomainSyncHandler` |
| `entityId` | `String` | ID of the affected local/remote entity |
| `operation` | `String` (`SyncOperation`: `CREATE`, `UPDATE`, `DELETE`, `RESTORE`, `DELETE_FOREVER`, `PIN`, `ARCHIVE`, `REMINDER`, `EMPTY_TRASH`) | Action to execute on server |
| `payloadJson` | `String?` | Optional serialized operation payload (e.g. reminder value, pin boolean) or `null` if handler reads latest entity from Room |
| `baseVersion` | `Long?` | Server version at the time the local edit started |
| `status` | `String` (`PENDING`, `IN_PROGRESS`, `FAILED`, `CONFLICT`) | Execution state |
| `retryCount` | `Int` | For retry limits / backoff |
| `lastError` | `String?` | Diagnostic message for debugging / UI |
| `createdAt` | `Long` | Timestamp enqueued |
| `updatedAt` | `Long` | Last attempt / coalesce timestamp |

### 3.3 Queue Coalescing Rules (Per `userId + domain + entityId`)
When enqueueing a new task for an entity that already has `PENDING` tasks:
1. **`CREATE` + `UPDATE` (or `PIN`/`ARCHIVE`/`REMINDER`)** -> Keep single `CREATE` (handler reads latest entity snapshot from Room when pushing).
2. **`CREATE` + `DELETE` / `DELETE_FOREVER`** -> Remove the queued `CREATE` and delete locally (entity never existed on server -> zero network calls).
3. **`UPDATE` + `UPDATE`** -> Keep single `UPDATE`, preserving the **original `baseVersion`** and updating `updatedAt`.
4. **`DELETE` + `RESTORE`** -> Cancel pending `DELETE` if not yet sent; otherwise enqueue `RESTORE`.

### 3.4 `DomainSyncHandler` & `SyncEngine`
* `interface DomainSyncHandler`:
  * `val domain: SyncDomain`
  * `val priority: Int` (e.g. `TAG = 10`, `NOTE = 20`, `SETTING = 30` so dependencies sync first)
  * `suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult`
  * `suspend fun pull(userId: String)`
* `SyncEngine`:
  * Serialized with a `Mutex` (replaces/extends `RepositoryRequests` coordination) and cancels cleanly if `SessionManager.sessionState` changes.
  * Execution order per sync cycle:
    1. **Push phase**: Process `PENDING` tasks ordered by `(domain.priority, id ASC)`.
    2. **Pull phase**: Call `handler.pull(userId)` to fetch server changes and merge into Room without clobbering dirty local rows.
  * **Error classification**:
    * `IOException` / timeout / `5xx`: Keep `PENDING`, increment `retryCount`, stop current cycle (device is effectively offline/server down).
    * `401 Unauthorized`: Pause sync and surface auth refresh/re-login event.
    * `409 Conflict` / `404` / `403`: Delegated to `DomainSyncHandler` for domain-specific resolution.
  * Exposes `val events: SharedFlow<SyncEvent>` for UI notifications (e.g., `NoteConflictCopyCreated`, `SyncFailed`, `SyncCompleted`).

---

## 4. Note Domain Sync Design

### 4.1 `NoteEntity` Schema Updates
Extend `NoteEntity` with persistent sync metadata:
```kotlin
enum class SyncState {
    SYNCED,
    PENDING_CREATE,
    PENDING_UPDATE,
    PENDING_DELETE,
    CONFLICT
}
```
Add fields to `NoteEntity`:
* `serverVersion: Long? = null` — Strictly server-owned (`null` until created on server). **Never incremented locally.**
* `syncState: SyncState = SyncState.SYNCED`
* `updatedAtLocal: Long = System.currentTimeMillis()`
* `isConflictCopy: Boolean = false` — Optional flag to render a "Conflict copy" badge in the UI.

> **Cleanup:** Remove `private val versions = mutableMapOf<String, Long>()` and `SharedPreferences("pending_note_deletes")` from `NoteRepository`.

### 4.2 Local-First Write Flow (Notes)
For every mutation (`saveDraft`, `pin`, `setArchived`, `setReminder`, `delete`, `restore`, `deleteForever`, `emptyTrash`):
1. Run `db.withTransaction { ... }`:
   * Write the updated `NoteEntity` to `NoteDao` with appropriate `syncState` (`PENDING_CREATE` / `PENDING_UPDATE` / `PENDING_DELETE`).
   * Coalesce & insert the corresponding `SyncQueueEntity` in `SyncQueueDao` (storing `baseVersion = existing.serverVersion`).
2. Update `ReminderScheduler` immediately from local state (so alarms work even offline).
3. If `connectivityObserver.isOnline.value`, trigger `syncEngine.triggerSync()` (non-blocking or awaited on `NoteEditScreen` back-press if desired).

### 4.3 Version Comparison & Conflict Resolution Matrix
When `NoteSyncHandler` pushes a dirty note (`PUT /notes/{id}` with `version = local.serverVersion`):

| Case | Trigger | Resolution |
| :--- | :--- | :--- |
| **1. Clean Push** | `PUT /notes/{id}` returns `200 OK` | Save returned `NoteDto` (`serverVersion = dto.version`, `syncState = SYNCED`) and remove queue task. |
| **2. Fast-Forward Pull** | During `pull()`, `remote.version > local.serverVersion` and `local.syncState == SYNCED` | Silently update local Room row with `remote` and update `ReminderScheduler`. |
| **3. Version Mismatch — Identical Content** | `PUT` returns `409` (or pre-fetch shows `remote.version > local.serverVersion`), and after fetching `GET /notes/{id}`: title, content, styles, background, and tags match | No content conflict (e.g. a collaborator or another device only toggled pin/archive/reminder, which bumped `@Version`). Rebase `local.serverVersion = remote.version`, merge non-conflicting metadata, and retry `PUT` (or mark `SYNCED`). |
| **4. Version Mismatch — Conflicting Content** | `PUT` returns `409` and `GET /notes/{id}` has different title/content/styles/background/tags | 1. Overwrite original `noteId` in Room with the **server version** (`syncState = SYNCED`).<br>2. Create a **local Conflict Copy** (`id = UUID.randomUUID()`, `title = "${local.title} (Conflict Copy)"`, `serverVersion = null`, `syncState = PENDING_CREATE`, `isConflictCopy = true`) and enqueue a `CREATE` task for it.<br>3. Remove the failed `UPDATE` task.<br>4. Emit `SyncEvent.NoteConflictCopyCreated(originalId, copyId, title)` to inform the user. |
| **5. Deleted Remotely (`404`)** | `PUT` returns `404` while local note has unsynced edits | Save local edits as a new copy (`PENDING_CREATE`, new UUID), remove stale original row & `UPDATE` task, and emit `SyncEvent.NoteRestoredAsCopy`. |
| **6. Access Revoked (`403`)** | Collaborator's edit/action returns `403 Forbidden` | Save local edits as a personal copy owned by current user (`PENDING_CREATE`, new UUID), remove revoked shared note & failed task, and emit `SyncEvent.NoteAccessRevokedCopyCreated`. |

### 4.4 Pull / Refresh Merge Rules
When `NoteSyncHandler.pull(userId)` fetches remote active + trashed notes:
* **Never overwrite** any local note whose `syncState != SYNCED` (or that still has pending tasks in `sync_queue`).
* For local notes with `syncState == SYNCED`:
  * If present in remote -> upsert with `syncState = SYNCED`, `serverVersion = dto.version`.
  * If missing from remote -> delete locally and cancel `ReminderScheduler` alarm.
* For local notes with `syncState == PENDING_CREATE` -> keep untouched until pushed.

---

## 5. Backend Contract & `TODO(backend)` Checklist

Since backend changes will be implemented in a separate branch, the frontend will target these contracts and track them with `TODO(backend)` comments:

* [ ] **`TODO(backend)` — Client-Generated UUID / Idempotent Create on `POST /notes` (and `POST /notes/bulk`)**
  * Allow optional `UUID id` in `CreateNoteRequest` (or an `Idempotency-Key` header).
  * If a note with that `id` (owned by the current user) already exists, return the existing `NoteDto` (idempotent retry) instead of creating a duplicate.
  * *Benefit*: Eliminates duplicate notes on flaky networks and avoids remapping `localId -> serverId` across Room, `sync_queue`, and `ReminderScheduler`.
  * *(Interim note: until this backend branch is merged, `NoteSyncHandler` on `CREATE` should still handle the case where `created.id != local.id` by remapping the Room row + queue references + reminder alarm inside a transaction.)*
* [ ] **`TODO(backend)` — Route consistency for user notes**
  * Verify whether frontend should call `GET /notes` (all visible notes including shared/collaborated notes) vs `GET /notes/user/{userId}`. Fix `NoteApi.getNotesByUserId` accordingly.
* [ ] **`TODO(backend)` — Optional future enhancement: Delta Sync (`GET /notes?updatedAfter=...`)**
  * Currently `pull()` fetches all active + trashed notes. Adding `updatedAfter` + tombstone IDs later will reduce bandwidth as note count grows.
* [ ] **`TODO(backend)` — Optional future enhancement: Explicit version on lifecycle endpoints**
  * Currently `PATCH /pin`, `PATCH /archive`, `PUT /reminder` bump `@Version` without checking `version`. Documented and handled via Case 3 (content-equality rebase) above.

---

## 6. Phased Implementation Plan

### Phase 1: Core Sync Infrastructure (Domain-Agnostic)
1. Create `ConnectivityObserver` (`core/network/ConnectivityObserver.kt`) and bind via Hilt.
2. Create `SyncDomain`, `SyncOperation`, `SyncStatus`, `SyncQueueEntity`, `SyncQueueDao` (`data/local/sync/`).
3. Register `SyncQueueEntity` in `AppDatabase` (bump version to `4`) and provide `SyncQueueDao` in `DatabaseModule`.
4. Create `DomainSyncHandler`, `SyncEvent`, and `SyncEngine` (`data/sync/`), wired to `SessionManager` and `ConnectivityObserver`.

### Phase 2: Note Schema & Local-First Repository
1. Add `SyncState`, `serverVersion`, `updatedAtLocal`, `isConflictCopy` to `NoteEntity` and add `RoomConverters` for `SyncState`.
2. Add transactional DAO helpers in `NoteDao` (e.g., querying by `syncState`, updating sync state/version, remapping IDs if needed).
3. Refactor `NoteRepository` to Local-First + Outbox:
   * Replace online-only writes with transactional Room + `SyncQueueDao` writes + `syncEngine.triggerSync()`.
   * Remove in-memory `versions` map and `SharedPreferences("pending_note_deletes")`.
   * Fix `NoteApi.getNotesByUserId` route.

### Phase 3: `NoteSyncHandler` & Conflict Resolution
1. Implement `NoteSyncHandler : DomainSyncHandler`:
   * Push `CREATE`, `UPDATE`, `DELETE`, `RESTORE`, `DELETE_FOREVER`, `PIN`, `ARCHIVE`, `REMINDER`, `EMPTY_TRASH`.
   * Implement `409 Conflict` / version-mismatch flow: fetch remote -> compare content -> rebase or create Conflict Copy -> emit `SyncEvent`.
   * Implement `404` and `403` rescue-as-copy flows.
   * Implement safe `pull()` that respects local dirty rows and updates `ReminderScheduler`.
   * Add `TODO(backend)` annotations at the `CREATE` idempotency / client-UUID boundary.

### Phase 4: UI & UX Feedback (Note Domain)
1. Collect `SyncEngine.events` at app/screen level (`MainLayout` / `NoteScreen` / `NoteEditScreen`) to show Snackbar/Banner notifications for conflicts and offline queuing.
2. Add subtle sync indicators on `NoteCard` (pending upload icon, conflict copy badge).
3. Update `NoteEditScreen` back-press save so offline saves succeed immediately without blocking navigation.

### Phase 5: Expand to Other Domains
1. **`TagSyncHandler`** (`priority = 10`, runs before `NOTE` so offline-created tags exist on server before notes referencing them are pushed).
2. **`SettingSyncHandler`** (`priority = 30`, last-write-wins or field-level merge).
3. **`User/Profile`** & **`Feedback`** handlers as needed.

### Phase 6 (Final Component): `WorkManager` Background Sync
1. Add `androidx.work:work-runtime-ktx` + `androidx.hilt:hilt-work` dependencies.
2. Create `SyncWorker(CoroutineWorker)` that invokes `SyncEngine.syncAll()`.
3. Enqueue unique work (`ExistingWorkPolicy.KEEP`) with `Constraints(requiredNetworkType = NetworkType.CONNECTED)` and exponential backoff whenever tasks are added to `sync_queue`.

---

## 7. Verification & Test Scenarios

- [ ] **Offline Create -> Online Sync**: Create note offline -> restart app -> verify note & queue persist -> go online -> note syncs with `serverVersion = 0`, `syncState = SYNCED`.
- [ ] **Offline Edit -> Clean Push**: Edit synced note offline -> go online -> `PUT /notes/{id}` succeeds -> `serverVersion` increments, `syncState = SYNCED`.
- [ ] **Offline Edit + Collaborator Edit -> Conflict Copy**: Edit note offline (v2) while another device/collaborator updates server to v3 with different content -> go online -> `409` -> original note updated to v3, local edits saved as `"{title} (Conflict Copy)"` and pushed, user notified.
- [ ] **Offline Edit + Remote Metadata Change -> Rebase**: Edit note offline (v2) while another device only pins it (v3, same content) -> go online -> rebase to v3 and push without creating a conflict copy.
- [ ] **Offline Create + Offline Delete -> Coalesce No-Op**: Create and delete a note while offline -> queue entry cancels out, zero API calls made on reconnect.
- [ ] **Collaborator Revoked Offline (`403`)**: Edit shared note offline after owner revokes access -> go online -> `403` -> edits rescued to personal copy, user notified.
- [ ] **Account Switch**: Pending tasks for User A do not execute or leak when logged into User B.
