package com.example.personal_management_app.media.core.exception;

public class MediaNotReadyException extends MediaDomainException {

    public MediaNotReadyException(String mediaId) {
        super("Media asset is not ready yet: " + mediaId);
    }
}
