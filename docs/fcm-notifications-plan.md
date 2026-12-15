# FCM Push Notifications, Persistent Notification Center & Collaboration Consent Plan

> **Scope:** Introduce a unified **Notification** domain backed by PostgreSQL persistence (`notifications`, `user_fcm_tokens`) and **Firebase Cloud Messaging (FCM)** push delivery across `backend` (Spring Boot) and `frontend` (Android / Jetpack Compose), while upgrading **Note Collaboration** to an explicit **opt-in consent flow** (Pending -> Accept / Decline) and wiring **Feedback** status updates and future domain events into the same pipeline.

---

## 1. Current Codebase Audit & Review Findings

### What Already Exists (Strong Foundation)
* **Backend (`backend/`):**
  * `com.google.firebase:firebase-admin:9.12.0` is already in `backend/build.gradle`.
  * `FirebaseConfig.java` already initializes `FirebaseApp` and `FirebaseAuth` using `app.firebase.credentials-path` and `app.firebase.enabled`. Adding `FirebaseMessaging` requires only one additional `@Bean`.
  * `NoteRealtimePublisher.java` already establishes the `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` + Gateway abstraction (`AblyGateway`) pattern.
  * Flyway migrations currently go up to `V12__create_system_maintenance.sql` (next migration: **`V13`**).
  * `SecurityConfig.java` authenticates `.anyRequest().authenticated()` via `BearerIdentityFilter`, so new `/notifications/**` endpoints are protected by default.
  * `FeedbackService.java` already supports `createFeedback` and admin `updateFeedbackStatus(id, UpdateFeedbackStatusRequest)` (with `status` and `adminNote`).
* **Frontend (`frontend/`):**
  * `firebase-bom` (`33.10.0`), `firebase-auth`, and conditional `com.google.gms.google-services` plugin are already wired in `frontend/app/build.gradle.kts` and `frontend/gradle/libs.versions.toml`.
  * `AndroidManifest.xml` already declares `android.permission.POST_NOTIFICATIONS` (alongside `INTERNET`, `VIBRATE`).
  * `AppDatabase.kt` is currently at **Room version 9**.
  * `NotificationSettingsSection.kt` already stores user quiet-hour preferences (`disableAllNotifications`, `disableMorning`, `disableAfternoon`, `disableNight`) synced via `UserSettingsApi`.

### Gaps & Risks Found During Review
1. **Collaboration Adds Members Without Consent:**
   * `NoteCollaborationService.setCollaborator()` immediately inserts a row into `note_collaborators` (`V4__note_collaboration.sql`).
   * `NoteRepository.VISIBLE` and `NoteMembershipService` immediately grant visibility, edit/view permissions, and Ably realtime tokens to any row in `note_collaborators` — the invited user has no chance to accept or decline.
   * Accepted collaborators currently cannot **leave** a shared note themselves (`removeCollaborator` calls `notes.lockOwnedNoteForSharing(noteId)`, restricting removal to the owner).
2. **No Persistent Notification Store or Push Channel:**
   * Users have no Notification Center / inbox to review invitations, role changes, removals, or admin feedback responses.
   * When the app is closed or backgrounded, Ably WebSockets disconnect; there is no FCM push channel to wake the device or inform the user.
3. **Feedback Status Updates Are Silent:**
   * When an admin/moderator calls `PATCH /feedbacks/{id}/status` with a new status or `adminNote`, the submitting user is never notified.
4. **Notification Preferences vs. Persistence:**
   * Quiet hours (`disableAllNotifications`, morning/afternoon/night) should suppress **push alerts/sounds**, **not** prevent saving the persistent notification record in PostgreSQL (otherwise users would miss invitations sent while muted).

---

## 2. Key Architecture Decisions

