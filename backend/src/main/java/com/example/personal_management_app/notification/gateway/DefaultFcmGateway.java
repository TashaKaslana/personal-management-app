package com.example.personal_management_app.notification.gateway;

import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.SendResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class DefaultFcmGateway implements FcmGateway {

    private static final int FCM_MULTICAST_LIMIT = 500;

    private final ObjectProvider<FirebaseMessaging> firebaseMessagingProvider;
    private final boolean fcmEnabled;

    public DefaultFcmGateway(
            ObjectProvider<FirebaseMessaging> firebaseMessagingProvider,
            @Value("${app.notifications.fcm.enabled:true}") boolean fcmEnabled) {
        this.firebaseMessagingProvider = firebaseMessagingProvider;
        this.fcmEnabled = fcmEnabled;
    }

    @Override
    public boolean isEnabled() {
        return fcmEnabled && firebaseMessagingProvider.getIfAvailable() != null;
    }

    @Override
    public FcmBatchResult sendMulticast(List<String> tokens, Map<String, String> data, boolean highPriority) {
        if (tokens == null || tokens.isEmpty() || !isEnabled()) {
            return FcmBatchResult.empty();
        }
        FirebaseMessaging messaging = firebaseMessagingProvider.getIfAvailable();
        if (messaging == null) {
            return FcmBatchResult.empty();
        }

        int totalSuccess = 0;
        int totalFailure = 0;
        List<String> invalidTokens = new ArrayList<>();

        AndroidConfig androidConfig = AndroidConfig.builder()
                .setPriority(highPriority ? AndroidConfig.Priority.HIGH : AndroidConfig.Priority.NORMAL)
                .build();

        for (int start = 0; start < tokens.size(); start += FCM_MULTICAST_LIMIT) {
            List<String> batch = tokens.subList(start, Math.min(start + FCM_MULTICAST_LIMIT, tokens.size()));
            MulticastMessage message = MulticastMessage.builder()
                    .addAllTokens(batch)
                    .putAllData(data)
                    .setAndroidConfig(androidConfig)
                    .build();

            try {
                BatchResponse response = messaging.sendEachForMulticast(message);
                totalSuccess += response.getSuccessCount();
                totalFailure += response.getFailureCount();

                List<SendResponse> responses = response.getResponses();
                for (int i = 0; i < responses.size(); i++) {
                    SendResponse sendResponse = responses.get(i);
                    if (!sendResponse.isSuccessful() && sendResponse.getException() != null) {
                        MessagingErrorCode errorCode = sendResponse.getException().getMessagingErrorCode();
                        if (errorCode == MessagingErrorCode.UNREGISTERED
                                || errorCode == MessagingErrorCode.INVALID_ARGUMENT) {
                            invalidTokens.add(batch.get(i));
                        } else {
                            log.warn("FCM delivery failed for token index {}: code={}, message={}",
                                    i, errorCode, sendResponse.getException().getMessage());
                        }
                    }
                }
            } catch (FirebaseMessagingException ex) {
                totalFailure += batch.size();
                log.error("FCM multicast request failed: code={}, message={}",
                        ex.getMessagingErrorCode(), ex.getMessage());
            }
        }

        return new FcmBatchResult(totalSuccess, totalFailure, invalidTokens);
    }
}
