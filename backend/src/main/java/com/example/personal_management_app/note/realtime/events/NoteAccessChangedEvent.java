package com.example.personal_management_app.note.realtime.events;

import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;

import java.util.UUID;

public record NoteAccessChangedEvent(
        UUID noteId,
        UUID targetUserId,
        CollaboratorRole newRole,
        long version
) {
}
