package com.example.personal_management_app.core.security;

import java.time.OffsetDateTime;

/** Provides the current global maintenance mode state to security filters. */
public interface MaintenanceStateProvider {

    MaintenanceSnapshot getSnapshot();

    record MaintenanceSnapshot(
            boolean enabled,
            String message,
            OffsetDateTime estimatedEndAt
    ) {
    }
}
