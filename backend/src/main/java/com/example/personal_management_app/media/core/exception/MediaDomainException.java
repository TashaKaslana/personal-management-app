package com.example.personal_management_app.media.core.exception;

public abstract class MediaDomainException extends RuntimeException {

    protected MediaDomainException(String message) {
        super(message);
    }

    protected MediaDomainException(String message, Throwable cause) {
        super(message, cause);
    }
}
