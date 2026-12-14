package com.example.personal_management_app.note.realtime.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.note.realtime.dtos.AblyTokenRequestDto;
import com.example.personal_management_app.note.realtime.service.NoteRealtimeAuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/notes/{id}/realtime")
@RequiredArgsConstructor
public class NoteRealtimeController {

    private final NoteRealtimeAuthService realtimeAuthService;

    @PostMapping("/token")
    public ResponseEntity<RestApiResponse<AblyTokenRequestDto>> issueToken(@PathVariable UUID id) {
        return RestApiResponse.success(realtimeAuthService.issueTokenRequest(id), "Realtime token issued");
    }
}
