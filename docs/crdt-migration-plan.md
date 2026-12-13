# CRDT Migration Plan (Note Domain — Character-Level Co-Editing)

> **Scope:** Upgrade the Note domain's real-time and offline conflict resolution from **Server `@Version` + Block-Level 3-Way Merge** (`docs/live-collaboration-plan.md`) to a **CRDT (Conflict-Free Replicated Data Type)** so multiple collaborators can edit the **exact same block/paragraph simultaneously** (online or offline) with zero content conflicts and zero Conflict Copies.
>
> **Status:** Future upgrade plan (no code changes yet). Builds directly on top of the completed Phase 1–4 collaboration infrastructure.

---

## 1. CRDT Engine Selection

| Criterion | **Automerge (`org.automerge`)** **(Recommended)** | **Yjs / Yrs (`y-crdt`)** |
| :--- | :--- | :--- |
| **Official JVM + Android Bindings** | **Yes** — first-party `org.automerge:automerge:0.0.9` + `org.automerge:androidnative:0.0.9` on Maven Central (wraps Rust `automerge-core` via JNI). | **No official JVM/Android binding** on Maven Central (requires community JNI wrappers like `y-crdt-jni` or bundling a JS engine). |
| **Rich-Text Spans (`NoteTextSpan`)** | Built-in `Text` CRDT with **`mark()` / `unmark()`** (Peritext-inspired rich-text formatting). | Built-in `YText` formatting attributes, but no official Android/Java API. |
| **Relative Cursors (Compose Caret)** | Built-in **`Cursor`** API (`makeCursor` / `getCursorPosition`) so caret shifts cleanly when remote characters are inserted before it. | Supported in JS/Rust (`RelativePosition`), no official Kotlin binding. |
| **Built-in Sync Protocol** | Built-in **`SyncState`** (`generateSyncMessage` / `receiveSyncMessage`) — automatically computes minimal binary deltas between any two replicas. | Built-in state-vector sync (`syncStep1` / `syncStep2`), JS/Rust only. |
| **Web Compatibility (Future)** | Official `@automerge/automerge` JS/WASM package shares the **exact same binary format**. | First-class JS ecosystem (Tiptap/ProseMirror). |

**Decision:** Use **Automerge** (`org.automerge:automerge` on Spring Boot JVM + `org.automerge:automerge` & `org.automerge:androidnative` on Android) so both backend and Android share one official binary format and sync protocol.

---

## 2. What Stays Unchanged vs. What Changes

| Component | Status | Notes |
| :--- | :--- | :--- |
| **Ably Backend-Signed Token Auth (`POST /notes/{id}/realtime/token`)** | **Unchanged** | Same `AblyGateway`, `NoteRealtimeAuthService`, channel names (`note:{id}`, `user:{id}`), and `OWNER`/`EDITOR`/`VIEWER` capabilities. |
| **Collaborator Management & Per-User Tags (Option B)** | **Unchanged** | `NoteCollaborator`, `NoteTagService`, `NoteCollaboratorSheet`, and role-based UI remain identical. |
| **Ably Presence** | **Unchanged** | Avatar stack, typing indicator, and `focusedBlockId` stay identical. |
| **PostgreSQL `notes` table** | **Extended** | Add `crdt_state BYTEA` (source of truth for content); keep `content JSONB` + `search_text` as derived projections. |
| **Room `NoteEntity` & `sync_queue`** | **Updated (v6 -> v7)** | Add `crdtState: ByteArray?`; outbox pushes binary CRDT deltas instead of `BaseNoteSnapshotPayload`. |
| **Conflict Resolution (`LiveNoteConflictEngine`, `NoteConflictResolver`)** | **Replaced / Simplified** | Replaced by Automerge `merge()` / `receiveSyncMessage()`. Content Conflict Copies are eliminated; keep `buildRescuedCopy` for `403`/`404` only. |
| **Editor State (`NoteEditViewModel`, `NoteRenderer`)** | **Refactored** | Edits emit fine-grained CRDT ops (`spliceText`, `mark`, block list ops); Compose renders a `List<NoteBlock>` projection read from the CRDT doc. |

---

## 3. CRDT Document Schema (Mapping `NoteContentDocument` -> Automerge)

The UI continues to render `List<NoteBlock>` (`NoteRenderer.kt`). Under the hood, the Automerge `Document` becomes the source of truth and projects to `NoteContentDocument`:

