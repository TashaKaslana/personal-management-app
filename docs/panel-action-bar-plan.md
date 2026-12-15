# Panel Floating Action Bar & Enhanced Panel Features Plan

> **Scope:** Upgrade `NoteBlock.ModelBox` ("Panel") in the Note Editor with a **Discord-style floating action bar** (shown only when a panel is clicked/active, consuming zero layout space), a **required top-left panel name**, **subtle default border with menu toggle**, **left/right barrier padding**, and **fully functional actions** with a clear **Shared (All Members / CRDT) vs. Personal (User-Scoped)** boundary:
> * **Shared (All Members — Automerge CRDT + JSONB):** `name`, `showBorder`, `showProgress`, `pinned`, plus `Copy/Duplicate` and `Delete`.
> * **Personal (User-Scoped — per `(userId, noteId, panelId)`):** `reminder` (panel-scoped alarm) and `tags` (linked to the current user's personal `TagEntity`s, matching Option B in `docs/live-collaboration-plan.md`).

---

## 1. Current Baseline Audit

### Frontend (`frontend/` — Kotlin, Jetpack Compose, Automerge CRDT, Room)
* **`NoteBlock.ModelBox`** ([NoteRenderer.kt](../frontend/app/src/main/java/com/example/personal_management_app/ui/components/note/NoteRenderer.kt)):
  * Currently holds: `id`, `title`, `titleHeading`, `titleSpans`, `type: NotePanelType`, `backgroundColor`, `blocks: List<NoteBlock>`.
  * When `type == NotePanelType.Inherit && backgroundColor == null` (`isTransparent == true`), `NotePanel` renders **no border** and **`0.dp` padding**, making the panel boundary invisible and flush against the note edges.
  * Has no floating action bar, no required panel name header, no pin state, no panel-level reminder, no checkbox progress indicator, no panel tags, and no copy/delete controls.
* **CRDT (`NoteCrdtProjector.kt`, `NoteCrdtDocument.kt`, `NoteCrdtEditorEngine.kt`)**:
  * Already supports recursive `ModelBox` persistence, `upsertBlock`, `deleteBlock`, `updatePanelType`, and `updatePanelBackground`.
  * Missing fine-grained mutations for shared panel metadata (`name`, `pinned`, `showProgress`, `showBorder`).
* **Reminders (`ReminderScheduler.kt`, `ReminderAlarmManager.kt`, `ReminderAlarmReceiver.kt`, `ReminderScreen.kt`)**:
  * `ReminderAlarmManager` already keys `PendingIntent`s by `reminderId.hashCode()`, so multiple alarms can coexist cleanly.
  * Currently `ReminderScheduler.apply(note)` only schedules `note.reminder` using `note.id`, and `ReminderScreen` only lists notes where `note.reminder != null`.
* **Tags (`TagEntity`, `TagViewModel`, `live-collaboration-plan.md` Section 3)**:
  * Tags are strictly **per-user** (`tags.owner_id`, local `TagEntity` scoped by `userId`). Collaborators never see another user's private tags.

### Backend (`backend/` — Spring Boot, Automerge JVM, PostgreSQL JSONB)
* **`NoteCrdtProjector.java`** & **`NoteSearchTextExtractor.java`**:
  * `Note.content` is stored as PostgreSQL `jsonb` (`NoteContentDocument` v2) and `Note.crdtState` as `bytea` (Automerge binary).
  * Because shared panel fields live inside `content` JSONB + Automerge `crdtState`, **no PostgreSQL migration is required for shared panel properties** — only keeping `NoteCrdtProjector.java` and `NoteSearchTextExtractor.java` in sync with Android's `NoteCrdtSchema`.

---

## 2. Scope Boundary: Shared (Member-Scoped) vs. Personal (User-Scoped)

| Property | Scope | Storage | Why |
| :--- | :--- | :--- | :--- |
| **`name`** | **Shared (All Members)** | `NoteBlock.ModelBox` + Automerge CRDT | Structural label of the panel — all collaborators see the same top-left panel name. |
| **`showBorder`** | **Shared (All Members)** | `NoteBlock.ModelBox` + Automerge CRDT | Visual/document style (same as `panelType` & `backgroundColor`). |
| **`showProgress`** | **Shared (All Members)** | `NoteBlock.ModelBox` + Automerge CRDT | Visual/document style — shows live checkbox completion % to everyone in the note. |
| **`pinned`** | **Shared (All Members)** | `NoteBlock.ModelBox` + Automerge CRDT | Highlights key panels across members (like pinned messages in a shared channel) and saves alongside the note. |
| **`reminder`** | **Personal (User-Scoped)** | Local Room `panel_user_meta` (keyed by `(userId, noteId, panelId)`) | A collaborator's reminder should not ring on another user's phone or clutter their `ReminderScreen`. Also allows `VIEWER`s and `EDITOR`s to set personal panel reminders without mutating the shared CRDT. |
| **`tags`** | **Personal (User-Scoped)** | Local Room `panel_user_meta` (keyed by `(userId, noteId, panelId)`) | Matches Option B in `docs/live-collaboration-plan.md` (tags are per-user via `owner_id`). Prevents leaking private tag names across users and ensures every `TagChip` resolves its exact color from the current user's `TagEntity` table. |

> **Future cross-device sync note:** If personal panel reminders/tags later need multi-device sync for the same user, a lightweight backend `note_panel_user_meta (user_id, note_id, panel_id, tags, reminder_at, reminder_repeat)` table + sync endpoint can be added cleanly without ever touching the shared CRDT document.

---

## 3. Data Model, Room & CRDT Schema Changes

### 3.1 Shared Fields on `NoteBlock.ModelBox` (Android — `NoteRenderer.kt`)
Extend `NoteBlock.ModelBox` with backward-compatible defaults so existing notes deserialize cleanly:

```kotlin
@Serializable
@SerialName("ModelBox")
data class ModelBox(
    override val id: String,
    val name: String = DEFAULT_PANEL_NAME,   // Required non-blank name, displayed at top-left
    val title: String = "",
    val titleHeading: NoteHeading = NoteHeading.Normal,
    val titleSpans: List<NoteTextSpan> = emptyList(),
    @SerialName("panelType")
    val type: NotePanelType = NotePanelType.Inherit,
    val backgroundColor: String? = null,
    val showBorder: Boolean = true,          // Subtle default border on; toggleable in menu
    val pinned: Boolean = false,             // Saved alongside the note (shared across members)
    val showProgress: Boolean = false,       // Show % of checked checkboxes inside this panel
    val blocks: List<NoteBlock> = emptyList()
) : NoteBlock()
```

> **Backward compatibility:** Existing JSON documents without these fields default to `name = "Panel"`, `showBorder = true`, `pinned = false`, `showProgress = false`.

### 3.2 Shared Automerge CRDT Schema (`NoteCrdtSchema` — Android & Backend)
Add matching keys in both `NoteCrdtProjector.kt` (Android) and `NoteCrdtProjector.java` (Spring Boot):

| Automerge Key (on `ModelBox` Map) | Automerge Type | Default | Purpose |
| :--- | :--- | :--- | :--- |
| `panelName` | `String` | `"Panel"` | Required top-left display name of the panel |
| `showBorder` | `Boolean` | `true` | Controls subtle panel border visibility |
| `pinned` | `Boolean` | `false` | Shared panel pin state saved alongside note |
| `showProgress` | `Boolean` | `false` | Toggles checkbox completion percentage display |

### 3.3 Personal (User-Scoped) Storage in Room (`PanelUserMetaEntity`)
Add a new Room entity + DAO (bump `AppDatabase` version with a non-destructive `CREATE TABLE IF NOT EXISTS panel_user_meta` migration):

```kotlin
@Entity(
    tableName = "panel_user_meta",
    primaryKeys = ["userId", "noteId", "panelId"]
)
data class PanelUserMetaEntity(
    val userId: String,
    val noteId: String,
    val panelId: String,
    val tags: List<String> = emptyList(),    // Personal TagEntity names for this user
    val reminder: NoteReminder? = null,      // Personal panel-scoped alarm
    val updatedAt: Long = System.currentTimeMillis()
)
```

* **Cleanup rules:**
  * When a panel is deleted (locally or via remote CRDT sync), prune orphaned `panel_user_meta` rows for that `panelId` and cancel its alarm `"${noteId}::panel::${panelId}"`.
  * When a user deletes a personal tag in `TagScreen`, also strip that tag name from `panel_user_meta.tags` for that `userId`.
  * When a note is permanently deleted or collaborator access is revoked, delete `panel_user_meta` rows for `(userId, noteId)` and cancel all panel alarms for that note.

### 3.4 Search Indexing
* **Backend (`NoteSearchTextExtractor.java`):** Also index `ModelBox.name` (shared) in `Note.searchText`.
* **Frontend (`NoteEntity.matchesQuery` / `NoteViewModel`):** Match against shared `panel.name` (via `getNotePlainText`) **and** the current user's personal `panel_user_meta.tags` for that note so searching by a personal panel tag finds the note locally without leaking tags to collaborators.

---

## 4. UI & Interaction Design

### 4.1 Panel Layout, Border & Padding
```text
                                            ┌──────────────────────────┐
                                            │ ✎  📌  🔔  ⋯            │  <-- Floating Action Bar
   ┌────────────────────────────────────────┴──────────────────────────┴─┐   (only when active;
   │  [Panel Name]   📌   60% (3/5) ▓▓▓░░                                │    zero layout height!)
   │  [My Tag 1] [My Tag 2]   ⏰ 14:30 • Hàng ngày                       │
   │                                                                     │
   │  Panel content (Text, Checkboxes, Images, Nested Panels...)         │
   └─────────────────────────────────────────────────────────────────────┘
   ▲                                                                     ▲
   └─ 6.dp outer horizontal margin + 10.dp inner horizontal padding ─────┘
```

* **Left/Right Padding (Barrier Clearance):**
  * Outer horizontal margin: `padding(horizontal = 6.dp)` so the panel's border never collides with the parent note's outer barrier (and nested panels stay cleanly inset).
  * Inner padding: `padding(horizontal = 10.dp, vertical = 8.dp)` even when `type == NotePanelType.Inherit`, so text and checkboxes never touch the panel border.
* **Default Subtle Border (`showBorder`):**
  * Default `showBorder = true`.
  * Border rendering precedence:
    1. If panel is **active/selected** (`activePanelId == block.id`): `BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))`.
    2. Else if `block.showBorder`: very subtle `BorderStroke(0.75.dp, contentColor.copy(alpha = 0.18f))` (adapts cleanly to both light and dark note themes).
    3. Else (`!block.showBorder`): `null` (borderless).
* **Top-Left Panel Name Header:**
  * Always displays `block.name` at the **top-left** of the panel (`labelSmall` / `11.sp`, `FontWeight.SemiBold`, `contentColor.copy(alpha = 0.78f)`), alongside:
    * Small pin icon (`Icons.Filled.PushPin`, `12.dp`) when `block.pinned == true`.
    * Compact checkbox progress pill (e.g., `60% (3/5)` + thin `LinearProgressIndicator`) when `block.showProgress == true`.
  * Below the top-left header (only rendered when the current user has personal metadata on this panel):
    * Compact personal reminder pill (`⏰ dd/MM HH:mm`, clickable to edit/clear reminder).
    * Compact `FlowRow` of personal `TagChip`s (using `tagColors` from `TagViewModel`).

### 4.2 Floating Action Bar (Zero Layout Space, Click-to-Show)
* **Visibility:**
  * Controlled by `activePanelId: String?` state in `NoteEditViewModel` / `NoteEditScreen`.
  * Clicking/tapping a panel (or focusing a field inside it) sets `activePanelId = block.id`.
  * Tapping outside any panel (note title, root text block, or background) clears `activePanelId = null`.
  * **Role-aware controls:**
    * For `OWNER` / `EDITOR` (editable note): shows all buttons (**Rename**, **Pin**, **Reminder**, **`...` Menu**).
    * For `VIEWER` (read-only shared note): hides shared-mutation actions (`Rename`, `Pin`, `Toggle Progress`, `Toggle Border`, `Copy/Duplicate`, `Delete`) and still allows **personal** actions (**Reminder**, **Tag this panel**, and **Copy text to clipboard**)!
    * For trashed/archived notes: hidden.
* **Floating Positioning (Zero Layout Space):**
  * Anchored to the top-right edge of `NotePanel` using Compose `Popup(alignment = Alignment.TopEnd, offset = IntOffset(-8.dp, -20.dp), properties = PopupProperties(focusable = false))`:
    * Takes **zero height/width** in the document layout.
    * Never gets clipped by parent `Column` bounds (even when the panel is the first block).
    * `focusable = false` prevents stealing focus or dismissing the soft keyboard.
  * Styled like the reference screenshot: compact elevated pill (`RoundedCornerShape(10.dp)`, `shadowElevation = 4.dp`, `BorderStroke(0.5.dp, outlineVariant)`) with `32.dp` icon buttons:
    1. **Rename** (`Icons.Outlined.Edit`)
    2. **Pin** (`Icons.Filled.PushPin` / `Icons.Outlined.PushPin`)
    3. **Reminder** (`Icons.Filled.NotificationsActive` / `Icons.Outlined.NotificationAdd`)
    4. **Menu (`...`)** (`Icons.Filled.MoreHoriz`)

---

## 5. Functional Specification for Every Button (No Dummy Actions)

| Control | Location | Scope | Real Behavior & Persistence |
| :--- | :--- | :--- | :--- |
| **Rename Panel** | Floating bar | Shared (CRDT) | Opens `RenamePanelDialog` pre-filled with `panel.name`. **Requires non-blank text** (inline validation error `"Tên bảng không được để trống"`, Save disabled while blank). Updates top-left label immediately and broadcasts via CRDT delta. |
| **Pin Panel** | Floating bar | Shared (CRDT) | Toggles `panel.pinned` via CRDT (saved alongside the note). Shows pin icon in panel header and surfaces pinned panels in `NoteScreen` (**"BẢNG ĐÃ GHIM"** strip) — tapping opens `notes/{noteId}/edit?panelId={panelId}` and scrolls directly to that panel. |
| **Panel Reminder** | Floating bar | Personal (Room) | Opens existing `ReminderPickerDialog(initial = userMeta.reminder)`. Saves to `panel_user_meta` for `(userId, noteId, panelId)` and schedules an Android alarm via `ReminderScheduler` keyed by `"${noteId}::panel::${panelId}"` (independent of `note.reminder`). Surfaced in `ReminderScreen` alongside note reminders; tapping opens `notes/{noteId}/edit?panelId={panelId}`. |
| **Checkbox Progress (%)** | `...` Menu (Toggle) | Shared (CRDT) | Toggles `panel.showProgress` via CRDT. Recursively counts all `NoteBlock.Checkbox` descendants (`checked` / `total`) and renders `"60% (3/5)"` + thin progress bar in the panel header. Updates live as checkboxes change. |
| **Tag This Panel** | `...` Menu | Personal (Room) | Opens `PanelTagPickerDialog` using the current user's `TagViewModel.tags` (multi-select checkmarks). Persists to `panel_user_meta.tags`, renders `TagChip`s with exact user tag colors inside the panel, and makes the panel searchable by tag locally. |
| **Toggle Border** | `...` Menu (Toggle) | Shared (CRDT) | Toggles `panel.showBorder` (default `true`) via CRDT. Switches between subtle `0.75.dp` border and borderless. |
| **Copy Panel** | `...` Menu | Shared (CRDT) / Local | **Duplicate Panel** (`duplicatePanel(panelId)`): deep-clones `ModelBox` and nested children with fresh `newNoteBlockId()`s, `name = "${panel.name} (Bản sao)"`, `pinned = false`, inserts right after the original panel via CRDT (does not copy personal reminders/tags). Also includes **"Sao chép nội dung"** to copy panel plain text to system clipboard. |
| **Delete Panel** | `...` Menu | Shared (CRDT) | Removes the panel via CRDT `deleteBlock(panelId)` (with confirmation if non-empty or Snackbar Undo), deletes its `panel_user_meta` row, cancels its panel alarm, and clears `activePanelId`. |

---

## 6. Deep-Linking & Navigation for Pinned / Reminded Panels

1. **Route parameter (`App.kt`):** Extend `notes/{noteId}/edit` to accept an optional `panelId` query parameter: `notes/{noteId}/edit?panelId={panelId}`.
2. **`NoteEditViewModel`:** Reads `savedStateHandle.get<String>("panelId")`, sets `activePanelId = panelId` and `pendingScrollToPanelId = panelId`.
3. **`NotePanel` (`NoteRenderer.kt`):** Uses `BringIntoViewRequester` so when `pendingScrollToPanelId == block.id`, the editor smoothly scrolls to bring that panel into view and shows its active highlight.
4. **`ReminderAlarmReceiver`:** Recognizes composite IDs `"${noteId}::panel::${panelId}"`, reschedules repeating reminders from `PanelUserMetaDao`, and attaches `noteId` + `panelId` extras to the notification `PendingIntent`.

---

## 7. Phased Implementation Plan

### Phase 1 — Shared Model, CRDT Schema & Personal Room Storage
1. Extend `NoteBlock.ModelBox` in `NoteRenderer.kt` with `name`, `showBorder`, `pinned`, `showProgress` + helpers (`checkboxProgress()`, `deepCopyForDuplicate()`, `extractPlainText()`, `findParentPanelId()`, `extractPinnedPanels()`).
2. Update `NoteCrdtProjector.kt` (Android), `NoteCrdtDocument.kt`, `NoteCrdtEditorEngine.kt`, `NoteCrdtProjector.java` (Backend), and `NoteSearchTextExtractor.java` (Backend) for the 4 shared fields.
3. Add `PanelUserMetaEntity`, `PanelUserMetaDao`, `PanelUserMetaRepository`, and Room DB migration in `AppDatabase.kt` for personal `tags` & `reminder` per `(userId, noteId, panelId)`.

### Phase 2 — ViewModel Actions & Panel Alarm Scheduling
1. Update `NoteEditViewModel.kt`:
   * Observe `panelUserMeta` map (`Map<String, PanelUserMetaEntity>`) for the active `(userId, noteId)`.
   * Add `activePanelId`, `pendingScrollToPanelId`, and all actions: `renamePanel`, `togglePanelPinned`, `setPanelReminder`, `clearPanelReminder`, `togglePanelShowProgress`, `togglePanelShowBorder`, `togglePanelTag`, `duplicatePanel`, `deletePanel`.
   * Auto-assign a non-blank name (e.g. `"Panel N"`) when inserting a new panel via `addModelBox()`.
2. Update `ReminderScheduler.kt` and `ReminderAlarmReceiver.kt` to schedule/cancel/reschedule personal panel alarms from `PanelUserMetaDao` under `"${noteId}::panel::${panelId}"`.
3. Hook tag deletion (`TagRepository.delete`) and note deletion to clean up orphaned `panel_user_meta` entries and alarms.

### Phase 3 — Floating Action Bar, Panel Chrome & Dialogs
1. Create `ui/components/note/NotePanelActionBar.kt` containing:
   * `NotePanelFloatingActionBar` (Discord-style non-focusable `Popup` pill, role-aware for `OWNER`/`EDITOR` vs `VIEWER`).
   * `RenamePanelDialog` (required non-blank validation).
   * `PanelTagPickerDialog` (multi-select from `TagViewModel.tags`).
   * `PanelCheckboxProgressBadge` (`"60% (3/5)"` + compact progress bar).
2. Update `NotePanel` in `NoteRenderer.kt` with barrier padding (`6.dp` outer / `10.dp` inner), default subtle border (`0.75.dp`), top-left name header, personal reminder/tag chips, and `BringIntoViewRequester`.
3. Wire dialogs and callbacks in `NoteEditScreen.kt`.

### Phase 4 — Surfacing Pinned Panels & Panel Reminders in List Screens
1. **`NoteScreen.kt`:** Show compact **"BẢNG ĐÃ GHIM"** strip for pinned panels across active notes; tapping navigates to `notes/{noteId}/edit?panelId={panelId}`.
2. **`ReminderScreen.kt`:** Combine note-level reminders and the current user's personal panel reminders from `PanelUserMetaDao`, clearly showing panel name + parent note title; tapping navigates to `notes/{noteId}/edit?panelId={panelId}`.
3. **`App.kt`:** Register optional `panelId` query parameter on `notes/{noteId}/edit`.

---

## 8. Verification & Test Plan

### Unit Tests (Android & Backend)
1. **Serialization & Backward Compatibility (`NoteContentFormatTest`):** Round-trip `ModelBox` with `name`, `showBorder`, `pinned`, `showProgress` and verify legacy JSON defaults.
2. **CRDT Parity (`NoteCrdtDocumentTest` & Backend `NoteCrdtProjectorTest`):** Mutate shared panel fields, exchange binary Automerge deltas between Android and Backend, verify lossless round-trip, and confirm personal `reminder`/`tags` are NOT written into the shared CRDT.
3. **Personal `PanelUserMetaDao` Tests:** Verify user isolation (`userA`'s panel tags & reminders never appear for `userB` on the same `(noteId, panelId)`), tag deletion cleanup, and panel deletion cleanup.
4. **Checkbox Progress & Duplication:** Recursive checkbox counts (0 checkboxes, mixed, nested panels) and `duplicatePanel` fresh IDs + cleared `pinned`.
5. **Panel Reminder Scheduling:** Independent alarm IDs `"${noteId}::panel::${panelId}"` vs `noteId`, cancel on delete, and repeat advancement.
