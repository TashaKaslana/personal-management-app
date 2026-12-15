package com.example.personal_management_app.data.sync

import kotlinx.serialization.Serializable

object NotificationSyncAction {
    const val MARK_READ = "MARK_READ"
    const val MARK_ALL_READ = "MARK_ALL_READ"
    const val ACCEPT_INVITE = "ACCEPT_INVITE"
    const val DECLINE_INVITE = "DECLINE_INVITE"
    const val LEAVE_NOTE = "LEAVE_NOTE"
    const val REGISTER_TOKEN = "REGISTER_TOKEN"
}

@Serializable
data class NotificationSyncPayload(
    val action: String,
    val noteId: String? = null,
    val token: String? = null,
    val deviceId: String? = null,
    val deviceName: String? = null
)
