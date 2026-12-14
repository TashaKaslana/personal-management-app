package com.example.personal_management_app.user.core.service;

import com.example.personal_management_app.user.core.dtos.FirebaseUserInfo;
import com.example.personal_management_app.user.core.exception.InvalidFirebaseTokenException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class FirebaseAdminTokenVerifier implements FirebaseTokenVerifier {

    private final ObjectProvider<FirebaseAuth> firebaseAuthProvider;

    @Override
    public FirebaseUserInfo verify(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw new InvalidFirebaseTokenException("Token is blank");
        }

        FirebaseAuth firebaseAuth = firebaseAuthProvider.getIfAvailable();
        if (firebaseAuth == null) {
            throw new IllegalStateException("Firebase Admin SDK is not configured");
        }

        try {
            FirebaseToken decoded = firebaseAuth.verifyIdToken(idToken.trim());
            String uid = decoded.getUid();
            String email = decoded.getEmail();

            if (uid == null || uid.isBlank() || email == null || email.isBlank()) {
                throw new InvalidFirebaseTokenException("Missing required identity claims");
            }

            return new FirebaseUserInfo(
                    uid.trim(),
                    email.trim(),
                    decoded.isEmailVerified(),
                    decoded.getName(),
                    decoded.getPicture()
            );
        } catch (FirebaseAuthException | IllegalArgumentException ex) {
            log.debug("Firebase ID token verification failed: {}", ex.getMessage());
            throw new InvalidFirebaseTokenException();
        }
    }
}