| Decision | Choice | Rationale |
| :--- | :--- | :--- |
| **Consent Data Model** | **Extend `note_collaborators` with `status` (`PENDING`, `ACCEPTED`, `DECLINED`), `invited_by`, `invited_at`, `responded_at`** | Zero data loss for existing rows (default `'ACCEPTED'`). Composite PK `(note_id, user_id)` prevents duplicate pending invites natively. Owner sees pending invitees in the same collaborator list and can cancel them. |
| **Access Enforcement** | **Gate `NoteRepository.VISIBLE` and `NoteMembershipService` on `status = 'ACCEPTED'`** | Guarantees `PENDING` and `DECLINED` users cannot read notes, edit notes, list collaborators, or obtain Ably realtime tokens until they explicitly accept. |
| **Persistence vs. Push** | **Always persist to `notifications` table inside DB transaction; dispatch FCM asynchronously `AFTER_COMMIT`** | Never loses a notification if FCM is unavailable, user is offline, or user denied OS push permission. Never holds DB connections/locks during external Google FCM HTTP calls, and never pushes if a transaction rolls back. |
| **Device Token Management** | **Dedicated `user_fcm_tokens` table (1-to-many per user, `UNIQUE(token)`) + 4-layer logout isolation** | Supports multi-device users (phone + tablet), handles token rotation cleanly, removes token on logout (online `DELETE` + `FirebaseMessaging.deleteToken()` + client-side `recipientId` filter + atomic reassignment on next login) so a user never receives another account's notifications. |
| **Offline-First Actions** | **`SyncDomain.NOTIFICATION(15)` + `NotificationSyncHandler` in existing `SyncEngine`** | Queues mark-read, mark-all-read, delete, invite Accept/Decline, leave-note, and FCM token registration in `sync_queue` when offline with optimistic Room updates, flushing automatically on reconnect before `NOTE(20)` pull. |
| **FCM Abstraction** | **`FcmGateway` interface (`DefaultFcmGateway` + no-op fallback)** | Mirrors `FirebaseTokenVerifier` and `AblyGateway`, keeping unit and Testcontainers integration tests 100% offline and deterministic. |
| **FCM Payload Type** | **Data-only messages (`AndroidConfig.Priority.HIGH` for invites) with client-side notification rendering** | Ensures `FirebaseMessagingService.onMessageReceived()` always executes (foreground + background), letting Android honor `SettingEntity` quiet hours, route to custom notification channels, update Room unread badge immediately, and attach deep-link intents. |
| **Domain Extensibility** | **Generic `notifications` table with `type`, `category`, `reference_type`, `reference_id`, `payload (JSONB)`, `action_status`** | Supports Collaboration, Feedback, Reminders, and System Maintenance without future schema rewrites. |

---

## 3. Collaboration Consent State Machine & Flows

### 3.1 State Transitions (`note_collaborators.status`)

```mermaid
stateDiagram-v2
    [*] --> PENDING: Owner invites user\nPUT /notes/{id}/collaborators/{userId}?role=...
    PENDING --> ACCEPTED: Invitee accepts\nPOST /notes/{id}/collaborators/me/accept
    PENDING --> DECLINED: Invitee declines\nPOST /notes/{id}/collaborators/me/decline
    PENDING --> [*]: Owner cancels invite\nDELETE /notes/{id}/collaborators/{userId}
    DECLINED --> PENDING: Owner re-invites user\nPUT /notes/{id}/collaborators/{userId}?role=...
    ACCEPTED --> ACCEPTED: Owner changes role\nPUT /notes/{id}/collaborators/{userId}?role=...
    ACCEPTED --> [*]: Owner removes member OR Member leaves\nDELETE /notes/{id}/collaborators/{userId|me}
```

### 3.2 End-to-End Invitation & Consent Sequence

```mermaid
sequenceDiagram
    actor Owner
    participant AppA as Android (Owner)
    participant BE as Spring Boot API
    participant DB as PostgreSQL
    participant FCM as Firebase Cloud Messaging
    participant AppB as Android (Invitee)
    actor Invitee

    Owner->>AppA: Invite User B (EDITOR) in NoteCollaboratorSheet
    AppA->>BE: PUT /notes/{noteId}/collaborators/{userB}?role=EDITOR
    BE->>DB: Upsert note_collaborators (status=PENDING, role=EDITOR)<br/>Insert notifications (type=COLLAB_INVITE_RECEIVED, action_status=PENDING)
    BE-->>AppA: 200 OK (CollaboratorDto status=PENDING)
    Note over BE,FCM: AFTER_COMMIT (@Async)
    BE->>FCM: Send multicast data message to User B active tokens
    FCM-->>AppB: onMessageReceived() -> show notification + cache in Room

    Invitee->>AppB: Tap notification -> opens NotificationScreen
    Invitee->>AppB: Tap "Chấp nhận" (Accept)
    AppB->>BE: POST /notes/{noteId}/collaborators/me/accept
    BE->>DB: Update note_collaborators (status=ACCEPTED, responded_at=NOW)<br/>Advance Note sharing version<br/>Update invite notification (action_status=ACCEPTED, read_at=NOW)<br/>Insert owner notification (type=COLLAB_INVITE_ACCEPTED)
    BE-->>AppB: 200 OK (NoteDto / CollaboratorDto)
    Note over BE,FCM: AFTER_COMMIT
    BE->>FCM: Push COLLAB_INVITE_ACCEPTED to Owner
    AppB->>AppB: Sync shared note into Room & open NoteEditScreen
```

