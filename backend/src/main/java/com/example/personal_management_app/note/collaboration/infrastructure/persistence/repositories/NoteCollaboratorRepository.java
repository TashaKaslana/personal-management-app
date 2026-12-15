package com.example.personal_management_app.note.collaboration.infrastructure.persistence.repositories;

import com.example.personal_management_app.note.collaboration.enums.CollaboratorStatus;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.entities.NoteCollaborator;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.key.NoteCollaboratorId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NoteCollaboratorRepository extends JpaRepository<NoteCollaborator, NoteCollaboratorId> {
    List<NoteCollaborator> findByIdNoteId(UUID noteId);

    List<NoteCollaborator> findByIdNoteIdAndStatus(UUID noteId, CollaboratorStatus status);

    List<NoteCollaborator> findByIdNoteIdAndStatusIn(UUID noteId, Collection<CollaboratorStatus> statuses);

    List<NoteCollaborator> findByIdNoteIdInAndStatus(List<UUID> noteIds, CollaboratorStatus status);

    long countByIdNoteIdAndStatus(UUID noteId, CollaboratorStatus status);

    boolean existsByIdNoteIdAndIdUserIdAndStatus(UUID noteId, UUID userId, CollaboratorStatus status);

    Optional<NoteCollaborator> findByIdNoteIdAndIdUserIdAndStatus(UUID noteId, UUID userId, CollaboratorStatus status);
}
