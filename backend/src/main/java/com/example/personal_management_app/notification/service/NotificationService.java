package com.example.personal_management_app.notification.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.notification.dtos.CreateNotificationCommand;
import com.example.personal_management_app.notification.dtos.NotificationDto;
import com.example.personal_management_app.notification.dtos.UnreadCountDto;
import com.example.personal_management_app.notification.enums.NotificationActionStatus;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationPushStatus;
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.events.NotificationCreatedEvent;
import com.example.personal_management_app.notification.exception.NotificationAccessDeniedException;
import com.example.personal_management_app.notification.exception.NotificationNotFoundException;
import com.example.personal_management_app.notification.infrastructure.persistence.entities.Notification;
import com.example.personal_management_app.notification.infrastructure.persistence.repositories.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final CurrentUserProvider currentUserProvider;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public NotificationDto createNotification(CreateNotificationCommand command) {
        Map<String, Object> payload = command.payload() != null
                ? new LinkedHashMap<>(command.payload())
                : new LinkedHashMap<>();

        Notification notification = Notification.builder()
                .id(UUID.randomUUID())
                .recipientId(command.recipientId())
                .actorId(command.actorId())
                .type(command.type())
                .category(command.category())
                .title(command.title())
                .body(command.body())
                .referenceType(command.referenceType())
                .referenceId(command.referenceId())
                .payload(payload)
                .actionStatus(command.actionStatus())
                .pushStatus(NotificationPushStatus.PENDING)
                .build();

        Notification saved = notificationRepository.save(notification);
        eventPublisher.publishEvent(new NotificationCreatedEvent(saved.getId()));
        return toDto(saved);
    }

    @Transactional
    public void updatePendingActionByReference(
            UUID recipientId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            NotificationActionStatus newActionStatus,
            boolean markRead) {
        List<Notification> pending = notificationRepository
                .findByRecipientIdAndReferenceTypeAndReferenceIdAndActionStatus(
                        recipientId, referenceType, referenceId, NotificationActionStatus.PENDING);
        if (pending.isEmpty()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        for (Notification notification : pending) {
            notification.setActionStatus(newActionStatus);
            if (markRead && notification.getReadAt() == null) {
                notification.setReadAt(now);
            }
        }
        notificationRepository.saveAll(pending);
    }

    @Transactional
    public void updatePendingPayloadByReference(
            UUID recipientId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            String body,
            Map<String, Object> payloadUpdates) {
        List<Notification> pending = notificationRepository
                .findByRecipientIdAndReferenceTypeAndReferenceIdAndActionStatus(
                        recipientId, referenceType, referenceId, NotificationActionStatus.PENDING);
        if (pending.isEmpty()) {
            return;
        }
        for (Notification notification : pending) {
            if (body != null) {
                notification.setBody(body);
            }
            if (payloadUpdates != null && !payloadUpdates.isEmpty()) {
                Map<String, Object> updated = new LinkedHashMap<>(
                        notification.getPayload() != null ? notification.getPayload() : Map.of());
                updated.putAll(payloadUpdates);
                notification.setPayload(updated);
            }
        }
        notificationRepository.saveAll(pending);
    }

    @Transactional(readOnly = true)
    public Page<NotificationDto> getMyNotifications(
            boolean unreadOnly,
            NotificationCategory category,
            Pageable pageable) {
        UUID currentUserId = requireCurrentUserId();
        return notificationRepository.findFiltered(currentUserId, unreadOnly, category, pageable)
                .map(this::toDto);
    }

    @Transactional(readOnly = true)
    public UnreadCountDto getUnreadCount() {
        UUID currentUserId = requireCurrentUserId();
        return new UnreadCountDto(notificationRepository.countByRecipientIdAndReadAtIsNull(currentUserId));
    }

    @Transactional
    public NotificationDto markAsRead(UUID notificationId) {
        UUID currentUserId = requireCurrentUserId();
        Notification notification = notificationRepository.findByIdAndRecipientId(notificationId, currentUserId)
                .orElseThrow(() -> new NotificationNotFoundException(notificationId));
        if (notification.getReadAt() == null) {
            notification.setReadAt(OffsetDateTime.now());
            notification = notificationRepository.save(notification);
        }
        return toDto(notification);
    }

    @Transactional
    public void markAllAsRead() {
        UUID currentUserId = requireCurrentUserId();
        notificationRepository.markAllAsRead(currentUserId, OffsetDateTime.now());
    }

    @Transactional
    public void deleteNotification(UUID notificationId) {
        UUID currentUserId = requireCurrentUserId();
        Notification notification = notificationRepository.findByIdAndRecipientId(notificationId, currentUserId)
                .orElseThrow(() -> new NotificationNotFoundException(notificationId));
        notificationRepository.delete(notification);
    }

    @Transactional
    public void recordPushResult(UUID notificationId, NotificationPushStatus status, OffsetDateTime sentAt) {
        notificationRepository.updatePushResult(notificationId, status, sentAt, OffsetDateTime.now());
    }

    private UUID requireCurrentUserId() {
        return currentUserProvider.getCurrentUserId()
                .filter(id -> !new UUID(0, 0).equals(id))
                .orElseThrow(() -> new NotificationAccessDeniedException("Authenticated user is required"));
    }

    private NotificationDto toDto(Notification n) {
        return new NotificationDto(
                n.getId(),
                n.getRecipientId(),
                n.getActorId(),
                n.getType(),
                n.getCategory(),
                n.getTitle(),
                n.getBody(),
                n.getReferenceType(),
                n.getReferenceId(),
                n.getPayload() != null ? n.getPayload() : Map.of(),
                n.getActionStatus(),
                n.getReadAt() != null,
                n.getReadAt(),
                n.getCreatedAt()
        );
    }
}
