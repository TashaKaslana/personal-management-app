package com.example.personal_management_app.core.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class MaintenanceModeFilterTest {

    @Mock
    private FilterChain filterChain;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldAllowAllRequests_whenMaintenanceDisabled() throws Exception {
        MaintenanceModeFilter filter = new MaintenanceModeFilter(
                () -> new MaintenanceStateProvider.MaintenanceSnapshot(false, null, null),
                objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/notes");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
    }

    @Test
    void shouldReturn503_forStandardUser_whenMaintenanceEnabled() throws Exception {
        OffsetDateTime eta = OffsetDateTime.parse("2026-12-15T12:00:00Z");
        MaintenanceModeFilter filter = new MaintenanceModeFilter(
                () -> new MaintenanceStateProvider.MaintenanceSnapshot(true, "Upgrading DB", eta),
                objectMapper);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        UUID.randomUUID(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/notes");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("Upgrading DB");
        assertThat(response.getContentAsString()).contains("2026-12-15T12:00Z");
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void shouldAllowStaffRoles_whenMaintenanceEnabled() throws Exception {
        MaintenanceModeFilter filter = new MaintenanceModeFilter(
                () -> new MaintenanceStateProvider.MaintenanceSnapshot(true, "Upgrading DB", null),
                objectMapper);

        for (String role : new String[]{"ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_MODERATION"}) {
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(
                            UUID.randomUUID(), null, List.of(new SimpleGrantedAuthority(role))));
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/admin/stats/overview");
            MockHttpServletResponse response = new MockHttpServletResponse();

            filter.doFilter(request, response, filterChain);
            assertThat(response.getStatus()).isEqualTo(200);
        }
    }

    @Test
    void shouldAllowExemptPaths_whenMaintenanceEnabled() throws Exception {
        MaintenanceModeFilter filter = new MaintenanceModeFilter(
                () -> new MaintenanceStateProvider.MaintenanceSnapshot(true, "Upgrading DB", null),
                objectMapper);

        for (String path : new String[]{"/system/maintenance", "/auth/login", "/auth/firebase"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();

            filter.doFilter(request, response, filterChain);
            assertThat(response.getStatus()).isEqualTo(200);
        }
    }
}
