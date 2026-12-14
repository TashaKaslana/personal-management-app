package com.example.personal_management_app.note.realtime.events;

import java.time.OffsetDateTime;
import java.util.UUID;

public record NoteCommittedEvent(
        UUID noteId,
        long version,
        UUID updatedBy,
        OffsetDateTime updatedAt,
        String contentHash
) {
}
