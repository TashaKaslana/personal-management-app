package com.example.personal_management_app.notification.dtos;

import com.example.personal_management_app.notification.enums.DevicePlatform;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterDeviceTokenRequest(
        @NotBlank(message = "FCM token is required")
        @Size(max = 4096, message = "FCM token is too long")
        String token,

        @Size(max = 128, message = "Device ID is too long")
        String deviceId,

        DevicePlatform platform,

        @Size(max = 120, message = "Device name is too long")
        String deviceName
) {
}
