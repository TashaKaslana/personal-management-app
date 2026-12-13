package com.example.personal_management_app.note.realtime.events;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Domain event published after a CRDT sync commits on the server.
 * Handled after transaction commit by {@code NoteRealtimePublisher} to broadcast
 * {@code crdt.checkpoint} on {@code note:{noteId}}.
 */
public record NoteCrdtCheckpointEvent(
        UUID noteId,
        long version,
        UUID updatedBy,
        OffsetDateTime updatedAt,
        byte[] appliedDelta
) {
}
