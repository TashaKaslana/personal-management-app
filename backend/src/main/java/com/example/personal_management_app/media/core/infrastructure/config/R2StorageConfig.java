package com.example.personal_management_app.media.core.infrastructure.config;

import com.example.personal_management_app.media.core.infrastructure.storage.NoOpMediaStorageClient;
import com.example.personal_management_app.media.core.infrastructure.storage.R2MediaStorageClient;
import com.example.personal_management_app.media.core.service.MediaStorageClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@Slf4j
@Configuration
@EnableConfigurationProperties(R2StorageProperties.class)
public class R2StorageConfig {

    private static final Region R2_REGION = Region.of("auto");

    @Bean
    @ConditionalOnMissingBean(MediaStorageClient.class)
    public MediaStorageClient mediaStorageClient(R2StorageProperties properties) {
        if (!properties.isEnabled()) {
            log.info("R2 cloud media storage is disabled (app.storage.r2.enabled=false)");
            return new NoOpMediaStorageClient();
        }

        String endpoint = properties.resolveEndpoint();
        if (endpoint.isBlank()
                || isBlank(properties.getAccessKeyId())
                || isBlank(properties.getSecretAccessKey())
                || isBlank(properties.getBucket())) {
            log.warn("R2 cloud media storage is enabled but missing required credentials/bucket; falling back to disabled client");
            return new NoOpMediaStorageClient();
        }

        URI endpointUri = URI.create(endpoint);
        StaticCredentialsProvider credentialsProvider = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(properties.getAccessKeyId().trim(), properties.getSecretAccessKey().trim())
        );
        S3Configuration s3Configuration = S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .chunkedEncodingEnabled(false)
                .build();

        S3Client s3Client = S3Client.builder()
                .endpointOverride(endpointUri)
                .region(R2_REGION)
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(s3Configuration)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .build();

        S3Presigner s3Presigner = S3Presigner.builder()
                .endpointOverride(endpointUri)
                .region(R2_REGION)
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(s3Configuration)
                .build();

        log.info("Initialized Cloudflare R2 media storage client for bucket '{}'", properties.getBucket().trim());
        return new R2MediaStorageClient(s3Client, s3Presigner, properties.getBucket().trim());
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
