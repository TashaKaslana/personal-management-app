# Google Login (via Firebase Auth) Architecture & Implementation Plan

> **Scope:** Add "Continue with Google" authentication across the Android client (`frontend`) and Spring Boot API (`backend`) using **Firebase Authentication** as a unified social-auth layer, while keeping existing email/password login, PostgreSQL user storage, stateless app JWTs, Room cache, and the offline-first sync engine intact. Setting up Firebase here also establishes the shared foundation for future Firebase capabilities (such as FCM push notifications).

---

## 1. Architecture Decisions

| Decision | Choice | Rationale |
| :--- | :--- | :--- |
| **Auth Model** | **Hybrid: Local Email/Password + Firebase Social Auth** | Existing email/password users stay in PostgreSQL and keep using `POST /auth/login` & `POST /auth/register` with zero migration. Social sign-in (starting with Google) authenticates through Firebase Auth and exchanges the Firebase ID Token for the **same app JWT** (`JwtService.generateToken(user)`), so `BearerIdentityFilter`, `SessionManager`, `BackendApi`, Ably realtime, and `SyncEngine` require zero changes. |
| **Android Google Sign-In Flow** | **Android Credential Manager** (`androidx.credentials` + `googleid`) -> **`FirebaseAuth.signInWithCredential`** | Uses Google's modern Credential Manager bottom sheet (replaces deprecated `GoogleSignInClient`), signs into Firebase Auth to obtain a **Firebase ID Token**, and sends that token to the backend. |
| **Backend Token Verification** | **Firebase Admin SDK** (`com.google.firebase:firebase-admin`) behind a `FirebaseTokenVerifier` interface | Verifies signature, expiration, project audience, and revocation (`verifyIdToken`) with automatic Google public key caching. Wrapping it behind an interface keeps unit/integration tests fast and offline. |
| **Endpoint Design** | **`POST /auth/firebase`** | Provider-agnostic social login endpoint accepting `{ "idToken": "<firebase-id-token>" }`. Any additional Firebase Auth provider added later reuses the exact same endpoint and verifier. |
| **Identity Persistence** | **Add `firebase_uid` (nullable, unique) + nullable `password_hash` on `users`** | Single zero-join lookup (`findByFirebaseUid`) keyed on Firebase's immutable UID, decoupling identity from mutable email addresses and supporting future Firebase providers cleanly. |
| **Account Linking Policy** | **Auto-link verified email to existing active account** | Lookup order: `firebase_uid` -> `email` (only when `decodedToken.isEmailVerified() == true`). If an active local account exists with that verified email, attach `firebase_uid` and issue a JWT. Soft-deleted accounts (`deleted_at IS NOT NULL`) are rejected rather than silently resurrected. |
| **Secret & Config Management** | **`.env` + `application.properties` (backend) & `google-services.json` + `.env` -> `BuildConfig` (frontend)** | Matches existing project conventions (`ABLY_API_KEY` in `backend/src/main/resources/application.properties` and `BACKEND_URL` in `frontend/app/build.gradle.kts`). Service account JSON and `.env` stay gitignored. |

---

## 2. Current Codebase Audit (Baseline)

### Backend (`backend/`)
* **Stack:** Spring Boot 4.1.1, Java 25, PostgreSQL, Flyway (`V1`–`V6`), Spring Security (stateless JWT), JJWT 0.12.6, MapStruct 1.6.3.
* **`V1__create_users_and_access_control.sql` & `User.java`:**
  * `password_hash` is `TEXT NOT NULL` (`@NotNull @Column(nullable = false)`). Google-only users have no local password, so this constraint must be relaxed.
  * `avatar_url` is `VARCHAR(255)`; Google profile image URLs can occasionally exceed 255 characters and should be widened to `TEXT`.
  * `username` and `email` have global `UNIQUE` constraints (`users_username_key`, `users_email_key`) that include soft-deleted rows.
* **`SecurityConfig.java`:**
  * Permits only `"/auth/login"` and `"/auth/register"`. Must permit `"/auth/firebase"`.