### 3.3 Edge Cases & Consistency Rules
* **Owner cancels invite before invitee responds:** Delete `note_collaborators` row AND mark the invitee's pending `COLLAB_INVITE_RECEIVED` notification as `action_status = 'EXPIRED'`. If the invitee still taps Accept from a stale UI, backend returns `404` / `409` ("Lời mời không còn hiệu lực") and frontend refreshes the notification list.
* **Note is trashed/deleted while invite is pending:** `accept` verifies `note.deletedAt == null`; if trashed, returns `404`/`410` and marks the notification `EXPIRED`.
* **Idempotent Accept/Decline:** Calling `accept` when already `ACCEPTED` (or `decline` when already `DECLINED`) succeeds idempotently without duplicate owner notifications.
* **Owner changes role while `PENDING`:** Updates `role` on the `PENDING` row and updates `payload.role` on the pending notification (no duplicate invite row).
* **Owner removes `ACCEPTED` member or member leaves (`DELETE /me`):** Deletes `note_collaborators` row, calls `noteTags.removeUserTagsFromNote(noteId, userId)`, advances sharing version, publishes Ably `NoteAccessChangedEvent(newRole=null)`, and creates `COLLAB_REMOVED` / `COLLAB_LEFT` notification.
* **Self-invite:** Rejected with `403` (`NoteAccessDeniedException`, already enforced).

---

## 4. Database Schema Design (Flyway)

### Migration `V13__create_notifications_and_collaboration_consent.sql`

```sql
-- 1. Extend note_collaborators with invitation consent lifecycle
ALTER TABLE note_collaborators
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACCEPTED'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    ADD COLUMN invited_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN invited_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN responded_at TIMESTAMPTZ;

CREATE INDEX idx_note_collaborators_user_status
    ON note_collaborators (user_id, status);

-- 2. Multi-device FCM token registry
CREATE TABLE user_fcm_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token TEXT NOT NULL UNIQUE,
    device_id VARCHAR(128),
    platform VARCHAR(16) NOT NULL DEFAULT 'ANDROID'
        CHECK (platform IN ('ANDROID', 'IOS', 'WEB')),
    device_name VARCHAR(120),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_fcm_tokens_user_active
    ON user_fcm_tokens (user_id)
    WHERE active = TRUE;

-- 3. Persistent notification center
CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    type VARCHAR(48) NOT NULL,
    category VARCHAR(24) NOT NULL
        CHECK (category IN ('COLLABORATION', 'FEEDBACK', 'REMINDER', 'SYSTEM')),
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    reference_type VARCHAR(32),
    reference_id UUID,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    action_status VARCHAR(16)
        CHECK (action_status IS NULL OR action_status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    read_at TIMESTAMPTZ,
    push_status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (push_status IN ('PENDING', 'SENT', 'PARTIAL', 'SKIPPED', 'FAILED')),
    push_sent_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_notifications_recipient_created
    ON notifications (recipient_id, created_at DESC);

CREATE INDEX idx_notifications_recipient_unread
    ON notifications (recipient_id)
    WHERE read_at IS NULL;

CREATE INDEX idx_notifications_reference
    ON notifications (reference_type, reference_id, recipient_id);
```

### Notification Type Catalog

| `type` | `category` | `reference_type` | `action_status` | Trigger |
| :--- | :--- | :--- | :--- | :--- |
| `COLLAB_INVITE_RECEIVED` | `COLLABORATION` | `NOTE` | `PENDING` -> `ACCEPTED` / `DECLINED` / `EXPIRED` | Owner invites a user to a note |
| `COLLAB_INVITE_ACCEPTED` | `COLLABORATION` | `NOTE` | `NULL` | Invitee accepts invitation (sent to owner) |
| `COLLAB_INVITE_DECLINED` | `COLLABORATION` | `NOTE` | `NULL` | Invitee declines invitation (sent to owner) |
| `COLLAB_ROLE_CHANGED` | `COLLABORATION` | `NOTE` | `NULL` | Owner changes accepted member's role |
| `COLLAB_REMOVED` | `COLLABORATION` | `NOTE` | `NULL` | Owner removes accepted member |
| `COLLAB_LEFT` | `COLLABORATION` | `NOTE` | `NULL` | Accepted member voluntarily leaves note (sent to owner) |
| `FEEDBACK_STATUS_UPDATED` | `FEEDBACK` | `FEEDBACK` | `NULL` | Staff updates feedback status or `adminNote` |
| `SYSTEM_ANNOUNCEMENT` | `SYSTEM` | `SYSTEM` | `NULL` | Future: scheduled maintenance / admin broadcasts |

---

## 5. Backend Implementation Plan (`backend/`)

### 5.1 Firebase Messaging Configuration & Gateway
* **`core/config/FirebaseConfig.java`:**
  * Add `@Bean public FirebaseMessaging firebaseMessaging(FirebaseApp firebaseApp)` (returns `null` when `firebaseApp == null`).
