package com.example.personal_management_app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.personal_management_app.data.entities.PanelUserMetaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PanelUserMetaDao {

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId AND noteId = :noteId")
    fun observeByNote(userId: String, noteId: String): Flow<List<PanelUserMetaEntity>>

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId AND noteId = :noteId")
    fun getByNote(userId: String, noteId: String): List<PanelUserMetaEntity>

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId AND noteId = :noteId AND panelId = :panelId LIMIT 1")
    fun get(userId: String, noteId: String, panelId: String): PanelUserMetaEntity?

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId")
    fun observeAllByUser(userId: String): Flow<List<PanelUserMetaEntity>>

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId")
    fun getAllByUser(userId: String): List<PanelUserMetaEntity>

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId AND reminder IS NOT NULL")
    fun observeRemindersByUser(userId: String): Flow<List<PanelUserMetaEntity>>

    @Query("SELECT * FROM panel_user_meta WHERE userId = :userId AND reminder IS NOT NULL")
    fun getRemindersByUser(userId: String): List<PanelUserMetaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entity: PanelUserMetaEntity)

    @Query("DELETE FROM panel_user_meta WHERE userId = :userId AND noteId = :noteId AND panelId = :panelId")
    fun delete(userId: String, noteId: String, panelId: String)

    @Query("DELETE FROM panel_user_meta WHERE userId = :userId AND noteId = :noteId")
    fun deleteByNote(userId: String, noteId: String)
}
