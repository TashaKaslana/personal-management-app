package com.example.personal_management_app.core.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.personal_management_app.BuildConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface GoogleSignInResult {
    data class Success(val firebaseIdToken: String) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data class Error(val message: String) : GoogleSignInResult
}

@Singleton
class GoogleSignInHelper @Inject constructor() {

    suspend fun signIn(context: Context): GoogleSignInResult {
        val activity = context.findActivity()
            ?: return GoogleSignInResult.Error("Không thể khởi chạy màn hình đăng nhập Google.")

        if (FirebaseApp.getApps(context).isEmpty()) {
            return GoogleSignInResult.Error("Firebase chưa được cấu hình (thiếu google-services.json).")
        }

        val webClientId = resolveWebClientId(context)
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Error("Thiếu cấu hình GOOGLE_WEB_CLIENT_ID.")
        }

        return try {
            val googleOption = GetSignInWithGoogleOption.Builder(webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()

            val credentialManager = CredentialManager.create(activity)
            val response = credentialManager.getCredential(
                context = activity,
                request = request
            )

            val credential = response.credential
            if (credential !is CustomCredential ||
                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                return GoogleSignInResult.Error("Loại thông tin xác thực Google không hợp lệ.")
            }

            val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
            val authResult = FirebaseAuth.getInstance()
                .signInWithCredential(firebaseCredential)
                .awaitTask()

            val firebaseIdToken = authResult.user?.getIdToken(false)?.awaitTask()?.token
            if (firebaseIdToken.isNullOrBlank()) {
                GoogleSignInResult.Error("Không lấy được mã xác thực Firebase.")
            } else {
                GoogleSignInResult.Success(firebaseIdToken)
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.Error("Không tìm thấy tài khoản Google trên thiết bị.")
        } catch (ex: GoogleIdTokenParsingException) {
            GoogleSignInResult.Error(ex.localizedMessage ?: "Không thể đọc thông tin tài khoản Google.")
        } catch (ex: GetCredentialException) {
            GoogleSignInResult.Error(ex.localizedMessage ?: "Đăng nhập Google thất bại.")
        } catch (ex: FirebaseAuthException) {
            GoogleSignInResult.Error(ex.localizedMessage ?: "Xác thực Firebase thất bại.")
        } catch (ex: Exception) {
            GoogleSignInResult.Error(ex.localizedMessage ?: "Đã xảy ra lỗi khi đăng nhập Google.")
        }
    }

    suspend fun signOut(context: Context) {
        runCatching {
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                FirebaseAuth.getInstance().signOut()
            }
        }
        runCatching {
            CredentialManager.create(context)
                .clearCredentialState(ClearCredentialStateRequest())
        }
    }

    private fun resolveWebClientId(context: Context): String {
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()) {
            return BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        }
        val resId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        return if (resId != 0) context.getString(resId).trim() else ""
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        if (task.isSuccessful) {
            cont.resume(task.result)
        } else {
            cont.resumeWithException(task.exception ?: IllegalStateException("Task failed"))
        }
    }
}
