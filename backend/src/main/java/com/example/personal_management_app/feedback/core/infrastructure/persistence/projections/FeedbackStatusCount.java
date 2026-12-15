package com.example.personal_management_app.feedback.core.infrastructure.persistence.projections;

import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;

public interface FeedbackStatusCount {
    FeedbackStatus getStatus();

    long getCount();
}
