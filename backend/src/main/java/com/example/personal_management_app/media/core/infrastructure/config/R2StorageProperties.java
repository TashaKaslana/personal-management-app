package com.example.personal_management_app.media.core.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.storage.r2")
public class R2StorageProperties {

    private boolean enabled = false;
    private String accountId = "";
    private String endpoint = "";
    private String accessKeyId = "";
    private String secretAccessKey = "";
    private String bucket = "";
    private long presignPutTtlSeconds = 600;
    private long presignGetTtlSeconds = 1800;

    public String resolveEndpoint() {
        if (endpoint != null && !endpoint.isBlank()) {
            return endpoint.trim();
        }
        if (accountId == null || accountId.isBlank()) {
            return "";
        }
        return "https://" + accountId.trim() + ".r2.cloudflarestorage.com";
    }

    public Duration putTtl() {
        return Duration.ofSeconds(Math.max(60, presignPutTtlSeconds));
    }

    public Duration getTtl() {
        return Duration.ofSeconds(Math.max(60, presignGetTtlSeconds));
    }
}
