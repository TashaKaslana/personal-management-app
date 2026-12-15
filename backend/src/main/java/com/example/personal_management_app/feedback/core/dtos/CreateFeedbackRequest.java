package com.example.personal_management_app.feedback.core.dtos;

import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateFeedbackRequest(
        UUID id,
        @NotNull(message = "Feedback type is required")
        FeedbackType feedbackType,
        @NotBlank(message = "Feedback content is required")
        @Size(max = 5000, message = "Feedback content must not exceed 5000 characters")
        String content,
        @Size(max = 2000, message = "Device info must not exceed 2000 characters")
        String deviceInfo
) {
}
