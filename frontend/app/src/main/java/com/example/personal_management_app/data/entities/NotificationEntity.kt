package com.example.personal_management_app.data.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.personal_management_app.data.local.sync.SyncState

@Entity(
    tableName = "notifications",
    indices = [
        Index(value = ["userId", "createdAt"]),
        Index(value = ["userId", "isRead"]),
        Index(value = ["referenceType", "referenceId"])
    ]
)
data class NotificationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val actorId: String? = null,
    val type: String,
    val category: String,
    val title: String,
    val body: String,
    val referenceType: String? = null,
    val referenceId: String? = null,
    val payloadJson: String = "{}",
    val actionStatus: String? = null,
    val isRead: Boolean = false,
    val readAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.SYNCED
)