* **`core/config/AsyncConfig.java`:**
  * Enable `@EnableAsync` and configure a bounded `ThreadPoolTaskExecutor` bean (`notificationTaskExecutor`, e.g., core=2, max=8, queue=200) for non-blocking FCM dispatch.
* **`application.properties`:**
  ```properties
  app.notifications.fcm.enabled=${FCM_ENABLED:true}
  ```
* **New package `com.example.personal_management_app.notification`:**
  * `gateway/FcmGateway.java` — interface:
    * `boolean isEnabled()`
    * `FcmBatchResult sendMulticast(List<String> tokens, Map<String, String> data, boolean highPriority)`
  * `gateway/DefaultFcmGateway.java` — wraps `FirebaseMessaging.sendEachForMulticast(MulticastMessage)`:
    * Uses `AndroidConfig.Priority.HIGH` for invites and `NORMAL` for informational updates.
    * Inspects per-token `SendResponse` and returns invalid/unregistered tokens (`MessagingErrorCode.UNREGISTERED`, `INVALID_ARGUMENT`) so `NotificationPushDispatcher` deactivates them automatically.

### 5.2 Notification Module (`notification/`)
* **Entities & Repositories:**
  * `UserFcmToken` + `UserFcmTokenRepository` (`findByToken`, `findByUserIdAndActiveTrue`, `deactivateByToken`, `deleteByUserIdAndToken`).
  * `Notification` + `NotificationRepository` (paginated `findByRecipientIdOrderByCreatedAtDesc`, filter by `unreadOnly` / `category`, `countByRecipientIdAndReadAtIsNull`, bulk `markAllAsRead(recipientId, now)`, `findPendingByReference(recipientId, referenceType, referenceId)`).
* **Services:**
  * `DeviceTokenService`:
    * `registerToken(RegisterDeviceTokenRequest)` — upserts by `token`, reassigning `userId` to current user if token previously belonged to another account on the same device, sets `active = true`, updates `lastSeenAt`.
    * `unregisterToken(String token)` — deletes/deactivates token for the current user on logout.
  * `NotificationService`:
    * `createNotification(CreateNotificationCommand)` — persists `Notification` row inside the caller's transaction and publishes `NotificationCreatedEvent(notificationId)`.
    * `updateActionStatusByReference(recipientId, referenceType, referenceId, newActionStatus, markRead)` — keeps notification cards in sync when invites are accepted, declined, or cancelled.
    * `getMyNotifications(Boolean unreadOnly, NotificationCategory category, Pageable pageable)`
    * `getUnreadCount()`
    * `markAsRead(UUID notificationId)` / `markAllAsRead()`
    * `deleteNotification(UUID notificationId)`
  * `NotificationPushDispatcher`:
    * `@Async("notificationTaskExecutor")` + `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` on `NotificationCreatedEvent`.
    * Loads recipient's active FCM tokens. If none -> marks `push_status = SKIPPED`.
    * Builds compact `Map<String, String>` data payload (`notificationId`, `recipientId`, `type`, `category`, `title`, `body`, `referenceType`, `referenceId`, `actionStatus`, `createdAt`). Including `recipientId` enables the Android client to drop stale pushes if the device is logged out or switched to another account.
    * Calls `FcmGateway.sendMulticast(...)`, deactivates any dead tokens returned, and updates `push_status` (`SENT` / `PARTIAL` / `FAILED`) + `push_sent_at`.

### 5.3 REST API Contracts (`/notifications`)

| Method | Endpoint | Purpose |
| :--- | :--- | :--- |
| `POST` | `/notifications/devices` | Register or refresh current user's FCM device token (`{ token, deviceId?, platform?, deviceName? }`) |
| `DELETE` | `/notifications/devices` | Unregister FCM token on logout (`?token=...` or request body) |
| `GET` | `/notifications` | Paginated notifications for current user (`?unreadOnly=true&category=COLLABORATION&page=0&size=20`) |
| `GET` | `/notifications/unread-count` | Lightweight unread badge count (`{ "unreadCount": 3 }`) |
| `PATCH` | `/notifications/{id}/read` | Mark a single notification as read |
| `PATCH` | `/notifications/read-all` | Mark all unread notifications for current user as read |
| `DELETE` | `/notifications/{id}` | Dismiss/delete a notification from inbox |

### 5.4 Collaboration Consent Updates (`note/collaboration/` & `note/core/`)
* **Entities & Enums:**
  * Add `CollaboratorStatus` enum (`PENDING`, `ACCEPTED`, `DECLINED`).
  * Update `NoteCollaborator` entity with `status`, `invitedBy`, `invitedAt`, `respondedAt`.
  * Update `CollaboratorDto` to include `CollaboratorStatus status` and `OffsetDateTime invitedAt`.
