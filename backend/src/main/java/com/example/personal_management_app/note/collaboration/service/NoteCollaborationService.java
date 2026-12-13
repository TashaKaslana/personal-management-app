package com.example.personal_management_app.note.collaboration.service;

import com.example.personal_management_app.note.collaboration.dtos.CollaboratorDto;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.infrastructure.mapstruct.NoteCollaboratorMapper;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.entities.NoteCollaborator;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.key.NoteCollaboratorId;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.repositories.NoteCollaboratorRepository;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.note.core.service.NoteTagService;
import com.example.personal_management_app.note.realtime.events.NoteAccessChangedEvent;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteCollaborationService {
    private final NoteCollaboratorRepository members;
    private final NoteCollaboratorMapper mapper;
    private final NoteService notes;
    private final NoteTagService noteTags;
    private final UserService users;
    private final ApplicationEventPublisher eventPublisher;

    public List<CollaboratorDto> collaborators(UUID noteId) {
        notes.requireVisible(noteId);
        List<NoteCollaborator> list = members.findByIdNoteId(noteId);
        if (list.isEmpty()) {
            return List.of();
        }
        List<UUID> userIds = list.stream().map(m -> m.getId().userId()).toList();
        Map<UUID, UserDto> usersById = users.findByIds(userIds).stream()
                .collect(Collectors.toMap(UserDto::getId, Function.identity(), (a, b) -> a));

        return list.stream()
                .map(member -> {
                    UUID uid = member.getId().userId();
                    UserDto user = usersById.get(uid);
                    return new CollaboratorDto(
                            uid,
                            user != null ? user.getUsername() : null,
                            user != null ? user.getName() : null,
                            user != null ? user.getEmail() : null,
                            member.getRole()
                    );
                })
                .toList();
    }

    @Transactional
    public void setCollaborator(UUID noteId, UUID userId, CollaboratorRole role) {
        UUID owner = notes.lockOwnedNoteForSharing(noteId);
        if (owner.equals(userId)) {
            throw new NoteAccessDeniedException("The owner already has full access");
        }
        users.findById(userId);
        NoteCollaboratorId id = new NoteCollaboratorId(noteId, userId);
        if (members.findById(id).map(NoteCollaborator::getRole).orElse(null) != role) {
            members.save(mapper.toEntity(id, role));
            long nextVersion = notes.advanceSharingVersion(noteId);
            eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, userId, role, nextVersion));
        }
    }

    @Transactional
    public void removeCollaborator(UUID noteId, UUID userId) {
        notes.lockOwnedNoteForSharing(noteId);
        members.findById(new NoteCollaboratorId(noteId, userId)).ifPresent(member -> {
            members.delete(member);
            noteTags.removeUserTagsFromNote(noteId, userId);
            long nextVersion = notes.advanceSharingVersion(noteId);
            eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, userId, null, nextVersion));
        });
    }
}
