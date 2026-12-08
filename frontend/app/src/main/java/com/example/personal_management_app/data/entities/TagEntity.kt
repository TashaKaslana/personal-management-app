package com.example.personal_management_app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.personal_management_app.data.local.sync.SyncState

@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey val id: String,
    val userId: String = "",
    val name: String,
    val color: String,
    val syncState: SyncState = SyncState.SYNCED
)

val tagColors = listOf(
    "0xFFE57373",
    "0xFFF06292",
    "0xFFBA68C8",
    "0xFF9575CD",
    "0xFF64B5F6",
    "0xFF4FC3F7",
    "0xFF4DB6AC",
    "0xFF81C784",
    "0xFFAED581",
    "0xFFFFD54F",
    "0xFFFFB74D",
    "0xFFA1887F"
)
