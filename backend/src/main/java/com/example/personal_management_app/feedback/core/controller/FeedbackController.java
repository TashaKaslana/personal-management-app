package com.example.personal_management_app.feedback.core.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.feedback.core.dtos.CreateFeedbackRequest;
import com.example.personal_management_app.feedback.core.dtos.FeedbackDto;
import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.feedback.core.dtos.UpdateFeedbackStatusRequest;
import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import com.example.personal_management_app.feedback.core.service.FeedbackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/feedbacks")
@RequiredArgsConstructor
public class FeedbackController {

    private final FeedbackService feedbackService;

    @PostMapping
    public ResponseEntity<RestApiResponse<FeedbackDto>> createFeedback(
            @Valid @RequestBody CreateFeedbackRequest request) {
        FeedbackDto created = feedbackService.createFeedback(request);
        return RestApiResponse.created(created, "Feedback submitted successfully");
    }

    @GetMapping("/me")
    public ResponseEntity<RestApiResponse<List<FeedbackDto>>> getMyFeedbacks() {
        List<FeedbackDto> feedbacks = feedbackService.getMyFeedbacks();
        return RestApiResponse.success(feedbacks, "User feedbacks retrieved successfully");
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<RestApiResponse<List<FeedbackDto>>> getFeedbacksByUserId(@PathVariable UUID userId) {
        List<FeedbackDto> feedbacks = feedbackService.getFeedbacksByUserId(userId);
        return RestApiResponse.success(feedbacks, "User feedbacks retrieved successfully");
    }

    // TODO(auth): Restrict to ROLE_ADMIN / ROLE_OWNER once role authorities are wired in BearerIdentityFilter & SecurityConfig.
    @GetMapping("/stats")
    public ResponseEntity<RestApiResponse<FeedbackStatsDto>> getStatistics() {
        FeedbackStatsDto stats = feedbackService.getStatistics();
        return RestApiResponse.success(stats, "Feedback statistics retrieved successfully");
    }

    // TODO(auth): Restrict to ROLE_ADMIN / ROLE_OWNER once role authorities are wired in BearerIdentityFilter & SecurityConfig.
    @GetMapping
    public ResponseEntity<RestApiResponse<List<FeedbackDto>>> getAllFeedbacks(
            @RequestParam(required = false) FeedbackStatus status,
            @RequestParam(required = false) FeedbackType feedbackType,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<FeedbackDto> page = feedbackService.getAllFeedbacks(status, feedbackType, pageable);
        return RestApiResponse.success(page, "Feedbacks retrieved successfully");
    }

    @GetMapping("/{id}")
    public ResponseEntity<RestApiResponse<FeedbackDto>> getFeedbackById(@PathVariable UUID id) {
        FeedbackDto feedback = feedbackService.getFeedbackById(id);
        return RestApiResponse.success(feedback, "Feedback retrieved successfully");
    }

    // TODO(auth): Restrict to ROLE_ADMIN / ROLE_OWNER once role authorities are wired in BearerIdentityFilter & SecurityConfig.
    @PatchMapping("/{id}/status")
    public ResponseEntity<RestApiResponse<FeedbackDto>> updateFeedbackStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateFeedbackStatusRequest request) {
        FeedbackDto updated = feedbackService.updateFeedbackStatus(id, request);
        return RestApiResponse.success(updated, "Feedback status updated successfully");
    }

    // TODO(auth): Restrict to ROLE_ADMIN / ROLE_OWNER once role authorities are wired in BearerIdentityFilter & SecurityConfig.
    @DeleteMapping("/{id}")
    public ResponseEntity<RestApiResponse<Void>> deleteFeedback(@PathVariable UUID id) {
        feedbackService.deleteFeedback(id);
        return RestApiResponse.success("Feedback deleted successfully");
    }
}
