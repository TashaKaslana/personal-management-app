package com.example.personal_management_app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.personal_management_app.data.local.entities.LocalMediaEntity

@Dao
interface LocalMediaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entity: LocalMediaEntity)

    @Query("SELECT * FROM local_media WHERE mediaId = :mediaId LIMIT 1")
    fun getById(mediaId: String): LocalMediaEntity?

    @Query("SELECT * FROM local_media WHERE userId = :userId AND uploadState = :uploadState")
    fun getByUploadState(userId: String, uploadState: String): List<LocalMediaEntity>

    @Query("SELECT localPath FROM local_media WHERE uploadState != 'SYNCED'")
    fun getPendingLocalPaths(): List<String>

    @Query("UPDATE local_media SET uploadState = :uploadState, updatedAt = :updatedAt WHERE mediaId = :mediaId")
    fun updateUploadState(mediaId: String, uploadState: String, updatedAt: Long)

    @Query("DELETE FROM local_media WHERE mediaId = :mediaId")
    fun deleteById(mediaId: String)
}
