package com.example.personal_management_app.note.crdt.dtos;

/**
 * Payload for {@code POST /notes/{id}/crdt/sync}.
 * Clients provide either {@code changesBase64} (Automerge encoded incremental changes or full doc)
 * or {@code syncMessageBase64} (Automerge SyncState wire message).
 */
public record NoteCrdtSyncRequest(
        String changesBase64,
        String syncMessageBase64
) {
}
