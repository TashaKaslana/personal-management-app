package com.example.personal_management_app.media.core.exception;

public class MediaStorageUnavailableException extends MediaDomainException {

    public MediaStorageUnavailableException(String message) {
        super(message);
    }

    public MediaStorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
