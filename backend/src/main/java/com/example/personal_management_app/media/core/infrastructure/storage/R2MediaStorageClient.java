package com.example.personal_management_app.media.core.infrastructure.storage;

import com.example.personal_management_app.media.core.exception.MediaStorageUnavailableException;
import com.example.personal_management_app.media.core.service.MediaStorageClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Slf4j
@RequiredArgsConstructor
public class R2MediaStorageClient implements MediaStorageClient {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final String bucket;

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public PresignedUpload presignPut(String objectKey, String mimeType, long sizeBytes, Duration ttl) {
        try {
            PutObjectRequest putRequest = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .contentType(mimeType)
                    .contentLength(sizeBytes)
                    .build();

            PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .putObjectRequest(putRequest)
                    .build();

            PresignedPutObjectRequest presigned = s3Presigner.presignPutObject(presignRequest);
            Map<String, String> requiredHeaders = new LinkedHashMap<>();
            requiredHeaders.put("Content-Type", mimeType);
            requiredHeaders.put("Content-Length", Long.toString(sizeBytes));

            OffsetDateTime expiresAt = OffsetDateTime.ofInstant(presigned.expiration(), ZoneOffset.UTC);
            return new PresignedUpload(presigned.url().toString(), requiredHeaders, expiresAt);
        } catch (SdkException ex) {
            log.error("Failed to generate presigned PUT URL for key {}", objectKey, ex);
            throw new MediaStorageUnavailableException("Unable to generate upload URL", ex);
        }
    }

    @Override
    public PresignedDownload presignGet(String objectKey, Duration ttl) {
        try {
            GetObjectRequest getRequest = GetObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .build();

            GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .getObjectRequest(getRequest)
                    .build();

            PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
            OffsetDateTime expiresAt = OffsetDateTime.ofInstant(presigned.expiration(), ZoneOffset.UTC);
            return new PresignedDownload(presigned.url().toString(), expiresAt);
        } catch (SdkException ex) {
            log.error("Failed to generate presigned GET URL for key {}", objectKey, ex);
            throw new MediaStorageUnavailableException("Unable to generate download URL", ex);
        }
    }

    @Override
    public Optional<StoredObjectMetadata> headObject(String objectKey) {
        try {
            HeadObjectResponse response = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .build());
            long length = response.contentLength() != null ? response.contentLength() : 0L;
            return Optional.of(new StoredObjectMetadata(length, response.contentType(), response.eTag()));
        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return Optional.empty();
            }
            log.error("Failed to inspect object metadata for key {}", objectKey, ex);
            throw new MediaStorageUnavailableException("Unable to verify uploaded media", ex);
        } catch (SdkException ex) {
            log.error("Failed to inspect object metadata for key {}", objectKey, ex);
            throw new MediaStorageUnavailableException("Unable to verify uploaded media", ex);
        }
    }

    @Override
    public void deleteObject(String objectKey) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .build());
        } catch (SdkException ex) {
            log.error("Failed to delete object for key {}", objectKey, ex);
            throw new MediaStorageUnavailableException("Unable to delete stored media", ex);
        }
    }
}
