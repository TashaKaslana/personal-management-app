package com.example.personal_management_app.admin.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.core.dtos.SetArchiveStatusRequest;
import com.example.personal_management_app.note.core.dtos.SetPinStatusRequest;
import com.example.personal_management_app.note.core.service.NoteService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/notes")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
public class AdminNoteController {

    private final NoteService noteService;

    @GetMapping
    public ResponseEntity<RestApiResponse<List<NoteDto>>> getAllNotes() {
        return RestApiResponse.success(noteService.findAllForAdmin(), "All notes retrieved successfully");
    }

    @PatchMapping("/{id}/pin")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<NoteDto>> setPinned(
            @PathVariable UUID id,
            @Valid @RequestBody SetPinStatusRequest request) {
        return RestApiResponse.success(
                noteService.setPinnedForAdmin(id, request.getPinned(), request.getVersion()),
                "Note pin status updated successfully");
    }

    @PatchMapping("/{id}/archive")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<NoteDto>> setArchived(
            @PathVariable UUID id,
            @Valid @RequestBody SetArchiveStatusRequest request) {
        return RestApiResponse.success(
                noteService.setArchivedForAdmin(id, request.getArchived(), request.getVersion()),
                "Note archive status updated successfully");
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<NoteDto>> moveToTrash(@PathVariable UUID id) {
        return RestApiResponse.success(noteService.deleteNoteForAdmin(id), "Note moved to trash successfully");
    }

    @org.springframework.web.bind.annotation.PostMapping("/{id}/restore")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<NoteDto>> restore(@PathVariable UUID id) {
        return RestApiResponse.success(noteService.restoreNoteForAdmin(id), "Note restored successfully");
    }

    @DeleteMapping("/{id}/permanent")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<Void>> deletePermanently(@PathVariable UUID id) {
        noteService.deleteNotePermanentlyForAdmin(id);
        return RestApiResponse.success("Note permanently deleted successfully");
    }
}
