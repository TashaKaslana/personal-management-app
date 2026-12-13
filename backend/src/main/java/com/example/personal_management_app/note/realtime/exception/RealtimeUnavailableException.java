package com.example.personal_management_app.note.realtime.exception;

public class RealtimeUnavailableException extends RuntimeException {
    public RealtimeUnavailableException(String message) {
        super(message);
    }

    public RealtimeUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
