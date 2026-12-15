package com.example.personal_management_app.media.core.exception;

public class MediaNotFoundException extends MediaDomainException {

    public MediaNotFoundException(String mediaId) {
        super("Media asset not found: " + mediaId);
    }
}
