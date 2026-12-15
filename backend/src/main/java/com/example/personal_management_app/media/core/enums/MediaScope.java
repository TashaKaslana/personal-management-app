package com.example.personal_management_app.media.core.enums;

public enum MediaScope {
    AVATAR,
    NOTE_IMAGE,
    NOTE_THEME,
    NOTE_AUDIO;

    public boolean isNoteScoped() {
        return this != AVATAR;
    }
}
