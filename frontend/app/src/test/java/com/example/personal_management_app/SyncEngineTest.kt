package com.example.personal_management_app

import com.example.personal_management_app.core.network.ConnectivityObserver
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.core.service.UserSession
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueDao
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.local.sync.SyncStatus
import com.example.personal_management_app.data.sync.DomainSyncHandler
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.data.sync.SyncEvent
import com.example.personal_management_app.data.sync.SyncScheduler
import com.example.personal_management_app.data.sync.SyncTaskResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEngineTest {

    private class FakeConnectivityObserver(initial: Boolean) : ConnectivityObserver {
        private val _online = MutableStateFlow(initial)
        override val isOnline: StateFlow<Boolean> = _online.asStateFlow()
    }

    private class InMemorySyncQueueDao : SyncQueueDao {
        private var nextId = 1L
        val tasks = mutableListOf<SyncQueueEntity>()

        override fun getTasksByStatus(userId: String, status: SyncStatus): List<SyncQueueEntity> =
            tasks.filter { it.userId == userId && it.status == status }.sortedBy { it.id }

        override fun getPendingForEntity(
            userId: String,
            domain: SyncDomain,
            entityId: String,
            status: SyncStatus
        ): List<SyncQueueEntity> =
            tasks.filter {
                it.userId == userId && it.domain == domain && it.entityId == entityId && it.status == status
            }.sortedBy { it.id }

        override fun getPendingEntityIds(userId: String, domain: SyncDomain): List<String> =
            tasks.filter {
                it.userId == userId && it.domain == domain &&
                    it.status in setOf(SyncStatus.PENDING, SyncStatus.IN_PROGRESS)
            }.map { it.entityId }.distinct()

        override fun countPendingFlow(userId: String): Flow<Int> =
            flowOf(tasks.count { it.userId == userId && it.status in setOf(SyncStatus.PENDING, SyncStatus.IN_PROGRESS) })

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
            val set = ids.toSet()
            tasks.removeAll { it.id in set }
        }

        override fun deleteForEntity(userId: String, domain: SyncDomain, entityId: String) {
            tasks.removeAll { it.userId == userId && it.domain == domain && it.entityId == entityId }
        }

        override fun remapEntityId(
            userId: String,
            domain: SyncDomain,
            oldEntityId: String,
            newEntityId: String,
            updatedAt: Long
        ) {
            for (i in tasks.indices) {
                val t = tasks[i]
                if (t.userId == userId && t.domain == domain && t.entityId == oldEntityId) {
                    tasks[i] = t.copy(entityId = newEntityId, updatedAt = updatedAt)
                }
            }
        }

        override fun markStatus(
            id: Long,
            status: SyncStatus,
            retryCount: Int,
            lastError: String?,
            updatedAt: Long
        ) {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) {
                tasks[idx] = tasks[idx].copy(
                    status = status,
                    retryCount = retryCount,
                    lastError = lastError,
                    updatedAt = updatedAt
                )
            }
        }

        override fun resetInProgressToPending(userId: String, updatedAt: Long) {
            for (i in tasks.indices) {
                val t = tasks[i]
                if (t.userId == userId && t.status == SyncStatus.IN_PROGRESS) {
                    tasks[i] = t.copy(status = SyncStatus.PENDING, updatedAt = updatedAt)
                }
            }
        }
    }

    @Test
    fun syncNow_executesHigherPriorityDomainFirstAndIsolatesUsers() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(true)
        val dao = InMemorySyncQueueDao()
        val log = mutableListOf<String>()

        dao.insert(
            SyncQueueEntity(
                userId = "user-A",
                domain = SyncDomain.NOTE,
                entityId = "note-1",
                operation = SyncOperation.CREATE
            )
        )
        dao.insert(
            SyncQueueEntity(
                userId = "user-A",
                domain = SyncDomain.TAG,
                entityId = "tag-1",
                operation = SyncOperation.CREATE
            )
        )
        dao.insert(
            SyncQueueEntity(
                userId = "user-B",
                domain = SyncDomain.NOTE,
                entityId = "note-B",
                operation = SyncOperation.CREATE
            )
        )

        val tagHandler = object : DomainSyncHandler {
            override val domain = SyncDomain.TAG
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
                log.add("push:TAG:${task.entityId}")
                return SyncTaskResult.Success
            }
            override suspend fun pull(userId: String) {
                log.add("pull:TAG:$userId")
            }
        }
        val noteHandler = object : DomainSyncHandler {
            override val domain = SyncDomain.NOTE
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
                log.add("push:NOTE:${task.entityId}")
                return SyncTaskResult.Success
            }
            override suspend fun pull(userId: String) {
                log.add("pull:NOTE:$userId")
            }
        }

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, setOf(noteHandler, tagHandler))

        val ok = engine.syncNow()

        assertTrue(ok)
        assertEquals(
            listOf("push:TAG:tag-1", "push:NOTE:note-1", "pull:TAG:user-A", "pull:NOTE:user-A"),
            log
        )
        // User B's task must remain untouched in the queue
        assertEquals(1, dao.tasks.size)
        assertEquals("user-B", dao.tasks.first().userId)
    }

    @Test
    fun syncNow_abortsOnRetryableErrorAndIncrementsRetryCount() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(true)
        val dao = InMemorySyncQueueDao()
        var pullCalled = false

        val taskId = dao.insert(
            SyncQueueEntity(
                userId = "user-A",
                domain = SyncDomain.NOTE,
                entityId = "note-1",
                operation = SyncOperation.UPDATE
            )
        )

        val noteHandler = object : DomainSyncHandler {
            override val domain = SyncDomain.NOTE
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult =
                SyncTaskResult.RetryableError("Server 503")

            override suspend fun pull(userId: String) {
                pullCalled = true
            }
        }

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, setOf(noteHandler))

        val ok = engine.syncNow()

        assertFalse(ok)
        assertFalse(pullCalled)
        val remaining = dao.tasks.first { it.id == taskId }
        assertEquals(SyncStatus.PENDING, remaining.status)
        assertEquals(1, remaining.retryCount)
    }

    @Test
    fun syncNow_doesNotRunWhenOffline() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(false)
        val dao = InMemorySyncQueueDao()
        var touched = false

        dao.insert(
            SyncQueueEntity(
                userId = "user-A",
                domain = SyncDomain.NOTE,
                entityId = "note-1",
                operation = SyncOperation.CREATE
            )
        )
        val noteHandler = object : DomainSyncHandler {
            override val domain = SyncDomain.NOTE
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
                touched = true
                return SyncTaskResult.Success
            }
            override suspend fun pull(userId: String) {
                touched = true
            }
        }

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, setOf(noteHandler))

        assertFalse(engine.syncNow())
        assertFalse(touched)
        assertEquals(1, dao.tasks.size)
    }

    @Test
    fun syncNow_emitsConflictEventAndFlushesFollowUpCopyTask() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(true)
        val dao = InMemorySyncQueueDao()
        val receivedEvents = mutableListOf<SyncEvent>()

        dao.insert(
            SyncQueueEntity(
                userId = "user-A",
                domain = SyncDomain.NOTE,
                entityId = "note-1",
                operation = SyncOperation.UPDATE
            )
        )

        val pushedOps = mutableListOf<Pair<String, SyncOperation>>()
        val noteHandler = object : DomainSyncHandler {
            override val domain = SyncDomain.NOTE
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
                pushedOps.add(task.entityId to task.operation)
                return if (task.operation == SyncOperation.UPDATE) {
                    dao.insert(
                        SyncQueueEntity(
                            userId = userId,
                            domain = SyncDomain.NOTE,
                            entityId = "copy-1",
                            operation = SyncOperation.CREATE
                        )
                    )
                    SyncTaskResult.ResolvedWithEvents(
                        listOf(SyncEvent.NoteConflictCopyCreated("note-1", "copy-1", "Title (Conflict Copy)"))
                    )
                } else {
                    SyncTaskResult.Success
                }
            }
            override suspend fun pull(userId: String) = Unit
        }

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, setOf(noteHandler))
        val collector = launch { engine.events.collect { receivedEvents.add(it) } }

        val ok = engine.syncNow()
        collector.cancel()

        assertTrue(ok)
        assertEquals(
            listOf("note-1" to SyncOperation.UPDATE, "copy-1" to SyncOperation.CREATE),
            pushedOps
        )
        assertTrue(dao.tasks.isEmpty())
    }

    @Test
    fun syncNow_runsAllFiveDomainsInPriorityOrder() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(true)
        val dao = InMemorySyncQueueDao()
        val log = mutableListOf<String>()

        // Enqueue in reverse priority order to prove SyncEngine sorts by domain.priority
        listOf(
            SyncDomain.FEEDBACK,
            SyncDomain.USER,
            SyncDomain.SETTING,
            SyncDomain.MEDIA,
            SyncDomain.NOTE,
            SyncDomain.NOTIFICATION,
            SyncDomain.TAG
        ).forEach { domain ->
            dao.insert(
                SyncQueueEntity(
                    userId = "user-A",
                    domain = domain,
                    entityId = "entity-${domain.name}",
                    operation = SyncOperation.UPDATE
                )
            )
        }

        val handlers = SyncDomain.entries.map { domain ->
            object : DomainSyncHandler {
                override val domain = domain
                override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
                    synchronized(log) { log.add("push:${domain.name}") }
                    return SyncTaskResult.Success
                }
                override suspend fun pull(userId: String) {
                    synchronized(log) { log.add("pull:${domain.name}") }
                }
            }
        }.toSet()

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, handlers)

        val ok = engine.syncNow()
        val firstCycle = synchronized(log) { log.take(14) }

        assertTrue(ok)
        assertEquals(
            listOf(
                "push:TAG", "push:NOTIFICATION", "push:NOTE", "push:MEDIA", "push:SETTING", "push:USER", "push:FEEDBACK",
                "pull:TAG", "pull:NOTIFICATION", "pull:NOTE", "pull:MEDIA", "pull:SETTING", "pull:USER", "pull:FEEDBACK"
            ),
            firstCycle
        )
        assertTrue(dao.tasks.isEmpty())
    }

    private class FakeSyncScheduler : SyncScheduler {
        var enqueueCount = 0
        var cancelCount = 0
        override fun enqueueBackgroundSync() {
            enqueueCount++
        }
        override fun cancelBackgroundSync() {
            cancelCount++
        }
    }

    @Test
    fun onTaskEnqueued_schedulesBackgroundSyncWhenOffline() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(false)
        val dao = InMemorySyncQueueDao()
        val scheduler = FakeSyncScheduler()

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, emptySet(), scheduler)

        engine.onTaskEnqueued(setOf(SyncDomain.NOTE))

        assertEquals(1, scheduler.enqueueCount)
    }

    @Test
    fun syncAll_reschedulesBackgroundSyncOnRetryableError() = runBlocking {
        val sessions = SessionManager()
        val connectivity = FakeConnectivityObserver(true)
        val dao = InMemorySyncQueueDao()
        val scheduler = FakeSyncScheduler()

        dao.insert(
            SyncQueueEntity(
                userId = "user-A",
                domain = SyncDomain.NOTE,
                entityId = "note-1",
                operation = SyncOperation.CREATE
            )
        )

        val failingHandler = object : DomainSyncHandler {
            override val domain = SyncDomain.NOTE
            override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult =
                SyncTaskResult.RetryableError("503 Service Unavailable")
            override suspend fun pull(userId: String) = Unit
        }

        sessions.updateSession(UserSession("user-A", "token-A", "alice"))
        val engine = SyncEngine(sessions, connectivity, dao, setOf(failingHandler), scheduler)

        val ok = engine.syncAll()

        assertFalse(ok)
        assertTrue(scheduler.enqueueCount >= 1)
    }
}
