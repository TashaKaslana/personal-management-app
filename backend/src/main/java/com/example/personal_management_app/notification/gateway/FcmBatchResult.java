package com.example.personal_management_app.notification.gateway;

import java.util.List;

public record FcmBatchResult(
        int successCount,
        int failureCount,
        List<String> invalidTokens
) {
    public static FcmBatchResult empty() {
        return new FcmBatchResult(0, 0, List.of());
    }
}
