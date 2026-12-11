package com.example.personal_management_app.data.sync

import com.example.personal_management_app.core.network.ConnectivityObserver
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncQueueDao
import com.example.personal_management_app.data.local.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncEngine @Inject constructor(
    private val sessionManager: SessionManager,
    private val connectivityObserver: ConnectivityObserver,
    private val syncQueueDao: SyncQueueDao,
    private val handlers: Set<@JvmSuppressWildcards DomainSyncHandler>,
    private val syncScheduler: SyncScheduler
) {
    constructor(
        sessionManager: SessionManager,
        connectivityObserver: ConnectivityObserver,
        syncQueueDao: SyncQueueDao,
        handlers: Set<DomainSyncHandler>
    ) : this(sessionManager, connectivityObserver, syncQueueDao, handlers, NoOpSyncScheduler)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _events = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<SyncEvent> = _events.asSharedFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    val isOnline: StateFlow<Boolean> get() = connectivityObserver.isOnline

    private val handlersByDomain: Map<SyncDomain, DomainSyncHandler> by lazy {
        handlers.associateBy { it.domain }
    }

    init {
        // Trigger sync when device transitions from offline -> online
        scope.launch {
            var wasOnline = connectivityObserver.isOnline.value
            connectivityObserver.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online && !wasOnline) {
                        triggerSync()
                    }
                    wasOnline = online
                }
        }

        // Trigger sync when a user logs in or switches account; cancel background sync on logout
        scope.launch {
            sessionManager.sessionState
                .collect { session ->
                    if (session == null) {
                        syncScheduler.cancelBackgroundSync()
                    } else if (connectivityObserver.isOnline.value) {
                        triggerSync()
                    } else if (syncQueueDao.getTasksByStatus(session.userId, SyncStatus.PENDING).isNotEmpty()) {
                        syncScheduler.enqueueBackgroundSync()
                    }
                }
        }
    }

    /**
     * Called whenever a repository enqueues a new task into `sync_queue`.
     * Schedules durable WorkManager background sync (for offline/killed-app durability)
     * and immediately triggers an in-app sync pass if currently online.
     */
    fun onTaskEnqueued(domains: Set<SyncDomain>? = null) {
        syncScheduler.enqueueBackgroundSync()
        if (connectivityObserver.isOnline.value) {
            triggerSync(domains)
        }
    }

    fun triggerSync(domains: Set<SyncDomain>? = null) {
        scope.launch {
            syncNow(domains)
        }
    }

    suspend fun syncAll(): Boolean = syncNow(domains = null)

    suspend fun syncNow(domains: Set<SyncDomain>? = null): Boolean {
        val session = sessionManager.sessionState.value ?: return false

        return connectivityObserver.isOnline.value && mutex.withLock {
            if (sessionManager.sessionState.value != session) return@withLock false
            if (!connectivityObserver.isOnline.value) return@withLock false

            _isSyncing.value = true
            try {
                coroutineScope {
                    val syncJob = this
                    val sessionWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                        sessionManager.sessionState.collect { current ->
                            if (current != session) syncJob.cancel()
                        }
                    }
                    try {
                        runSyncCycle(session.userId, domains)
                    } finally {
                        sessionWatcher.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private suspend fun runSyncCycle(userId: String, domains: Set<SyncDomain>?): Boolean {
        // Recover any tasks stranded IN_PROGRESS after process death
        syncQueueDao.resetInProgressToPending(userId)

        // Phase 1: Push pending tasks ordered by (domain.priority, id ASC).
        // Loop up to MAX_PUSH_PASSES so conflict-copy CREATE tasks enqueued during push also flush.
        var abortedByTransientOrAuth = false
        for (pass in 0 until MAX_PUSH_PASSES) {
            val tasks = syncQueueDao.getTasksByStatus(userId, SyncStatus.PENDING)
                .filter { domains == null || it.domain in domains }
                .sortedWith(compareBy({ it.domain.priority }, { it.id }))

            if (tasks.isEmpty()) break

            var processedAny = false
            for (task in tasks) {
                val handler = handlersByDomain[task.domain] ?: continue
                processedAny = true

                syncQueueDao.markStatus(
                    id = task.id,
                    status = SyncStatus.IN_PROGRESS,
                    retryCount = task.retryCount,
                    lastError = task.lastError
                )

                when (val result = executePushSafely(handler, userId, task)) {
                    is SyncTaskResult.Success -> {
                        syncQueueDao.deleteById(task.id)
                    }

                    is SyncTaskResult.ResolvedWithEvents -> {
                        syncQueueDao.deleteById(task.id)
                        result.events.forEach { _events.tryEmit(it) }
                    }

                    is SyncTaskResult.RetryableError -> {
                        syncQueueDao.markStatus(
                            id = task.id,
                            status = SyncStatus.PENDING,
                            retryCount = task.retryCount + 1,
                            lastError = result.message
                        )
                        syncScheduler.enqueueBackgroundSync()
                        abortedByTransientOrAuth = true
                        break
                    }

                    is SyncTaskResult.AuthError -> {
                        syncQueueDao.markStatus(
                            id = task.id,
                            status = SyncStatus.PENDING,
                            retryCount = task.retryCount,
                            lastError = result.message
                        )
                        _events.tryEmit(SyncEvent.AuthExpired(result.message))
                        abortedByTransientOrAuth = true
                        break
                    }

                    is SyncTaskResult.PermanentFailure -> {
                        syncQueueDao.markStatus(
                            id = task.id,
                            status = SyncStatus.FAILED,
                            retryCount = task.retryCount + 1,
                            lastError = result.message
                        )
                        _events.tryEmit(SyncEvent.SyncFailed(task.domain, result.message))
                    }
                }
            }

            if (abortedByTransientOrAuth || !processedAny) break
        }

        if (abortedByTransientOrAuth) return false

        // Phase 2: Pull remote updates per domain ordered by priority
        val targetHandlers = handlers
            .filter { domains == null || it.domain in domains }
            .sortedBy { it.priority }

        for (handler in targetHandlers) {
            try {
                handler.pull(userId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    _events.tryEmit(SyncEvent.AuthExpired(e.message()))
                    return false
                }
                if (e.code() >= 500) {
                    return false
                }
                _events.tryEmit(SyncEvent.SyncFailed(handler.domain, e.message()))
            } catch (_: IOException) {
                // Device went offline or server unreachable during pull
                return false
            }
        }

        _events.tryEmit(SyncEvent.SyncCompleted(userId))
        return true
    }

    private suspend fun executePushSafely(
        handler: DomainSyncHandler,
        userId: String,
        task: com.example.personal_management_app.data.local.sync.SyncQueueEntity
    ): SyncTaskResult {
        return try {
            handler.pushTask(userId, task)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            SyncTaskResult.RetryableError(e.localizedMessage ?: "Lỗi kết nối mạng")
        } catch (e: HttpException) {
            when {
                e.code() == 401 -> SyncTaskResult.AuthError("Phiên đăng nhập đã hết hạn")
                e.code() >= 500 -> SyncTaskResult.RetryableError("Lỗi máy chủ (${e.code()})")
                else -> SyncTaskResult.PermanentFailure(e.message())
            }
        } catch (e: Exception) {
            SyncTaskResult.PermanentFailure(e.localizedMessage ?: "Lỗi đồng bộ không xác định")
        }
    }

    private companion object {
        const val MAX_PUSH_PASSES = 3
    }
}