* **Visibility & Membership Guards (CRITICAL):**
  * `NoteRepository.VISIBLE`: change `NoteCollaborator` subquery to require `and member.status = com.example.personal_management_app.note.collaboration.enums.CollaboratorStatus.ACCEPTED`.
  * `NoteMembershipService`: restrict `contains`, `hasRole`, `findRole`, `countByNoteId`, and `findByNoteIds` to `status = ACCEPTED`.
* **`NoteCollaborationService` & `NoteCollaboratorController`:**
  * `GET /notes/{id}/collaborators`:
    * Owner sees `PENDING` and `ACCEPTED` members (excluding `DECLINED`).
    * Accepted collaborators see only `ACCEPTED` members.
  * `PUT /notes/{id}/collaborators/{userId}?role=...`:
    * New or previously `DECLINED` user -> save `PENDING`, create `COLLAB_INVITE_RECEIVED` notification (`actionStatus = PENDING`, payload includes `noteId`, `noteTitle`, `role`, `inviterName`). Do **not** publish Ably access event yet.
    * Already `PENDING` -> update `role` and update pending notification payload.
    * Already `ACCEPTED` -> update `role`, advance sharing version, publish `NoteAccessChangedEvent` (Ably), and create `COLLAB_ROLE_CHANGED` notification.
  * `POST /notes/{id}/collaborators/me/accept`:
    * Invitee accepts their `PENDING` invite -> `ACCEPTED`, `respondedAt = now`, advance sharing version, publish `NoteAccessChangedEvent`, update invite notification to `ACCEPTED` + read, notify owner (`COLLAB_INVITE_ACCEPTED`).
  * `POST /notes/{id}/collaborators/me/decline`:
    * Invitee declines their `PENDING` invite -> `DECLINED`, `respondedAt = now`, update invite notification to `DECLINED` + read, notify owner (`COLLAB_INVITE_DECLINED`).
  * `DELETE /notes/{id}/collaborators/me`:
    * Accepted collaborator leaves the note -> delete row, remove their personal `NoteTag` links, advance sharing version, publish `NoteAccessChangedEvent(null)`, notify owner (`COLLAB_LEFT`).
  * `DELETE /notes/{id}/collaborators/{userId}` (owner):
    * If `PENDING`: delete row and mark invitee's notification `EXPIRED`.
    * If `ACCEPTED`: existing removal flow + create `COLLAB_REMOVED` notification.

### 5.5 Feedback Notification Integration (`feedback/core/`)
* In `FeedbackService.updateFeedbackStatus(UUID id, UpdateFeedbackStatusRequest request)`:
  * Detect whether `status` or `adminNote` actually changed.
  * When changed (and `feedback.getUserId() != currentUserId`), call `notificationService.createNotification(...)` with:
    * `type = FEEDBACK_STATUS_UPDATED`, `category = FEEDBACK`, `referenceType = FEEDBACK`, `referenceId = feedback.getId()`
    * `title` / `body` summarizing the new status (e.g., `"Phản hồi của bạn đã được xử lý"`) and snippet of `adminNote` if present.
    * `payload = { feedbackId, status, adminNote }`.

---

## 6. Frontend Implementation Plan (`frontend/`)

### 6.1 Dependencies & Manifest
* **`frontend/gradle/libs.versions.toml`:**
  ```toml
  firebase-messaging = { group = "com.google.firebase", name = "firebase-messaging" }
  ```
* **`frontend/app/build.gradle.kts`:**
  ```kotlin
  implementation(libs.firebase.messaging)
  ```
* **`frontend/app/src/main/AndroidManifest.xml`:**
  * Set `android:launchMode="singleTop"` on `MainActivity` so tapping a notification while the app is open delivers the intent to `onNewIntent()`.
  * Register `AppFirebaseMessagingService` with `com.google.firebase.MESSAGING_EVENT` intent-filter (`android:exported="false"`).

