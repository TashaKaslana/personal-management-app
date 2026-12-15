package com.example.personal_management_app.core.security;

import java.util.Optional;
import java.util.UUID;

/** Resolves the active role name for an authenticated user ID. */
public interface UserAuthorityLookup {

    /**
     * Returns the role name (e.g. "SUPER_ADMIN", "ADMIN", "MODERATION", "USER") for an active
     * (non-deleted) user, or empty if the user does not exist, is soft-deleted, or has no role.
     */
    Optional<String> findActiveRoleName(UUID userId);
}
