# Live Collaboration Architecture & Implementation Plan (Note Domain)

> **Scope:** Design real-time collaborative editing for the **Note** domain (including **Tag** behavior between owners and collaborators), using **Ably** (WebSocket pub/sub + presence) with **backend-signed token authentication**, **frontend version-based conflict handling**, and full compatibility with the existing **Local-First Offline-Online Sync Engine** (`docs/offline-online-sync-plan.md`).

---

## 1. Current Codebase Audit (Baseline)

A significant portion of the data model and offline sync infrastructure already exists and can be built upon directly:

### Backend (`backend/` — Spring Boot, PostgreSQL, Flyway, JWT)
* **Collaboration persistence & REST API already exist:**
  * `NoteCollaborator` (`note_collaborators` table) with `CollaboratorRole` (`EDITOR`, `VIEWER`).
  * `NoteCollaborationService` & `NoteCollaboratorController` (`/notes/{id}/collaborators`: `GET`, `PUT /{userId}?role=...`, `DELETE /{userId}`).
  * `NoteCollaborationService` locks the note and calls `NoteService.advanceSharingVersion(noteId)` (`PESSIMISTIC_FORCE_INCREMENT`) whenever membership changes.
  * `NoteRepository.VISIBLE` already returns shared notes (`createdBy = :actor` or member in `note_collaborators` with `deletedAt IS NULL`) across list/search queries.
* **Optimistic locking & role enforcement already exist:**
  * `Note` has `@Version private long version` and `content` stored as PostgreSQL `jsonb` (`NoteContentDocument`).
  * `NoteService.updateNote` enforces `OWNER` vs `EDITOR` (`updateEditorFields`: only `title`, `content`, `backgroundColor`, `titleStyle`, `contentStyle`) and throws `StaleNoteVersionException` (**HTTP 409**) when `request.version != note.version`.
* **Gaps to address for Live Collaboration:**
  1. `NoteDto` does not expose `accessRole` (`OWNER` / `EDITOR` / `VIEWER`) or collaborator summary (only `createdBy`), so FE cannot distinguish `EDITOR` from `VIEWER`.
  2. `GET /notes/{id}/collaborators` currently calls `notes.requireOwner(noteId)`, preventing collaborators from viewing who else is on the note (needed for presence/avatar display).
  3. **Tag ownership mismatch (see Section 3):** `Tag` is per-user (`owner_id`), `NoteTag` is `(note_id, tag_id)`, and `NoteService.toDtoWithTags(note)` currently leaks all owner tags into `NoteDto.tags` for collaborators, while `NoteTagService` restricts all tag mutations to `ownedNote(noteId)`.
  4. No Ably SDK or realtime token-signing endpoint exists yet.
  5. `SecurityConfig` currently only requires authentication on `/notes/**`; any new realtime auth endpoint must live under `/notes/**` or be explicitly added to `SecurityConfig`.

### Frontend (`frontend/` — Android, Kotlin, Jetpack Compose, Room, Hilt, Retrofit)
* **Offline-Online Sync & Conflict foundation already exists:**
  * `SyncEngine`, `NoteSyncHandler`, `NoteConflictResolver`, `TagSyncHandler`, `ConnectivityObserver`.
  * `NoteCollaboratorApi` is already defined in Retrofit, but not yet wired to a Repository, ViewModel, or UI.
  * `NoteContentDocument` (`NoteRenderer.kt`) is **block-based**, where every `NoteBlock` (`Text`, `Checkbox`, `Image`, `ModelBox`) has a **stable `id: String`** (`newNoteBlockId()`). This makes block-level live merging on FE very clean.
* **Gaps to address for Live Collaboration:**
  1. `NoteEntity` stores `userId = loggedInUid` (not `ownerId`) and has no `accessRole` field.
  2. `NoteEntity.tags` stores `List<String>` (tag names only) and looks up colors from the current user's local `TagEntity` table (`NoteEditScreen.kt`). Shared notes with another user's tags will lose colors and break tag-ID resolution (`NoteSyncHandler.resolveTagIds`).
  3. `NoteEditViewModel` loads the note as a one-shot snapshot (`noteRepository.get(noteId)`), does not observe live Room/remote updates, and only persists on back-press (`saveDraft()`).
  4. `NoteEditScreen` sets `readOnly = note.archivedAt != null || note.deletedAt != null` — it does not yet enforce `VIEWER` read-only mode or hide owner-only actions (`Pin`, `Archive`, `Reminder`, `Trash`, `Share`) for collaborators.
  5. No Ably Android SDK (`io.ably:ably-android`) or Share/Collaborator management UI exists yet.

---

## 2. High-Level Architecture

