package com.example.personal_management_app.note.realtime.gateway;

import com.example.personal_management_app.note.realtime.config.AblyProperties;
import com.example.personal_management_app.note.realtime.dtos.AblyTokenRequestDto;
import com.example.personal_management_app.note.realtime.exception.RealtimeUnavailableException;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.JacksonException;
import io.ably.pubsub.http.Auth;
import io.ably.pubsub.http.PubSubHttpClient;
import io.ably.pubsub.server.PubSubServer;
import io.ably.pubsub.types.AblyException;
import io.ably.pubsub.types.ClientOptions;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class DefaultAblyGateway implements AblyGateway, AutoCloseable {
    private final PubSubHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public DefaultAblyGateway(AblyProperties properties, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        if (properties.isEnabled()) {
            try {
                ClientOptions options = new ClientOptions(properties.getApiKey());
                this.httpClient = PubSubServer.httpClientBuilder(options).build();
            } catch (AblyException ex) {
                throw new IllegalStateException("Failed to initialize Ably PubSubHttpClient", ex);
            }
        } else {
            this.httpClient = null;
        }
    }

    @Override
    public boolean isEnabled() {
        return httpClient != null;
    }

    @Override
    public AblyTokenRequestDto createTokenRequest(String clientId, String capabilityJson, long ttlMillis) {
        if (httpClient == null) {
            throw new RealtimeUnavailableException("Realtime collaboration is not configured on this server");
        }
        try {
            Auth.TokenParams params = new Auth.TokenParams();
            params.clientId = clientId;
            params.capability = capabilityJson;
            params.ttl = ttlMillis;

            Auth.TokenRequest tokenRequest = httpClient.auth.createTokenRequest(params, null);
            return new AblyTokenRequestDto(
                    tokenRequest.keyName,
                    tokenRequest.ttl,
                    tokenRequest.timestamp,
                    tokenRequest.capability,
                    tokenRequest.clientId,
                    tokenRequest.nonce,
                    tokenRequest.mac
            );
        } catch (AblyException ex) {
            log.error("Failed to sign Ably TokenRequest for clientId={}", clientId, ex);
            throw new RealtimeUnavailableException("Failed to issue realtime token", ex);
        }
    }

    @Override
    public void publish(String channelName, String eventName, Object payload) {
        if (httpClient == null) {
            log.debug("Ably disabled; skipping publish event={} channel={}", eventName, channelName);
            return;
        }
        try {
            String jsonPayload = (payload instanceof String str)
                    ? str
                    : objectMapper.writeValueAsString(payload);

            httpClient.channels.get(channelName).publish(eventName, jsonPayload);

        } catch (JacksonException ex) {
            log.error("Failed to serialize Ably payload for event={} channel={}", eventName, channelName, ex);
        } catch (AblyException ex) {
            log.warn("Failed to publish Ably event={} to channel={}: {}", eventName, channelName, ex.getMessage());
        }
    }

    @Override
    public void close() {
        if (httpClient != null) {
            try {
                httpClient.close();
            } catch (Exception ex) {
                log.debug("Error closing Ably PubSubHttpClient: {}", ex.getMessage());
            }
        }
    }
}
