package com.example.personal_management_app.system.maintenance.dtos;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

public record UpdateMaintenanceRequest(
        @NotNull(message = "enabled flag is required")
        Boolean enabled,
        String message,
        OffsetDateTime estimatedEndAt
) {
}
