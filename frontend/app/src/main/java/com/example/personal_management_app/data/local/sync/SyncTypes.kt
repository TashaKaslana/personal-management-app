package com.example.personal_management_app.data.local.sync

enum class SyncDomain(val priority: Int) {
    TAG(10),
    NOTIFICATION(15),
    NOTE(20),
    MEDIA(25),
    SETTING(30),
    USER(40),
    FEEDBACK(50)
}

enum class SyncOperation {
    CREATE,
    UPDATE,
    DELETE,
    RESTORE,
    DELETE_FOREVER,
    PIN,
    ARCHIVE,
    REMINDER,
    EMPTY_TRASH
}

enum class SyncStatus {
    PENDING,
    IN_PROGRESS,
    FAILED,
    CONFLICT
}

enum class SyncState {
    SYNCED,
    PENDING_CREATE,
    PENDING_UPDATE,
    PENDING_DELETE,
    CONFLICT
}
