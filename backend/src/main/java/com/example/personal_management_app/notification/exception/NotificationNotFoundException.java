package com.example.personal_management_app.notification.exception;

import java.util.UUID;

public class NotificationNotFoundException extends NotificationDomainException {
    public NotificationNotFoundException(UUID id) {
        super("Notification not found: " + id);
    }
}
