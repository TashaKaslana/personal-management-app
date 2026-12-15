package com.example.personal_management_app.notification.service;

import com.example.personal_management_app.TestcontainersConfiguration;
import com.example.personal_management_app.feedback.core.dtos.CreateFeedbackRequest;
import com.example.personal_management_app.feedback.core.dtos.FeedbackDto;
import com.example.personal_management_app.feedback.core.dtos.UpdateFeedbackStatusRequest;
import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import com.example.personal_management_app.feedback.core.service.FeedbackService;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.service.NoteCollaborationService;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.notification.dtos.NotificationDto;
import com.example.personal_management_app.notification.dtos.RegisterDeviceTokenRequest;
import com.example.personal_management_app.notification.enums.DevicePlatform;
import com.example.personal_management_app.notification.enums.NotificationActionStatus;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NotificationIntegrationIT {

    @Autowired NotificationService notificationService;
    @Autowired DeviceTokenService deviceTokenService;
    @Autowired NoteService noteService;
    @Autowired NoteCollaborationService collaborationService;
    @Autowired FeedbackService feedbackService;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void collaborationAndFeedbackNotifications_andDeviceTokenReassignmentOnLogout() {
        UUID owner = UUID.randomUUID();
        UUID invitee = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, created_at, updated_at, name, username, email, password_hash)
                values (?, now(), now(), 'Owner User', ?, ?, 'unused'),
                       (?, now(), now(), 'Invitee User', ?, ?, 'unused'),
                       (?, now(), now(), 'Admin User', ?, ?, 'unused')
                """,
                owner, owner.toString(), owner + "@example.org",
                invitee, invitee.toString(), invitee + "@example.org",
                admin, admin.toString(), admin + "@example.org");

        // 1. Device token registration, cross-user reassignment, and logout removal
        String sharedDeviceToken = "fcm-token-" + UUID.randomUUID();
        signIn(owner);
        deviceTokenService.registerToken(new RegisterDeviceTokenRequest(
                sharedDeviceToken, "dev-1", DevicePlatform.ANDROID, "Pixel 8"));
        assertThat(deviceTokenService.findActiveTokens(owner)).containsExactly(sharedDeviceToken);

        // User switches account on same device -> token atomically reassigned
        signIn(invitee);
        deviceTokenService.registerToken(new RegisterDeviceTokenRequest(
                sharedDeviceToken, "dev-1", DevicePlatform.ANDROID, "Pixel 8"));
        assertThat(deviceTokenService.findActiveTokens(owner)).isEmpty();
        assertThat(deviceTokenService.findActiveTokens(invitee)).containsExactly(sharedDeviceToken);

        // Logout removes token so device stops receiving pushes
        deviceTokenService.unregisterToken(sharedDeviceToken);
        assertThat(deviceTokenService.findActiveTokens(invitee)).isEmpty();

        // 2. Collaboration invite -> pending notification -> accept updates actionStatus & notifies owner
        signIn(owner);
        CreateNoteRequest createNote = new CreateNoteRequest();
        createNote.setTitle("Q4 Planning");
        createNote.setContent("{}");
        UUID noteId = noteService.createNote(createNote).getId();

        collaborationService.setCollaborator(noteId, invitee, CollaboratorRole.EDITOR);

        signIn(invitee);
        assertThat(notificationService.getUnreadCount().unreadCount()).isEqualTo(1L);
        Page<NotificationDto> inviteeInbox = notificationService.getMyNotifications(
                false, NotificationCategory.COLLABORATION, PageRequest.of(0, 10));
        assertThat(inviteeInbox.getContent())
                .singleElement()
                .satisfies(n -> {
                    assertThat(n.type()).isEqualTo(NotificationType.COLLAB_INVITE_RECEIVED);
                    assertThat(n.actionStatus()).isEqualTo(NotificationActionStatus.PENDING);
                    assertThat(n.read()).isFalse();
                    assertThat(n.referenceId()).isEqualTo(noteId);
                });

        collaborationService.acceptInvitation(noteId);

        assertThat(notificationService.getUnreadCount().unreadCount()).isZero();
        NotificationDto afterAccept = notificationService.getMyNotifications(
                false, NotificationCategory.COLLABORATION, PageRequest.of(0, 10)).getContent().getFirst();
        assertThat(afterAccept.actionStatus()).isEqualTo(NotificationActionStatus.ACCEPTED);
        assertThat(afterAccept.read()).isTrue();

        signIn(owner);
        Page<NotificationDto> ownerInbox = notificationService.getMyNotifications(
                true, NotificationCategory.COLLABORATION, PageRequest.of(0, 10));
        assertThat(ownerInbox.getContent())
                .singleElement()
                .satisfies(n -> assertThat(n.type()).isEqualTo(NotificationType.COLLAB_INVITE_ACCEPTED));

        // 3. Feedback status update notifies submitting user
        signIn(invitee);
        FeedbackDto feedback = feedbackService.createFeedback(new CreateFeedbackRequest(
                null, FeedbackType.BUG_REPORT, "Sync lag on slow network", "Pixel 8"));

        signIn(admin, "ROLE_ADMIN");
        feedbackService.updateFeedbackStatus(
                feedback.id(),
                new UpdateFeedbackStatusRequest(FeedbackStatus.RESOLVED, "Fixed in v1.2"));

        signIn(invitee);
        Page<NotificationDto> feedbackNotifs = notificationService.getMyNotifications(
                true, NotificationCategory.FEEDBACK, PageRequest.of(0, 10));
        assertThat(feedbackNotifs.getContent())
                .singleElement()
                .satisfies(n -> {
                    assertThat(n.type()).isEqualTo(NotificationType.FEEDBACK_STATUS_UPDATED);
                    assertThat(n.referenceId()).isEqualTo(feedback.id());
                    assertThat(n.body()).contains("Fixed in v1.2");
                });

        notificationService.markAllAsRead();
        assertThat(notificationService.getUnreadCount().unreadCount()).isZero();
    }

    private void signIn(UUID user, String... roles) {
        List<SimpleGrantedAuthority> authorities = List.of(roles).stream()
                .map(SimpleGrantedAuthority::new)
                .toList();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, authorities));
    }
}
