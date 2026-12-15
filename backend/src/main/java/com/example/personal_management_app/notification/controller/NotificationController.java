package com.example.personal_management_app.notification.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.notification.dtos.NotificationDto;
import com.example.personal_management_app.notification.dtos.RegisterDeviceTokenRequest;
import com.example.personal_management_app.notification.dtos.UnreadCountDto;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.service.DeviceTokenService;
import com.example.personal_management_app.notification.service.NotificationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final DeviceTokenService deviceTokenService;
    private final NotificationService notificationService;

    @PostMapping("/devices")
    public ResponseEntity<RestApiResponse<Void>> registerDeviceToken(
            @Valid @RequestBody RegisterDeviceTokenRequest request) {
        deviceTokenService.registerToken(request);
        return RestApiResponse.success("FCM device token registered");
    }

    @DeleteMapping("/devices")
    public ResponseEntity<RestApiResponse<Void>> unregisterDeviceToken(@RequestParam String token) {
        deviceTokenService.unregisterToken(token);
        return RestApiResponse.success("FCM device token unregistered");
    }

    @GetMapping
    public ResponseEntity<RestApiResponse<List<NotificationDto>>> getMyNotifications(
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(required = false) NotificationCategory category,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<NotificationDto> page = notificationService.getMyNotifications(unreadOnly, category, pageable);
        return RestApiResponse.success(page, "Notifications retrieved successfully");
    }

    @GetMapping("/unread-count")
    public ResponseEntity<RestApiResponse<UnreadCountDto>> getUnreadCount() {
        return RestApiResponse.success(notificationService.getUnreadCount(), "Unread count retrieved");
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<RestApiResponse<NotificationDto>> markAsRead(@PathVariable UUID id) {
        return RestApiResponse.success(notificationService.markAsRead(id), "Notification marked as read");
    }

    @PatchMapping("/read-all")
    public ResponseEntity<RestApiResponse<Void>> markAllAsRead() {
        notificationService.markAllAsRead();
        return RestApiResponse.success("All notifications marked as read");
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<RestApiResponse<Void>> deleteNotification(@PathVariable UUID id) {
        notificationService.deleteNotification(id);
        return RestApiResponse.success("Notification deleted");
    }
}
