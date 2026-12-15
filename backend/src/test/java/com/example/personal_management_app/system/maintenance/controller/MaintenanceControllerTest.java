package com.example.personal_management_app.system.maintenance.controller;

import com.example.personal_management_app.core.config.SecurityConfig;
import com.example.personal_management_app.core.exception.GlobalExceptionHandler;
import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.system.maintenance.dtos.MaintenanceStatusDto;
import com.example.personal_management_app.system.maintenance.service.MaintenanceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = MaintenanceController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class MaintenanceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MaintenanceService maintenanceService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void getMaintenanceStatus_shouldReturnOk_withoutAuthentication() throws Exception {
        when(maintenanceService.getStatus()).thenReturn(new MaintenanceStatusDto(
                false,
                "All systems operational",
                null,
                OffsetDateTime.now(),
                null));

        mockMvc.perform(get("/system/maintenance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.message").value("All systems operational"));
    }

    @Test
    void updateMaintenance_shouldReturnUnauthorized_whenUnauthenticated() throws Exception {
        mockMvc.perform(put("/admin/maintenance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateMaintenance_shouldReturnForbidden_whenRoleIsAdminOrModerationOrUser() throws Exception {
        for (String role : new String[]{"USER", "MODERATION", "ADMIN"}) {
            mockMvc.perform(put("/admin/maintenance")
                            .with(user(UUID.randomUUID().toString()).roles(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"enabled\":true}"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void updateMaintenance_shouldReturnOk_whenRoleIsSuperAdmin() throws Exception {
        UUID actorId = UUID.randomUUID();
        when(maintenanceService.updateMaintenance(any())).thenReturn(new MaintenanceStatusDto(
                true,
                "Scheduled upgrade",
                null,
                OffsetDateTime.now(),
                actorId));

        mockMvc.perform(put("/admin/maintenance")
                        .with(user(actorId.toString()).roles("SUPER_ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"message\":\"Scheduled upgrade\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.message").value("Scheduled upgrade"));
    }

    @Test
    void updateMaintenance_shouldReturnBadRequest_whenEnabledMissing() throws Exception {
        mockMvc.perform(put("/admin/maintenance")
                        .with(user(UUID.randomUUID().toString()).roles("SUPER_ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Missing flag\"}"))
                .andExpect(status().isBadRequest());
    }
}
