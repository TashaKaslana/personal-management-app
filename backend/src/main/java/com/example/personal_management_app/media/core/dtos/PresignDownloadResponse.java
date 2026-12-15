package com.example.personal_management_app.media.core.dtos;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PresignDownloadResponse(
        UUID mediaId,
        String mediaRef,
        String downloadUrl,
        String mimeType,
        long sizeBytes,
        OffsetDateTime expiresAt
) {
}
