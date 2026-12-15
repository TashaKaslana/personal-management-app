package com.example.personal_management_app.core.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Resolves the current authenticated user identity and role from Spring SecurityContext. */
@Component
public class PlaceholderCurrentUserProvider implements CurrentUserProvider {
    private static final String ROLE_PREFIX = "ROLE_";

    @Override
    public Optional<UUID> getCurrentUserId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated() && authentication.getPrincipal() instanceof UUID id) {
            return Optional.of(id);
        }
        return Optional.empty();
    }

    @Override
    public Optional<String> getCurrentUserRole() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication.getAuthorities() == null) {
            return Optional.empty();
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(auth -> auth != null && auth.startsWith(ROLE_PREFIX))
                .map(auth -> auth.substring(ROLE_PREFIX.length()))
                .findFirst();
    }
}
