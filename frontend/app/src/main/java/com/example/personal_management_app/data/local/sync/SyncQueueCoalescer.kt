package com.example.personal_management_app.data.local.sync

sealed interface CoalesceOutcome {
    /** A task was inserted or updated in `sync_queue`. */
    data object Enqueued : CoalesceOutcome

    /** Entity was created locally and deleted before ever syncing — zero network calls needed. */
    data object CancelledLocalOnly : CoalesceOutcome

    /** A pending DELETE was canceled by RESTORE before being sent to server. */
    data object CancelledPendingDelete : CoalesceOutcome
}

/**
 * Pure coalescing decision + DAO executor:
 * 1. CREATE + UPDATE/PIN/ARCHIVE/REMINDER -> keep single CREATE (handler reads the latest Room snapshot).
 * 2. CREATE + DELETE/DELETE_FOREVER -> remove CREATE, delete locally (zero network calls).
 * 3. UPDATE + UPDATE -> keep single UPDATE, preserving original baseVersion.
 * 4. DELETE + RESTORE -> cancel pending DELETE if not yet sent; otherwise enqueue RESTORE.
 */
object SyncQueueCoalescer {

    fun enqueue(
        dao: SyncQueueDao,
        userId: String,
        domain: SyncDomain,
        entityId: String,
        operation: SyncOperation,
        payloadJson: String? = null,
        baseVersion: Long? = null,
        now: Long = System.currentTimeMillis()
    ): CoalesceOutcome {
        val existing = dao.getPendingForEntity(userId, domain, entityId)
        val decision = decide(existing, userId, domain, entityId, operation, payloadJson, baseVersion, now)

        if (decision.idsToDelete.isNotEmpty()) {
            dao.deleteByIds(decision.idsToDelete)
        }
        decision.taskToUpdate?.let(dao::update)
        decision.taskToInsert?.let(dao::insert)
        return decision.outcome
    }

    internal data class CoalesceDecision(
        val idsToDelete: List<Long> = emptyList(),
        val taskToUpdate: SyncQueueEntity? = null,
        val taskToInsert: SyncQueueEntity? = null,
        val outcome: CoalesceOutcome = CoalesceOutcome.Enqueued
    )

    internal fun decide(
        existing: List<SyncQueueEntity>,
        userId: String,
        domain: SyncDomain,
        entityId: String,
        operation: SyncOperation,
        payloadJson: String? = null,
        baseVersion: Long? = null,
        now: Long = System.currentTimeMillis()
    ): CoalesceDecision {
        val pendingCreate = existing.firstOrNull { it.operation == SyncOperation.CREATE }
        val pendingUpdate = existing.firstOrNull { it.operation == SyncOperation.UPDATE }
        val pendingDelete = existing.firstOrNull { it.operation == SyncOperation.DELETE }

        // Rule 1 & 2: Pending CREATE exists (entity does not exist on server yet)
        if (pendingCreate != null) {
            return when (operation) {
                SyncOperation.CREATE,
                SyncOperation.UPDATE,
                SyncOperation.PIN,
                SyncOperation.ARCHIVE,
                SyncOperation.REMINDER,
                SyncOperation.RESTORE -> {
                    val redundantIds = existing.filter { it.id != pendingCreate.id }.map { it.id }
                    CoalesceDecision(
                        idsToDelete = redundantIds,
                        taskToUpdate = pendingCreate.copy(updatedAt = now),
                        outcome = CoalesceOutcome.Enqueued
                    )
                }

                SyncOperation.DELETE,
                SyncOperation.DELETE_FOREVER -> {
                    CoalesceDecision(
                        idsToDelete = existing.map { it.id },
                        outcome = CoalesceOutcome.CancelledLocalOnly
                    )
                }

                SyncOperation.EMPTY_TRASH -> CoalesceDecision(
                    taskToInsert = newTask(userId, domain, entityId, operation, payloadJson, baseVersion, now)
                )
            }
        }

        // Rule 3: UPDATE + UPDATE -> keep single UPDATE, preserving original baseVersion
        if (operation == SyncOperation.UPDATE && pendingUpdate != null) {
            return CoalesceDecision(
                taskToUpdate = pendingUpdate.copy(
                    payloadJson = payloadJson ?: pendingUpdate.payloadJson,
                    updatedAt = now
                ),
                outcome = CoalesceOutcome.Enqueued
            )
        }

        // Rule 4: DELETE + RESTORE -> cancel pending DELETE if not yet sent
        if (operation == SyncOperation.RESTORE && pendingDelete != null) {
            return CoalesceDecision(
                idsToDelete = listOf(pendingDelete.id),
                outcome = CoalesceOutcome.CancelledPendingDelete
            )
        }

        // Deduplicate single-value lifecycle operations (PIN, ARCHIVE, REMINDER, EMPTY_TRASH)
        if (operation in setOf(
                SyncOperation.PIN,
                SyncOperation.ARCHIVE,
                SyncOperation.REMINDER,
                SyncOperation.EMPTY_TRASH
            )
        ) {
            val existingSameOp = existing.firstOrNull { it.operation == operation }
            if (existingSameOp != null) {
                return CoalesceDecision(
                    taskToUpdate = existingSameOp.copy(
                        payloadJson = payloadJson,
                        updatedAt = now
                    ),
                    outcome = CoalesceOutcome.Enqueued
                )
            }
        }

        // DELETE_FOREVER supersedes all earlier pending operations for this entity
        if (operation == SyncOperation.DELETE_FOREVER) {
            return CoalesceDecision(
                idsToDelete = existing.map { it.id },
                taskToInsert = newTask(userId, domain, entityId, operation, payloadJson, baseVersion, now),
                outcome = CoalesceOutcome.Enqueued
            )
        }

        // DELETE cancels any pending RESTORE / lifecycle mutations that no longer apply while deleted
        if (operation == SyncOperation.DELETE) {
            val superseded = existing.filter {
                it.operation in setOf(
                    SyncOperation.DELETE,
                    SyncOperation.RESTORE,
                    SyncOperation.PIN,
                    SyncOperation.ARCHIVE,
                    SyncOperation.REMINDER
                )
            }.map { it.id }
            return CoalesceDecision(
                idsToDelete = superseded,
                taskToInsert = newTask(userId, domain, entityId, operation, payloadJson, baseVersion, now),
                outcome = CoalesceOutcome.Enqueued
            )
        }

        return CoalesceDecision(
            taskToInsert = newTask(userId, domain, entityId, operation, payloadJson, baseVersion, now),
            outcome = CoalesceOutcome.Enqueued
        )
    }

    private fun newTask(
        userId: String,
        domain: SyncDomain,
        entityId: String,
        operation: SyncOperation,
        payloadJson: String?,
        baseVersion: Long?,
        now: Long
    ) = SyncQueueEntity(
        userId = userId,
        domain = domain,
        entityId = entityId,
        operation = operation,
        payloadJson = payloadJson,
        baseVersion = baseVersion,
        status = SyncStatus.PENDING,
        createdAt = now,
        updatedAt = now
    )
}
