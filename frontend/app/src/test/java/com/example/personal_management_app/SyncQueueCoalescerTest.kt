package com.example.personal_management_app

import com.example.personal_management_app.data.local.sync.CoalesceOutcome
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncQueueCoalescerTest {

    private val userId = "user-1"
    private val entityId = "note-1"

    @Test
    fun createFollowedByUpdate_keepsSingleCreate() {
        val existingCreate = SyncQueueEntity(
            id = 1L,
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.CREATE,
            createdAt = 100L,
            updatedAt = 100L
        )

        val decision = SyncQueueCoalescer.decide(
            existing = listOf(existingCreate),
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.UPDATE,
            now = 200L
        )

        assertEquals(CoalesceOutcome.Enqueued, decision.outcome)
        assertTrue(decision.idsToDelete.isEmpty())
        assertNull(decision.taskToInsert)
        assertEquals(SyncOperation.CREATE, decision.taskToUpdate?.operation)
        assertEquals(200L, decision.taskToUpdate?.updatedAt)
    }

    @Test
    fun createFollowedByDelete_cancelsLocalOnlyWithZeroApiCalls() {
        val existingCreate = SyncQueueEntity(
            id = 1L,
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.CREATE
        )

        val decision = SyncQueueCoalescer.decide(
            existing = listOf(existingCreate),
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.DELETE,
            now = 300L
        )

        assertEquals(CoalesceOutcome.CancelledLocalOnly, decision.outcome)
        assertEquals(listOf(1L), decision.idsToDelete)
        assertNull(decision.taskToUpdate)
        assertNull(decision.taskToInsert)
    }

    @Test
    fun updateFollowedByUpdate_preservesOriginalBaseVersion() {
        val existingUpdate = SyncQueueEntity(
            id = 2L,
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.UPDATE,
            baseVersion = 3L,
            createdAt = 100L,
            updatedAt = 100L
        )

        val decision = SyncQueueCoalescer.decide(
            existing = listOf(existingUpdate),
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.UPDATE,
            baseVersion = 5L,
            now = 400L
        )

        assertEquals(CoalesceOutcome.Enqueued, decision.outcome)
        assertEquals(3L, decision.taskToUpdate?.baseVersion)
        assertEquals(400L, decision.taskToUpdate?.updatedAt)
        assertNull(decision.taskToInsert)
    }

    @Test
    fun deleteFollowedByRestore_cancelsPendingDelete() {
        val existingDelete = SyncQueueEntity(
            id = 4L,
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.DELETE
        )

        val decision = SyncQueueCoalescer.decide(
            existing = listOf(existingDelete),
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.RESTORE,
            now = 500L
        )

        assertEquals(CoalesceOutcome.CancelledPendingDelete, decision.outcome)
        assertEquals(listOf(4L), decision.idsToDelete)
        assertNull(decision.taskToInsert)
    }

    @Test
    fun restoreWithoutPendingDelete_enqueuesRestore() {
        val decision = SyncQueueCoalescer.decide(
            existing = emptyList(),
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.RESTORE,
            now = 600L
        )

        assertEquals(CoalesceOutcome.Enqueued, decision.outcome)
        assertEquals(SyncOperation.RESTORE, decision.taskToInsert?.operation)
    }

    @Test
    fun pinFollowedByPin_replacesPayloadInPlace() {
        val existingPin = SyncQueueEntity(
            id = 7L,
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.PIN,
            payloadJson = """{"pinned":true}"""
        )

        val decision = SyncQueueCoalescer.decide(
            existing = listOf(existingPin),
            userId = userId,
            domain = SyncDomain.NOTE,
            entityId = entityId,
            operation = SyncOperation.PIN,
            payloadJson = """{"pinned":false}""",
            now = 700L
        )

        assertEquals(CoalesceOutcome.Enqueued, decision.outcome)
        assertEquals("""{"pinned":false}""", decision.taskToUpdate?.payloadJson)
        assertNull(decision.taskToInsert)
    }
}
