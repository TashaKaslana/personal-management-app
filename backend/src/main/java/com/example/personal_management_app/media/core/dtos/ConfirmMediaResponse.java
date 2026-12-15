package com.example.personal_management_app.media.core.dtos;

import com.example.personal_management_app.media.core.enums.MediaStatus;

import java.util.UUID;

public record ConfirmMediaResponse(
        UUID mediaId,
        String mediaRef,
        MediaStatus status,
        long sizeBytes,
        String mimeType,
        String etag
) {
}
