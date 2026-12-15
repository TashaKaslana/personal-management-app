package com.example.personal_management_app.feedback.core.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.feedback.core.dtos.CreateFeedbackRequest;
import com.example.personal_management_app.feedback.core.dtos.FeedbackDto;
import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.feedback.core.dtos.UpdateFeedbackStatusRequest;
import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import com.example.personal_management_app.feedback.core.exception.FeedbackAccessDeniedException;
import com.example.personal_management_app.feedback.core.exception.FeedbackNotFoundException;
import com.example.personal_management_app.feedback.core.infrastructure.mapstruct.FeedbackMapper;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.entities.Feedback;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.projections.FeedbackStatusCount;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.projections.FeedbackTypeCount;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.repositories.FeedbackRepository;
import com.example.personal_management_app.notification.dtos.CreateNotificationCommand;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.enums.NotificationType;
import com.example.personal_management_app.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackService {

    private final FeedbackRepository feedbackRepository;
    private final FeedbackMapper feedbackMapper;
    private final CurrentUserProvider currentUserProvider;
    private final NotificationService notificationService;

    @Transactional
    public FeedbackDto createFeedback(CreateFeedbackRequest request) {
        UUID currentUserId = requireCurrentUserId();

        if (request.id() != null) {
            Optional<Feedback> existing = feedbackRepository.findById(request.id());
            if (existing.isPresent()) {
                Feedback existingFeedback = existing.get();
                if (!existingFeedback.getUserId().equals(currentUserId)) {
                    throw new FeedbackAccessDeniedException("Feedback ID already belongs to another user");
                }
                return feedbackMapper.toDto(existingFeedback);
            }
        }

        UUID feedbackId = request.id() != null ? request.id() : UUID.randomUUID();
        String trimmedContent = request.content().trim();
        String trimmedDeviceInfo = request.deviceInfo() != null && !request.deviceInfo().isBlank()
                ? request.deviceInfo().trim()
                : null;

        Feedback feedback = feedbackMapper.toEntity(
                request,
                feedbackId,
                currentUserId,
                trimmedContent,
                trimmedDeviceInfo);

        Feedback saved = feedbackRepository.save(feedback);
        log.info("Feedback created: id={}, userId={}, type={}", saved.getId(), saved.getUserId(), saved.getFeedbackType());
        return feedbackMapper.toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<FeedbackDto> getMyFeedbacks() {
        UUID currentUserId = requireCurrentUserId();
        return feedbackMapper.toDtoList(feedbackRepository.findByUserIdOrderByCreatedAtDesc(currentUserId));
    }

    @Transactional(readOnly = true)
    public List<FeedbackDto> getFeedbacksByUserId(UUID userId) {
        UUID currentUserId = requireCurrentUserId();
        if (!currentUserId.equals(userId) && !isStaff()) {
            throw new FeedbackAccessDeniedException("You can only view your own feedbacks");
        }
        return feedbackMapper.toDtoList(feedbackRepository.findByUserIdOrderByCreatedAtDesc(userId));
    }

    @Transactional(readOnly = true)
    public FeedbackDto getFeedbackById(UUID id) {
        UUID currentUserId = requireCurrentUserId();
        Feedback feedback = feedbackRepository.findById(id)
                .orElseThrow(() -> new FeedbackNotFoundException(id));

        if (!feedback.getUserId().equals(currentUserId) && !isStaff()) {
            throw new FeedbackAccessDeniedException("You do not have permission to view this feedback");
        }
        return feedbackMapper.toDto(feedback);
    }

    @Transactional(readOnly = true)
    public Page<FeedbackDto> getAllFeedbacks(FeedbackStatus status, FeedbackType feedbackType, Pageable pageable) {
        return feedbackRepository.findAllFiltered(status, feedbackType, pageable)
                .map(feedbackMapper::toDto);
    }

    @Transactional
    public FeedbackDto updateFeedbackStatus(UUID id, UpdateFeedbackStatusRequest request) {
        Feedback feedback = feedbackRepository.findById(id)
                .orElseThrow(() -> new FeedbackNotFoundException(id));

        FeedbackStatus previousStatus = feedback.getStatus();
        String previousAdminNote = feedback.getAdminNote();

        feedback.setStatus(request.status());
        if (request.adminNote() != null) {
            String trimmedNote = request.adminNote().trim();
            feedback.setAdminNote(trimmedNote.isEmpty() ? null : trimmedNote);
        }

        Feedback saved = feedbackRepository.save(feedback);
        log.info("Feedback status updated: id={}, status={}", saved.getId(), saved.getStatus());

        boolean changed = !Objects.equals(previousStatus, saved.getStatus())
                || !Objects.equals(previousAdminNote, saved.getAdminNote());
        if (changed) {
            UUID actorId = currentUserProvider.getCurrentUserId().orElse(null);
            if (!saved.getUserId().equals(actorId)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("feedbackId", saved.getId().toString());
                payload.put("status", saved.getStatus().name());
                if (saved.getAdminNote() != null) {
                    payload.put("adminNote", saved.getAdminNote());
                }
                String body = buildFeedbackStatusBody(saved.getStatus(), saved.getAdminNote());
                notificationService.createNotification(new CreateNotificationCommand(
                        saved.getUserId(),
                        actorId,
                        NotificationType.FEEDBACK_STATUS_UPDATED,
                        NotificationCategory.FEEDBACK,
                        "Cập nhật phản hồi",
                        body,
                        NotificationReferenceType.FEEDBACK,
                        saved.getId(),
                        payload,
                        null
                ));
            }
        }

        return feedbackMapper.toDto(saved);
    }

    private static String buildFeedbackStatusBody(FeedbackStatus status, String adminNote) {
        String statusText = switch (status) {
            case OPEN -> "Đang mở";
            case IN_REVIEW -> "Đang xem xét";
            case RESOLVED -> "Đã giải quyết";
            case CLOSED -> "Đã đóng";
        };
        if (adminNote != null && !adminNote.isBlank()) {
            String snippet = adminNote.length() > 120 ? adminNote.substring(0, 120) + "..." : adminNote;
            return "Phản hồi của bạn chuyển sang \"" + statusText + "\": " + snippet;
        }
        return "Phản hồi của bạn đã được cập nhật sang trạng thái \"" + statusText + "\"";
    }

    @Transactional
    public void deleteFeedback(UUID id) {
        if (!feedbackRepository.existsById(id)) {
            throw new FeedbackNotFoundException(id);
        }
        feedbackRepository.deleteById(id);
        log.info("Feedback deleted: id={}", id);
    }

    @Transactional(readOnly = true)
    public FeedbackStatsDto getStatistics() {
        OffsetDateTime now = OffsetDateTime.now();
        long totalCount = feedbackRepository.count();
        long uniqueUsersCount = feedbackRepository.countDistinctUsers();
        long last7DaysCount = feedbackRepository.countByCreatedAtGreaterThanEqual(now.minusDays(7));
        long last30DaysCount = feedbackRepository.countByCreatedAtGreaterThanEqual(now.minusDays(30));

        Map<FeedbackStatus, Long> countByStatus = new EnumMap<>(FeedbackStatus.class);
        for (FeedbackStatus status : FeedbackStatus.values()) {
            countByStatus.put(status, 0L);
        }
        for (FeedbackStatusCount row : feedbackRepository.countGroupedByStatus()) {
            countByStatus.put(row.getStatus(), row.getCount());
        }

        Map<FeedbackType, Long> countByType = new EnumMap<>(FeedbackType.class);
        for (FeedbackType type : FeedbackType.values()) {
            countByType.put(type, 0L);
        }
        for (FeedbackTypeCount row : feedbackRepository.countGroupedByType()) {
            countByType.put(row.getFeedbackType(), row.getCount());
        }

        return feedbackMapper.toStatsDto(
                totalCount,
                uniqueUsersCount,
                last7DaysCount,
                last30DaysCount,
                countByStatus,
                countByType);
    }

    private UUID requireCurrentUserId() {
        return currentUserProvider.getCurrentUserId()
                .orElseThrow(() -> new FeedbackAccessDeniedException("Authenticated user is required"));
    }

    private boolean isStaff() {
        return currentUserProvider.hasAnyRole("SUPER_ADMIN", "ADMIN", "MODERATION");
    }
}
