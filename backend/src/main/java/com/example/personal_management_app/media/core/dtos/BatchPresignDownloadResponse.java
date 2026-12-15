package com.example.personal_management_app.media.core.dtos;

import java.util.List;
import java.util.UUID;

public record BatchPresignDownloadResponse(
        List<PresignDownloadResponse> items,
        List<UUID> pendingIds,
        List<UUID> unavailableIds
) {
}
