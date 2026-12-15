package com.example.personal_management_app.notification.service;

import com.example.personal_management_app.notification.enums.NotificationPushStatus;
import com.example.personal_management_app.notification.enums.NotificationType;
import com.example.personal_management_app.notification.events.NotificationCreatedEvent;
import com.example.personal_management_app.notification.gateway.FcmBatchResult;
import com.example.personal_management_app.notification.gateway.FcmGateway;
import com.example.personal_management_app.notification.infrastructure.persistence.entities.Notification;
import com.example.personal_management_app.notification.infrastructure.persistence.repositories.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationPushDispatcher {

    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final DeviceTokenService deviceTokenService;
    private final FcmGateway fcmGateway;

    @Async("notificationTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationCreated(NotificationCreatedEvent event) {
        dispatchNotification(event.notificationId());
    }

    public void dispatchNotification(UUID notificationId) {
        Notification notification = notificationRepository.findById(notificationId).orElse(null);
        if (notification == null) {
            return;
        }

        if (!fcmGateway.isEnabled()) {
            notificationService.recordPushResult(notificationId, NotificationPushStatus.SKIPPED, null);
            return;
        }

        List<String> tokens = deviceTokenService.findActiveTokens(notification.getRecipientId());
        if (tokens.isEmpty()) {
            notificationService.recordPushResult(notificationId, NotificationPushStatus.SKIPPED, null);
            return;
        }

        Map<String, String> data = buildDataPayload(notification);
        boolean highPriority = notification.getType() == NotificationType.COLLAB_INVITE_RECEIVED;

        FcmBatchResult result = fcmGateway.sendMulticast(tokens, data, highPriority);
        if (!result.invalidTokens().isEmpty()) {
            int deactivated = deviceTokenService.deactivateTokens(result.invalidTokens());
            log.info("Deactivated {} invalid FCM token(s) after dispatch for notification {}",
                    deactivated, notificationId);
        }

        NotificationPushStatus pushStatus;
        OffsetDateTime sentAt = null;
        if (result.successCount() > 0 && result.failureCount() == 0) {
            pushStatus = NotificationPushStatus.SENT;
            sentAt = OffsetDateTime.now();
        } else if (result.successCount() > 0) {
            pushStatus = NotificationPushStatus.PARTIAL;
            sentAt = OffsetDateTime.now();
        } else {
            pushStatus = NotificationPushStatus.FAILED;
        }

        notificationService.recordPushResult(notificationId, pushStatus, sentAt);
    }

    private Map<String, String> buildDataPayload(Notification notification) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("notificationId", notification.getId().toString());
        data.put("recipientId", notification.getRecipientId().toString());
        data.put("type", notification.getType().name());
        data.put("category", notification.getCategory().name());
        data.put("title", notification.getTitle());
        data.put("body", notification.getBody());
        if (notification.getReferenceType() != null) {
            data.put("referenceType", notification.getReferenceType().name());
        }
        if (notification.getReferenceId() != null) {
            data.put("referenceId", notification.getReferenceId().toString());
        }
        if (notification.getActionStatus() != null) {
            data.put("actionStatus", notification.getActionStatus().name());
        }
        if (notification.getCreatedAt() != null) {
            data.put("createdAt", notification.getCreatedAt().toString());
        }
        return data;
    }
}
