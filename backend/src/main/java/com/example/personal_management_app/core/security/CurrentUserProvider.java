package com.example.personal_management_app.core.security;

import java.util.Optional;
import java.util.UUID;

/** Shared identity lookup, independent of domain entities and repositories. */
public interface CurrentUserProvider {
    /** Returns the current user ID, or empty when no identity is available. */
    Optional<UUID> getCurrentUserId();

    /** Returns the current user's role name (without the ROLE_ prefix), if present. */
    default Optional<String> getCurrentUserRole() {
        return Optional.empty();
    }

    /** Returns true if the current user holds any of the given role names (without ROLE_ prefix). */
    default boolean hasAnyRole(String... roles) {
        Optional<String> currentRole = getCurrentUserRole();
        if (currentRole.isEmpty() || roles == null) {
            return false;
        }
        String role = currentRole.get();
        for (String candidate : roles) {
            if (role.equals(candidate)) {
                return true;
            }
        }
        return false;
    }
}
