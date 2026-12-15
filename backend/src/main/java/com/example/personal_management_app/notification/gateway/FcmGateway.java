package com.example.personal_management_app.notification.gateway;

import java.util.List;
import java.util.Map;

public interface FcmGateway {
    boolean isEnabled();

    FcmBatchResult sendMulticast(List<String> tokens, Map<String, String> data, boolean highPriority);
}
