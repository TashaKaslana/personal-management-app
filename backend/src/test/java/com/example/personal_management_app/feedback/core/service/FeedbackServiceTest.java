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
import com.example.personal_management_app.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedbackServiceTest {

    @Mock
    private FeedbackRepository feedbackRepository;

    @Mock
    private FeedbackMapper feedbackMapper;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private FeedbackService feedbackService;

    @Test
    void createFeedback_shouldCreateAndReturnDto_whenRequestIsValid() {
        // Arrange
        UUID userId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        CreateFeedbackRequest request = new CreateFeedbackRequest(
                feedbackId,
                FeedbackType.BUG_REPORT,
                "  App crashes on save  ",
                "  Pixel 8 / Android 15  ");
        Feedback entity = Feedback.builder()
                .id(feedbackId)
                .userId(userId)
                .feedbackType(FeedbackType.BUG_REPORT)
                .content("App crashes on save")
                .deviceInfo("Pixel 8 / Android 15")
                .status(FeedbackStatus.OPEN)
                .createdAt(now)
                .updatedAt(now)
                .build();
        FeedbackDto expectedDto = new FeedbackDto(
                feedbackId,
                userId,
                FeedbackType.BUG_REPORT,
                "App crashes on save",
                "Pixel 8 / Android 15",
                FeedbackStatus.OPEN,
                null,
                now,
                now);

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(feedbackRepository.findById(feedbackId)).thenReturn(Optional.empty());
        when(feedbackMapper.toEntity(request, feedbackId, userId, "App crashes on save", "Pixel 8 / Android 15"))
                .thenReturn(entity);
        when(feedbackRepository.save(entity)).thenReturn(entity);
        when(feedbackMapper.toDto(entity)).thenReturn(expectedDto);

        // Act
        FeedbackDto result = feedbackService.createFeedback(request);

        // Assert
        assertThat(result).isEqualTo(expectedDto);
        verify(feedbackRepository).save(entity);
    }

    @Test
    void createFeedback_shouldReturnExistingFeedback_whenClientIdAlreadyExistsForSameUser() {
        // Arrange
        UUID userId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        CreateFeedbackRequest request = new CreateFeedbackRequest(
                feedbackId,
                FeedbackType.FEATURE_REQUEST,
                "Add dark mode",
                null);
        Feedback existing = Feedback.builder()
                .id(feedbackId)
                .userId(userId)
                .feedbackType(FeedbackType.FEATURE_REQUEST)
                .content("Add dark mode")
                .status(FeedbackStatus.OPEN)
                .createdAt(now)
                .updatedAt(now)
                .build();
        FeedbackDto expectedDto = new FeedbackDto(
                feedbackId,
                userId,
                FeedbackType.FEATURE_REQUEST,
                "Add dark mode",
                null,
                FeedbackStatus.OPEN,
                null,
                now,
                now);

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(feedbackRepository.findById(feedbackId)).thenReturn(Optional.of(existing));
        when(feedbackMapper.toDto(existing)).thenReturn(expectedDto);

        // Act
        FeedbackDto result = feedbackService.createFeedback(request);

        // Assert
        assertThat(result).isEqualTo(expectedDto);
        verify(feedbackRepository, never()).save(any());
    }

    @Test
    void createFeedback_shouldThrowAccessDenied_whenClientIdBelongsToAnotherUser() {
        // Arrange
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        CreateFeedbackRequest request = new CreateFeedbackRequest(
                feedbackId,
                FeedbackType.BUG_REPORT,
                "Duplicate id attempt",
                null);
        Feedback existing = Feedback.builder()
                .id(feedbackId)
                .userId(otherUserId)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(feedbackRepository.findById(feedbackId)).thenReturn(Optional.of(existing));

        // Act & Assert
        assertThatThrownBy(() -> feedbackService.createFeedback(request))
                .isInstanceOf(FeedbackAccessDeniedException.class);
        verify(feedbackRepository, never()).save(any());
    }

    @Test
    void getFeedbacksByUserId_shouldThrowAccessDenied_whenRequestingAnotherUsersFeedbacks() {
        // Arrange
        UUID currentUserId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(currentUserId));

        // Act & Assert
        assertThatThrownBy(() -> feedbackService.getFeedbacksByUserId(otherUserId))
                .isInstanceOf(FeedbackAccessDeniedException.class);
    }

    @Test
    void getFeedbackById_shouldThrowNotFound_whenFeedbackDoesNotExist() {
        // Arrange
        UUID currentUserId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(currentUserId));
        when(feedbackRepository.findById(feedbackId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> feedbackService.getFeedbackById(feedbackId))
                .isInstanceOf(FeedbackNotFoundException.class);
    }

    @Test
    void getFeedbackById_shouldThrowAccessDenied_whenNotOwner() {
        // Arrange
        UUID currentUserId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        Feedback feedback = Feedback.builder().id(feedbackId).userId(otherUserId).build();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(currentUserId));
        when(feedbackRepository.findById(feedbackId)).thenReturn(Optional.of(feedback));

        // Act & Assert
        assertThatThrownBy(() -> feedbackService.getFeedbackById(feedbackId))
                .isInstanceOf(FeedbackAccessDeniedException.class);
    }

    @Test
    void updateFeedbackStatus_shouldUpdateStatusAndTrimAdminNote_whenFeedbackExists() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        Feedback feedback = Feedback.builder()
                .id(feedbackId)
                .userId(userId)
                .feedbackType(FeedbackType.UI_SUGGESTION)
                .content("Make buttons larger")
                .status(FeedbackStatus.OPEN)
                .createdAt(now)
                .updatedAt(now)
                .build();
        UpdateFeedbackStatusRequest request = new UpdateFeedbackStatusRequest(
                FeedbackStatus.RESOLVED,
                "  Fixed in v1.1  ");
        FeedbackDto expectedDto = new FeedbackDto(
                feedbackId,
                userId,
                FeedbackType.UI_SUGGESTION,
                "Make buttons larger",
                null,
                FeedbackStatus.RESOLVED,
                "Fixed in v1.1",
                now,
                now);

        when(feedbackRepository.findById(feedbackId)).thenReturn(Optional.of(feedback));
        when(feedbackRepository.save(feedback)).thenReturn(feedback);
        when(feedbackMapper.toDto(feedback)).thenReturn(expectedDto);

        // Act
        FeedbackDto result = feedbackService.updateFeedbackStatus(feedbackId, request);

        // Assert
        assertThat(result.status()).isEqualTo(FeedbackStatus.RESOLVED);
        assertThat(feedback.getAdminNote()).isEqualTo("Fixed in v1.1");
        verify(feedbackRepository).save(feedback);
    }

    @Test
    void deleteFeedback_shouldThrowNotFound_whenFeedbackDoesNotExist() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        when(feedbackRepository.existsById(feedbackId)).thenReturn(false);

        // Act & Assert
        assertThatThrownBy(() -> feedbackService.deleteFeedback(feedbackId))
                .isInstanceOf(FeedbackNotFoundException.class);
        verify(feedbackRepository, never()).deleteById(any());
    }

    @Test
    void getStatistics_shouldPopulateAllStatusAndTypeBuckets_whenAggregating() {
        // Arrange
        FeedbackStatusCount openRow = mock(FeedbackStatusCount.class);
        when(openRow.getStatus()).thenReturn(FeedbackStatus.OPEN);
        when(openRow.getCount()).thenReturn(4L);

        FeedbackTypeCount bugRow = mock(FeedbackTypeCount.class);
        when(bugRow.getFeedbackType()).thenReturn(FeedbackType.BUG_REPORT);
        when(bugRow.getCount()).thenReturn(3L);

        when(feedbackRepository.count()).thenReturn(4L);
        when(feedbackRepository.countDistinctUsers()).thenReturn(2L);
        when(feedbackRepository.countByCreatedAtGreaterThanEqual(any(OffsetDateTime.class)))
                .thenReturn(1L, 3L);
        when(feedbackRepository.countGroupedByStatus()).thenReturn(List.of(openRow));
        when(feedbackRepository.countGroupedByType()).thenReturn(List.of(bugRow));
        when(feedbackMapper.toStatsDto(eq(4L), eq(2L), eq(1L), eq(3L), any(), any()))
                .thenAnswer(invocation -> new FeedbackStatsDto(
                        invocation.getArgument(0),
                        invocation.getArgument(1),
                        invocation.getArgument(2),
                        invocation.getArgument(3),
                        invocation.getArgument(4),
                        invocation.getArgument(5)));

        // Act
        FeedbackStatsDto stats = feedbackService.getStatistics();

        // Assert
        assertThat(stats.totalCount()).isEqualTo(4L);
        assertThat(stats.uniqueUsersCount()).isEqualTo(2L);
        assertThat(stats.last7DaysCount()).isEqualTo(1L);
        assertThat(stats.last30DaysCount()).isEqualTo(3L);
        assertThat(stats.countByStatus()).containsAllEntriesOf(Map.of(
                FeedbackStatus.OPEN, 4L,
                FeedbackStatus.IN_REVIEW, 0L,
                FeedbackStatus.RESOLVED, 0L,
                FeedbackStatus.CLOSED, 0L));
        assertThat(stats.countByType()).containsAllEntriesOf(Map.of(
                FeedbackType.BUG_REPORT, 3L,
                FeedbackType.FEATURE_REQUEST, 0L,
                FeedbackType.UI_SUGGESTION, 0L,
                FeedbackType.OTHER, 0L));
    }
}