Live editing uses a **Hybrid Realtime + Authoritative Checkpoint** model:
* **Fast path (Live Collaboration):** Keystrokes, block edits, and presence flow over **Ably WebSocket** (`FE <-> Ably <-> FE`) for sub-100ms latency without hammering PostgreSQL on every keystroke.
* **Authoritative path (Persistence & Version Truth):** Clients persist debounced checkpoints to **Backend REST (`PUT /notes/{id}`)** with optimistic locking (`@Version`). After DB commit, the **backend** publishes a lightweight `note.committed` event to Ably so all connected devices stay synchronized with the canonical `serverVersion`.
* **Security:** The Android app **never** holds an Ably API Key. Backend issues short-lived, HMAC-signed **Ably `TokenRequest`s** scoped to the exact note channel and user role.

```mermaid
sequenceDiagram
    participant FE_A as Android Client A (Owner/Editor)
    participant BE as Spring Boot Backend
    participant DB as PostgreSQL (@Version)
    participant Ably as Ably Realtime Cloud
    participant FE_B as Android Client B (Editor/Viewer)

    Note over FE_A,BE: 1. Auth & Channel Capability Grant
    FE_A->>BE: POST /notes/{id}/realtime/token (JWT Bearer)
    BE->>DB: Verify JWT + Note visibility + CollaboratorRole
    BE-->>FE_A: Signed Ably TokenRequest (clientId=userA, cap=pub+sub+presence, ttl=15m)
    FE_A->>Ably: Connect & attach channel "note:{id}" using TokenRequest
    FE_B->>BE: POST /notes/{id}/realtime/token (JWT Bearer)
    BE-->>FE_B: Signed Ably TokenRequest (VIEWER: sub+presence only)
    FE_B->>Ably: Connect & attach channel "note:{id}"

    Note over FE_A,FE_B: 2. Live Editing (FE <-> Ably <-> FE)
    FE_A->>Ably: Publish "op.patch" (baseVersion=5, liveSeq=1, blockId, delta)
    Ably-->>FE_B: Deliver "op.patch"
    FE_B->>FE_B: Version check + Block merge + UI update

    Note over FE_A,DB: 3. Debounced Checkpoint Commit (Authoritative Persistence)
    FE_A->>BE: PUT /notes/{id} (version=5, full NoteContentDocument)
    BE->>DB: Optimistic lock check (version==5) -> commit version=6
    BE->>Ably: Server REST publish "note.committed" (version=6, updatedBy=userA)
    BE-->>FE_A: 200 OK (NoteDto v6)
    Ably-->>FE_B: Deliver "note.committed" (version=6)
    FE_B->>FE_B: Fast-forward or 3-way rebase to v6
```

---

## 3. Tag Domain Semantics (Owner vs. Member) — **Decision: Option B (Per-User Personal Tags)**

Because `Tag` in this codebase is **per-user** (`tags.owner_id`, unique `(owner_id, name)`), we adopt the **Google Keep / Gmail label model (Option B — Per-User Personal Tags)**:

* **If Owner sets a tag:** The tag is private to the owner. Collaborators do **not** see the owner's personal tags and are never affected by the owner's tag taxonomy.
* **If a Member sets a tag:** Any collaborator (`EDITOR` or `VIEWER`) can attach or detach **their own** personal tags to a shared note and filter shared notes in their own `TagScreen`.
* **No version bump or live broadcast:** Tag mutations are user-private — they do **not** increment `Note.version`, do **not** trigger `409 Conflict` against live editors, and do **not** broadcast over Ably.

### Why Option B fits this codebase cleanly
1. **Zero PostgreSQL schema migration:** `Tag` already has `owner_id`, and `NoteTag` is `(note_id, tag_id)`. A single note can safely link to Owner's tag `"Work"` (`owner_id = ownerA`) and Member's tag `"Project X"` (`owner_id = memberB`) with zero collision.
2. **Eliminates cross-user tag conflicts during live editing:** Owner tagging a note never collides with an `EDITOR` typing in the note.
3. **Matches existing Frontend assumptions:** `NoteEntity.tags`, `TagDao.getTagByName(userId, name)`, and `NoteEditScreen` color lookup already assume tags belong to the currently signed-in user.