* **`AuthController.java` & `AuthService.java`:**
  * `POST /auth/login` and `POST /auth/register` return `RestApiResponse<AuthResponse>` (`{ token, user }`).
  * `AuthService.login()` calls `passwordEncoder.matches(request.getPassword(), user.getPasswordHash())` without checking for `passwordHash == null` — must add a null guard for social-only accounts.
* **`UserService.java`:**
  * `resolveUsername()` derives username from the email prefix and throws `UserUsernameExistsException` on collision. Social auto-provisioning must auto-deduplicate usernames instead of failing.
  * `updatePassword()` assumes `user.getPasswordHash()` is non-null — must handle passwordless accounts cleanly.
* **`V5__seed_default_roles.sql`:**
  * Default `USER` role is already seeded, so JIT-provisioned users can be assigned `UserRoleEnum.USER` safely.

### Frontend (`frontend/`)
* **Stack:** Kotlin, Jetpack Compose, Hilt, Retrofit + Kotlinx Serialization, Room v7 (`AppDatabase.kt`), `minSdk = 26`, `targetSdk = 37`.
* **Firebase:** No Firebase plugins, BOM, or `google-services.json` exist in `frontend/` yet.
* **`AuthApi.kt` & `ApiModels.kt`:**
  * Currently defines `login` and `register` returning `Response<ApiResponse<AuthResponse>>`.
* **`UserRepository.kt` & `AuthViewModel.kt`:**
  * `cacheSession()` and `updateSession()` already handle saving `UserEntity` to Room and updating `SessionManager.sessionState` (`UserSession(userId, token, username)`).
  * `BackendApi.kt` automatically attaches `Authorization: Bearer <token>` from `SessionManager`.
* **`LoginScreen.kt` & `RegisterScreen.kt`:**
  * Vietnamese UI (`"Đăng nhập"`, `"Đăng ký"`). Currently email/password only.
* **`ProfileViewModel.kt`:**
  * `logout()` calls `sessionManager.clearSession()`. Should also sign out of `FirebaseAuth` and clear Credential Manager state so users can switch Google accounts cleanly.
* **`Utils.kt` (`loadAvatarBitmap`):**
  * **Important gap:** Currently decodes only `content://`, `file://`, and local filesystem paths — it returns `null` for `https://` URLs. Google returns an `https://lh3.googleusercontent.com/...` photo URL, so remote avatar loading/caching is needed to display Google avatars.

---

## 3. End-to-End Authentication Flow

```mermaid
sequenceDiagram
    actor User
    participant App as Android App (LoginScreen / RegisterScreen)
    participant CM as Android Credential Manager
    participant FB as Firebase Auth
    participant API as Spring Boot Backend (/auth/firebase)
    participant DB as PostgreSQL (users)

    User->>App: Tap "Tiếp tục với Google"
    App->>CM: getCredential(GetSignInWithGoogleOption(serverClientId = WEB_CLIENT_ID))
    CM-->>App: GoogleIdTokenCredential (googleIdToken)
    App->>FB: FirebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(googleIdToken))
    FB-->>App: FirebaseUser -> getIdToken() -> firebaseIdToken
    App->>API: POST /auth/firebase { "idToken": "<firebaseIdToken>" }
    API->>API: FirebaseTokenVerifier.verify(idToken)<br/>(Firebase Admin SDK: signature, project aud, exp, uid, email_verified)
    API->>DB: 1. Find by firebase_uid<br/>2. Else find by email (link if active & email_verified)<br/>3. Else create user (USER role, unique username, password_hash=NULL)
    DB-->>API: User entity
    API->>API: JwtService.generateToken(user)
    API-->>App: 200 OK { token, user }
    App->>App: UserRepository.cacheSession() -> Room + SessionManager.updateSession()
    App->>User: Navigate to home_screen (SyncEngine starts automatically)
```

---

## 4. Firebase Console Prerequisites

Before implementing/testing with real Google accounts, set up a Firebase project:

