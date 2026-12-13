package com.example.personal_management_app.data.realtime

import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.loadTitleSpans
import com.example.personal_management_app.ui.components.note.saveNoteContent

/**
 * Immutable content snapshot used for version-gated live merging and 3-way block-level rebase.
 */
data class NoteSnapshot(
    val title: String,
    val contentJson: String,
    val backgroundColor: String,
    val version: Long
)

sealed interface LiveMergeOutcome {
    data object IgnoredStale : LiveMergeOutcome
    data class NeedsRebase(val remoteVersion: Long) : LiveMergeOutcome
    data class Applied(
        val merged: NoteSnapshot,
        val conflictNotice: String? = null
    ) : LiveMergeOutcome
}

sealed interface ThreeWayMergeResult {
    data class CleanMerge(val merged: NoteSnapshot) : ThreeWayMergeResult
    data class Conflict(val conflictingFields: List<String>) : ThreeWayMergeResult
}

/**
 * Pure Kotlin, version-gated block-level conflict engine for Note live collaboration
 * and offline-to-online 3-way rebase.
 */
object LiveNoteConflictEngine {

    /**
     * Merges an incoming live Ably op against [base] (last synced snapshot at [local.version])
     * and [local] (current unsaved editor state).
     *
     * - `op.baseVersion < local.version`: stale packet -> [LiveMergeOutcome.IgnoredStale]
     * - `op.baseVersion > local.version`: remote committed ahead -> [LiveMergeOutcome.NeedsRebase]
     * - `op.baseVersion == local.version`: block-level merge using deterministic Lamport
     *   `(liveSeq, clientId)` tie-breaking when both sides edited the same block/field.
     */
    fun mergeLiveOp(
        base: NoteSnapshot,
        local: NoteSnapshot,
        remoteOp: LiveNoteOp,
        myClientId: String,
        localLiveSeq: Long
    ): LiveMergeOutcome {
        if (remoteOp.baseVersion < local.version) {
            return LiveMergeOutcome.IgnoredStale
        }
        if (remoteOp.baseVersion > local.version) {
            return LiveMergeOutcome.NeedsRebase(remoteOp.baseVersion)
        }

        val remoteWinsTie = remoteOp.liveSeq > localLiveSeq ||
            (remoteOp.liveSeq == localLiveSeq && remoteOp.clientId > myClientId)

        var hadOverlapConflict = false

        // 1. Title merge
        val remoteTitle = remoteOp.title ?: base.title
        val localTitleChanged = local.title != base.title
        val remoteTitleChanged = remoteTitle != base.title
        val mergedTitle = when {
            !remoteTitleChanged -> local.title
            !localTitleChanged -> remoteTitle
            local.title == remoteTitle -> local.title
            remoteWinsTie -> {
                hadOverlapConflict = true
                remoteTitle
            }
            else -> local.title
        }

        // 2. Background color merge
        val remoteBg = remoteOp.backgroundColor ?: base.backgroundColor
        val localBgChanged = local.backgroundColor != base.backgroundColor
        val remoteBgChanged = remoteBg != base.backgroundColor
        val mergedBg = when {
            !remoteBgChanged -> local.backgroundColor
            !localBgChanged -> remoteBg
            local.backgroundColor == remoteBg -> local.backgroundColor
            remoteWinsTie -> remoteBg
            else -> local.backgroundColor
        }

        // 3. Title spans + block-level merge
        val baseSpans = loadTitleSpans(base.contentJson)
        val localSpans = loadTitleSpans(local.contentJson)
        val remoteContentJson = remoteOp.contentJson ?: base.contentJson
        val remoteSpans = loadTitleSpans(remoteContentJson)
        val mergedSpans = when {
            remoteSpans == baseSpans -> localSpans
            localSpans == baseSpans -> remoteSpans
            remoteWinsTie -> remoteSpans
            else -> localSpans
        }

        val baseBlocks = loadNoteContent(base.contentJson)
        val localBlocks = loadNoteContent(local.contentJson)
        val remoteBlocks = loadNoteContent(remoteContentJson)

        val (mergedBlocks, blockConflict) = mergeBlocksLive(
            baseBlocks = baseBlocks,
            localBlocks = localBlocks,
            remoteBlocks = remoteBlocks,
            remoteWinsTie = remoteWinsTie
        )
        if (blockConflict) {
            hadOverlapConflict = true
        }

        val mergedContent = saveNoteContent(mergedBlocks, mergedSpans)
        return LiveMergeOutcome.Applied(
            merged = NoteSnapshot(
                title = mergedTitle,
                contentJson = mergedContent,
                backgroundColor = mergedBg,
                version = local.version
            ),
            conflictNotice = if (hadOverlapConflict) {
                "Một đoạn nội dung vừa được cộng tác viên cập nhật đồng thời"
            } else {
                null
            }
        )
    }

