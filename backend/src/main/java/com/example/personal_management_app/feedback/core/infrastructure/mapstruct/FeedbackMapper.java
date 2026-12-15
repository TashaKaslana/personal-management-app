package com.example.personal_management_app.feedback.core.infrastructure.mapstruct;

import com.example.personal_management_app.feedback.core.dtos.CreateFeedbackRequest;
import com.example.personal_management_app.feedback.core.dtos.FeedbackDto;
import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.entities.Feedback;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mapper(componentModel = "spring")
public interface FeedbackMapper {

    FeedbackDto toDto(Feedback feedback);

    List<FeedbackDto> toDtoList(List<Feedback> feedbacks);

    @Mapping(target = "id", source = "id")
    @Mapping(target = "userId", source = "userId")
    @Mapping(target = "feedbackType", source = "request.feedbackType")
    @Mapping(target = "content", source = "trimmedContent")
    @Mapping(target = "deviceInfo", source = "trimmedDeviceInfo")
    @Mapping(target = "status", constant = "OPEN")
    @Mapping(target = "adminNote", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    Feedback toEntity(
            CreateFeedbackRequest request,
            UUID id,
            UUID userId,
            String trimmedContent,
            String trimmedDeviceInfo);

    FeedbackStatsDto toStatsDto(
            long totalCount,
            long uniqueUsersCount,
            long last7DaysCount,
            long last30DaysCount,
            Map<FeedbackStatus, Long> countByStatus,
            Map<FeedbackType, Long> countByType);
}
