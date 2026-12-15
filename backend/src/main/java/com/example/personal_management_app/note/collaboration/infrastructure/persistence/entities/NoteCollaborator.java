package com.example.personal_management_app.note.collaboration.infrastructure.persistence.entities;

import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorStatus;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.key.NoteCollaboratorId;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "note_collaborators")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class NoteCollaborator {
    @EmbeddedId
    private NoteCollaboratorId id;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    private CollaboratorRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private CollaboratorStatus status;

    @Column(name = "invited_by")
    private UUID invitedBy;

    @Column(name = "invited_at", nullable = false)
    private OffsetDateTime invitedAt;

    @Column(name = "responded_at")
    private OffsetDateTime respondedAt;

    public void updateRole(CollaboratorRole newRole) {
        this.role = newRole;
    }

    public void accept(OffsetDateTime now) {
        this.status = CollaboratorStatus.ACCEPTED;
        this.respondedAt = now;
    }

    public void decline(OffsetDateTime now) {
        this.status = CollaboratorStatus.DECLINED;
        this.respondedAt = now;
    }

    public void reinvite(CollaboratorRole newRole, UUID inviterId, OffsetDateTime now) {
        this.role = newRole;
        this.status = CollaboratorStatus.PENDING;
        this.invitedBy = inviterId;
        this.invitedAt = now;
        this.respondedAt = null;
    }
}
