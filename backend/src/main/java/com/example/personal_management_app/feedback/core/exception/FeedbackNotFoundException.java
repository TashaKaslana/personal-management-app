package com.example.personal_management_app.feedback.core.exception;

import java.util.UUID;

public class FeedbackNotFoundException extends FeedbackDomainException {
    public FeedbackNotFoundException(UUID id) {
        super("Feedback not found with id: " + id);
    }
}
