package com.example.personal_management_app.note.collaboration.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.note.collaboration.dtos.CollaboratorDto;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.service.NoteCollaborationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/notes/{id}/collaborators")
@RequiredArgsConstructor
public class NoteCollaboratorController {
    private final NoteCollaborationService collaboration;

    @GetMapping
    public ResponseEntity<RestApiResponse<List<CollaboratorDto>>> collaborators(@PathVariable UUID id) {
        return RestApiResponse.success(collaboration.collaborators(id), "Note collaborators retrieved");
    }

    @PutMapping("/{userId}")
    public ResponseEntity<RestApiResponse<CollaboratorDto>> setCollaborator(
            @PathVariable UUID id,
            @PathVariable UUID userId,
            @RequestParam CollaboratorRole role) {
        CollaboratorDto collaborator = collaboration.setCollaborator(id, userId, role);
        return RestApiResponse.success(collaborator, "Note collaborator saved");
    }

    @PostMapping("/me/accept")
    public ResponseEntity<RestApiResponse<CollaboratorDto>> acceptInvitation(@PathVariable UUID id) {
        CollaboratorDto collaborator = collaboration.acceptInvitation(id);
        return RestApiResponse.success(collaborator, "Note invitation accepted");
    }

    @PostMapping("/me/decline")
    public ResponseEntity<RestApiResponse<Void>> declineInvitation(@PathVariable UUID id) {
        collaboration.declineInvitation(id);
        return RestApiResponse.success("Note invitation declined");
    }

    @DeleteMapping("/me")
    public ResponseEntity<RestApiResponse<Void>> leaveNote(@PathVariable UUID id) {
        collaboration.leaveNote(id);
        return RestApiResponse.success("Left shared note");
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<RestApiResponse<Void>> removeCollaborator(@PathVariable UUID id, @PathVariable UUID userId) {
        collaboration.removeCollaborator(id, userId);
        return RestApiResponse.success("Note collaborator removed");
    }
}
