package com.example.personal_management_app.core.notifications

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.RegisterDeviceTokenRequest
import com.example.personal_management_app.data.repositories.NotificationRepository
import com.example.personal_management_app.data.sync.SyncEngine
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

@Singleton
class FcmTokenSyncManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val sessionManager: SessionManager,
    private val api: BackendApi,
    private val notificationRepository: NotificationRepository,
    private val syncEngine: SyncEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    @Volatile
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            sessionManager.sessionState
                .distinctUntilChangedBy { it?.userId }
                .collect { session ->
                    if (session != null) {
                        syncCurrentToken()
                        notificationRepository.refresh()
                    }
                }
        }
    }

    fun onNewToken(token: String) {
        if (token.isBlank()) return
        saveLastToken(token)
        if (!sessionManager.hasValidSession()) return
        scope.launch {
            registerOrQueue(token)
        }
    }

    suspend fun syncCurrentToken() {
        if (!sessionManager.hasValidSession()) return
        val token = fetchFirebaseToken() ?: return
        saveLastToken(token)
        registerOrQueue(token)
    }

    /**
     * 4-layer logout token cleanup (must be called BEFORE sessionManager.clearSession()):
     * 1. Online DELETE /notifications/devices?token=... while Bearer JWT is still valid.
     * 2. FirebaseMessaging.deleteToken() to invalidate the token on Google's servers even offline.
     * 3. Clear local saved token and cancel active OS notifications from the status bar.
     * (Layer 4: AppFirebaseMessagingService drops pushes whose recipientId != activeUserId.)
     */
    suspend fun unregisterOnLogout() {
        val currentToken = fetchFirebaseToken() ?: getLastToken()

        if (!currentToken.isNullOrBlank() && sessionManager.hasValidSession()) {
            withTimeoutOrNull(LOGOUT_API_TIMEOUT_MS) {
                runCatching {
                    api.notification.unregisterDevice(currentToken)
                }.onFailure { ex ->
                    Log.w(TAG, "Online FCM token unregister failed (will rely on token invalidation): ${ex.message}")
                }
            }
        }

        // Invalidate token locally so even offline logout stops delivery to the old token
        withTimeoutOrNull(DELETE_TOKEN_TIMEOUT_MS) {
            deleteFirebaseToken()
        }

        clearLastToken()
        runCatching {
            NotificationManagerCompat.from(appContext).cancelAll()
        }
    }

    private suspend fun registerOrQueue(token: String) {
        val deviceId = resolveDeviceId()
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120)

        if (syncEngine.isOnline.value) {
            val registered = runCatching {
                val response = api.notification.registerDevice(
                    RegisterDeviceTokenRequest(
                        token = token,
                        deviceId = deviceId,
                        platform = "ANDROID",
                        deviceName = deviceName
                    )
                )
                response.isSuccessful
            }.getOrDefault(false)
            if (registered) return
        }

        notificationRepository.enqueueDeviceTokenRegistration(
            token = token,
            deviceId = deviceId,
            deviceName = deviceName
        )
    }

    private suspend fun fetchFirebaseToken(): String? {
        if (!isFirebaseAvailable()) return null
        return withTimeoutOrNull(FETCH_TOKEN_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    FirebaseMessaging.getInstance().token
                        .addOnSuccessListener { token ->
                            if (cont.isActive) cont.resume(token?.takeIf { it.isNotBlank() })
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(null)
                        }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private suspend fun deleteFirebaseToken() {
        if (!isFirebaseAvailable()) return
        suspendCancellableCoroutine<Unit> { cont ->
            runCatching {
                FirebaseMessaging.getInstance().deleteToken()
                    .addOnCompleteListener {
                        if (cont.isActive) cont.resume(Unit)
                    }
            }.onFailure {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    private fun isFirebaseAvailable(): Boolean =
        runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)

    private fun resolveDeviceId(): String? = runCatching {
        Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
    }.getOrNull()

    private fun saveLastToken(token: String) {
        prefs.edit().putString(KEY_LAST_TOKEN, token).apply()
    }

    private fun getLastToken(): String? = prefs.getString(KEY_LAST_TOKEN, null)

    private fun clearLastToken() {
        prefs.edit().remove(KEY_LAST_TOKEN).apply()
    }

    companion object {
        private const val TAG = "FcmTokenSyncManager"
        private const val PREFS_NAME = "fcm_token_prefs"
        private const val KEY_LAST_TOKEN = "last_registered_token"
        private const val FETCH_TOKEN_TIMEOUT_MS = 3_000L
        private const val LOGOUT_API_TIMEOUT_MS = 3_000L
        private const val DELETE_TOKEN_TIMEOUT_MS = 2_000L
    }
}