```text
Automerge Document Root (Map)
├── "schemaVersion" : Int (1)
├── "title"         : Text (CRDT string) + Marks ("bold", "italic", "underline")
├── "titleStyle"    : Map { fontSize: Double, bold: Bool, italic: Bool, underline: Bool }
├── "contentStyle"  : Map { fontSize: Double, bold: Bool, italic: Bool, underline: Bool }
├── "backgroundColor": String (LWW Register)
└── "blocks"        : List<Map>
      └── Block (Map)
            ├── "id"              : String (stable NoteBlock.id)
            ├── "type"            : String ("Text" | "Checkbox" | "Image" | "ModelBox")
            ├── "text"            : Text (CRDT string for Text.text / Checkbox.label / ModelBox.title)
            │                       + Marks ("bold", "italic", "underline") -> projects to NoteTextSpan
            ├── "heading"         : String ("Normal" | "H1" | "H2")
            ├── "checked"         : Bool (Checkbox only)
            ├── "uri"             : String (Image only)
            ├── "panelType"       : String (ModelBox only)
            ├── "backgroundColor" : String? (ModelBox only)
            └── "blocks"          : List<Map> (nested children for ModelBox)
```

### Projection Flow
```text
User Input (Compose)
  -> Diff oldText -> newText into (index, deleteCount, insertedText)
  -> Automerge Transaction: tx.spliceText(...) / tx.mark(...) / tx.insertObject(...)
  -> Automerge produces compact binary delta (ByteArray)
       ├── Live path: publish Base64/binary delta on Ably "note:{id}" ("crdt.delta")
       └── Persistence path: save compacted crdtState to Room + enqueue binary delta in sync_queue
  -> Project Automerge Document -> NoteEditDto + List<NoteBlock> + titleSpans -> Compose renders UI
```

---

## 4. Backend Architecture (`backend/`)

### 4.1 Database Migration (Flyway)
Add a new migration `V__add_note_crdt_state.sql`:
* `ALTER TABLE notes ADD COLUMN crdt_state BYTEA;`
* `ALTER TABLE notes ADD COLUMN crdt_updated_at TIMESTAMPTZ;`
* Existing rows have `crdt_state = NULL` and are **lazily initialized** from `(title, content, backgroundColor, titleStyle, contentStyle)` the first time a CRDT sync touches the note (zero downtime, no big-bang data migration needed).

