package com.example.personal_management_app.note.realtime.service;

import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.realtime.events.NoteAccessChangedEvent;
import com.example.personal_management_app.note.realtime.events.NoteCommittedEvent;
import com.example.personal_management_app.note.realtime.gateway.AblyGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoteRealtimePublisherTest {

    @Mock
    private AblyGateway ablyGateway;

    private NoteRealtimePublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new NoteRealtimePublisher(ablyGateway);
    }

    @Test
    @SuppressWarnings("unchecked")
    void onNoteCommitted_publishesToNoteChannel() {
        UUID noteId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        when(ablyGateway.isEnabled()).thenReturn(true);

        publisher.onNoteCommitted(new NoteCommittedEvent(noteId, 6L, actor, now, "abc123"));

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(ablyGateway).publish(eq("note:" + noteId), eq("note.committed"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue())
                .containsEntry("noteId", noteId.toString())
                .containsEntry("version", 6L)
                .containsEntry("updatedBy", actor.toString())
                .containsEntry("contentHash", "abc123");
    }

    @Test
    @SuppressWarnings("unchecked")
    void onAccessChanged_publishesToNoteAndUserChannels() {
        UUID noteId = UUID.randomUUID();
        UUID targetUser = UUID.randomUUID();
        when(ablyGateway.isEnabled()).thenReturn(true);

        publisher.onAccessChanged(new NoteAccessChangedEvent(noteId, targetUser, CollaboratorRole.VIEWER, 4L));

        ArgumentCaptor<Map<String, Object>> notePayload = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<Map<String, Object>> userPayload = ArgumentCaptor.forClass(Map.class);
        verify(ablyGateway).publish(eq("note:" + noteId), eq("access.changed"), notePayload.capture());
        verify(ablyGateway).publish(eq("user:" + targetUser), eq("access.changed"), userPayload.capture());
        assertThat(notePayload.getValue())
                .containsEntry("targetUserId", targetUser.toString())
                .containsEntry("newRole", "VIEWER")
                .containsEntry("version", 4L);
        assertThat(userPayload.getValue()).isEqualTo(notePayload.getValue());
    }

    @Test
    void skipsPublishingWhenAblyDisabled() {
        when(ablyGateway.isEnabled()).thenReturn(false);

        publisher.onNoteCommitted(new NoteCommittedEvent(UUID.randomUUID(), 1L, UUID.randomUUID(), OffsetDateTime.now(), "h"));
        publisher.onAccessChanged(new NoteAccessChangedEvent(UUID.randomUUID(), UUID.randomUUID(), null, 2L));

        verify(ablyGateway, never()).publish(any(), any(), any());
    }
}
