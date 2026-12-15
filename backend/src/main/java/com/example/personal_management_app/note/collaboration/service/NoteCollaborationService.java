package com.example.personal_management_app.note.collaboration.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.collaboration.dtos.CollaboratorDto;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorStatus;
import com.example.personal_management_app.note.collaboration.infrastructure.mapstruct.NoteCollaboratorMapper;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.entities.NoteCollaborator;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.key.NoteCollaboratorId;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.repositories.NoteCollaboratorRepository;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.note.core.service.NoteTagService;
import com.example.personal_management_app.note.realtime.events.NoteAccessChangedEvent;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteCollaborationService {
    private static final List<CollaboratorStatus> OWNER_VISIBLE_STATUSES =
            List.of(CollaboratorStatus.PENDING, CollaboratorStatus.ACCEPTED);

    private final NoteCollaboratorRepository members;
    private final NoteCollaboratorMapper mapper;
    private final NoteService notes;
    private final NoteTagService noteTags;
    private final UserService users;
    private final CurrentUserProvider currentUserProvider;
    private final ApplicationEventPublisher eventPublisher;

    public List<CollaboratorDto> collaborators(UUID noteId) {
        notes.requireVisible(noteId);
        List<NoteCollaborator> list = notes.isOwner(noteId)
                ? members.findByIdNoteIdAndStatusIn(noteId, OWNER_VISIBLE_STATUSES)
                : members.findByIdNoteIdAndStatus(noteId, CollaboratorStatus.ACCEPTED);
        if (list.isEmpty()) {
            return List.of();
        }
        List<UUID> userIds = list.stream().map(m -> m.getId().userId()).toList();
        Map<UUID, UserDto> usersById = users.findByIds(userIds).stream()
                .collect(Collectors.toMap(UserDto::getId, Function.identity(), (a, b) -> a));

        return list.stream()
                .map(member -> toDto(member, usersById.get(member.getId().userId())))
                .toList();
    }

    @Transactional
    public CollaboratorDto setCollaborator(UUID noteId, UUID userId, CollaboratorRole role) {
        UUID owner = notes.lockOwnedNoteForSharing(noteId);
        if (owner.equals(userId)) {
            throw new NoteAccessDeniedException("The owner already has full access");
        }
        UserDto targetUser = users.findById(userId);
        NoteCollaboratorId id = new NoteCollaboratorId(noteId, userId);
        OffsetDateTime now = OffsetDateTime.now();

        NoteCollaborator existing = members.findById(id).orElse(null);
        if (existing == null) {
            NoteCollaborator created = mapper.toEntity(id, role, CollaboratorStatus.PENDING, owner, now, null);
            members.save(created);
            return toDto(created, targetUser);
        }

        if (existing.getStatus() == CollaboratorStatus.DECLINED) {
            existing.reinvite(role, owner, now);
            members.save(existing);
            return toDto(existing, targetUser);
        }

        if (existing.getStatus() == CollaboratorStatus.PENDING) {
            if (existing.getRole() != role) {
                existing.updateRole(role);
                members.save(existing);
            }
            return toDto(existing, targetUser);
        }

        // Already ACCEPTED: role update takes effect immediately
        if (existing.getRole() != role) {
            existing.updateRole(role);
            members.save(existing);
            long nextVersion = notes.advanceSharingVersion(noteId);
            eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, userId, role, nextVersion));
        }
        return toDto(existing, targetUser);
    }

    @Transactional
    public CollaboratorDto acceptInvitation(UUID noteId) {
        UUID actor = requireCurrentUserId();
        notes.lockActiveNoteForMembershipChange(noteId);

        NoteCollaborator member = members.findById(new NoteCollaboratorId(noteId, actor))
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));

        if (member.getStatus() == CollaboratorStatus.ACCEPTED) {
            return toDto(member, users.findById(actor));
        }
        if (member.getStatus() == CollaboratorStatus.DECLINED) {
            throw new NoteAccessDeniedException("Invitation has already been declined");
        }

        member.accept(OffsetDateTime.now());
        members.save(member);
        long nextVersion = notes.advanceMembershipVersion(noteId);
        eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, actor, member.getRole(), nextVersion));
        return toDto(member, users.findById(actor));
    }

    @Transactional
    public void declineInvitation(UUID noteId) {
        UUID actor = requireCurrentUserId();
        notes.lockActiveNoteForMembershipChange(noteId);

        NoteCollaborator member = members.findById(new NoteCollaboratorId(noteId, actor))
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));

        if (member.getStatus() == CollaboratorStatus.DECLINED) {
            return;
        }
        if (member.getStatus() == CollaboratorStatus.ACCEPTED) {
            throw new NoteAccessDeniedException("Already an accepted collaborator; leave the note instead");
        }

        member.decline(OffsetDateTime.now());
        members.save(member);
    }

    @Transactional
    public void leaveNote(UUID noteId) {
        UUID actor = requireCurrentUserId();
        notes.lockActiveNoteForMembershipChange(noteId);

        NoteCollaborator member = members.findByIdNoteIdAndIdUserIdAndStatus(noteId, actor, CollaboratorStatus.ACCEPTED)
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));

        members.delete(member);
        noteTags.removeUserTagsFromNote(noteId, actor);
        long nextVersion = notes.advanceMembershipVersion(noteId);
        eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, actor, null, nextVersion));
    }

    @Transactional
    public void removeCollaborator(UUID noteId, UUID userId) {
        notes.lockOwnedNoteForSharing(noteId);
        members.findById(new NoteCollaboratorId(noteId, userId)).ifPresent(member -> {
            boolean wasAccepted = member.getStatus() == CollaboratorStatus.ACCEPTED;
            members.delete(member);
            if (wasAccepted) {
                noteTags.removeUserTagsFromNote(noteId, userId);
                long nextVersion = notes.advanceSharingVersion(noteId);
                eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, userId, null, nextVersion));
            }
        });
    }

    private UUID requireCurrentUserId() {
        return currentUserProvider.getCurrentUserId()
                .filter(id -> !new UUID(0, 0).equals(id))
                .orElseThrow(() -> new NoteAccessDeniedException("Sign in to manage note invitations"));
    }

    private CollaboratorDto toDto(NoteCollaborator member, UserDto user) {
        return new CollaboratorDto(
                member.getId().userId(),
                user != null ? user.getUsername() : null,
                user != null ? user.getName() : null,
                user != null ? user.getEmail() : null,
                member.getRole(),
                member.getStatus(),
                member.getInvitedAt()
        );
    }
}
