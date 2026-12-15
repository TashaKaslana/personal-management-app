package com.example.personal_management_app.notification.dtos;

import com.example.personal_management_app.notification.enums.NotificationActionStatus;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.enums.NotificationType;

import java.util.Map;
import java.util.UUID;

public record CreateNotificationCommand(
        UUID recipientId,
        UUID actorId,
        NotificationType type,
        NotificationCategory category,
        String title,
        String body,
        NotificationReferenceType referenceType,
        UUID referenceId,
        Map<String, Object> payload,
        NotificationActionStatus actionStatus
) {
}
