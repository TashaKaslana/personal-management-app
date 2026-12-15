package com.example.personal_management_app.media.core.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

public interface MediaStorageClient {

    boolean isEnabled();

    PresignedUpload presignPut(String objectKey, String mimeType, long sizeBytes, Duration ttl);

    PresignedDownload presignGet(String objectKey, Duration ttl);

    Optional<StoredObjectMetadata> headObject(String objectKey);

    void deleteObject(String objectKey);

    record PresignedUpload(
            String uploadUrl,
            Map<String, String> requiredHeaders,
            OffsetDateTime expiresAt
    ) {
    }

    record PresignedDownload(
            String downloadUrl,
            OffsetDateTime expiresAt
    ) {
    }

    record StoredObjectMetadata(
            long sizeBytes,
            String contentType,
            String etag
    ) {
    }
}
