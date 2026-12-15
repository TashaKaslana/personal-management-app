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
import com.example.personal_management_app.notification.dtos.CreateNotificationCommand;
import com.example.personal_management_app.notification.enums.NotificationActionStatus;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.enums.NotificationType;
import com.example.personal_management_app.notification.service.NotificationService;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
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
    private final NotificationService notificationService;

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
            sendInviteNotification(noteId, owner, userId, role);
            return toDto(created, targetUser);
        }

        if (existing.getStatus() == CollaboratorStatus.DECLINED) {
            existing.reinvite(role, owner, now);
            members.save(existing);
            sendInviteNotification(noteId, owner, userId, role);
            return toDto(existing, targetUser);
        }

        if (existing.getStatus() == CollaboratorStatus.PENDING) {
            if (existing.getRole() != role) {
                existing.updateRole(role);
                members.save(existing);
                String noteTitle = notes.getNoteTitle(noteId);
                String inviterName = resolveDisplayName(owner);
                notificationService.updatePendingPayloadByReference(
                        userId,
                        NotificationReferenceType.NOTE,
                        noteId,
                        inviterName + " đã mời bạn cộng tác ghi chú \"" + noteTitle + "\" với quyền " + roleLabel(role),
                        Map.of("role", role.name())
                );
            }
            return toDto(existing, targetUser);
        }

        // Already ACCEPTED: role update takes effect immediately
        if (existing.getRole() != role) {
            existing.updateRole(role);
            members.save(existing);
            long nextVersion = notes.advanceSharingVersion(noteId);
            eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, userId, role, nextVersion));
            sendRoleChangedNotification(noteId, owner, userId, role);
        }
        return toDto(existing, targetUser);
    }

    @Transactional
    public CollaboratorDto acceptInvitation(UUID noteId) {
        UUID actor = requireCurrentUserId();
        UUID ownerId = notes.lockActiveNoteForMembershipChange(noteId);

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

        notificationService.updatePendingActionByReference(
                actor, NotificationReferenceType.NOTE, noteId, NotificationActionStatus.ACCEPTED, true);
        if (ownerId != null && !ownerId.equals(actor)) {
            String actorName = resolveDisplayName(actor);
            String noteTitle = notes.getNoteTitle(noteId);
            notificationService.createNotification(new CreateNotificationCommand(
                    ownerId,
                    actor,
                    NotificationType.COLLAB_INVITE_ACCEPTED,
                    NotificationCategory.COLLABORATION,
                    "Lời mời đã được chấp nhận",
                    actorName + " đã tham gia cộng tác ghi chú \"" + noteTitle + "\"",
                    NotificationReferenceType.NOTE,
                    noteId,
                    notePayload(noteId, noteTitle, member.getRole(), actor, actorName),
                    null
            ));
        }

        return toDto(member, users.findById(actor));
    }

    @Transactional
    public void declineInvitation(UUID noteId) {
        UUID actor = requireCurrentUserId();
        UUID ownerId = notes.lockActiveNoteForMembershipChange(noteId);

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

        notificationService.updatePendingActionByReference(
                actor, NotificationReferenceType.NOTE, noteId, NotificationActionStatus.DECLINED, true);
        if (ownerId != null && !ownerId.equals(actor)) {
            String actorName = resolveDisplayName(actor);
            String noteTitle = notes.getNoteTitle(noteId);
            notificationService.createNotification(new CreateNotificationCommand(
                    ownerId,
                    actor,
                    NotificationType.COLLAB_INVITE_DECLINED,
                    NotificationCategory.COLLABORATION,
                    "Lời mời đã bị từ chối",
                    actorName + " đã từ chối lời mời cộng tác ghi chú \"" + noteTitle + "\"",
                    NotificationReferenceType.NOTE,
                    noteId,
                    notePayload(noteId, noteTitle, member.getRole(), actor, actorName),
                    null
            ));
        }
    }

    @Transactional
    public void leaveNote(UUID noteId) {
        UUID actor = requireCurrentUserId();
        UUID ownerId = notes.lockActiveNoteForMembershipChange(noteId);

        NoteCollaborator member = members.findByIdNoteIdAndIdUserIdAndStatus(noteId, actor, CollaboratorStatus.ACCEPTED)
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));

        members.delete(member);
        noteTags.removeUserTagsFromNote(noteId, actor);
        long nextVersion = notes.advanceMembershipVersion(noteId);
        eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, actor, null, nextVersion));

        if (ownerId != null && !ownerId.equals(actor)) {
            String actorName = resolveDisplayName(actor);
            String noteTitle = notes.getNoteTitle(noteId);
            notificationService.createNotification(new CreateNotificationCommand(
                    ownerId,
                    actor,
                    NotificationType.COLLAB_LEFT,
                    NotificationCategory.COLLABORATION,
                    "Thành viên đã rời ghi chú",
                    actorName + " đã rời khỏi ghi chú \"" + noteTitle + "\"",
                    NotificationReferenceType.NOTE,
                    noteId,
                    notePayload(noteId, noteTitle, null, actor, actorName),
                    null
            ));
        }
    }

    @Transactional
    public void removeCollaborator(UUID noteId, UUID userId) {
        UUID owner = notes.lockOwnedNoteForSharing(noteId);
        members.findById(new NoteCollaboratorId(noteId, userId)).ifPresent(member -> {
            CollaboratorStatus previousStatus = member.getStatus();
            members.delete(member);
            if (previousStatus == CollaboratorStatus.PENDING) {
                notificationService.updatePendingActionByReference(
                        userId, NotificationReferenceType.NOTE, noteId, NotificationActionStatus.EXPIRED, false);
            } else if (previousStatus == CollaboratorStatus.ACCEPTED) {
                noteTags.removeUserTagsFromNote(noteId, userId);
                long nextVersion = notes.advanceSharingVersion(noteId);
                eventPublisher.publishEvent(new NoteAccessChangedEvent(noteId, userId, null, nextVersion));

                String ownerName = resolveDisplayName(owner);
                String noteTitle = notes.getNoteTitle(noteId);
                notificationService.createNotification(new CreateNotificationCommand(
                        userId,
                        owner,
                        NotificationType.COLLAB_REMOVED,
                        NotificationCategory.COLLABORATION,
                        "Quyền truy cập đã bị thu hồi",
                        ownerName + " đã xóa bạn khỏi ghi chú \"" + noteTitle + "\"",
                        NotificationReferenceType.NOTE,
                        noteId,
                        notePayload(noteId, noteTitle, null, owner, ownerName),
                        null
                ));
            }
        });
    }

    private void sendInviteNotification(UUID noteId, UUID ownerId, UUID inviteeId, CollaboratorRole role) {
        String inviterName = resolveDisplayName(ownerId);
        String noteTitle = notes.getNoteTitle(noteId);
        notificationService.createNotification(new CreateNotificationCommand(
                inviteeId,
                ownerId,
                NotificationType.COLLAB_INVITE_RECEIVED,
                NotificationCategory.COLLABORATION,
                "Lời mời cộng tác",
                inviterName + " đã mời bạn cộng tác ghi chú \"" + noteTitle + "\" với quyền " + roleLabel(role),
                NotificationReferenceType.NOTE,
                noteId,
                notePayload(noteId, noteTitle, role, ownerId, inviterName),
                NotificationActionStatus.PENDING
        ));
    }

    private void sendRoleChangedNotification(UUID noteId, UUID ownerId, UUID targetUserId, CollaboratorRole newRole) {
        String ownerName = resolveDisplayName(ownerId);
        String noteTitle = notes.getNoteTitle(noteId);
        notificationService.createNotification(new CreateNotificationCommand(
                targetUserId,
                ownerId,
                NotificationType.COLLAB_ROLE_CHANGED,
                NotificationCategory.COLLABORATION,
                "Quyền cộng tác đã thay đổi",
                ownerName + " đã đổi quyền của bạn trên ghi chú \"" + noteTitle + "\" thành " + roleLabel(newRole),
                NotificationReferenceType.NOTE,
                noteId,
                notePayload(noteId, noteTitle, newRole, ownerId, ownerName),
                null
        ));
    }

    private Map<String, Object> notePayload(
            UUID noteId,
            String noteTitle,
            CollaboratorRole role,
            UUID actorId,
            String actorName) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("noteId", noteId.toString());
        payload.put("noteTitle", noteTitle);
        if (role != null) {
            payload.put("role", role.name());
        }
        if (actorId != null) {
            payload.put("actorId", actorId.toString());
        }
        if (actorName != null) {
            payload.put("actorName", actorName);
        }
        return payload;
    }

    private String resolveDisplayName(UUID userId) {
        if (userId == null) {
            return "Người dùng";
        }
        try {
            UserDto user = users.findById(userId);
            if (user != null) {
                if (user.getName() != null && !user.getName().isBlank()) {
                    return user.getName();
                }
                if (user.getUsername() != null && !user.getUsername().isBlank()) {
                    return user.getUsername();
                }
            }
        } catch (RuntimeException ignored) {
            // Fallback to generic display name if user lookup fails
        }
        return "Người dùng";
    }

    private static String roleLabel(CollaboratorRole role) {
        return role == CollaboratorRole.EDITOR ? "Chỉnh sửa" : "Chỉ xem";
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
