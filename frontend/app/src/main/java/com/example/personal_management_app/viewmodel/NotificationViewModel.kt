package com.example.personal_management_app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.NotificationEntity
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.repositories.NotificationRepository
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.data.sync.SyncEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class NotificationFilter {
    ALL,
    UNREAD,
    INVITES
}

@HiltViewModel
class NotificationViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val notificationRepository: NotificationRepository,
    private val syncEngine: SyncEngine
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(NotificationFilter.ALL)
    val selectedFilter: StateFlow<NotificationFilter> = _selectedFilter.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    val isOnline: StateFlow<Boolean> = syncEngine.isOnline
    val syncEvents: SharedFlow<SyncEvent> = syncEngine.events

    @OptIn(ExperimentalCoroutinesApi::class)
    val notifications: StateFlow<List<NotificationEntity>> = sessionManager.sessionState
        .flatMapLatest { session ->
            notificationRepository.observeNotifications(session?.userId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    val unreadCount: StateFlow<Int> = sessionManager.sessionState
        .flatMapLatest { session ->
            notificationRepository.observeUnreadCount(session?.userId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0
        )

    fun setFilter(filter: NotificationFilter) {
        _selectedFilter.value = filter
    }

    fun refresh() {
        notificationRepository.refresh()
    }

    fun pullToRefresh() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                syncEngine.syncNow(setOf(SyncDomain.NOTIFICATION))
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun markAsRead(notificationId: String) {
        notificationRepository.markAsRead(notificationId)
    }

    fun markAllAsRead() {
        notificationRepository.markAllAsRead()
    }

    fun deleteNotification(notificationId: String) {
        notificationRepository.deleteNotification(notificationId)
    }

    fun acceptInvite(notification: NotificationEntity) {
        val noteId = notification.referenceId ?: return
        notificationRepository.respondToInvite(notification.id, noteId, accept = true)
    }

    fun declineInvite(notification: NotificationEntity) {
        val noteId = notification.referenceId ?: return
        notificationRepository.respondToInvite(notification.id, noteId, accept = false)
    }

    fun leaveSharedNote(noteId: String) {
        notificationRepository.leaveSharedNote(noteId)
    }
}
