package com.example.personal_management_app.notification.service;

import com.example.personal_management_app.notification.enums.NotificationActionStatus;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationPushStatus;
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.enums.NotificationType;
import com.example.personal_management_app.notification.gateway.FcmBatchResult;
import com.example.personal_management_app.notification.gateway.FcmGateway;
import com.example.personal_management_app.notification.infrastructure.persistence.entities.Notification;
import com.example.personal_management_app.notification.infrastructure.persistence.repositories.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationPushDispatcherTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private NotificationService notificationService;
    @Mock
    private DeviceTokenService deviceTokenService;
    @Mock
    private FcmGateway fcmGateway;

    private NotificationPushDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new NotificationPushDispatcher(
                notificationRepository, notificationService, deviceTokenService, fcmGateway);
    }

    @Test
    void dispatchNotification_sendsHighPriorityWithRecipientIdAndDeactivatesInvalidTokens() {
        UUID notifId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        Notification notification = Notification.builder()
                .id(notifId)
                .recipientId(recipientId)
                .type(NotificationType.COLLAB_INVITE_RECEIVED)
                .category(NotificationCategory.COLLABORATION)
                .title("Lời mời cộng tác")
                .body("Owner invited you")
                .referenceType(NotificationReferenceType.NOTE)
                .referenceId(noteId)
                .actionStatus(NotificationActionStatus.PENDING)
                .createdAt(OffsetDateTime.now())
                .build();

        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(notification));
        when(fcmGateway.isEnabled()).thenReturn(true);
        when(deviceTokenService.findActiveTokens(recipientId)).thenReturn(List.of("token-valid", "token-stale"));
        when(fcmGateway.sendMulticast(eq(List.of("token-valid", "token-stale")), any(), eq(true)))
                .thenReturn(new FcmBatchResult(1, 1, List.of("token-stale")));

        dispatcher.dispatchNotification(notifId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(fcmGateway).sendMulticast(eq(List.of("token-valid", "token-stale")), dataCaptor.capture(), eq(true));
        assertThat(dataCaptor.getValue())
                .containsEntry("notificationId", notifId.toString())
                .containsEntry("recipientId", recipientId.toString())
                .containsEntry("type", "COLLAB_INVITE_RECEIVED")
                .containsEntry("referenceId", noteId.toString())
                .containsEntry("actionStatus", "PENDING");

        verify(deviceTokenService).deactivateTokens(List.of("token-stale"));
        verify(notificationService).recordPushResult(eq(notifId), eq(NotificationPushStatus.PARTIAL), any(OffsetDateTime.class));
    }

    @Test
    void dispatchNotification_marksSkippedWhenNoActiveTokens() {
        UUID notifId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        Notification notification = Notification.builder()
                .id(notifId)
                .recipientId(recipientId)
                .type(NotificationType.FEEDBACK_STATUS_UPDATED)
                .category(NotificationCategory.FEEDBACK)
                .title("Cập nhật phản hồi")
                .body("Resolved")
                .build();

        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(notification));
        when(fcmGateway.isEnabled()).thenReturn(true);
        when(deviceTokenService.findActiveTokens(recipientId)).thenReturn(List.of());

        dispatcher.dispatchNotification(notifId);

        verify(fcmGateway, never()).sendMulticast(any(), any(), eq(false));
        verify(notificationService).recordPushResult(notifId, NotificationPushStatus.SKIPPED, null);
    }
}
