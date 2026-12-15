package com.example.personal_management_app.feedback.core.dtos;

import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;

import java.util.Map;

public record FeedbackStatsDto(
        long totalCount,
        long uniqueUsersCount,
        long last7DaysCount,
        long last30DaysCount,
        Map<FeedbackStatus, Long> countByStatus,
        Map<FeedbackType, Long> countByType
) {
}
