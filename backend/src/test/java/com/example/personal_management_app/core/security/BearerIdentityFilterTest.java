package com.example.personal_management_app.core.security;

import com.example.personal_management_app.core.services.JwtService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BearerIdentityFilterTest {

    @Mock private JwtService jwtService;
    @Mock private UserAuthorityLookup authorityLookup;
    @Mock private FilterChain filterChain;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void doFilterInternal_shouldPopulateRoleAuthority_whenUserIsActive() throws Exception {
        UUID userId = UUID.randomUUID();
        when(jwtService.verifySubject("valid-token")).thenReturn(userId);
        when(authorityLookup.findActiveRoleName(userId)).thenReturn(Optional.of("SUPER_ADMIN"));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        BearerIdentityFilter filter = new BearerIdentityFilter(jwtService, authorityLookup);
        filter.doFilter(request, response, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isEqualTo(userId);
        assertThat(auth.getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_SUPER_ADMIN");
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void doFilterInternal_shouldReturnUnauthorized_whenUserIsDeletedOrMissing() throws Exception {
        UUID userId = UUID.randomUUID();
        when(jwtService.verifySubject("valid-token")).thenReturn(userId);
        when(authorityLookup.findActiveRoleName(userId)).thenReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        BearerIdentityFilter filter = new BearerIdentityFilter(jwtService, authorityLookup);
        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(filterChain, never()).doFilter(request, response);
    }
}
