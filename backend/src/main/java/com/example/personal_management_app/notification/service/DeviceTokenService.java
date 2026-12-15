package com.example.personal_management_app.notification.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.notification.dtos.RegisterDeviceTokenRequest;
import com.example.personal_management_app.notification.enums.DevicePlatform;
import com.example.personal_management_app.notification.exception.NotificationAccessDeniedException;
import com.example.personal_management_app.notification.infrastructure.persistence.entities.UserFcmToken;
import com.example.personal_management_app.notification.infrastructure.persistence.repositories.UserFcmTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceTokenService {

    private final UserFcmTokenRepository tokenRepository;
    private final CurrentUserProvider currentUserProvider;

    @Transactional
    public void registerToken(RegisterDeviceTokenRequest request) {
        UUID currentUserId = requireCurrentUserId();
        String trimmedToken = request.token().trim();
        OffsetDateTime now = OffsetDateTime.now();

        UserFcmToken entity = tokenRepository.findByToken(trimmedToken)
                .map(existing -> {
                    existing.setUserId(currentUserId);
                    existing.setDeviceId(trimToNull(request.deviceId()));
                    existing.setPlatform(request.platform() != null ? request.platform() : DevicePlatform.ANDROID);
                    existing.setDeviceName(trimToNull(request.deviceName()));
                    existing.setActive(true);
                    existing.setLastSeenAt(now);
                    return existing;
                })
                .orElseGet(() -> UserFcmToken.builder()
                        .id(UUID.randomUUID())
                        .userId(currentUserId)
                        .token(trimmedToken)
                        .deviceId(trimToNull(request.deviceId()))
                        .platform(request.platform() != null ? request.platform() : DevicePlatform.ANDROID)
                        .deviceName(trimToNull(request.deviceName()))
                        .active(true)
                        .lastSeenAt(now)
                        .build());

        tokenRepository.save(entity);
        log.debug("Registered FCM token for user {}", currentUserId);
    }

    @Transactional
    public void unregisterToken(String token) {
        UUID currentUserId = requireCurrentUserId();
        if (token == null || token.isBlank()) {
            return;
        }
        long deleted = tokenRepository.deleteByUserIdAndToken(currentUserId, token.trim());
        log.debug("Unregistered FCM token for user {} (removed={})", currentUserId, deleted);
    }

    @Transactional(readOnly = true)
    public List<String> findActiveTokens(UUID userId) {
        return tokenRepository.findByUserIdAndActiveTrue(userId).stream()
                .map(UserFcmToken::getToken)
                .toList();
    }

    @Transactional
    public int deactivateTokens(Collection<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return 0;
        }
        return tokenRepository.deactivateByTokens(tokens, OffsetDateTime.now());
    }

    private UUID requireCurrentUserId() {
        return currentUserProvider.getCurrentUserId()
                .filter(id -> !new UUID(0, 0).equals(id))
                .orElseThrow(() -> new NotificationAccessDeniedException("Authenticated user is required"));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
