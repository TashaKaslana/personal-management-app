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
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.enums.NotificationType;
import com.example.personal_management_app.notification.service.NotificationService;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoteCollaborationServiceTest {

    @Mock
    private NoteCollaboratorRepository members;
    @Mock
    private NoteCollaboratorMapper mapper;
    @Mock
    private NoteService notes;
    @Mock
    private NoteTagService noteTags;
    @Mock
    private UserService users;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private NotificationService notificationService;

    private NoteCollaborationService service;

    @BeforeEach
    void setUp() {
        service = new NoteCollaborationService(
                members, mapper, notes, noteTags, users, currentUserProvider, eventPublisher, notificationService
        );
    }

    @Test
    void setCollaborator_newInviteCreatesPendingWithoutVersionBumpOrAblyEvent() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID inviteeId = UUID.randomUUID();
        UserDto invitee = userDto(inviteeId, "invitee");

        when(notes.lockOwnedNoteForSharing(noteId)).thenReturn(ownerId);
        when(users.findById(inviteeId)).thenReturn(invitee);
        when(members.findById(new NoteCollaboratorId(noteId, inviteeId))).thenReturn(Optional.empty());
        when(mapper.toEntity(eq(new NoteCollaboratorId(noteId, inviteeId)), eq(CollaboratorRole.EDITOR),
                eq(CollaboratorStatus.PENDING), eq(ownerId), any(OffsetDateTime.class), eq(null)))
                .thenAnswer(inv -> new NoteCollaborator(
                        inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                        inv.getArgument(3), inv.getArgument(4), inv.getArgument(5)
                ));

        CollaboratorDto result = service.setCollaborator(noteId, inviteeId, CollaboratorRole.EDITOR);

        assertThat(result.status()).isEqualTo(CollaboratorStatus.PENDING);
        assertThat(result.role()).isEqualTo(CollaboratorRole.EDITOR);
        verify(members).save(any(NoteCollaborator.class));
        verify(notes, never()).advanceSharingVersion(any());
        verify(eventPublisher, never()).publishEvent(any());
        ArgumentCaptor<CreateNotificationCommand> notifCaptor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationService).createNotification(notifCaptor.capture());
        assertThat(notifCaptor.getValue().type()).isEqualTo(NotificationType.COLLAB_INVITE_RECEIVED);
        assertThat(notifCaptor.getValue().actionStatus()).isEqualTo(NotificationActionStatus.PENDING);
        assertThat(notifCaptor.getValue().recipientId()).isEqualTo(inviteeId);
    }

    @Test
    void setCollaborator_acceptedMemberRoleChangeBumpsVersionAndPublishesEvent() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        NoteCollaborator existing = new NoteCollaborator(
                new NoteCollaboratorId(noteId, memberId),
                CollaboratorRole.VIEWER,
                CollaboratorStatus.ACCEPTED,
                ownerId,
                OffsetDateTime.now().minusDays(1),
                OffsetDateTime.now().minusHours(12)
        );

        when(notes.lockOwnedNoteForSharing(noteId)).thenReturn(ownerId);
        when(users.findById(memberId)).thenReturn(userDto(memberId, "member"));
        when(members.findById(existing.getId())).thenReturn(Optional.of(existing));
        when(notes.advanceSharingVersion(noteId)).thenReturn(4L);

        CollaboratorDto result = service.setCollaborator(noteId, memberId, CollaboratorRole.EDITOR);

        assertThat(result.role()).isEqualTo(CollaboratorRole.EDITOR);
        assertThat(result.status()).isEqualTo(CollaboratorStatus.ACCEPTED);
        ArgumentCaptor<NoteAccessChangedEvent> captor = ArgumentCaptor.forClass(NoteAccessChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().newRole()).isEqualTo(CollaboratorRole.EDITOR);
        assertThat(captor.getValue().version()).isEqualTo(4L);
    }

    @Test
    void acceptInvitation_transitionsPendingToAcceptedAndPublishesAccessEvent() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID inviteeId = UUID.randomUUID();
        NoteCollaborator pending = new NoteCollaborator(
                new NoteCollaboratorId(noteId, inviteeId),
                CollaboratorRole.EDITOR,
                CollaboratorStatus.PENDING,
                ownerId,
                OffsetDateTime.now().minusMinutes(5),
                null
        );

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(inviteeId));
        when(notes.lockActiveNoteForMembershipChange(noteId)).thenReturn(ownerId);
        when(members.findById(pending.getId())).thenReturn(Optional.of(pending));
        when(notes.advanceMembershipVersion(noteId)).thenReturn(2L);
        when(users.findById(inviteeId)).thenReturn(userDto(inviteeId, "invitee"));

        CollaboratorDto result = service.acceptInvitation(noteId);

        assertThat(result.status()).isEqualTo(CollaboratorStatus.ACCEPTED);
        assertThat(pending.getRespondedAt()).isNotNull();
        verify(members).save(pending);
        verify(eventPublisher).publishEvent(new NoteAccessChangedEvent(noteId, inviteeId, CollaboratorRole.EDITOR, 2L));
    }

    @Test
    void acceptInvitation_isIdempotentWhenAlreadyAccepted() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID inviteeId = UUID.randomUUID();
        NoteCollaborator accepted = new NoteCollaborator(
                new NoteCollaboratorId(noteId, inviteeId),
                CollaboratorRole.VIEWER,
                CollaboratorStatus.ACCEPTED,
                ownerId,
                OffsetDateTime.now().minusDays(1),
                OffsetDateTime.now().minusHours(1)
        );

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(inviteeId));
        when(notes.lockActiveNoteForMembershipChange(noteId)).thenReturn(ownerId);
        when(members.findById(accepted.getId())).thenReturn(Optional.of(accepted));
        when(users.findById(inviteeId)).thenReturn(userDto(inviteeId, "invitee"));

        CollaboratorDto result = service.acceptInvitation(noteId);

        assertThat(result.status()).isEqualTo(CollaboratorStatus.ACCEPTED);
        verify(members, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void declineInvitation_rejectsAcceptedCollaborator() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        NoteCollaborator accepted = new NoteCollaborator(
                new NoteCollaboratorId(noteId, memberId),
                CollaboratorRole.EDITOR,
                CollaboratorStatus.ACCEPTED,
                ownerId,
                OffsetDateTime.now().minusDays(1),
                OffsetDateTime.now().minusHours(1)
        );

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(memberId));
        when(notes.lockActiveNoteForMembershipChange(noteId)).thenReturn(ownerId);
        when(members.findById(accepted.getId())).thenReturn(Optional.of(accepted));

        assertThatThrownBy(() -> service.declineInvitation(noteId))
                .isInstanceOf(NoteAccessDeniedException.class);
    }

    @Test
    void removeCollaborator_cancellingPendingDoesNotBumpVersionOrRemoveTags() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID inviteeId = UUID.randomUUID();
        NoteCollaborator pending = new NoteCollaborator(
                new NoteCollaboratorId(noteId, inviteeId),
                CollaboratorRole.VIEWER,
                CollaboratorStatus.PENDING,
                ownerId,
                OffsetDateTime.now(),
                null
        );

        when(notes.lockOwnedNoteForSharing(noteId)).thenReturn(ownerId);
        when(members.findById(pending.getId())).thenReturn(Optional.of(pending));

        service.removeCollaborator(noteId, inviteeId);

        verify(members).delete(pending);
        verify(noteTags, never()).removeUserTagsFromNote(any(), any());
        verify(notes, never()).advanceSharingVersion(any());
        verify(eventPublisher, never()).publishEvent(any());
        verify(notificationService).updatePendingActionByReference(
                inviteeId, NotificationReferenceType.NOTE, noteId, NotificationActionStatus.EXPIRED, false);
    }

    @Test
    void leaveNote_removesAcceptedMemberAndCleansUpPersonalTags() {
        UUID noteId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        NoteCollaborator accepted = new NoteCollaborator(
                new NoteCollaboratorId(noteId, memberId),
                CollaboratorRole.EDITOR,
                CollaboratorStatus.ACCEPTED,
                ownerId,
                OffsetDateTime.now().minusDays(1),
                OffsetDateTime.now().minusHours(2)
        );

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(memberId));
        when(notes.lockActiveNoteForMembershipChange(noteId)).thenReturn(ownerId);
        when(members.findByIdNoteIdAndIdUserIdAndStatus(noteId, memberId, CollaboratorStatus.ACCEPTED))
                .thenReturn(Optional.of(accepted));
        when(notes.advanceMembershipVersion(noteId)).thenReturn(5L);

        service.leaveNote(noteId);

        verify(members).delete(accepted);
        verify(noteTags).removeUserTagsFromNote(noteId, memberId);
        verify(eventPublisher).publishEvent(new NoteAccessChangedEvent(noteId, memberId, null, 5L));
    }

    @Test
    void leaveNote_throwsNotFoundWhenNotAcceptedMember() {
        UUID noteId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(memberId));
        when(notes.lockActiveNoteForMembershipChange(noteId)).thenReturn(UUID.randomUUID());
        when(members.findByIdNoteIdAndIdUserIdAndStatus(noteId, memberId, CollaboratorStatus.ACCEPTED))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.leaveNote(noteId))
                .isInstanceOf(NoteNotFoundException.class);
    }

    private static UserDto userDto(UUID id, String username) {
        UserDto dto = new UserDto();
        dto.setId(id);
        dto.setUsername(username);
        dto.setName(username);
        dto.setEmail(username + "@example.org");
        return dto;
    }
}
