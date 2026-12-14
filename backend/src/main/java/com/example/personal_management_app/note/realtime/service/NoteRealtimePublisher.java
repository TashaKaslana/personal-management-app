package com.example.personal_management_app.note.realtime.service;

import com.example.personal_management_app.note.realtime.events.NoteAccessChangedEvent;
import com.example.personal_management_app.note.realtime.events.NoteCommittedEvent;
import com.example.personal_management_app.note.realtime.events.NoteCrdtCheckpointEvent;
import com.example.personal_management_app.note.realtime.gateway.AblyGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class NoteRealtimePublisher {

    public static final String EVENT_NOTE_COMMITTED = "note.committed";
    public static final String EVENT_ACCESS_CHANGED = "access.changed";
    public static final String EVENT_CRDT_CHECKPOINT = "crdt.checkpoint";
    private static final int MAX_INLINE_DELTA_BASE64_CHARS = 48 * 1024;

    private final AblyGateway ablyGateway;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNoteCommitted(NoteCommittedEvent event) {
        if (!ablyGateway.isEnabled()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("noteId", event.noteId().toString());
        payload.put("version", event.version());
        payload.put("updatedBy", event.updatedBy() != null ? event.updatedBy().toString() : null);
        payload.put("updatedAt", event.updatedAt() != null ? event.updatedAt().toString() : null);
        payload.put("contentHash", event.contentHash());

        ablyGateway.publish(NoteRealtimeChannels.noteChannel(event.noteId()), EVENT_NOTE_COMMITTED, payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccessChanged(NoteAccessChangedEvent event) {
        if (!ablyGateway.isEnabled()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("noteId", event.noteId().toString());
        payload.put("targetUserId", event.targetUserId().toString());
        payload.put("newRole", event.newRole() != null ? event.newRole().name() : null);
        payload.put("version", event.version());

        ablyGateway.publish(NoteRealtimeChannels.noteChannel(event.noteId()), EVENT_ACCESS_CHANGED, payload);
        ablyGateway.publish(NoteRealtimeChannels.userChannel(event.targetUserId()), EVENT_ACCESS_CHANGED, payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNoteCrdtCheckpoint(NoteCrdtCheckpointEvent event) {
        if (!ablyGateway.isEnabled()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("noteId", event.noteId().toString());
        payload.put("version", event.version());
        payload.put("updatedBy", event.updatedBy() != null ? event.updatedBy().toString() : null);
        payload.put("updatedAt", event.updatedAt() != null ? event.updatedAt().toString() : null);

        byte[] delta = event.appliedDelta();
        if (delta != null && delta.length > 0) {
            String deltaBase64 = Base64.getEncoder().encodeToString(delta);
            if (deltaBase64.length() <= MAX_INLINE_DELTA_BASE64_CHARS) {
                payload.put("deltaBase64", deltaBase64);
            } else {
                payload.put("checkpointUrl", "/notes/" + event.noteId() + "/crdt/state");
            }
        }

        ablyGateway.publish(NoteRealtimeChannels.noteChannel(event.noteId()), EVENT_CRDT_CHECKPOINT, payload);
    }
}
