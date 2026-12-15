package com.example.personal_management_app.notification.exception;

public class NotificationAccessDeniedException extends NotificationDomainException {
    public NotificationAccessDeniedException(String message) {
        super(message);
    }
}
