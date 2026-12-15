package com.example.personal_management_app.media.core.exception;

public class MediaAccessDeniedException extends MediaDomainException {

    public MediaAccessDeniedException(String message) {
        super(message);
    }
}
