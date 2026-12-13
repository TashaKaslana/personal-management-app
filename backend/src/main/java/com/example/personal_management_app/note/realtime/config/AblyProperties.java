package com.example.personal_management_app.note.realtime.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.realtime.ably")
public class AblyProperties {
    /**
     * Server-side Ably Root/App API key (format: "appId.keyId:keySecret").
     * When blank, realtime token issuance returns 503 and server broadcasts are skipped.
     */
    private String apiKey = "";

    /**
     * Token TTL in seconds (default 15 minutes).
     */
    private long tokenTtlSeconds = 900;

    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }
}
