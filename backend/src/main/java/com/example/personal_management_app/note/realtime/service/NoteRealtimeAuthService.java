package com.example.personal_management_app.note.realtime.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.collaboration.enums.NoteAccessRole;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.note.realtime.config.AblyProperties;
import com.example.personal_management_app.note.realtime.dtos.AblyTokenRequestDto;
import com.example.personal_management_app.note.realtime.gateway.AblyGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteRealtimeAuthService {

    private final NoteService noteService;
    private final CurrentUserProvider currentUserProvider;
    private final AblyGateway ablyGateway;
    private final AblyProperties ablyProperties;

    public AblyTokenRequestDto issueTokenRequest(UUID noteId) {
        UUID actor = currentUserProvider.getCurrentUserId()
                .filter(id -> !new UUID(0, 0).equals(id))
                .orElseThrow(() -> new NoteAccessDeniedException("Sign in to access realtime collaboration"));

        NoteAccessRole role = noteService.resolveActiveAccessRole(noteId);
        String capabilityJson = buildCapabilityJson(noteId, actor, role);
        long ttlMillis = Math.max(60L, ablyProperties.getTokenTtlSeconds()) * 1000L;

        return ablyGateway.createTokenRequest(actor.toString(), capabilityJson, ttlMillis);
    }

    static String buildCapabilityJson(UUID noteId, UUID actor, NoteAccessRole role) {
        String noteChannel = NoteRealtimeChannels.noteChannel(noteId);
        String userChannel = NoteRealtimeChannels.userChannel(actor);
        String noteOps = (role == NoteAccessRole.OWNER || role == NoteAccessRole.EDITOR)
                ? "[\"history\",\"presence\",\"publish\",\"subscribe\"]"
                : "[\"history\",\"presence\",\"subscribe\"]";
        return "{\"" + noteChannel + "\":" + noteOps + ",\"" + userChannel + "\":[\"subscribe\"]}";
    }
}
