package com.example.personal_management_app.note.realtime.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.collaboration.enums.NoteAccessRole;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.note.realtime.config.AblyProperties;
import com.example.personal_management_app.note.realtime.dtos.AblyTokenRequestDto;
import com.example.personal_management_app.note.realtime.exception.RealtimeUnavailableException;
import com.example.personal_management_app.note.realtime.gateway.DefaultAblyGateway;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoteRealtimeAuthServiceTest {

    @Mock
    private NoteService noteService;
    @Mock
    private CurrentUserProvider currentUserProvider;

    private AblyProperties properties;
    private NoteRealtimeAuthService authService;

    private ObjectMapper objectMapper = JsonMapper.builder()
        .findAndAddModules()
        .build();

    @BeforeEach
    void setUp() {
        properties = new AblyProperties();
        properties.setApiKey("testApp.testKey:testSecret1234567890");
        properties.setTokenTtlSeconds(900);
        DefaultAblyGateway gateway = new DefaultAblyGateway(properties, objectMapper);
        authService = new NoteRealtimeAuthService(noteService, currentUserProvider, gateway, properties);
    }

    @Test
    void issueTokenRequest_ownerGetsPublishCapabilityAndValidHmac() {
        UUID actor = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actor));
        when(noteService.resolveActiveAccessRole(noteId)).thenReturn(NoteAccessRole.OWNER);

        AblyTokenRequestDto token = authService.issueTokenRequest(noteId);

        assertThat(token.keyName()).isEqualTo("testApp.testKey");
        assertThat(token.clientId()).isEqualTo(actor.toString());
        assertThat(token.ttl()).isEqualTo(900_000L);
        assertThat(token.nonce()).isNotBlank();
        assertThat(token.mac()).isNotBlank();
        assertThat(token.capability())
                .contains("\"note:" + noteId + "\":[\"history\",\"presence\",\"publish\",\"subscribe\"]")
                .contains("\"user:" + actor + "\":[\"subscribe\"]");
    }

    @Test
    void issueTokenRequest_editorGetsPublishCapability() {
        UUID actor = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actor));
        when(noteService.resolveActiveAccessRole(noteId)).thenReturn(NoteAccessRole.EDITOR);

        AblyTokenRequestDto token = authService.issueTokenRequest(noteId);

        assertThat(token.capability())
                .contains("\"note:" + noteId + "\":[\"history\",\"presence\",\"publish\",\"subscribe\"]");
    }

    @Test
    void issueTokenRequest_viewerDoesNotGetPublishCapability() {
        UUID actor = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actor));
        when(noteService.resolveActiveAccessRole(noteId)).thenReturn(NoteAccessRole.VIEWER);

        AblyTokenRequestDto token = authService.issueTokenRequest(noteId);

        assertThat(token.capability())
                .contains("\"note:" + noteId + "\":[\"history\",\"presence\",\"subscribe\"]")
                .doesNotContain("\"publish\"");
    }

    @Test
    void issueTokenRequest_propagatesNotFoundForUnauthorizedOrTrashedNote() {
        UUID actor = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actor));
        when(noteService.resolveActiveAccessRole(noteId)).thenThrow(new NoteNotFoundException(noteId.toString()));

        assertThatThrownBy(() -> authService.issueTokenRequest(noteId))
                .isInstanceOf(NoteNotFoundException.class);
    }

    @Test
    void issueTokenRequest_rejectsAnonymousCaller() {
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.issueTokenRequest(noteId))
                .isInstanceOf(NoteAccessDeniedException.class);
    }

    @Test
    void issueTokenRequest_throwsServiceUnavailableWhenAblyKeyBlank() {
        AblyProperties disabledProps = new AblyProperties();
        disabledProps.setApiKey("");
        NoteRealtimeAuthService disabledService = new NoteRealtimeAuthService(
                noteService, currentUserProvider, new DefaultAblyGateway(disabledProps, objectMapper), disabledProps
        );
        UUID actor = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actor));
        when(noteService.resolveActiveAccessRole(noteId)).thenReturn(NoteAccessRole.OWNER);

        assertThatThrownBy(() -> disabledService.issueTokenRequest(noteId))
                .isInstanceOf(RealtimeUnavailableException.class);
    }
}