    /**
     * Strict 3-way block-level merge used when rebasing offline edits or `409 Conflict`
     * against a newer server version ([remote]).
     *
     * Returns [ThreeWayMergeResult.CleanMerge] if changes are non-overlapping (e.g. User A
     * edited Block 1 while User B edited Block 2, or both added distinct blocks).
     * Returns [ThreeWayMergeResult.Conflict] if both sides modified the same block/field
     * differently, allowing the caller to safely preserve both via a Conflict Copy.
     */
    fun threeWayMerge(
        base: NoteSnapshot,
        local: NoteSnapshot,
        remote: NoteSnapshot
    ): ThreeWayMergeResult {
        val conflicts = mutableListOf<String>()

        // 1. Title
        val mergedTitle = when {
            local.title == remote.title -> local.title
            local.title == base.title -> remote.title
            remote.title == base.title -> local.title
            else -> {
                conflicts.add("title")
                remote.title
            }
        }

        // 2. Background color
        val mergedBg = when {
            local.backgroundColor == remote.backgroundColor -> local.backgroundColor
            local.backgroundColor == base.backgroundColor -> remote.backgroundColor
            remote.backgroundColor == base.backgroundColor -> local.backgroundColor
            else -> {
                conflicts.add("backgroundColor")
                remote.backgroundColor
            }
        }

        // 3. Title spans
        val baseSpans = loadTitleSpans(base.contentJson)
        val localSpans = loadTitleSpans(local.contentJson)
        val remoteSpans = loadTitleSpans(remote.contentJson)
        val mergedSpans = when {
            localSpans == remoteSpans -> localSpans
            localSpans == baseSpans -> remoteSpans
            remoteSpans == baseSpans -> localSpans
            else -> {
                conflicts.add("titleSpans")
                remoteSpans
            }
        }

        // 4. Blocks by stable block.id
        val baseBlocks = loadNoteContent(base.contentJson)
        val localBlocks = loadNoteContent(local.contentJson)
        val remoteBlocks = loadNoteContent(remote.contentJson)

        val baseById = baseBlocks.associateBy { it.id }
        val localById = localBlocks.associateBy { it.id }
        val remoteById = remoteBlocks.associateBy { it.id }

        val mergedBlocks = mutableListOf<NoteBlock>()
        val handledIds = mutableSetOf<String>()

        // Walk remote order first so server ordering is respected for existing + remote-added blocks
        for (remoteBlock in remoteBlocks) {
            val id = remoteBlock.id
            handledIds.add(id)
            val baseBlock = baseById[id]
            val localBlock = localById[id]

            when {
                // Brand new block added remotely
                baseBlock == null && localBlock == null -> mergedBlocks.add(remoteBlock)
                // Identical on both sides
                localBlock == remoteBlock -> mergedBlocks.add(remoteBlock)
                // Deleted locally
                localBlock == null -> {
                    if (remoteBlock == baseBlock) {
                        // Remote did not edit it -> honor local deletion
                    } else {
                        // Local deleted, remote edited -> conflict
                        conflicts.add("block:$id")
                    }
                }
                // Unchanged locally, edited remotely -> take remote
                localBlock == baseBlock -> mergedBlocks.add(remoteBlock)
                // Unchanged remotely, edited locally -> take local
                remoteBlock == baseBlock -> mergedBlocks.add(localBlock)
                // Both edited the same block differently -> conflict
                else -> conflicts.add("block:$id")
            }
        }

        // Handle blocks present in local that were not in remote (either newly added locally or deleted remotely)
        for (localBlock in localBlocks) {
            val id = localBlock.id
            if (id in handledIds) continue
            handledIds.add(id)
            val baseBlock = baseById[id]

            when {
                // Brand new block added locally -> preserve!
                baseBlock == null -> mergedBlocks.add(localBlock)
                // Deleted remotely, unchanged locally -> honor remote deletion
                localBlock == baseBlock -> Unit
                // Deleted remotely, edited locally -> conflict
                else -> conflicts.add("block:$id")
            }
        }

        if (conflicts.isNotEmpty()) {
            return ThreeWayMergeResult.Conflict(conflicts)
        }

        return ThreeWayMergeResult.CleanMerge(
            NoteSnapshot(
                title = mergedTitle,
                contentJson = saveNoteContent(mergedBlocks, mergedSpans),
                backgroundColor = mergedBg,
                version = remote.version
            )
        )
    }

    private fun mergeBlocksLive(
        baseBlocks: List<NoteBlock>,
        localBlocks: List<NoteBlock>,
        remoteBlocks: List<NoteBlock>,
        remoteWinsTie: Boolean
    ): Pair<List<NoteBlock>, Boolean> {
        val baseById = baseBlocks.associateBy { it.id }
        val localById = localBlocks.associateBy { it.id }
        val remoteById = remoteBlocks.associateBy { it.id }

        val result = mutableListOf<NoteBlock>()
        val handledIds = mutableSetOf<String>()
        var hadConflict = false

        // Keep local ordering for existing + local blocks, merging remote updates in-place
        for (localBlock in localBlocks) {
            val id = localBlock.id
            handledIds.add(id)
            val baseBlock = baseById[id]
            val remoteBlock = remoteById[id]

            when {
                // Brand new local block not yet known to remote
                baseBlock == null && remoteBlock == null -> result.add(localBlock)
                // Deleted remotely
                remoteBlock == null -> {
                    if (localBlock == baseBlock) {
                        // Unchanged locally -> honor remote delete
                    } else if (!remoteWinsTie) {
                        result.add(localBlock)
                    } else {
                        hadConflict = true
                    }
                }
                // Identical
                localBlock == remoteBlock -> result.add(localBlock)
                // Only remote changed
                localBlock == baseBlock -> result.add(remoteBlock)
                // Only local changed
                remoteBlock == baseBlock -> result.add(localBlock)
                // Both changed same block -> deterministic tie-breaker
                else -> {
                    if (remoteWinsTie) {
                        hadConflict = true
                        result.add(remoteBlock)
                    } else {
                        result.add(localBlock)
                    }
                }
            }
        }

        // Append brand-new blocks added by remote
        for (remoteBlock in remoteBlocks) {
            val id = remoteBlock.id
            if (id in handledIds) continue
            handledIds.add(id)
            val baseBlock = baseById[id]
            if (baseBlock == null) {
                result.add(remoteBlock)
            } else if (remoteBlock != baseBlock && remoteWinsTie) {
                hadConflict = true
                result.add(remoteBlock)
            }
        }

        return result to hadConflict
    }
}
