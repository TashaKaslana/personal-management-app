package com.example.personal_management_app.feedback.core.dtos;

import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateFeedbackStatusRequest(
        @NotNull(message = "Feedback status is required")
        FeedbackStatus status,
        @Size(max = 5000, message = "Admin note must not exceed 5000 characters")
        String adminNote
) {
}
