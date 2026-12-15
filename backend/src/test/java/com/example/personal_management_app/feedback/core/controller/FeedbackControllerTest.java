package com.example.personal_management_app.feedback.core.controller;

import com.example.personal_management_app.core.config.SecurityConfig;
import com.example.personal_management_app.core.exception.GlobalExceptionHandler;
import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.feedback.core.dtos.FeedbackDto;
import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import com.example.personal_management_app.feedback.core.exception.FeedbackAccessDeniedException;
import com.example.personal_management_app.feedback.core.exception.FeedbackNotFoundException;
import com.example.personal_management_app.feedback.core.exception.FeedbackSpecificExceptionHandler;
import com.example.personal_management_app.feedback.core.service.FeedbackService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = FeedbackController.class)
@Import({SecurityConfig.class, FeedbackSpecificExceptionHandler.class, GlobalExceptionHandler.class})
class FeedbackControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FeedbackService feedbackService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void createFeedback_shouldReturnUnauthorized_whenUnauthenticated() throws Exception {
        mockMvc.perform(post("/feedbacks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedbackType\":\"BUG_REPORT\",\"content\":\"Crash on startup\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createFeedback_shouldReturnCreated_whenAuthenticatedAndValid() throws Exception {
        UUID feedbackId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();

        when(feedbackService.createFeedback(any())).thenReturn(new FeedbackDto(
                feedbackId,
                userId,
                FeedbackType.BUG_REPORT,
                "Crash on startup",
                "Android 15",
                FeedbackStatus.OPEN,
                null,
                now,
                now));

        mockMvc.perform(post("/feedbacks")
                        .with(user(userId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedbackType\":\"BUG_REPORT\",\"content\":\"Crash on startup\",\"deviceInfo\":\"Android 15\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(feedbackId.toString()))
                .andExpect(jsonPath("$.data.feedbackType").value("BUG_REPORT"))
                .andExpect(jsonPath("$.data.status").value("OPEN"));
    }

    @Test
    void createFeedback_shouldReturnBadRequest_whenContentIsBlank() throws Exception {
        mockMvc.perform(post("/feedbacks")
                        .with(user(UUID.randomUUID().toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedbackType\":\"BUG_REPORT\",\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void getFeedbackById_shouldReturnNotFound_whenFeedbackDoesNotExist() throws Exception {
        UUID feedbackId = UUID.randomUUID();
        when(feedbackService.getFeedbackById(feedbackId)).thenThrow(new FeedbackNotFoundException(feedbackId));

        mockMvc.perform(get("/feedbacks/{id}", feedbackId)
                        .with(user(UUID.randomUUID().toString())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void getFeedbackById_shouldReturnForbidden_whenAccessDenied() throws Exception {
        UUID feedbackId = UUID.randomUUID();
        when(feedbackService.getFeedbackById(feedbackId))
                .thenThrow(new FeedbackAccessDeniedException("Forbidden"));

        mockMvc.perform(get("/feedbacks/{id}", feedbackId)
                        .with(user(UUID.randomUUID().toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void getStatistics_shouldReturnForbidden_whenUserRoleIsStandardUser() throws Exception {
        mockMvc.perform(get("/feedbacks/stats")
                        .with(user(UUID.randomUUID().toString()).roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void getStatistics_shouldReturnOkWithStats_whenAuthenticatedAsAdmin() throws Exception {
        when(feedbackService.getStatistics()).thenReturn(new FeedbackStatsDto(
                10L,
                6L,
                3L,
                8L,
                Map.of(
                        FeedbackStatus.OPEN, 4L,
                        FeedbackStatus.IN_REVIEW, 2L,
                        FeedbackStatus.RESOLVED, 3L,
                        FeedbackStatus.CLOSED, 1L),
                Map.of(
                        FeedbackType.BUG_REPORT, 5L,
                        FeedbackType.FEATURE_REQUEST, 3L,
                        FeedbackType.UI_SUGGESTION, 2L,
                        FeedbackType.OTHER, 0L)));

        mockMvc.perform(get("/feedbacks/stats")
                        .with(user(UUID.randomUUID().toString()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalCount").value(10))
                .andExpect(jsonPath("$.data.uniqueUsersCount").value(6))
                .andExpect(jsonPath("$.data.last7DaysCount").value(3))
                .andExpect(jsonPath("$.data.last30DaysCount").value(8))
                .andExpect(jsonPath("$.data.countByStatus.OPEN").value(4))
                .andExpect(jsonPath("$.data.countByType.BUG_REPORT").value(5));
    }

    @Test
    void getAllFeedbacks_shouldReturnPaginatedList_whenAuthenticatedAsModeration() throws Exception {
        UUID feedbackId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        FeedbackDto dto = new FeedbackDto(
                feedbackId,
                userId,
                FeedbackType.FEATURE_REQUEST,
                "Export to PDF",
                null,
                FeedbackStatus.OPEN,
                null,
                now,
                now);

        when(feedbackService.getAllFeedbacks(eq(FeedbackStatus.OPEN), eq(FeedbackType.FEATURE_REQUEST), any()))
                .thenReturn(new PageImpl<>(List.of(dto), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/feedbacks")
                        .param("status", "OPEN")
                        .param("feedbackType", "FEATURE_REQUEST")
                        .with(user(UUID.randomUUID().toString()).roles("MODERATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").value(feedbackId.toString()))
                .andExpect(jsonPath("$.metadata.pagination.totalItems").value(1));
    }

    @Test
    void updateFeedbackStatus_shouldReturnOk_whenValid() throws Exception {
        UUID feedbackId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();

        when(feedbackService.updateFeedbackStatus(eq(feedbackId), any())).thenReturn(new FeedbackDto(
                feedbackId,
                userId,
                FeedbackType.BUG_REPORT,
                "Crash on startup",
                null,
                FeedbackStatus.RESOLVED,
                "Fixed",
                now,
                now));

        mockMvc.perform(patch("/feedbacks/{id}/status", feedbackId)
                        .with(user(UUID.randomUUID().toString()).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"adminNote\":\"Fixed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.adminNote").value("Fixed"));
    }

    @Test
    void updateFeedbackStatus_shouldReturnBadRequest_whenStatusMissing() throws Exception {
        mockMvc.perform(patch("/feedbacks/{id}/status", UUID.randomUUID())
                        .with(user(UUID.randomUUID().toString()).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adminNote\":\"Missing status\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }
}
