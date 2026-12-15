package com.example.personal_management_app.system.maintenance.dtos;

import java.time.OffsetDateTime;
import java.util.UUID;

public record MaintenanceStatusDto(
        boolean enabled,
        String message,
        OffsetDateTime estimatedEndAt,
        OffsetDateTime updatedAt,
        UUID updatedBy
) {
}
