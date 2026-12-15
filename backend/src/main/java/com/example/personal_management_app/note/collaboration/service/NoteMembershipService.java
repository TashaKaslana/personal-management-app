package com.example.personal_management_app.note.collaboration.service;

import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorStatus;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.entities.NoteCollaborator;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.repositories.NoteCollaboratorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteMembershipService {
    private final NoteCollaboratorRepository members;

    public boolean contains(UUID noteId, UUID userId) {
        return members.existsByIdNoteIdAndIdUserIdAndStatus(noteId, userId, CollaboratorStatus.ACCEPTED);
    }

    public boolean hasRole(UUID noteId, UUID userId, CollaboratorRole role) {
        return members.findByIdNoteIdAndIdUserIdAndStatus(noteId, userId, CollaboratorStatus.ACCEPTED)
                .filter(member -> member.getRole() == role)
                .isPresent();
    }

    public Optional<CollaboratorRole> findRole(UUID noteId, UUID userId) {
        return members.findByIdNoteIdAndIdUserIdAndStatus(noteId, userId, CollaboratorStatus.ACCEPTED)
                .map(NoteCollaborator::getRole);
    }

    public long countByNoteId(UUID noteId) {
        return members.countByIdNoteIdAndStatus(noteId, CollaboratorStatus.ACCEPTED);
    }

    public List<NoteCollaborator> findByNoteIds(List<UUID> noteIds) {
        if (noteIds == null || noteIds.isEmpty()) {
            return List.of();
        }
        return members.findByIdNoteIdInAndStatus(noteIds, CollaboratorStatus.ACCEPTED);
    }
}
