package com.example.personal_management_app.data.local.converters

import androidx.room.TypeConverter
import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.local.sync.SyncStatus
import kotlinx.serialization.json.Json
import java.util.Date

class RoomConverters {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    @TypeConverter
    fun fromNoteTextStyle(style: NoteTextStyle?): String? {
        return style?.let { json.encodeToString(it) }
    }

    @TypeConverter
    fun toNoteTextStyle(jsonString: String?): NoteTextStyle? {
        return jsonString?.let {
            runCatching { json.decodeFromString<NoteTextStyle>(it) }.getOrNull()
        } ?: NoteTextStyle()
    }

    @TypeConverter
    fun fromNoteReminder(reminder: NoteReminder?): String? {
        return reminder?.let { json.encodeToString(it) }
    }

    @TypeConverter
    fun toNoteReminder(jsonString: String?): NoteReminder? {
        return jsonString?.let {
            runCatching { json.decodeFromString<NoteReminder>(it) }.getOrNull()
        }
    }

    @TypeConverter
    fun fromStringList(list: List<String>?): String {
        return json.encodeToString(list ?: emptyList())
    }

    @TypeConverter
    fun toStringList(jsonString: String?): List<String> {
        return jsonString?.let {
            runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
        } ?: emptyList()
    }

    @TypeConverter
    fun fromDate(date: Date?): Long? = date?.time

    @TypeConverter
    fun toDate(timestamp: Long?): Date? = timestamp?.let { Date(it) }

    @TypeConverter
    fun fromSyncDomain(value: SyncDomain): String = value.name

    @TypeConverter
    fun toSyncDomain(value: String): SyncDomain =
        runCatching { SyncDomain.valueOf(value) }.getOrDefault(SyncDomain.NOTE)

    @TypeConverter
    fun fromSyncOperation(value: SyncOperation): String = value.name

    @TypeConverter
    fun toSyncOperation(value: String): SyncOperation =
        runCatching { SyncOperation.valueOf(value) }.getOrDefault(SyncOperation.UPDATE)

    @TypeConverter
    fun fromSyncStatus(value: SyncStatus): String = value.name

    @TypeConverter
    fun toSyncStatus(value: String): SyncStatus =
        runCatching { SyncStatus.valueOf(value) }.getOrDefault(SyncStatus.PENDING)

    @TypeConverter
    fun fromSyncState(value: SyncState): String = value.name

    @TypeConverter
    fun toSyncState(value: String): SyncState =
        runCatching { SyncState.valueOf(value) }.getOrDefault(SyncState.SYNCED)
}