### 6.2 FCM Service, Channels & Token Sync
* **New package `core/notifications/`:**
  * `NotificationChannels.kt`: creates 4 Android notification channels on app startup (`PersonalManagementApp.onCreate`):
    * `collab_invitations` (HIGH — `"Lời mời cộng tác"`)
    * `collab_updates` (DEFAULT — `"Cập nhật cộng tác"`)
    * `feedback_updates` (DEFAULT — `"Phản hồi & Hỗ trợ"`)
    * `system_announcements` (DEFAULT — `"Thông báo hệ thống"`)
  * `AppFirebaseMessagingService.kt` (`@AndroidEntryPoint`):
    * `onNewToken(token)`: if `SessionManager.hasValidSession()`, registers token via `NotificationRepository.registerDeviceToken(token)` (if offline or failed, enqueues `REGISTER_TOKEN` in `sync_queue` via `SyncQueueCoalescer`).
    * `onMessageReceived(remoteMessage)`:
      1. Extracts `data` payload (`notificationId`, `recipientId`, `type`, `category`, `title`, `body`, `referenceType`, `referenceId`, `actionStatus`).
      2. **Cross-user guard:** Checks `val activeUserId = sessionManager.sessionState.value?.userId`. If `activeUserId == null || activeUserId != recipientId`, **silently drops** the push (never renders or caches another user's notification).
      3. Upserts into local Room `NotificationDao` immediately so the in-app unread badge and list update in real time.
      4. Checks user's local `SettingEntity` quiet-hour rules (`disableAllNotifications`, `disableMorning/Afternoon/Night`). If muted, skips OS notification banner (item remains in Notification Center).
      5. Otherwise posts an OS notification via `NotificationManagerCompat` with a `PendingIntent` targeting `MainActivity` containing deep-link extras.
  * `FcmTokenSyncManager.kt` & **4-Layer Logout Token Removal (`ProfileViewModel.logout()`):**
    * **On login / session restore:** Fetches `FirebaseMessaging.getInstance().token` and calls `POST /notifications/devices` (or enqueues `REGISTER_TOKEN` in `sync_queue` if offline).
    * **On logout (`ProfileViewModel.logout()`):** Executes in strict order **before** clearing the JWT session:
      1. **Online backend removal:** Calls `DELETE /notifications/devices?token=<currentToken>` with a short timeout (e.g., 3s) while the Bearer JWT is still valid so the user's token row is removed immediately from `user_fcm_tokens`.
      2. **Local Firebase token invalidation (offline-safe):** Calls `FirebaseMessaging.getInstance().deleteToken()` so Google invalidates the physical device token even if the user logged out offline (any subsequent push to the old token returns `UNREGISTERED` and is auto-deactivated on the backend).
      3. **Clear OS tray & session:** Calls `NotificationManagerCompat.from(appContext).cancelAll()`, clears session (`sessionManager.clearSession()`), and signs out of `googleSignInHelper`.
      4. **Next-login reassignment + client guard:** If another user logs in on the same device, `POST /notifications/devices` atomically reassigns `user_id` on `UNIQUE(token)`, and `onMessageReceived()` verifies `recipientId == activeUserId`.

### 6.3 Offline Action Queue (`SyncEngine` Integration)
All notification and consent actions work offline-first by reusing the existing `SyncQueueEntity` / `SyncQueueCoalescer` / `SyncEngine` / `WorkManagerSyncScheduler` pipeline:
* **`SyncTypes.kt`:**
  * Add `NOTIFICATION(15)` to `SyncDomain` (priority `15`, ahead of `NOTE(20)` so an offline `ACCEPT_INVITE` flushes to the backend before `NoteSyncHandler.pull()` runs, making the newly joined shared note appear in the same sync cycle).
  * Add `SyncOperation` values (or structured `payloadJson` actions under `SyncDomain.NOTIFICATION`): `MARK_READ`, `MARK_ALL_READ`, `DELETE`, `ACCEPT_INVITE`, `DECLINE_INVITE`, `LEAVE_NOTE`, `REGISTER_TOKEN`.
* **Optimistic Local Updates & Coalescing (`SyncQueueCoalescer.kt`):**
  * **Mark read / Mark all read / Delete:** Update Room `NotificationDao` immediately and enqueue in `sync_queue`. Coalescing rules: `MARK_READ` + `DELETE` -> keep `DELETE`; duplicate `MARK_ALL_READ` or `REGISTER_TOKEN` -> keep latest single task.
  * **Accept / Decline invitation:** Update Room `NotificationEntity.actionStatus` (`ACCEPTED` / `DECLINED`) + `isRead = true` + `syncState = PENDING_UPDATE` immediately and enqueue. Show a subtle `"Đang chờ đồng bộ..."` indicator while offline.
  * **Leave shared note:** Remove shared note from Room locally and enqueue `LEAVE_NOTE` (`DELETE /notes/{noteId}/collaborators/me`).
* **`NotificationSyncHandler.kt` (bound via `@Binds @IntoSet` in `SyncModule.kt`):**
  * `pushTask(userId, task)`: executes the corresponding REST endpoint (`PATCH /notifications/{id}/read`, `PATCH /notifications/read-all`, `DELETE /notifications/{id}`, `POST /notes/{noteId}/collaborators/me/accept`, `POST .../decline`, `DELETE .../me`, `POST /notifications/devices`).
  * **Stale / expired invite handling:** If `ACCEPT_INVITE` or `DECLINE_INVITE` returns `404` / `409` / `410` (owner cancelled invite or deleted note while offline), mark the local notification `actionStatus = "EXPIRED"`, return `SyncTaskResult.ResolvedWithEvents(...)` (emitting a UI notice `"Lời mời không còn hiệu lực"`), and do not retry infinitely.
  * `pull(userId)`: fetches latest notifications from `GET /notifications` and merges into Room `NotificationDao` (preserving any locally queued `PENDING_UPDATE` / `PENDING_DELETE` rows until their push succeeds).
* **Runtime Permission (Android 13+ / API 33+):**
  * Prompt `Manifest.permission.POST_NOTIFICATIONS` once after login (using `ActivityResultContracts.RequestPermission()`), storing a flag so the user isn't nagged repeatedly if they decline.

### 6.4 Local Persistence & API Layer
* **Room (`AppDatabase.kt` version 9 -> 10):**
  * Add `NotificationEntity` (`id`, `userId`, `type`, `category`, `title`, `body`, `referenceType`, `referenceId`, `payloadJson`, `actionStatus`, `isRead`, `syncState`, `createdAt`).
  * Add `NotificationDao` (`observeByUser`, `observeUnreadCount`, `upsertAll`, `markRead`, `markAllRead`, `updateActionStatus`, `deleteById`, `clearForUser`).
* **Retrofit APIs:**
  * New `NotificationApi.kt`: `registerDevice`, `unregisterDevice`, `getNotifications`, `getUnreadCount`, `markAsRead`, `markAllAsRead`, `deleteNotification`.
  * Update `NoteCollaboratorApi.kt`:
    * Add `acceptInvitation(noteId)`, `declineInvitation(noteId)`, `leaveNote(noteId)`.
    * Update `CollaboratorDto` with `status: String = "ACCEPTED"` and `invitedAt: String? = null`.
* **Repositories:**
  * `NotificationRepository.kt`: combines `NotificationApi` + `NotificationDao` (offline-readable inbox, optimistic read/action updates, pull-to-refresh).
  * `NoteCollaboratorRepository.kt`: exposes `acceptInvitation`, `declineInvitation`, `leaveNote`; on `acceptInvitation`, triggers `SyncEngine` pull so the newly joined note appears immediately in `NoteScreen`.

### 6.5 UI, Navigation & Deep-Linking
* **Top Bar (`MainTopBar.kt`):**
  * Add a Notification Bell `IconButton` with a `BadgedBox` showing `unreadCount` (collected from `NotificationDao.observeUnreadCount(userId)`), navigating to `notifications_screen`.
* **Notification Center (`ui/screen/notifications/NotificationScreen.kt` + `NotificationViewModel.kt`):**
  * Filter chips: `Tất cả`, `Chưa đọc`, `Lời mời`.
  * Top bar action: `"Đọc tất cả"`.
  * Notification cards:
    * Unread indicator dot + category icon + relative timestamp.
    * For `COLLAB_INVITE_RECEIVED` with `actionStatus == "PENDING"`: inline **"Chấp nhận"** (primary) and **"Từ chối"** (outlined) buttons with per-item loading state.
    * After accepting: badge `"Đã tham gia"` + tap opens `note_edit_screen/{noteId}`.
    * After declining/expiring: muted badge `"Đã từ chối"` / `"Lời mời đã hết hạn"`.
    * For `FEEDBACK_STATUS_UPDATED`: displays status chip + `adminNote` preview; tap opens `help_screen`.
* **Collaborator Sheet (`NoteCollaboratorSheet.kt`):**
  * Show `"Chờ xác nhận"` badge for `status == "PENDING"` invitees; owner's remove button displays tooltip/action `"Hủy lời mời"`.
  * For accepted non-owner collaborators, show `"Rời khỏi ghi chú"` button with confirmation dialog.
* **Deep-Link Handling (`MainActivity.kt` + `PersonalManagementApp`):**
  * Extract `notification_route` / `reference_type` / `reference_id` from `intent` in `onCreate` and `onNewIntent` into a `MutableStateFlow<NotificationDeepLink?>`.
  * Observe in `PersonalManagementApp` (once authenticated) to navigate to:
    * `COLLAB_INVITE_RECEIVED` -> `notifications_screen` (so user explicitly sees Accept/Decline)
    * `COLLAB_INVITE_ACCEPTED` / `COLLAB_ROLE_CHANGED` -> `note_edit_screen/{noteId}`
    * `FEEDBACK_STATUS_UPDATED` -> `help_screen`

---

## 7. Phased Rollout & Implementation Order

1. **Phase 1 — Backend Schema & Collaboration Consent:**
   * Add `V13__create_notifications_and_collaboration_consent.sql`.
   * Update `NoteCollaborator`, `NoteRepository.VISIBLE`, `NoteMembershipService`, `NoteCollaborationService`, and `NoteCollaboratorController` (`accept`, `decline`, `leave`).
   * Verify existing collaboration & note visibility tests + add new consent state-machine tests.
2. **Phase 2 — Backend Notification Store, FCM Gateway & Feedback Hook:**
   * Add `FirebaseMessaging` bean, `AsyncConfig`, `FcmGateway`, `DeviceTokenService`, `NotificationService`, `NotificationPushDispatcher`, and `NotificationController`.
   * Hook `NoteCollaborationService` and `FeedbackService.updateFeedbackStatus` into `NotificationService`.
   * Add unit + MockMvc + Testcontainers integration tests with mocked `FcmGateway`.
3. **Phase 3 — Frontend FCM Infrastructure & Room Cache:**
   * Add `firebase-messaging`, `NotificationChannels`, `AppFirebaseMessagingService`, `FcmTokenSyncManager`, `NotificationApi`, `NotificationEntity`/`NotificationDao` (Room v10), and `NotificationRepository`.
   * Wire token registration on login/restore and unregistration on logout; add Android 13+ `POST_NOTIFICATIONS` permission prompt.
4. **Phase 4 — Frontend UI, Consent Actions & Deep-Linking:**
   * Add Bell icon + unread badge in `MainTopBar.kt`.
   * Build `NotificationScreen.kt` + `NotificationViewModel.kt` with inline Accept/Decline actions.
   * Update `NoteCollaboratorSheet.kt` (Pending badge, Cancel invite, Leave note).
   * Wire deep-linking in `MainActivity.kt` & `PersonalManagementApp`.

---

## 8. Verification Plan

### Backend Automated Tests
* **Collaboration Consent (`NoteCollaborationServiceTest` / Integration):**
  * Invited user (`PENDING`) **cannot** see note in `GET /notes`, `GET /notes/{id}`, search, or obtain an Ably token (`POST /notes/{id}/realtime/token` -> `403`/`404`).
  * Accepting (`POST /notes/{id}/collaborators/me/accept`) grants access, bumps note version, updates invite notification to `ACCEPTED`, and creates `COLLAB_INVITE_ACCEPTED` for owner.
  * Declining (`POST /notes/{id}/collaborators/me/decline`) keeps note hidden and allows owner to re-invite later.
  * Cancelling a pending invite expires the invitee's notification; subsequent accept returns `404`/`409`.
  * Accepted member leaving (`DELETE /notes/{id}/collaborators/me`) revokes access, removes their personal tags on the note, and notifies owner.
* **Notification & FCM (`NotificationServiceTest`, `NotificationPushDispatcherTest`):**
  * Device token upsert reassigns token cleanly across users on the same device and deactivates on logout.
  * `NotificationPushDispatcher` runs `AFTER_COMMIT` (not invoked if transaction rolls back) and marks `UNREGISTERED` tokens `active = false`.
  * `FeedbackService.updateFeedbackStatus` creates `FEEDBACK_STATUS_UPDATED` notification only when status/adminNote changes.

### Frontend & End-to-End Manual Verification
* **Physical Device / Play Services Emulator (2 test accounts: A & B):**
  1. Log in as B -> verify `POST /notifications/devices` persists FCM token in `user_fcm_tokens`.
  2. Put B's app in background (and test killed state).
  3. Log in as A -> invite B to a note -> verify A sees `"Chờ xác nhận"` and B receives FCM push notification.
  4. Verify B does **not** see the note in `NoteScreen` before accepting.
  5. Tap notification on B -> lands on `NotificationScreen` -> tap **"Chấp nhận"** -> note appears in B's `NoteScreen` and A receives `COLLAB_INVITE_ACCEPTED` push.
  6. Submit feedback as B -> update status + `adminNote` as Admin -> verify B receives `FEEDBACK_STATUS_UPDATED` push and persistent inbox entry.
  7. Toggle `"Tắt tất cả thông báo"` on B -> verify OS push banner is suppressed while the notification still appears in `NotificationScreen`.
  8. Log out on B (both online and offline scenarios) -> verify `DELETE /notifications/devices` removes token when online, `FirebaseMessaging.deleteToken()` invalidates token when offline, OS notifications are cleared, and logging in as C on the same device never displays notifications meant for B.
  9. **Offline Queue Test:** Turn on Airplane Mode on B -> accept an invite, mark notifications as read, and dismiss one -> verify optimistic UI updates -> restore network -> verify `NotificationSyncHandler` flushes queued actions in order and `NoteSyncHandler` pulls the newly joined shared note automatically.
