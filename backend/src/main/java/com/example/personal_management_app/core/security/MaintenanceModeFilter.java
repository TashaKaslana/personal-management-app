package com.example.personal_management_app.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@RequiredArgsConstructor
public class MaintenanceModeFilter extends OncePerRequestFilter {

    private static final Set<String> BYPASS_AUTHORITIES = Set.of(
            "ROLE_SUPER_ADMIN",
            "ROLE_ADMIN",
            "ROLE_MODERATION"
    );

    private final MaintenanceStateProvider maintenanceStateProvider;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        if (maintenanceStateProvider == null) {
            chain.doFilter(request, response);
            return;
        }

        MaintenanceStateProvider.MaintenanceSnapshot snapshot = maintenanceStateProvider.getSnapshot();
        if (snapshot == null || !snapshot.enabled() || isExemptPath(request) || hasBypassRole()) {
            chain.doFilter(request, response);
            return;
        }

        String message = (snapshot.message() != null && !snapshot.message().isBlank())
                ? snapshot.message()
                : "System is currently under maintenance. Please try again later.";

        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);

        Map<String, Object> error = new LinkedHashMap<>();
        error.put("status", HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        error.put("error", "Service Unavailable");
        error.put("message", message);
        error.put("path", request.getRequestURI());
        if (snapshot.estimatedEndAt() != null) {
            error.put("estimatedEndAt", snapshot.estimatedEndAt().toString());
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        body.put("error", error);

        if (objectMapper != null) {
            response.getWriter().write(objectMapper.writeValueAsString(body));
        } else {
            response.getWriter().write("{\"success\":false,\"message\":\"System is currently under maintenance\"}");
        }
    }

    private boolean isExemptPath(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null) {
            return false;
        }
        return path.equals("/system/maintenance")
                || path.equals("/auth/login")
                || path.equals("/auth/firebase")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/swagger-ui");
    }

    private boolean hasBypassRole() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication.getAuthorities() == null) {
            return false;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (authority != null && BYPASS_AUTHORITIES.contains(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
