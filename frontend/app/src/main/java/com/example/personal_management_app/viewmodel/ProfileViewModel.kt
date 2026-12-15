package com.example.personal_management_app.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personal_management_app.core.auth.GoogleSignInHelper
import com.example.personal_management_app.core.notifications.FcmTokenSyncManager
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.ProfileEntity
import com.example.personal_management_app.data.local.entities.MediaScopeValues
import com.example.personal_management_app.data.repositories.MediaRepository
import com.example.personal_management_app.data.repositories.UserRepository
import com.example.personal_management_app.utils.deleteAvatarFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val userRepository: UserRepository,
    private val mediaRepository: MediaRepository,
    private val googleSignInHelper: GoogleSignInHelper,
    private val fcmTokenSyncManager: FcmTokenSyncManager
) : ViewModel() {

    val currentUserId: String?
        get() = sessionManager.sessionState.value?.userId

    @OptIn(ExperimentalCoroutinesApi::class)
    val profileFlow: StateFlow<ProfileEntity?> = sessionManager.sessionState
        .flatMapLatest { session ->
            val userId = session?.userId
            if (userId != null) {
                userRepository.getProfileFlow(userId)
            } else {
                flowOf(null)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = sessionManager.sessionState.value?.userId?.let { userRepository.getProfile(it) }
        )

    fun getProfile(): ProfileEntity? {
        val userId = currentUserId ?: return null
        return userRepository.getProfile(userId)
    }

    suspend fun uploadAvatar(uri: Uri): String? {
        val userId = currentUserId ?: return null
        val mediaRef = mediaRepository.stageImage(uri, MediaScopeValues.AVATAR, triggerSync = false) ?: return null
        userRepository.updateAvatar(userId, mediaRef)
        return mediaRef
    }

    fun removeAvatar(context: Context) {
        val userId = currentUserId ?: return
        deleteAvatarFile(context, userId)
        userRepository.updateAvatar(userId, null)
    }

    suspend fun updateProfile(
        name: String,
        username: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): String? {
        val userId = currentUserId ?: return "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại!"

        if (name.isBlank() || username.isBlank()) {
            return "Vui lòng nhập đầy đủ họ tên và tên đăng nhập!"
        }

        if (newPassword.isNotEmpty() || confirmPassword.isNotEmpty()) {
            val profile = userRepository.getProfile(userId)
            if (profile != null && !profile.hasPassword) {
                return "Tài khoản đăng nhập bằng Google không hỗ trợ đổi mật khẩu!"
            }
            if (currentPassword.isBlank()) {
                return "Vui lòng nhập mật khẩu hiện tại!"
            }
            if (newPassword != confirmPassword) {
                return "Mật khẩu mới không khớp nhau!"
            }
            if (newPassword.length < 6) {
                return "Mật khẩu phải có ít nhất 6 ký tự!"
            }
            if (!userRepository.changePassword(userId, currentPassword, newPassword)) {
                return "Mật khẩu hiện tại không đúng!"
            }
        }
        if (!userRepository.updateProfile(userId, name, username)) {
            return "Không tìm thấy người dùng!"
        }
        return null
    }

    fun logout(context: Context? = null) {
        val appContext = context?.applicationContext
        viewModelScope.launch {
            fcmTokenSyncManager.unregisterOnLogout()
            sessionManager.clearSession()
            if (appContext != null) {
                googleSignInHelper.signOut(appContext)
            }
        }
    }
}
