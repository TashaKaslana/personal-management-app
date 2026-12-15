package com.example.personal_management_app.note.collaboration.dtos;

import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CollaboratorDto(
        UUID userId,
        String username,
        String name,
        String email,
        CollaboratorRole role,
        CollaboratorStatus status,
        OffsetDateTime invitedAt
) {
}
