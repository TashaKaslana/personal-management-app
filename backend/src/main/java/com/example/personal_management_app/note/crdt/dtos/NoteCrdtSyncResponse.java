package com.example.personal_management_app.note.crdt.dtos;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Response returned by {@code POST /notes/{id}/crdt/sync}.
 */
public record NoteCrdtSyncResponse(
        UUID noteId,
        long version,
        String serverDeltaBase64,
        String syncMessageBase64,
        String title,
        String content,
        OffsetDateTime crdtUpdatedAt
) {
}
