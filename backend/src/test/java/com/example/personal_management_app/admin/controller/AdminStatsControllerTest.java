package com.example.personal_management_app.admin.controller;

import com.example.personal_management_app.admin.dtos.AdminOverviewStatsDto;
import com.example.personal_management_app.admin.service.AdminStatsService;
import com.example.personal_management_app.core.config.SecurityConfig;
import com.example.personal_management_app.core.exception.GlobalExceptionHandler;
import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AdminStatsController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class AdminStatsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminStatsService adminStatsService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void getOverviewStats_shouldReturnUnauthorized_whenUnauthenticated() throws Exception {
        mockMvc.perform(get("/admin/stats/overview"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getOverviewStats_shouldReturnForbidden_whenRoleIsUser() throws Exception {
        mockMvc.perform(get("/admin/stats/overview")
                        .with(user(UUID.randomUUID().toString()).roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void getOverviewStats_shouldReturnOk_whenRoleIsAdminOrModeration() throws Exception {
        AdminOverviewStatsDto stats = new AdminOverviewStatsDto(
                new AdminOverviewStatsDto.UserStats(
                        12L, 10L, 2L, 3L, 7L,
                        Map.of(
                                UserRoleEnum.SUPER_ADMIN, 1L,
                                UserRoleEnum.ADMIN, 1L,
                                UserRoleEnum.MODERATION, 2L,
                                UserRoleEnum.USER, 6L)),
                new AdminOverviewStatsDto.NoteStats(50L, 45L, 8L),
                new AdminOverviewStatsDto.MediaStats(20L, 1048576L),
                new FeedbackStatsDto(5L, 4L, 2L, 5L, Map.of(), Map.of())
        );

        when(adminStatsService.getOverviewStats()).thenReturn(stats);

        mockMvc.perform(get("/admin/stats/overview")
                        .with(user(UUID.randomUUID().toString()).roles("MODERATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.users.totalUsers").value(12))
                .andExpect(jsonPath("$.data.users.usersByRole.SUPER_ADMIN").value(1))
                .andExpect(jsonPath("$.data.notes.activeNotes").value(45))
                .andExpect(jsonPath("$.data.media.totalStorageBytes").value(1048576))
                .andExpect(jsonPath("$.data.feedbacks.totalCount").value(5));
    }
}