### 4.2 Server-Side Merge Service (`NoteCrdtService`)
* **Dependency:** Add `implementation 'org.automerge:automerge:0.0.9'` to `backend/build.gradle`.
* **Endpoint:** `POST /notes/{id}/crdt/sync`
  * **Auth:** JWT + `OWNER` or `EDITOR` role (or `VIEWER` read-only pull via `GET /notes/{id}/crdt/state`).
  * **Request Body:** `{ "syncMessageBase64": "...", "changesBase64": "..." }` (or raw `application/octet-stream` binary delta).
  * **Transaction Flow:**
    1. Lock `Note` row (`PESSIMISTIC_WRITE`) so concurrent HTTP syncs serialize cleanly on the server.
    2. Load `Document.load(note.crdtState)` (or bootstrap from `Note` JSON if `crdt_state == null`).
    3. Apply incoming binary changes via `doc.loadIncremental(incomingBytes)` (or `receiveSyncMessage`).
    4. Save compacted `note.setCrdtState(doc.save())`.
    5. **Rebuild projections:** project `doc` -> `note.title`, `note.content` (`NoteContentDocument` JSONB), `note.backgroundColor`, `note.titleStyle`, `note.contentStyle`, and `note.searchText` (`NoteSearchTextExtractor`).
    6. Persist `Note` (increments `@Version` as a monotonic checkpoint counter) and return `{ version, serverDeltaBase64 }` (the minimal delta the client is missing, if any!).
    7. **After-Commit Broadcast (`NoteRealtimePublisher`):** publish `"crdt.checkpoint"` on `note:{id}` containing `{ version, updatedBy, deltaBase64 }` (or `checkpointUrl` if delta exceeds Ably's 64 KB message limit).

### 4.3 Compaction & Size Guardrails
* `doc.save()` in Automerge automatically writes a columnar, zlib-compressed binary snapshot (much smaller than raw JSON history).
* Enforce a max note CRDT size guardrail (e.g., 2 MB) to prevent abuse; if a very old note accumulates large tombstone history, a scheduled maintenance job can optionally squash history when no collaborators are active.

---

## 5. Frontend Architecture (`frontend/`)

### 5.1 Dependencies & Room Schema (v6 -> v7)
* Add to `frontend/gradle/libs.versions.toml` & `app/build.gradle.kts`:
  * `implementation("org.automerge:automerge:0.0.9")`
  * `implementation("org.automerge:androidnative:0.0.9")`
* Update `NoteEntity` (bump `AppDatabase` version `6 -> 7`):
  * Add `val crdtState: ByteArray? = null` (local Automerge replica bytes; equals/hashCode overridden properly for `ByteArray`).
* Update `NoteSyncHandler`:
  * `pushUpdate` sends `POST /notes/{id}/crdt/sync` with incremental binary changes since last server sync.
  * Server merges and returns any missing remote delta -> `NoteSyncHandler` applies it to local `Document`, saves updated `crdtState` + projected `NoteEntity` to Room.
  * **No `409 Conflict` for content edits!** Only `403` (revoked) and `404` (deleted) trigger `NoteConflictResolver.buildRescuedCopy`.

### 5.2 `NoteCrdtDocument` Wrapper (`data/crdt/NoteCrdtDocument.kt`)
Encapsulate all Automerge JNI calls behind a clean Kotlin wrapper (so Compose UI never touches raw Automerge `ObjectId`s):
* `fun applyTextDiff(blockId: String, oldText: String, newText: String): ByteArray?`
  * Computes common prefix & common suffix between `oldText` and `newText` (O(N), handles single-char typing, paste, backspace, and multi-char selection replacement).
  * Calls `tx.spliceText(textObjId, start, deleteCount, inserted)` and returns `doc.encodeChangesSince(prevHeads)` (tiny binary delta, typically 30–120 bytes!).
* `fun applyInlineMark(blockId: String, start: Int, end: Int, style: NoteInlineStyle, enabled: Boolean): ByteArray?`
  * Calls `tx.mark(...)` / `tx.unmark(...)` so bold/italic/underline ranges shift automatically when another user inserts text earlier in the block.
* `fun upsertBlock(...)`, `fun deleteBlock(blockId)`, `fun reorderBlocks(...)`: mutates the CRDT `blocks` list and returns the binary delta.
* `fun applyRemoteDelta(delta: ByteArray): NoteProjection`: calls `doc.loadIncremental(delta)` and re-projects `(title, titleSpans, blocks, backgroundColor)`.

### 5.3 Compose IME & Caret Preservation (Critical Android Detail)
Android keyboards (especially **Vietnamese Telex/VNI** and predictive IMEs) maintain a **composing region** inside `TextFieldValue.composition`:
1. **Never overwrite an active IME composition:** While `textFieldValue.composition != null`, buffer incoming remote deltas for the currently focused block (or apply them to the CRDT doc in memory) and only update the focused `TextFieldValue` once composition commits or on a short idle boundary, preventing broken diacritics (e.g., `a + a -> â`).
2. **Relative Cursor Tracking:** Before applying a remote delta to the focused block, capture an Automerge `Cursor` at `selection.start` and `selection.end`. After `loadIncremental(delta)`, resolve the new integer indices via `doc.getCursorPosition(textObjId, cursor)` and restore `TextFieldValue(text = newText, selection = TextRange(newStart, newEnd))` — the user's cursor never jumps!

### 5.4 Ably CRDT Wire Protocol (`note:{id}`)
Replace `op.sync` JSON snapshots with binary CRDT events on the existing `note:{id}` channel:

| Event Name | Publisher | Payload | Purpose |
| :--- | :--- | :--- | :--- |
| `crdt.delta` | FE (`OWNER`/`EDITOR`) | `{ clientId, deltaBase64 }` | Incremental Automerge change bytes (30–200 bytes per edit burst, throttled 100–150ms). |
| `crdt.sync_req` | FE (on channel join/reconnect) | `{ clientId, headsBase64 }` | Announces local CRDT heads so peers can reply with only missing changes. |
| `crdt.sync_res` | FE (peer with newer heads) | `{ targetClientId, deltaBase64 }` | Delivers in-flight un-checkpointed changes to a newly joined peer. |
| `crdt.checkpoint` | **Backend (`NoteRealtimePublisher`)** | `{ version, updatedBy, deltaBase64 }` | Broadcasts authoritative merged server delta after `POST /notes/{id}/crdt/sync`. |
| `access.changed` | **Backend (`NoteRealtimePublisher`)** | `{ targetUserId, newRole, version }` | Unchanged from Phase 2. |

> **Ably Message Size Limit (64 KB):** Normal typing deltas are <500 bytes. If a huge paste/offline batch exceeds 48 KB, skip publishing the raw delta over Ably, push directly via HTTP `POST /notes/{id}/crdt/sync`, and let peers pull the checkpoint via HTTP on `crdt.checkpoint`.

---

## 6. Phased Migration Strategy (Rollback-Safe)

### Phase A: Shared CRDT Schema & Pure Kotlin/Java PoC
1. Add `org.automerge:automerge:0.0.9` to a test/prototype module and implement `NoteCrdtDocument` + `NoteCrdtProjector` (bidirectional `NoteContentDocument <-> Automerge Document`).
2. Write deterministic unit tests verifying:
   * Round-trip fidelity (`NoteContentDocument -> Automerge -> NoteContentDocument`) for `Text`, `Checkbox`, `Image`, nested `ModelBox`, and `NoteTextSpan`.
   * Two replicas editing the **exact same text block** concurrently (different indices, overlapping indices, bold mark shifts) converge to byte-identical state.
   * Binary size benchmark for typical notes (target <10 KB saved state).

### Phase B: Backend Dual-Write & CRDT Sync Endpoint
1. Add Flyway migration for `notes.crdt_state BYTEA`.
2. Add `org.automerge:automerge:0.0.9` to `backend/build.gradle` and implement `NoteCrdtService` + `POST /notes/{id}/crdt/sync` + `GET /notes/{id}/crdt/state`.
3. Keep existing `PUT /notes/{id}` working during transition (if `PUT /notes/{id}` updates a note, invalidate/rebuild `crdt_state` so legacy clients don't diverge).
4. Add PostgreSQL Testcontainers IT (`NoteCrdtSyncIT`) testing concurrent syncs from two users + `search_text` projection accuracy.

### Phase C: Frontend Automerge Integration & Compose IME Binding
1. Add `org.automerge:automerge:0.0.9` + `org.automerge:androidnative:0.0.9` to `frontend/app/build.gradle.kts` and bump Room to v7 (`crdtState: ByteArray?`).
2. Wire `NoteCrdtDocument` into `NoteEditViewModel` behind a feature flag (`USE_CRDT_COLLAB`).
3. Implement prefix/suffix text diffing, `NoteTextSpan` -> Automerge `mark/unmark`, Vietnamese IME composition guard, and Automerge `Cursor` caret preservation in `NoteStyledField` / `NoteRenderer`.

### Phase D: Binary Ably Deltas, Offline Sync Cutover & Cleanup
1. Switch `AblyLiveNoteSession` to publish/subscribe `crdt.delta` + `crdt.sync_req`/`crdt.sync_res` + `crdt.checkpoint`.
2. Switch `NoteSyncHandler` to push binary CRDT deltas via `POST /notes/{id}/crdt/sync` (eliminating `409` content conflict copies).
3. Remove `LiveNoteConflictEngine.kt` and `BaseNoteSnapshotPayload` once `USE_CRDT_COLLAB` is validated in production.

---

## 7. Verification & Test Scenarios

- [ ] **Same-Paragraph Live Co-Editing:** User A types at index 0 while User B types at index 20 of the *same* `NoteBlock.Text` -> both edits appear cleanly on both devices with zero lost characters and stable cursors.
- [ ] **Vietnamese Telex IME Safety:** User A is composing `"tiếng"` while User B inserts text earlier in the same block -> composition is not corrupted and caret shifts accurately after commit.
- [ ] **Rich-Text Span Stability:** User A bolds `"world"` in `"Hello world"`; User B inserts `"beautiful "` before `"world"` -> `"world"` remains bold (offsets shift automatically via Automerge marks).
- [ ] **Long Offline + Online Same-Block Merge:** User A edits Block 1 online (`v5 -> v9`) while User B edits Block 1 offline for 1 hour -> on reconnect, `POST /notes/{id}/crdt/sync` merges both character-level edits with **zero Conflict Copy**.
- [ ] **Search & Preview Consistency:** After CRDT sync commits on backend, `GET /notes/search?q=...` immediately finds newly typed words via derived `search_text` and `content JSONB`.
- [ ] **Large Payload Fallback (>48 KB):** Pasting a 50 KB block syncs via HTTP checkpoint without failing Ably's 64 KB frame limit.
- [ ] **Revocation Still Enforced (`403`):** Revoked collaborator's offline CRDT edits fail `POST /notes/{id}/crdt/sync` with `403` and are rescued into a personal note copy.
