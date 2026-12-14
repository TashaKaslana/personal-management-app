package com.example.personal_management_app.user.core.exception;

import com.example.personal_management_app.user.core.enums.UserError;

/**
 * Exception thrown when a Firebase ID token is invalid, expired, revoked, or missing required claims.
 */
public class InvalidFirebaseTokenException extends UserDomainException {
    public InvalidFirebaseTokenException() {
        super(UserError.USER_INVALID_FIREBASE_TOKEN);
    }

    public InvalidFirebaseTokenException(String details) {
        super(UserError.USER_INVALID_FIREBASE_TOKEN, details);
    }
}
