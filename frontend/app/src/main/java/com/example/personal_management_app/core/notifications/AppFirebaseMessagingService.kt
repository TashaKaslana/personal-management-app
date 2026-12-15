package com.example.personal_management_app.core.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.personal_management_app.MainActivity
import com.example.personal_management_app.R
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.DayPeriod
import com.example.personal_management_app.data.entities.NotificationEntity
import com.example.personal_management_app.data.local.SettingLocalStore
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.repositories.NotificationRepository
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class AppFirebaseMessagingService : FirebaseMessagingService() {

    @Inject lateinit var sessionManager: SessionManager
    @Inject lateinit var fcmTokenSyncManager: FcmTokenSyncManager
    @Inject lateinit var notificationRepository: NotificationRepository
    @Inject lateinit var settingLocalStore: SettingLocalStore

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        fcmTokenSyncManager.onNewToken(token)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        if (data.isEmpty()) return

        // Layer 4 cross-user guard: never show or cache a push meant for another user or when logged out
        val activeUserId = sessionManager.sessionState.value?.userId ?: return
        val recipientId = data["recipientId"]
        if (!recipientId.isNullOrBlank() && recipientId != activeUserId) {
            return
        }

        val notificationId = data["notificationId"]?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val type = data["type"] ?: "SYSTEM_ANNOUNCEMENT"
        val category = data["category"] ?: "SYSTEM"
        val title = data["title"] ?: remoteMessage.notification?.title ?: "Thông báo mới"
        val body = data["body"] ?: remoteMessage.notification?.body ?: ""
        val referenceType = data["referenceType"]
        val referenceId = data["referenceId"]
        val actionStatus = data["actionStatus"]
        val createdAt = parseTimestampMillis(data["createdAt"]) ?: System.currentTimeMillis()

        // Always persist to local Room cache so Notification Center & unread badge update immediately
        notificationRepository.upsertFromPush(
            NotificationEntity(
                id = notificationId,
                userId = activeUserId,
                type = type,
                category = category,
                title = title,
                body = body,
                referenceType = referenceType,
                referenceId = referenceId,
                actionStatus = actionStatus,
                isRead = false,
                readAt = null,
                createdAt = createdAt,
                syncState = SyncState.SYNCED
            )
        )

        // Respect user's local quiet-hour settings for OS push banner
        if (isMutedByUserSettings(activeUserId)) {
            return
        }

        showSystemNotification(
            notificationId = notificationId,
            type = type,
            category = category,
            title = title,
            body = body,
            referenceType = referenceType,
            referenceId = referenceId
        )
    }

    private fun isMutedByUserSettings(userId: String): Boolean {
        val settings = settingLocalStore.read(userId)
        if (settings.disableAllNotifications) return true
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (DayPeriod.fromHour(hour)) {
            DayPeriod.MORNING -> settings.disableMorning
            DayPeriod.AFTERNOON -> settings.disableAfternoon
            DayPeriod.NIGHT -> settings.disableNight
        }
    }

    private fun showSystemNotification(
        notificationId: String,
        type: String,
        category: String,
        title: String,
        body: String,
        referenceType: String?,
        referenceId: String?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        NotificationChannels.ensureCreated(this)
        val channelId = NotificationChannels.channelFor(type, category)

        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_NOTIFICATION_TYPE, type)
            putExtra(EXTRA_REFERENCE_TYPE, referenceType)
            putExtra(EXTRA_REFERENCE_ID, referenceId)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(
                if (type == "COLLAB_INVITE_RECEIVED") NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )

        NotificationManagerCompat.from(this).notify(notificationId.hashCode(), builder.build())
    }

    private fun parseTimestampMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(raw).toEpochMilli() }
            .getOrNull()
    }

    companion object {
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_NOTIFICATION_TYPE = "extra_notification_type"
        const val EXTRA_REFERENCE_TYPE = "extra_reference_type"
        const val EXTRA_REFERENCE_ID = "extra_reference_id"
    }
}
