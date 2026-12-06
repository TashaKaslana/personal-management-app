package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncQueueEntity

sealed interface SyncTaskResult {
    data object Success : SyncTaskResult
    data class RetryableError(val message: String) : SyncTaskResult
    data class AuthError(val message: String) : SyncTaskResult
    data class PermanentFailure(val message: String) : SyncTaskResult
    data class ResolvedWithEvents(val events: List<SyncEvent>) : SyncTaskResult
}

interface DomainSyncHandler {
    val domain: SyncDomain
    val priority: Int get() = domain.priority

    suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult
    suspend fun pull(userId: String)
}
