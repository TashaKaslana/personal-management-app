package com.example.personal_management_app

import com.example.personal_management_app.core.network.ConnectivityObserver
import com.example.personal_management_app.core.service.MaintenanceManager
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.core.service.UserSession
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueDao
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncStatus
import com.example.personal_management_app.data.sync.DomainSyncHandler
import com.example.personal_management_app.data.sync.MaintenanceStatusChecker
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.data.sync.SyncScheduler
import com.example.personal_management_app.data.sync.SyncTaskResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEngineMaintenanceTest {

    private class FakeConnectivityObserver(initial: Boolean) : ConnectivityObserver {
        private val _online = MutableStateFlow(initial)
        override val isOnline: StateFlow<Boolean> = _online.asStateFlow()
    }

    private class CountingScheduler : SyncScheduler {
        var enqueueCount = 0
        override fun enqueueBackgroundSync() {
            enqueueCount++
        }
        override fun cancelBackgroundSync() = Unit
    }

    private class InMemoryDao : SyncQueueDao {
        private var nextId = 1L
        val tasks = mutableListOf<SyncQueueEntity>()

        override fun getTasksByStatus(userId: String, status: SyncStatus): List<SyncQueueEntity> =
            tasks.filter { it.userId == userId && it.status == status }.sortedBy { it.id }

        override fun getPendingForEntity(userId: String, domain: SyncDomain, entityId: String, status: SyncStatus): List<SyncQueueEntity> =
            tasks.filter { it.userId == userId && it.domain == domain && it.entityId == entityId && it.status == status }

        override fun getPendingEntityIds(userId: String, domain: SyncDomain): List<String> =
            tasks.filter { it.userId == userId && it.domain == domain && it.status == SyncStatus.PENDING }.map { it.entityId }

        override fun countPendingFlow(userId: String): Flow<Int> = flowOf(tasks.size)

        override fun insert(task: SyncQueueEntity): Long {
            val id = if (task.id == 0L) nextId++ else task.id
            tasks.removeAll { it.id == id }
            tasks.add(task.copy(id = id))
            return id
        }

        override fun update(task: SyncQueueEntity) {
            val idx = tasks.indexOfFirst { it.id == task.id }
            if (idx >= 0) tasks[idx] = task
        }

        override fun deleteById(id: Long) {
            tasks.removeAll { it.id == id }
        }

        override fun deleteByIds(ids: List<Long>) {
            tasks.removeAll { it.id in ids.toSet() }
        }

        override fun deleteForEntity(userId: String, domain: SyncDomain, entityId: String) {
            tasks.removeAll { it.userId == userId && it.domain == domain && it.entityId == entityId }
        }

        override fun remapEntityId(userId: String, domain: SyncDomain, oldEntityId: String, newEntityId: String, updatedAt: Long) = Unit

        override fun markStatus(id: Long, status: SyncStatus, retryCount: Int, lastError: String?, updatedAt: Long) {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) {
                tasks[idx] = tasks[idx].copy(status = status, retryCount = retryCount, lastError = lastError, updatedAt = updatedAt)
            }
        }

        override fun resetInProgressToPending(userId: String, updatedAt: Long) {
            tasks.replaceAll { if (it.userId == userId && it.status == SyncStatus.IN_PROGRESS) it.copy(status = SyncStatus.PENDING, updatedAt = updatedAt) else it }
        }
    }

    @Test
    fun syncEngine_keepsQueueReadyDuringMaintenance_andFlushesWhenBackOnline() = runBlocking {
        val sessionManager = SessionManager()
        sessionManager.updateSession(UserSession(userId = "u1", token = "jwt", username = "u1"))
        val connectivity = FakeConnectivityObserver(true)
        val dao = InMemoryDao()
        val scheduler = CountingScheduler()
        val maintenanceManager = MaintenanceManager()

        var serverUnderMaintenance = true
        val checker = object : MaintenanceStatusChecker {
            override suspend fun refreshStatus(): Boolean {
                if (!serverUnderMaintenance) {
                    maintenanceManager.clearMaintenance()
                }
                return serverUnderMaintenance
            }
        }

        val pushedIds = mutableListOf<String>()
        val handler = object : DomainSyncHandler {
            override val domain: SyncDomain = SyncDomain.NOTE
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
                pushedIds.add(task.entityId)
                return SyncTaskResult.Success
            }
            override suspend fun pull(userId: String) = Unit
        }

        maintenanceManager.markUnderMaintenance("Scheduled maintenance")
        val engine = SyncEngine(
            sessionManager = sessionManager,
            connectivityObserver = connectivity,
            syncQueueDao = dao,
            handlers = setOf(handler),
            syncScheduler = scheduler,
            maintenanceManager = maintenanceManager,
            maintenanceStatusChecker = checker
        )

        // App treats maintenance as offline mode
        assertFalse(engine.isOnline.value)

        // User edits offline while under maintenance -> queued as PENDING
        dao.insert(
            SyncQueueEntity(
                userId = "u1",
                domain = SyncDomain.NOTE,
                entityId = "note-1",
                operation = SyncOperation.CREATE,
                status = SyncStatus.PENDING,
                createdAt = 1L,
                updatedAt = 1L
            )
        )

        val syncedDuringMaintenance = engine.syncAll()
        assertFalse(syncedDuringMaintenance)
        assertTrue(pushedIds.isEmpty())
        assertEquals(1, dao.getTasksByStatus("u1", SyncStatus.PENDING).size)
        assertEquals(0, dao.tasks.first().retryCount)
        assertTrue(scheduler.enqueueCount > 0)

        // Maintenance finishes -> checkMaintenanceAndSync flushes the queued task
        serverUnderMaintenance = false
        val syncedAfterRecovery = engine.checkMaintenanceAndSync()
        assertTrue(syncedAfterRecovery)
        assertEquals(listOf("note-1"), pushedIds)
        assertTrue(dao.tasks.isEmpty())
    }
}
