package com.example.personal_management_app.note.crdt.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtStateResponse;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtSyncRequest;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtSyncResponse;
import com.example.personal_management_app.note.crdt.service.NoteCrdtService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/notes/{id}/crdt")
@RequiredArgsConstructor
public class NoteCrdtController {

    private final NoteCrdtService noteCrdtService;

    @PostMapping("/sync")
    public ResponseEntity<RestApiResponse<NoteCrdtSyncResponse>> sync(
            @PathVariable UUID id,
            @RequestBody NoteCrdtSyncRequest request
    ) {
        return RestApiResponse.success(noteCrdtService.sync(id, request), "CRDT state synced");
    }

    @GetMapping("/state")
    public ResponseEntity<RestApiResponse<NoteCrdtStateResponse>> getState(@PathVariable UUID id) {
        return RestApiResponse.success(noteCrdtService.getState(id), "CRDT state retrieved");
    }
}