### Exact changes required for Option B
* **Backend (`NoteTagService` & `NoteRepository`):**
  * Change `NoteTagService.ownedNote(noteId)` -> `visibleNote(noteId)` (allow `OWNER`, `EDITOR`, and `VIEWER` to tag any non-deleted note visible to them using **their own** `Tag`s where `tag.ownerId == actor`).
  * Update `NoteTagService.findTagsByNote(noteId)` & `findTagsByNoteIds(noteIds)` to filter by `tag.ownerId == actor` so each user only receives their own tags in `NoteDto.tags`.
  * Update `NoteTagService.replaceTags(noteId, tagIds)` to only delete/replace `NoteTag` rows where `noteTag.tag.ownerId == actor` (never deleting another user's tags on the same note).
  * Update `NoteRepository.searchActive` so `LOWER(t.name) LIKE ...` only matches tags where `t.ownerId = :actor` (prevents leaking another user's private tag names via search).
  * Update `NoteService.updateNote` so `EDITOR` (and `OWNER`) can pass `tagIds` — which only replaces `actor`'s own tags.
  * When a collaborator is removed (`NoteCollaborationService.removeCollaborator`), delete that user's `NoteTag` links on that note.
* **Frontend:**
  * Collaborators can tag shared notes using the existing tag picker with no Room schema changes for tags.
  * Update `NoteConflictResolver.hasSameContent` to exclude `tags` from content-conflict comparison (since tags are user-scoped).

---

## 4. Security & Ably Token Authentication (Backend-Signed)

### 4.1 Why Token Auth (Signed `TokenRequest`)
* The Ably Root API Key (`ABLY_API_KEY`) stays **strictly on the Spring Boot backend** (injected via environment variable / `application.yml`).
* The Android app requests a signed `TokenRequest` from the backend using its existing JWT Bearer token.
* Ably's servers verify the HMAC signature of the `TokenRequest` and issue a scoped Ably Token.

### 4.2 Channel Naming & Capability Matrix

| Channel Pattern | Purpose | `OWNER` Capability | `EDITOR` Capability | `VIEWER` Capability |
| :--- | :--- | :--- | :--- | :--- |
| `note:{noteId}` | Live ops, presence (active users & caret block), committed version notifications | `subscribe`, `publish`, `presence`, `history` | `subscribe`, `publish`, `presence`, `history` | `subscribe`, `presence`, `history` *(NO `publish`)* |
| `user:{userId}` | Personal inbox: invited to a note, role changed, access revoked | `subscribe` *(only backend publishes)* | `subscribe` | `subscribe` |

### 4.3 Token Endpoint Contract
* **Endpoint:** `POST /notes/{id}/realtime/token` (automatically protected by `.requestMatchers("/notes/**").authenticated()` in `SecurityConfig`).
* **Backend Validation Steps:**
  1. Extract `actor = currentUserProvider.getCurrentUserId()`.
  2. Load `Note` and verify `deletedAt == null`.
  3. Resolve `role`:
     * `actor == note.createdBy` -> `OWNER`
     * else query `NoteMembershipService` -> `EDITOR` or `VIEWER`
     * else throw `403 Forbidden` / `404 Not Found`.
  4. Build Ably `TokenParams`:
     * `clientId = actor.toString()` (prevents client identity spoofing in presence/messages).
     * `ttl = 15 * 60 * 1000` (15 minutes; Ably SDK auto-renews via `authCallback`).
     * `capability = JSON` restricted to `note:{id}` (and `user:{actor}` with `subscribe` only).
  5. Sign with `AblyRest.auth.createTokenRequest(tokenParams, null)` and return the `TokenRequest` JSON.

### 4.4 Revocation & Role Downgrade Enforcement
When the owner calls `DELETE /notes/{id}/collaborators/{userId}` or downgrades `EDITOR -> VIEWER` via `PUT /notes/{id}/collaborators/{userId}`:
1. Backend updates `note_collaborators` and bumps `Note.version` (`advanceSharingVersion`).
2. **After transaction commit** (`TransactionSynchronizationManager.registerSynchronization(afterCommit)`), backend publishes a server-signed control event via `AblyRest`:
   * On `note:{id}` and `user:{targetUserId}`: `{ type: "access.changed", noteId, targetUserId, newRole: "VIEWER" | null, version }`.
3. **Frontend reaction:**
   * If `newRole == null`: immediately detach `note:{id}`, rescue any unsaved local edits into a personal copy (reusing `NoteConflictResolver.buildRescuedCopy`), remove the shared note from Room, and show a notification.
   * If `newRole == VIEWER`: switch `NoteEditScreen` to read-only mode immediately and re-authenticate the Ably token.
4. **Hard server-side guarantee:** Even if a malicious/offline client ignores the event, `PUT /notes/{id}` rejects writes with `403`, and the next Ably token refresh returns `403`.

---

## 5. Realtime Protocol & Frontend Version-Based Conflict Handling

### 5.1 Versioning Model
We combine **two versions** to keep both live editing and offline sync rock-solid:

1. **`serverVersion: Long`** — Authoritative JPA `@Version` from PostgreSQL. Only incremented by backend commits.
2. **`liveSeq: Long` (Lamport Clock)** — Monotonic counter maintained in memory per open editing session (`liveSeq = max(localLiveSeq, remoteLiveSeq) + 1`). Used to order concurrent in-flight edits that share the same `serverVersion` before a DB checkpoint occurs.

### 5.2 Ably Event Schemas (Channel `note:{noteId}`)

| Event Name | Publisher | Payload | Purpose |
| :--- | :--- | :--- | :--- |
| `presence` (Ably Presence) | FE (`OWNER`/`EDITOR`/`VIEWER`) | `{ userId, displayName, avatarColor, role, focusedBlockId, isTyping }` | Show live collaborator avatars + highlight which block each collaborator is currently editing. |
| `op.block_upsert` | FE (`OWNER`/`EDITOR`) | `{ baseVersion, liveSeq, clientId, blockId, parentPanelId?, index, blockJson }` | Live edit to a single `NoteBlock` (`Text`, `Checkbox`, `Image`, `ModelBox`). |
| `op.block_delete` | FE (`OWNER`/`EDITOR`) | `{ baseVersion, liveSeq, clientId, blockId }` | Live deletion of a block. |
| `op.block_reorder` | FE (`OWNER`/`EDITOR`) | `{ baseVersion, liveSeq, clientId, orderedBlockIds }` | Reordering blocks. |
| `op.title_update` | FE (`OWNER`/`EDITOR`) | `{ baseVersion, liveSeq, clientId, title, titleSpans, titleStyle }` | Live title or title-span edit. |
| `op.style_update` | FE (`OWNER`/`EDITOR`) | `{ baseVersion, liveSeq, clientId, backgroundColor, contentStyle }` | Background color / base style change. |
| `note.committed` | **Backend (AblyRest)** | `{ version, updatedBy, updatedAt, contentHash }` | Authoritative DB commit notification after `PUT /notes/{id}` or lifecycle update. |
| `access.changed` | **Backend (AblyRest)** | `{ targetUserId, newRole, version }` | Role downgrade or collaborator removal. |

> **Throttling on FE:** Typing inside a block is throttled/debounced at **150–250ms** before publishing `op.block_upsert` (reduces Ably message volume by ~80% while still feeling instantaneous). Checkboxes and structural ops publish immediately.

### 5.3 Frontend Conflict Resolution Engine (`LiveNoteConflictEngine`)

Because every `NoteBlock` has a unique `id: String`, the frontend tracks:
* `lastSyncedSnapshot`: the last `NoteContentDocument` + `title` + `styles` matching `serverVersion`.
* `dirtyBlockIds: Set<String>` and `isTitleDirty: Boolean`: fields edited locally since `lastSyncedSnapshot`.
* `lastAppliedClockByBlock: Map<String, Pair<Long, String>>` (`blockId -> (liveSeq, clientId)`).

#### Resolution Matrix on Frontend

| Scenario | Trigger | Frontend Resolution |
| :--- | :--- | :--- |
| **1. Clean Live Patch (No Overlap)** | Remote `op.*` arrives with `op.baseVersion == local.serverVersion` and `op.blockId !in dirtyBlockIds` | Apply patch directly to `blocks` in `NoteEditViewModel` without disturbing the local user's caret/focus. |
| **2. Concurrent Edit — Different Blocks** | User A edits `block-1`, User B edits `block-2` (both on `baseVersion = 5`) | Both patches apply cleanly on both clients! When either checkpoints (`PUT /notes/{id}`), both blocks are preserved. |
| **3. Concurrent Edit — Same Block (Same `baseVersion`)** | Remote `op.block_upsert` arrives for `block-1` while `block-1 in dirtyBlockIds` | **Deterministic Version/Clock Resolution:**<br>• Compare `(op.liveSeq, op.clientId)` vs local `(localClock, myClientId)`.<br>• **Soft Merge for Text:** If local and remote only appended/edited non-overlapping spans, attempt 3-way text merge against `lastSyncedSnapshot[block-1]`.<br>• **Fallback (Deterministic LWW + Safety):** Higher `(liveSeq, clientId)` wins the live block state; if local loses non-trivial text, show a subtle non-blocking banner *"Updated by [Name]"* with an **Undo / View My Text** action (or fork into a conflict block). |
| **4. Remote Ahead (`note.committed` or `op.baseVersion > local.serverVersion`)** | Server advanced to `v6` while client is still on `v5` | • **If local is clean (`dirtyBlockIds.isEmpty()`):** Fetch `GET /notes/{id}` (if local hash != `contentHash`), fast-forward `serverVersion = 6`, update Room & UI.<br>• **If local is dirty:** Fetch `GET /notes/{id}` (v6), run **3-way block-level rebase** (`base = lastSyncedSnapshot`, `local`, `remote = v6`):<br>&nbsp;&nbsp;- Non-overlapping blocks auto-merge -> update `serverVersion = 6` -> schedule checkpoint `PUT`.<br>&nbsp;&nbsp;- Overlapping block conflict -> prompt user (**Keep Mine / Accept Theirs / Save Conflict Copy**) or fall back to existing `NoteConflictResolver.buildConflictCopy`. |
| **5. Stale Live Patch (`op.baseVersion < local.serverVersion`)** | Delayed Ably packet from an older version arrives | **Ignore** (stale packet; sender will rebase when it receives `note.committed`). |
| **6. Checkpoint `PUT /notes/{id}` returns `409 Conflict`** | Two clients checkpoint simultaneously for `v5 -> v6` | One succeeds (`v6`), the other gets `409`. The `409` client fetches `GET /notes/{id}` (v6), runs **3-way block-level rebase** (Step 4), and retries `PUT` once with `version = 6` before falling back to `NoteConflictResolver.buildConflictCopy`. |
| **7. Offline -> Online Reconnect** | Device loses network while editing | Ably disconnects -> UI shows *"Offline — saving locally"* pill -> edits write to Room + `sync_queue`. On reconnect, `SyncEngine` flushes outbox first (resolving any `409` via 3-way rebase / Conflict Copy), then Ably re-attaches and syncs to latest `serverVersion`. |

### 5.4 Caret & Focus Preservation in Compose
* When a remote patch updates a block other than `caret.blockId`, Compose's `NoteBlock` list updates while keeping the local user's `TextFieldValue` selection untouched.
* If a remote patch updates the **same** block the local user is focused in, adjust the local caret offset using the length delta before the caret so the cursor does not jump to index `0`.
* Display a subtle colored border + collaborator name pill on blocks currently focused by another user (via Ably Presence `focusedBlockId`) to naturally prevent users from typing in the exact same block!

### 5.5 Online + Offline Concurrent Editing & Sync <-> Live Handoff

A critical real-world scenario is **two users editing the same note (starting at `v5`) where User A stays online and User B goes offline (or starts offline) and later reconnects**. Both directions must transition cleanly between `SyncEngine` (Room + outbox) and `LiveNoteSession` (Ably) without losing edits or publishing stale ops.

```mermaid
stateDiagram-v2
    [*] --> LiveEditing: Online & serverVersion != null
    LiveEditing --> OfflineEditing: Network lost / Ably disconnected
    OfflineEditing --> SyncReconciling: Network restored (ConnectivityObserver)
    SyncReconciling --> LiveEditing: Outbox flushed & serverVersion aligned -> Attach Ably
    SyncReconciling --> ReadOnlyOrRescued: 403 Revoked / 404 Deleted / Role=VIEWER
    OfflineEditing --> [*]: User exits screen (stays queued in sync_queue)
    LiveEditing --> [*]: User exits screen (flush checkpoint + detach Ably)
```

#### Direction A: Online -> Offline (Live Editing -> Offline Sync)
Suppose User A and User B are both live-editing note `v5`:
1. **User B loses network:**
   * `ConnectivityObserver.isOnline` flips to `false` and Ably transitions to `DISCONNECTED` / `SUSPENDED`.
   * **On User A (still online):** Ably automatically removes User B from Presence after the presence timeout; User A sees User B leave the avatar stack and continues editing normally. User A's debounced checkpoint commits `v5 -> v6` (and later `v7`) to PostgreSQL.
   * **On User B (now offline):**
     * `LiveNoteSession` pauses publishing ops (never queues raw keystroke ops for replay later, because replaying stale keystrokes after minutes/hours offline would corrupt newer remote text).
     * UI displays a non-blocking *"Offline — saving locally"* badge.
     * User B keeps editing freely. Every edit persists locally to **Room (`NoteEntity`)** and coalesces into **`sync_queue` (`UPDATE` with `baseVersion = 5`)** while keeping `lastSyncedSnapshot` (`v5`) stored in memory (or in `sync_queue.payloadJson` if the app is killed) so 3-way block merge is possible on reconnect.

#### Direction B: Offline -> Online (Sync Reconciliation -> Live Editing)
**Golden Rule:** *Never attach/publish to Ably until `SyncEngine` finishes reconciling the note's pending outbox task.* That guarantees User B enters the live channel with an authoritative `serverVersion` and never broadcasts stale `v5` ops into a `v7` session.

When User B regains connectivity (while still on `NoteEditScreen` or upon reopening the note):
1. **Phase 1 — Gate Live Session:** UI shows *"Syncing changes..."*. `LiveNoteSession` stays **detached** (or attached in `SYNCING` hold state buffering nothing) until `SyncEngine` finishes processing `noteId`.
2. **Phase 2 — Outbox Push (`PUT /notes/{id}` with `version = 5`):**
   * **Case 1 — User A made no DB commit while B was offline (server is still `v5`):**
     * User B's `PUT` succeeds -> server advances to **`v6`** and backend publishes `note.committed(v6)` to Ably.
     * User A (still online on `v5`) receives `note.committed(v6)`:
       * If User A has **no unsaved in-flight edits**: User A fast-forwards to `v6` seamlessly.
       * If User A **was actively typing un-checkpointed edits on `v5`**: User A fetches `v6`, runs **3-way block-level rebase** (`base = v5`, `local = A's typing`, `remote = v6`), merges cleanly if on different blocks (or resolves same-block conflict), updates to `v6`, and schedules a checkpoint (`v7`). **Zero edits lost for either user!**
   * **Case 2 — User A committed `v6`/`v7` while B was offline -> User B gets `409 Conflict`:**
     * User B's `NoteSyncHandler` fetches `GET /notes/{id}` (`v7`) and compares `base = v5` vs `local = B's offline edits` vs `remote = v7`:
       * **Subcase 2a (Different blocks edited — e.g., A edited Block 1, B edited Block 2):**
         * `LiveNoteConflictEngine` performs an **automatic 3-way block merge** (takes A's Block 1 + B's Block 2).
         * Retries `PUT /notes/{id}` with `version = 7` -> commits **`v8`**.
         * Backend publishes `note.committed(v8)` -> User A receives B's Block 2 live!
       * **Subcase 2b (Same block edited by both A and B — true conflict):**
         * Original note in B's Room fast-forwards to **`v7`** (User A's authoritative server state).
         * User B's offline edits are saved as a **Conflict Copy** (`"{title} (Conflict Copy)"`, `PENDING_CREATE`) via existing `NoteConflictResolver.buildConflictCopy`, and a Snackbar/Banner notifies User B (*"Conflict saved as copy — Open copy"*).
   * **Case 3 — Note was deleted (`404`) or User B's access was revoked (`403`) while offline:**
     * `NoteSyncHandler` rescues User B's offline edits into a new personal note (`NoteConflictResolver.buildRescuedCopy`), deletes the stale shared note from Room, emits `SyncEvent`, and **does not attach Ably**.
   * **Case 4 — User B was downgraded from `EDITOR` to `VIEWER` while offline:**
     * `PUT` returns `403` -> B's offline edits are rescued into a personal copy; then `pull()` refreshes the shared note with `accessRole = VIEWER`. `NoteEditScreen` switches to read-only mode and attaches Ably with a `VIEWER` token (`subscribe` + `presence` only).
3. **Phase 3 — Enter Live Editing:**
   * Once `SyncEngine` marks `noteId` as `SYNCED` at `serverVersion = latest`:
     * `NoteEditViewModel` updates `lastSyncedSnapshot` to `latest`, resets `dirtyBlockIds`, and calls `POST /notes/{id}/realtime/token`.
     * `LiveNoteSession` attaches to `note:{id}`, joins Presence (User A sees User B reappear in the avatar stack), and resumes normal live ops!

#### What if the Online User (User A) has un-checkpointed Ably edits right when User B attaches?
* When User B attaches to `note:{id}` on `v8`, User B enters Presence (`presence.enter`).
* Any online editor (User A) who currently has **un-checkpointed local edits** (`dirtyBlockIds.isNotEmpty()`) triggers an **immediate checkpoint flush** (or publishes a lightweight `op.state_sync` for their dirty blocks on `baseVersion = 8`) when a new collaborator joins Presence.
* This guarantees User B sees User A's in-progress typing immediately upon reconnecting, not just what was last saved to PostgreSQL.

---

## 6. Backend API & Model Enhancements

| Area | Change | Details |
| :--- | :--- | :--- |
| **Dependencies** | Add `io.ably.pubsub:server:2.2.0` to `backend/build.gradle` | Used server-side only (`PubSubHttpClient`) for signing `TokenRequest` and publishing `note.committed` / `access.changed`. |
| **Config** | `AblyProperties` (`ably.api-key`, `ably.token-ttl-seconds`) | Loaded from environment variable `ABLY_API_KEY`; fail-safe disabled mode for local unit tests. |
| **`NoteDto`** | Add `accessRole` (`OWNER`, `EDITOR`, `VIEWER`) and `collaboratorCount` | Populated in `NoteService.toDtoWithTags` / `toDtoListWithTags` (batch query `note_collaborators` to avoid N+1). |
| **Collaborator List API** | Update `GET /notes/{id}/collaborators` | Allow any `VISIBLE` member (not only `OWNER`) to list collaborators, returning `List<CollaboratorDto(userId, username, email, role)>` instead of raw `Map<UUID, CollaboratorRole>` so FE can render names/avatars without N+1 `GET /users/{id}` calls. |
| **Realtime Token API** | Add `NoteRealtimeController`: `POST /notes/{id}/realtime/token` | Validates JWT + note access, returns signed Ably `TokenRequest` with role-scoped capabilities. |
| **Server Broadcasts** | `NoteRealtimePublisher` service | Triggered via Spring `@TransactionalEventListener(phase = AFTER_COMMIT)` after `updateNote`, `deleteNote`, `setCollaborator`, `removeCollaborator` to publish `note.committed` / `access.changed` to Ably. |
| **Tag Isolation (Option B)** | Update `NoteTagService` & `NoteRepository` | Scope `NoteTag` queries and mutations to `tag.ownerId == actor` and allow any `VISIBLE` user to tag with their own tags. Clean up member's `NoteTag`s on collaborator removal. |

---

## 7. Frontend Architecture & UI Changes

### 7.1 Data Layer
* **Dependency:** Add `io.ably.pubsub:device:2.2.0` to `frontend/gradle/libs.versions.toml` & `app/build.gradle.kts`.
* **`NoteEntity` (Room migration v4 -> v5):**
  * Add `ownerId: String = ""` (mapped from `NoteDto.createdBy`).
  * Add `accessRole: String = "OWNER"` (`OWNER`, `EDITOR`, `VIEWER`).
  * Add `collaboratorCount: Int = 0`.
* **`NoteCollaboratorRepository`:**
  * Wraps `NoteCollaboratorApi` + `UserApi.getUserByEmail` / `getUserByUsername` for inviting/updating/removing collaborators.
* **`AblyRealtimeClient` & `LiveNoteSession` (`data/realtime/`):**
  * Singleton manager wrapping Ably `AblyRealtime` with `authCallback` calling `NoteRealtimeApi.getToken(noteId)`.
  * `LiveNoteSession(noteId)` exposes:
    * `connectionState: StateFlow<LiveConnectionState>` (`CONNECTED`, `CONNECTING`, `OFFLINE`, `REVOKED`)
    * `activeCollaborators: StateFlow<List<CollaboratorPresence>>`
    * `remoteOps: SharedFlow<LiveNoteOp>`
    * `committedEvents: SharedFlow<NoteCommittedEvent>`
    * `publishOp(op)` (throttled for text edits) & `updatePresence(focusedBlockId, isTyping)`

### 7.2 ViewModel & Sync Integration
* **`NoteEditViewModel`:**
  * Observe note reactively (`noteDao.observeNoteById(noteId)`) + attach `LiveNoteSession` when online and `serverVersion != null` (existing synced note).
  * Maintain `lastSyncedSnapshot`, `dirtyBlockIds`, and `liveSeq` inside `LiveNoteConflictEngine`.
  * **Debounced Auto-Save Checkpoint:** When dirty and online, trigger `noteRepository.saveDraft(...)` after 2 seconds of typing idle (plus immediately on back-press / `ON_STOP`).
  * Upgrade `NoteSyncHandler.handleVersionConflict` to run **3-way block-level merge** before creating a Conflict Copy.

### 7.3 UI / UX Updates
* **Role-Aware `NoteEditScreen`:**
  * `VIEWER`: force `readOnly = true`, hide formatting toolbar, show a *"View only"* pill.
  * `EDITOR`: allow editing title/content/background/styles (and personal tags under Option B); hide owner-only actions (`Pin`, `Archive`, `Reminder`, `Delete/Trash`, `Manage Collaborators`).
  * `OWNER`: full access + **Share / Collaborators** button in top bar.
* **Live Presence Indicators:**
  * Collaborator avatar stack in `NoteCardActionsTop` showing who is currently viewing/editing.
  * Subtle colored highlight + small name tag on any `NoteBlock` currently focused by another collaborator.
  * Connection status pill when offline/reconnecting.
* **Share / Collaborators Bottom Sheet (`NoteCollaboratorSheet`):**
  * Invite collaborator by email or username (`UserApi.getUserByEmail` / `getUserByUsername`).
  * List current collaborators with role selector (`Editor` / `Viewer`) and `Remove` button.
* **Note List (`NoteCard`):**
  * Small *"Shared"* badge/icon on cards where `collaboratorCount > 0` or `accessRole != OWNER`.

---

## 8. Phased Implementation Plan

### Phase 1: Domain & Role Foundations (Backend + Frontend)
1. **Backend:** Add `accessRole` and `collaboratorCount` to `NoteDto`; update `GET /notes/{id}/collaborators` to allow visible members and return user metadata (`CollaboratorDto`).
2. **Backend:** Implement **Option B (Per-User Personal Tags)** in `NoteTagService` & `NoteRepository` (filter `NoteTag` by `tag.ownerId == actor`, allow visible members to tag with their own tags, clean up on revoke).
3. **Frontend:** Bump Room DB to v5 (`ownerId`, `accessRole`, `collaboratorCount` on `NoteEntity`); enforce `VIEWER` read-only and hide owner-only actions for `EDITOR`/`VIEWER` in `NoteEditScreen`.
4. **Frontend:** Build `NoteCollaboratorRepository` and the **Share / Collaborators Bottom Sheet** UI so owners can invite/manage collaborators end-to-end.

### Phase 2: Backend-Signed Ably Token Auth & Server Events
1. **Backend:** Add `io.ably.pubsub:server:2.2.0`, `AblyProperties`, and `POST /notes/{id}/realtime/token` returning role-scoped signed `TokenRequest`.
2. **Backend:** Add `NoteRealtimePublisher` (`AFTER_COMMIT` listener) to publish `note.committed` and `access.changed` to `note:{id}` and `user:{userId}`.
3. **Tests:** Integration tests verifying `OWNER`/`EDITOR`/`VIEWER` token capabilities, `403` for unauthorized users, and `403` for trashed notes.

### Phase 3: Frontend Live Presence & Real-Time Ops
1. **Frontend:** Add `io.ably.pubsub:device:2.2.0`, `NoteRealtimeApi`, `AblyRealtimeClient`, and `LiveNoteSession`.
2. **Frontend:** Wire `LiveNoteSession` into `NoteEditViewModel` with presence (avatar stack + active block indicator) and throttled block/title op publishing.
3. **Frontend:** Add debounced auto-save checkpointing (`PUT /notes/{id}`) so live edits persist cleanly to PostgreSQL.

### Phase 4: Frontend Version-Based Conflict Engine
1. **Frontend:** Implement `LiveNoteConflictEngine` (pure Kotlin, unit-testable) handling `baseVersion` checks, Lamport `liveSeq` tie-breaking, and 3-way block-level rebase.
2. **Frontend:** Upgrade `NoteSyncHandler` / `NoteConflictResolver` to attempt 3-way block merge on `409` before falling back to Conflict Copy.
3. **Frontend:** Handle `access.changed` (live downgrade to `VIEWER` or live revocation with local edit rescue) and offline -> online reconnect handoff.

---

## 9. Verification & Test Scenarios

- [ ] **Token Security:** `VIEWER` token cannot publish to `note:{id}` (rejected by Ably); non-collaborator calling `POST /notes/{id}/realtime/token` receives `403`/`404`.
- [ ] **Tag Isolation (Option B):** Owner adds tag `"Work"` -> Member does not see `"Work"` in their tags; Member adds their own tag `"Team"` -> Member can filter the shared note under `"Team"` without affecting Owner or bumping `Note.version`.
- [ ] **Live Editing (Non-Overlapping Blocks):** Owner edits Block A while Editor edits Block B -> both see each other's changes in <300ms, caret positions remain stable, and checkpoint commits cleanly with both edits preserved.
- [ ] **Live Conflict (Same Block):** Owner and Editor edit Block A simultaneously on `baseVersion = 5` -> deterministic convergence via `(liveSeq, clientId)` without crash or silent data corruption.
- [ ] **Checkpoint `409` Rebase:** Two clients send `PUT /notes/{id}` for `v5` simultaneously -> first commits `v6`, second receives `409`, 3-way rebases onto `v6`, and commits `v7` without creating an unnecessary Conflict Copy.
- [ ] **True Conflict Fallback (Online + Offline Same Block):** Offline client edits Block A (v5) while online collaborator rewrites Block A (v6) -> on reconnect, `409` creates a Conflict Copy for offline user, original note fast-forwards to v6, and offline user re-attaches live session on v6.
- [ ] **Online + Offline Different Blocks (Sync -> Live Handoff):** Online user edits Block A (v5 -> v6) while offline user edits Block B (base v5) -> on reconnect, `SyncEngine` catches `409`, performs 3-way block merge, commits v7, online user receives `note.committed(v7)` with Block B, and reconnected user enters live session at v7.
- [ ] **Offline Reconnect While Online User Has Un-Checkpointed Typing:** Offline user reconnects and commits v6 while online user is mid-typing on v5 -> online user receives `note.committed(v6)`, rebases un-checkpointed typing onto v6 without losing keystrokes, and checkpoints v7.
- [ ] **Live Access Revocation:** Owner removes Editor while Editor has note open -> `access.changed` detaches channel, rescues unsaved edits as a personal copy, and subsequent `PUT` / token refresh returns `403`.
- [ ] **Viewer Enforcement:** `VIEWER` opens shared note -> editor is read-only, formatting toolbar hidden, presence shows them as viewing, cannot publish ops.
