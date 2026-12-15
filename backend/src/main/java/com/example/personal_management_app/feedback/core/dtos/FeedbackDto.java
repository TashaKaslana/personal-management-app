package com.example.personal_management_app.feedback.core.dtos;

import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;

import java.time.OffsetDateTime;
import java.util.UUID;

public record FeedbackDto(
        UUID id,
        UUID userId,
        FeedbackType feedbackType,
        String content,
        String deviceInfo,
        FeedbackStatus status,
        String adminNote,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
