package com.example.personal_management_app.note.realtime.dtos;

public record AblyTokenRequestDto(
        String keyName,
        long ttl,
        long timestamp,
        String capability,
        String clientId,
        String nonce,
        String mac
) {
}
