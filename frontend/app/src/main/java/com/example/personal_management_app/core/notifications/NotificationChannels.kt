package com.example.personal_management_app.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

object NotificationChannels {
    const val COLLAB_INVITATIONS = "collab_invitations"
    const val COLLAB_UPDATES = "collab_updates"
    const val FEEDBACK_UPDATES = "feedback_updates"
    const val SYSTEM_ANNOUNCEMENTS = "system_announcements"

    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val channels = listOf(
            NotificationChannel(
                COLLAB_INVITATIONS,
                "Lời mời cộng tác",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo khi có người mời bạn cộng tác ghi chú"
                enableVibration(true)
            },
            NotificationChannel(
                COLLAB_UPDATES,
                "Cập nhật cộng tác",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Thông báo khi thành viên chấp nhận, từ chối, rời ghi chú hoặc thay đổi quyền"
            },
            NotificationChannel(
                FEEDBACK_UPDATES,
                "Phản hồi & Hỗ trợ",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Thông báo khi quản trị viên cập nhật trạng thái phản hồi của bạn"
            },
            NotificationChannel(
                SYSTEM_ANNOUNCEMENTS,
                "Thông báo hệ thống",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Thông báo bảo trì và cập nhật hệ thống"
            }
        )

        channels.forEach(manager::createNotificationChannel)
    }

    fun channelFor(type: String?, category: String?): String = when {
        type == "COLLAB_INVITE_RECEIVED" -> COLLAB_INVITATIONS
        category == "COLLABORATION" -> COLLAB_UPDATES
        category == "FEEDBACK" -> FEEDBACK_UPDATES
        else -> SYSTEM_ANNOUNCEMENTS
    }
}
