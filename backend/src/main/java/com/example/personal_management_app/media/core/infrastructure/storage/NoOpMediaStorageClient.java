package com.example.personal_management_app.media.core.infrastructure.storage;

import com.example.personal_management_app.media.core.exception.MediaStorageUnavailableException;
import com.example.personal_management_app.media.core.service.MediaStorageClient;

import java.time.Duration;
import java.util.Optional;

public class NoOpMediaStorageClient implements MediaStorageClient {

    private static final String DISABLED_MESSAGE = "Cloud media storage (R2) is not configured";

    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public PresignedUpload presignPut(String objectKey, String mimeType, long sizeBytes, Duration ttl) {
        throw new MediaStorageUnavailableException(DISABLED_MESSAGE);
    }

    @Override
    public PresignedDownload presignGet(String objectKey, Duration ttl) {
        throw new MediaStorageUnavailableException(DISABLED_MESSAGE);
    }

    @Override
    public Optional<StoredObjectMetadata> headObject(String objectKey) {
        throw new MediaStorageUnavailableException(DISABLED_MESSAGE);
    }

    @Override
    public void deleteObject(String objectKey) {
        throw new MediaStorageUnavailableException(DISABLED_MESSAGE);
    }
}
