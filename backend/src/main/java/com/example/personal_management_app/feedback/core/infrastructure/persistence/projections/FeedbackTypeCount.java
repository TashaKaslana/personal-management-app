package com.example.personal_management_app.feedback.core.infrastructure.persistence.projections;

import com.example.personal_management_app.feedback.core.enums.FeedbackType;

public interface FeedbackTypeCount {
    FeedbackType getFeedbackType();

    long getCount();
}
