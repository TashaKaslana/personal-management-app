package com.example.personal_management_app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.personal_management_app.data.entities.NotificationEntity
import com.example.personal_management_app.data.local.sync.SyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {

    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY createdAt DESC")
    fun observeByUser(userId: String): Flow<List<NotificationEntity>>

    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY createdAt DESC")
    fun getByUser(userId: String): List<NotificationEntity>

    @Query("SELECT * FROM notifications WHERE id = :id LIMIT 1")
    fun getById(id: String): NotificationEntity?

    @Query("SELECT COUNT(*) FROM notifications WHERE userId = :userId AND isRead = 0")
    fun observeUnreadCount(userId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(notification: NotificationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(notifications: List<NotificationEntity>)

    @Query("UPDATE notifications SET isRead = 1, readAt = :readAt, syncState = :syncState WHERE id = :id AND userId = :userId")
    fun markRead(id: String, userId: String, readAt: Long, syncState: SyncState)

    @Query("UPDATE notifications SET isRead = 1, readAt = :readAt, syncState = :syncState WHERE userId = :userId AND isRead = 0")
    fun markAllRead(userId: String, readAt: Long, syncState: SyncState)

    @Query(
        "UPDATE notifications SET actionStatus = :actionStatus, isRead = 1, readAt = COALESCE(readAt, :now), syncState = :syncState " +
            "WHERE id = :id AND userId = :userId"
    )
    fun updateActionStatus(id: String, userId: String, actionStatus: String, now: Long, syncState: SyncState)

    @Query("DELETE FROM notifications WHERE id = :id AND userId = :userId")
    fun deleteById(id: String, userId: String)

    @Query("DELETE FROM notifications WHERE userId = :userId")
    fun clearForUser(userId: String)
}
