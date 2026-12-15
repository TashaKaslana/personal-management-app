package com.example.personal_management_app.feedback.core.exception;

public class FeedbackAccessDeniedException extends FeedbackDomainException {
    public FeedbackAccessDeniedException(String message) {
        super(message);
    }
}
