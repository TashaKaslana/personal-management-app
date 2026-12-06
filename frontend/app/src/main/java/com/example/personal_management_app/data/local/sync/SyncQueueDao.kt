package com.example.personal_management_app.data.local.sync

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncQueueDao {
    @Query(
        """
        SELECT * FROM sync_queue
        WHERE userId = :userId AND status = :status
        ORDER BY id ASC
        """
    )
    fun getTasksByStatus(
        userId: String,
        status: SyncStatus = SyncStatus.PENDING
    ): List<SyncQueueEntity>

    @Query(
        """
        SELECT * FROM sync_queue
        WHERE userId = :userId AND domain = :domain AND entityId = :entityId
          AND status = :status
        ORDER BY id ASC
        """
    )
    fun getPendingForEntity(
        userId: String,
        domain: SyncDomain,
        entityId: String,
        status: SyncStatus = SyncStatus.PENDING
    ): List<SyncQueueEntity>

    @Query(
        """
        SELECT DISTINCT entityId FROM sync_queue
        WHERE userId = :userId AND domain = :domain
          AND status IN ('PENDING', 'IN_PROGRESS')
        """
    )
    fun getPendingEntityIds(userId: String, domain: SyncDomain): List<String>

    @Query(
        """
        SELECT COUNT(*) FROM sync_queue
        WHERE userId = :userId AND status IN ('PENDING', 'IN_PROGRESS')
        """
    )
    fun countPendingFlow(userId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(task: SyncQueueEntity): Long

    @Update
    fun update(task: SyncQueueEntity)

    @Query("DELETE FROM sync_queue WHERE id = :id")
    fun deleteById(id: Long)

    @Query("DELETE FROM sync_queue WHERE id IN (:ids)")
    fun deleteByIds(ids: List<Long>)

    @Query(
        """
        DELETE FROM sync_queue
        WHERE userId = :userId AND domain = :domain AND entityId = :entityId
        """
    )
    fun deleteForEntity(userId: String, domain: SyncDomain, entityId: String)

    @Query(
        """
        UPDATE sync_queue
        SET entityId = :newEntityId, updatedAt = :updatedAt
        WHERE userId = :userId AND domain = :domain AND entityId = :oldEntityId
        """
    )
    fun remapEntityId(
        userId: String,
        domain: SyncDomain,
        oldEntityId: String,
        newEntityId: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE sync_queue
        SET status = :status, retryCount = :retryCount, lastError = :lastError, updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    fun markStatus(
        id: Long,
        status: SyncStatus,
        retryCount: Int,
        lastError: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE sync_queue
        SET status = 'PENDING', updatedAt = :updatedAt
        WHERE userId = :userId AND status = 'IN_PROGRESS'
        """
    )
    fun resetInProgressToPending(userId: String, updatedAt: Long = System.currentTimeMillis())
}
