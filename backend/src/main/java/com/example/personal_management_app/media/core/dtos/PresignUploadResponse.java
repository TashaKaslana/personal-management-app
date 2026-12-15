package com.example.personal_management_app.media.core.dtos;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record PresignUploadResponse(
        UUID mediaId,
        String mediaRef,
        String uploadUrl,
        Map<String, String> requiredHeaders,
        OffsetDateTime expiresAt
) {
}