1. **Create Firebase Project** in [Firebase Console](https://console.firebase.google.com/).
2. **Register Android App:**
   * Package name: `com.example.personal_management_app` (matches `applicationId` in `frontend/app/build.gradle.kts`).
   * Add **SHA-1** (and SHA-256) debug keystore fingerprint from `./gradlew signingReport` (add release/Play App Signing SHA-1 later before shipping).
   * Download `google-services.json` and place it at `frontend/app/google-services.json`.
3. **Enable Google Sign-In Provider:**
   * Go to **Authentication -> Sign-in method -> Add new provider -> Google -> Enable**.
   * Set the project support email and save.
   * Copy the auto-generated **Web SDK configuration -> Web client ID** (`<id>.apps.googleusercontent.com`) -> save as `GOOGLE_WEB_CLIENT_ID` in `frontend/.env` (or read `default_web_client_id` generated by the Google Services Gradle plugin).
4. **Generate Backend Service Account Key:**
   * Go to **Project Settings -> Service accounts -> Generate new private key**.
   * Save the JSON file outside Git (e.g., `backend/secrets/firebase-service-account.json`, added to `.gitignore`) and point `FIREBASE_CREDENTIALS_PATH` in `backend/.env` to it.

---

## 5. Backend Implementation Plan (`backend/`)

### 5.1 Dependencies & Configuration
* **`backend/build.gradle`:**
  ```groovy
  implementation 'com.google.firebase:firebase-admin:9.4.3'
  ```
* **`backend/src/main/resources/application.properties`:**
  ```properties
  # Firebase Admin SDK (Service Account JSON path; optional in tests/local when disabled)
  app.firebase.credentials-path=${FIREBASE_CREDENTIALS_PATH:}
  app.firebase.enabled=${FIREBASE_AUTH_ENABLED:true}
  ```
* **`backend/.env`** (local, gitignored):
  ```properties
  FIREBASE_AUTH_ENABLED=true
  FIREBASE_CREDENTIALS_PATH=./secrets/firebase-service-account.json
  ```
* **`.gitignore`:** Ensure `backend/secrets/` and `*-firebase-adminsdk-*.json` are ignored.

### 5.2 Database Migration (`V7__add_firebase_auth.sql`)
Create `backend/src/main/resources/db/migration/V7__add_firebase_auth.sql`:
```sql
ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL;

ALTER TABLE users
    ALTER COLUMN avatar_url TYPE TEXT;

ALTER TABLE users
    ADD COLUMN firebase_uid VARCHAR(128);

CREATE UNIQUE INDEX ux_users_firebase_uid
    ON users (firebase_uid)
    WHERE firebase_uid IS NOT NULL;
```

### 5.3 Entity, Repository & DTO Updates
* **`User.java`:**
  * Remove `@NotNull` and set `nullable = true` on `passwordHash`.
  * Add:
    ```java
    @Column(name = "firebase_uid", length = 128)
    private String firebaseUid;
    ```
* **`UserRepository.java`:**
  * Add `findByFirebaseUid(String firebaseUid)` (filtering `deletedAt IS NULL`).
  * Add `findByFirebaseUidIncludingDeleted(String firebaseUid)` and `findByEmailIncludingDeleted(String email)` so soft-deleted accounts are detected cleanly instead of hitting unique constraint violations.
  * Add `existsByUsernameIncludingDeleted(String username)` so generated usernames never collide with soft-deleted rows.
* **`UserDto.java` & `UserMapper.java`:**
  * Add `private boolean hasPassword;` to `UserDto` (mapped via `@Mapping(target = "hasPassword", expression = "java(user.getPasswordHash() != null && !user.getPasswordHash().isBlank())")`) so the Android client knows whether the account has a local password.
* **New DTOs (`user/core/dtos/`):**
  * `FirebaseLoginRequest.java`:
    ```java
    @Data
    public class FirebaseLoginRequest {
        @NotBlank(message = "Firebase ID token is required")
        private String idToken;
    }
    ```
  * `FirebaseUserInfo.java` (internal record):
    ```java
    public record FirebaseUserInfo(
        String uid,
        String email,
        boolean emailVerified,
        String name,
        String avatarUrl
    ) {}
    ```

### 5.4 Firebase Admin Configuration & Token Verifier
Create `backend/src/main/java/com/example/personal_management_app/core/config/FirebaseConfig.java`:
* Initializes `FirebaseApp` once (guarding `FirebaseApp.getApps().isEmpty()`) using `GoogleCredentials.fromStream(...)` from `app.firebase.credentials-path` (falling back to Application Default Credentials if running on GCP/Cloud Run).
* Exposes a `FirebaseAuth` bean (also making `FirebaseMessaging` trivial to expose later for FCM).

Create `backend/src/main/java/com/example/personal_management_app/user/core/service/`:
* `FirebaseTokenVerifier.java` (interface): `FirebaseUserInfo verify(String idToken);`
* `FirebaseAdminTokenVerifier.java` (`@Service`):
  * Calls `firebaseAuth.verifyIdToken(idToken)` (optionally `checkRevoked = true`).
  * Extracts `uid`, `email`, `isEmailVerified()`, `name`, and `picture`.
  * Rejects tokens with missing `uid` or `email`.
  * Translates `FirebaseAuthException` / `IllegalArgumentException` into a dedicated `InvalidFirebaseTokenException` (mapped to HTTP `401 Unauthorized` in `UserSpecificExceptionHandler`).

### 5.5 Auth Flow & Account Provisioning (`AuthService.java`, `AuthController.java`, `SecurityConfig.java`)
* **`SecurityConfig.java`:**
  * Update permit list:
    ```java
    .requestMatchers("/auth/login", "/auth/register", "/auth/firebase").permitAll()
    ```
* **`AuthController.java`:**
  * Add:
    ```java
    @PostMapping("/firebase")
    public ResponseEntity<RestApiResponse<AuthResponse>> loginWithFirebase(
            @Valid @RequestBody FirebaseLoginRequest request) {
        AuthResponse response = authService.loginWithFirebase(request);
        return RestApiResponse.success(response, "Login successful");
    }
    ```
* **`AuthService.java`:**
  * **Guard existing `login()`:**
    ```java
    if (user.getPasswordHash() == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
        throw new InvalidCredentialsException();
    }
    ```
  * **Add `@Transactional public AuthResponse loginWithFirebase(FirebaseLoginRequest request)`:**
    1. `FirebaseUserInfo info = firebaseTokenVerifier.verify(request.getIdToken());`
    2. Normalize `email = info.email().trim().toLowerCase(Locale.ROOT)`.
    3. **Case 1 — Existing Firebase user:** `userRepository.findByFirebaseUidIncludingDeleted(info.uid())`:
       * If `deletedAt != null` -> throw `InvalidCredentialsException` (account disabled/deleted).
       * Otherwise backfill `avatarUrl` if currently null, and return `new AuthResponse(jwtService.generateToken(user), userMapper.toDto(user))`.
    4. **Case 2 — Existing email account:** `userRepository.findByEmailIncludingDeleted(email)`:
       * If `deletedAt != null` -> throw `InvalidCredentialsException`.
       * If `!info.emailVerified()` -> throw `InvalidFirebaseTokenException` (never auto-link an unverified email to an existing local account).
       * If `user.getFirebaseUid() != null && !user.getFirebaseUid().equals(info.uid())` -> throw `InvalidCredentialsException` (email already bound to another Firebase identity).
       * Otherwise set `user.setFirebaseUid(info.uid())`, optionally backfill `avatarUrl` if null, save, and issue JWT.
    5. **Case 3 — New user (JIT provisioning):**
       * Require `info.emailVerified()` (always `true` for Google accounts).
       * Generate unique username from email prefix (`sanitize(prefix)`, falling back to `prefix_2`, `prefix_<random4>` if taken).
       * Lookup `UserRoleEnum.USER` via `roleService.findEntityByName(UserRoleEnum.USER)`.
       * Create `User` with `name = fallback(info.name(), username)`, `email`, `username`, `firebaseUid = info.uid()`, `passwordHash = null`, `avatarUrl = info.avatarUrl()`, `role`.
       * Save and issue JWT.
* **`UserService.java`:**
  * Guard `updatePassword()`: if `user.getPasswordHash() == null`, throw `IncorrectPasswordException` with a clear message (or allow setting an initial password in a dedicated flow) instead of passing `null` to `BCryptPasswordEncoder.matches`.
* **`UserError.java` & `UserSpecificExceptionHandler.java`:**
  * Add `USER_INVALID_FIREBASE_TOKEN("user.invalid_firebase_token", "Invalid or expired authentication token")` and map `InvalidFirebaseTokenException` -> HTTP `401`.

---

## 6. Frontend Implementation Plan (`frontend/`)

### 6.1 Dependencies & Gradle Setup
* **`frontend/gradle/libs.versions.toml`:**
  ```toml
    [versions]
    googleServices = "4.4.4"
    firebaseBom = "34.19.0"
    credentials = "1.6.0"
    googleid = "1.2.1"
    
    [libraries]
    firebase-bom = { group = "com.google.firebase", name = "firebase-bom", version.ref = "firebaseBom" }
    firebase-auth = { group = "com.google.firebase", name = "firebase-auth" }
    androidx-credentials = { group = "androidx.credentials", name = "credentials", version.ref = "credentials" }
    androidx-credentials-play-services-auth = { group = "androidx.credentials", name = "credentials-play-services-auth", version.ref = "credentials" }
    googleid = { group = "com.google.android.libraries.identity.googleid", name = "googleid", version.ref = "googleid" }
    
    [plugins]
    google-services = { id = "com.google.gms.google-services", version.ref = "googleServices" }
    ```
* **`frontend/build.gradle.kts`:**
  * Register `alias(libs.plugins.google.services) apply false`.
* **`frontend/app/build.gradle.kts`:**
  * Apply `alias(libs.plugins.google.services)`.
  * Add dependencies:
    ```kotlin
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    ```
  * Expose `GOOGLE_WEB_CLIENT_ID` via `BuildConfig` (mirroring `BACKEND_URL` from `frontend/.env`), or read `context.getString(R.string.default_web_client_id)` auto-generated from `google-services.json`. Using `R.string.default_web_client_id` avoids duplicating the Web Client ID in `.env`.

### 6.2 Google + Firebase Auth Helper (`core/auth/GoogleSignInHelper.kt`)
Create a Hilt-injectable helper encapsulating Credential Manager + Firebase Auth:
1. Build `GetSignInWithGoogleOption.Builder(webClientId).build()` and call `CredentialManager.create(activity).getCredential(activity, request)`.
2. Parse `GoogleIdTokenCredential.createFrom(credential.data).idToken`.
3. Exchange with Firebase Auth:
   ```kotlin
   val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
   val authResult = firebaseAuth.signInWithCredential(firebaseCredential).await()
   val firebaseIdToken = authResult.user?.getIdToken(false)?.await()?.token
       ?: return GoogleSignInResult.Error("Không lấy được mã xác thực Firebase")
   ```
4. Return a sealed result:
   ```kotlin
   sealed interface GoogleSignInResult {
       data class Success(val firebaseIdToken: String) : GoogleSignInResult
       data object Cancelled : GoogleSignInResult
       data class Error(val message: String) : GoogleSignInResult
   }
   ```
5. Handle exceptions cleanly:
   * `GetCredentialCancellationException` -> `Cancelled` (silent no-op, no error banner).
   * `NoCredentialException` -> friendly Vietnamese message (`"Không tìm thấy tài khoản Google trên thiết bị"`).
   * `GetCredentialException` / `FirebaseAuthException` -> `Error(...)`.
6. Provide `suspend fun signOut(context: Context)` that calls both `firebaseAuth.signOut()` and `CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())`.

### 6.3 Remote API, Repository & ViewModel
* **`ApiModels.kt`:**
  * Add `@Serializable data class FirebaseLoginRequest(val idToken: String)`.
  * Add `val hasPassword: Boolean = true` to `UserDto` (default `true` preserves backward compatibility).
* **`AuthApi.kt`:**
  ```kotlin
  @POST("auth/firebase")
  suspend fun loginWithFirebase(
      @Body request: FirebaseLoginRequest,
  ): Response<ApiResponse<AuthResponse>>
  ```
* **`AuthResult.kt`:**
  * Add `data class SocialAuthFailed(val message: String? = null) : AuthResult`.
* **`UserRepository.kt`:**
  * Add:
    ```kotlin
    suspend fun loginWithFirebase(idToken: String): AuthResult {
        val response = api.auth.loginWithFirebase(FirebaseLoginRequest(idToken))
        if (response.code() == 401) return AuthResult.SocialAuthFailed()
        return cacheSession(response.payload())
    }
    ```
* **`AuthViewModel.kt`:**
  * Add:
    ```kotlin
    suspend fun loginWithFirebase(idToken: String): String? {
        if (idToken.isBlank()) return "Không lấy được thông tin đăng nhập Google!"
        return when (val result = userRepository.loginWithFirebase(idToken)) {
            is AuthResult.Success -> {
                updateSession(result)
                null
            }
            is AuthResult.SocialAuthFailed -> result.message ?: "Xác thực Google thất bại. Vui lòng thử lại!"
            AuthResult.WrongCredentials -> "Tài khoản không khả dụng!"
            AuthResult.EmailTaken -> "Email đã được sử dụng!"
        }
    }
    ```
* **`ProfileViewModel.kt`:**
  * Update `logout()` to invoke `googleSignInHelper.signOut(context)` (best-effort `runCatching`) alongside `sessionManager.clearSession()`.

### 6.4 UI Updates (`LoginScreen.kt` & `RegisterScreen.kt`)
* Create a reusable composable `GoogleSignInButton(enabled: Boolean, onClick: () -> Unit)` in `ui/components/auth/GoogleSignInButton.kt`:
  * Follows Google's Sign-In branding guidelines (white surface, `#E0E0E0` border, rounded 24dp pill matching existing buttons, Google "G" vector icon, label `"Tiếp tục với Google"`).
  * Disabled while `submitting == true`.
* Add an `"Hoặc"` horizontal divider + `GoogleSignInButton` to both `LoginScreen.kt` and `RegisterScreen.kt`.
* On click:
  1. Set `submitting = true`, clear `errorMessage`.
  2. Call `googleSignInHelper.signIn(activity)`.
  3. On `GoogleSignInResult.Success(firebaseIdToken)` -> call `viewModel.loginWithFirebase(firebaseIdToken)` -> on `null` error, navigate to `"home_screen"` with `popUpTo("login_screen") { inclusive = true }`.
  4. On `GoogleSignInResult.Cancelled` -> reset `submitting = false` silently.
  5. On `GoogleSignInResult.Error` / `IOException` / `HttpException` -> display localized Vietnamese error message.

### 6.5 Profile & Avatar Follow-Ups
* **Remote Google Avatar Rendering:**
  * `Utils.kt` (`loadAvatarBitmap`) currently ignores `https://` URLs. Either add Coil (`AsyncImage`) in `ProfileAvatarSection.kt` or download & cache the Google avatar image to internal storage (`avatar_<userId>.jpg`) on first login so it also works offline.
* **Password Management for Google-Only Users:**
  * In `ProfileScreen.kt` / `ProfileViewModel.kt`, if `hasPassword == false` (persisted on `UserEntity` via Room `MIGRATION_7_8` or exposed on `UserSession`), hide the `"Mật khẩu hiện tại"` field or show a note that the account uses Google Sign-In.

---

## 7. Security & Edge Cases Checklist

1. **Never trust client-supplied profile fields:** Backend must extract `uid`, `email`, `email_verified`, `name`, and `picture` exclusively from the verified `FirebaseToken`, never from the HTTP request body.
2. **Require `email_verified == true` for auto-linking:** Never link an unverified email to an existing local password account (prevents account takeover).
3. **Protect Firebase credentials:** Never commit `backend/secrets/firebase-service-account.json` to Git; use environment variables / secret mounts in production.
4. **Username collisions & concurrency:** Handle concurrent first-time Google logins gracefully (unique username generator + `DataIntegrityViolationException` retry or clean error).
5. **Soft-deleted accounts:** Reject sign-in if the matching `firebase_uid` or `email` belongs to a soft-deleted user (`deleted_at IS NOT NULL`).
6. **Offline behavior:** Google/Firebase sign-in requires network connectivity; if offline, show `"Không thể kết nối máy chủ"` cleanly without corrupting local Room state.
7. **Play Services availability:** Devices/emulators without Google Play Services (e.g., AOSP images without Google APIs) will fail Credential Manager — catch and show a friendly fallback directing the user to email/password login.

---

## 8. Phased Rollout

| Phase | Scope | Deliverables |
| :--- | :--- | :--- |
| **Phase 1: Firebase Setup** | Firebase Console + config | Create Firebase project, register Android app + debug SHA-1, add `frontend/app/google-services.json`, enable Google provider, generate backend Service Account JSON and wire `FIREBASE_CREDENTIALS_PATH`. |
| **Phase 2: Backend Auth** | `backend/` | Flyway `V7__add_firebase_auth.sql`, `FirebaseConfig`, `FirebaseTokenVerifier`, `User` + `UserRepository` updates, `POST /auth/firebase`, `SecurityConfig`, null-password guards, backend tests. |
| **Phase 3: Android Auth** | `frontend/` | Google Services plugin, Firebase Auth + Credential Manager dependencies, `GoogleSignInHelper`, `AuthApi`/`UserRepository`/`AuthViewModel` updates, `GoogleSignInButton` on `LoginScreen` & `RegisterScreen`, logout sign-out/credential clearing. |
| **Phase 4: Polish** | `frontend/` + `backend/` | Remote Google avatar caching/rendering, `hasPassword` UI handling in `ProfileScreen`, optional One-Tap auto-prompt on `LoginScreen`. |

---

## 9. Verification & Testing Plan

### Backend Tests (JUnit 5 + Testcontainers / MockMvc)
* **Unit tests (`AuthServiceTest`)** with mocked `FirebaseTokenVerifier`:
  * New Google user -> creates user with `USER` role, `passwordHash == null`, `firebaseUid` set, returns valid app JWT.
  * Returning user (`firebaseUid` match) -> logs in without creating duplicate user.
  * Existing email/password user + verified email -> links `firebaseUid` and returns JWT.
  * Username collision on JIT creation -> generates unique suffix instead of throwing 409.
  * Unverified email -> rejected with `401`.
  * Soft-deleted user -> rejected with `401`.
  * Email/password login against a Google-only user (`passwordHash == null`) -> rejected cleanly with `401` (no NPE/500).
* **Controller / Security integration tests (`AuthControllerTest`):**
  * `POST /auth/firebase` is accessible without a Bearer token (`permitAll`).
  * Missing/blank `idToken` returns `400 Bad Request`.
  * Invalid/expired `idToken` returns `401 Unauthorized`.

### Frontend Tests & Manual QA
* **Unit tests:** `AuthViewModelTest` & `UserRepositoryTest` covering `loginWithFirebase` success, `401`, and network error.
* **Manual QA on Android Emulator (Google APIs image) & physical device:**
  1. Fresh Google account -> creates user in Firebase & PostgreSQL, caches in Room, navigates to `home_screen`, notes sync works with issued JWT.
  2. Existing email/password account -> links `firebase_uid`, existing notes/tags appear immediately.
  3. Tap `"Tiếp tục với Google"` then dismiss sheet -> no error banner, button re-enables.
  4. Logout -> `firebaseAuth.signOut()` + `clearCredentialState()` run -> next Google login lets user pick a different account.
  5. Attempt email/password login with a Google-only account -> displays `"Email hoặc mật khẩu không đúng!"` cleanly.
