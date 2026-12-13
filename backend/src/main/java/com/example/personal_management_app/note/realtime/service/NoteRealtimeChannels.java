package com.example.personal_management_app.note.realtime.service;

import java.util.UUID;

public final class NoteRealtimeChannels {
    private NoteRealtimeChannels() {
    }

    public static String noteChannel(UUID noteId) {
        return "note:" + noteId;
    }

    public static String userChannel(UUID userId) {
        return "user:" + userId;
    }
}
