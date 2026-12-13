package com.example.personal_management_app.note.realtime.gateway;

import com.example.personal_management_app.note.realtime.dtos.AblyTokenRequestDto;

public interface AblyGateway {
    boolean isEnabled();

    AblyTokenRequestDto createTokenRequest(String clientId, String capabilityJson, long ttlMillis);

    void publish(String channelName, String eventName, Object payload);
}
