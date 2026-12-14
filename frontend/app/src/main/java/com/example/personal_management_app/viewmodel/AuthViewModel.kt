package com.example.personal_management_app.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import com.example.personal_management_app.core.auth.GoogleSignInHelper
import com.example.personal_management_app.core.auth.GoogleSignInResult
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.core.service.UserSession
import com.example.personal_management_app.data.repositories.UserRepository
import com.example.personal_management_app.dtos.AuthResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

sealed interface GoogleLoginOutcome {
    data object Success : GoogleLoginOutcome
    data object Cancelled : GoogleLoginOutcome
    data class Error(val message: String) : GoogleLoginOutcome
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val userRepository: UserRepository,
    private val googleSignInHelper: GoogleSignInHelper
) : ViewModel() {
    fun getSession(): StateFlow<UserSession?> {
        return sessionManager.sessionState
    }

    fun hasValidSession(): Boolean {
        return sessionManager.hasValidSession()
    }

    suspend fun login(email: String, password: String): String? {
        if (email.isBlank() || password.isBlank()) {
            return "Vui lòng nhập đầy đủ email và mật khẩu!"
        }

        return when (val result = userRepository.login(email, password)) {
            is AuthResult.Success -> {
                updateSession(result)
                null
            }

            AuthResult.WrongCredentials -> "Email hoặc mật khẩu không đúng!"
            AuthResult.EmailTaken -> "Email đã được sử dụng!"
            is AuthResult.SocialAuthFailed -> result.message ?: "Xác thực thất bại!"
        }
    }

    suspend fun register(
        fullName: String,
        email: String,
        password: String,
        confirmPassword: String
    ): String? {
        if (fullName.isBlank() || email.isBlank() || password.isBlank() || confirmPassword.isBlank()) {
            return "Vui lòng nhập đầy đủ tất cả các trường!"
        }
        if (password != confirmPassword) {
            return "Mật khẩu xác nhận không khớp!"
        }
        if (password.length < 6) {
            return "Mật khẩu phải có ít nhất 6 ký tự!"
        }

        return when (val result = userRepository.register(fullName, email, password)) {
            is AuthResult.Success -> {
                updateSession(result)
                null
            }

            AuthResult.EmailTaken -> "Email đã được sử dụng!"
            AuthResult.WrongCredentials -> "Email hoặc mật khẩu không đúng!"
            is AuthResult.SocialAuthFailed -> result.message ?: "Xác thực thất bại!"
        }
    }

    suspend fun loginWithGoogle(context: Context): GoogleLoginOutcome {
        return when (val signIn = googleSignInHelper.signIn(context)) {
            is GoogleSignInResult.Success -> {
                val error = loginWithFirebase(signIn.firebaseIdToken)
                if (error == null) GoogleLoginOutcome.Success else GoogleLoginOutcome.Error(error)
            }

            GoogleSignInResult.Cancelled -> GoogleLoginOutcome.Cancelled
            is GoogleSignInResult.Error -> GoogleLoginOutcome.Error(signIn.message)
        }
    }

    suspend fun loginWithFirebase(idToken: String): String? {
        if (idToken.isBlank()) {
            return "Không lấy được thông tin đăng nhập Google!"
        }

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

    fun forgotPassword(email: String): String? {
        if (email.isBlank()) {
            return "Vui lòng nhập địa chỉ email!"
        }
        return null
    }

    private fun updateSession(result: AuthResult.Success) {
        sessionManager.updateSession(
            UserSession(
                userId = result.user.id,
                token = result.token,
                username = result.user.username
            )
        )
    }
}
