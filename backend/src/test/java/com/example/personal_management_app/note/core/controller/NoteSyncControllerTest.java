package com.example.personal_management_app.note.core.controller;

import com.example.personal_management_app.core.config.SecurityConfig;
import com.example.personal_management_app.core.exception.GlobalExceptionHandler;
import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.core.exception.NoteSpecificExceptionHandler;
import com.example.personal_management_app.note.core.exception.StaleNoteVersionException;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.note.core.service.NoteTagService;
import com.example.personal_management_app.note.tag.infrastructure.mapstruct.TagMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = NoteController.class)
@Import({SecurityConfig.class, NoteSpecificExceptionHandler.class, GlobalExceptionHandler.class})
class NoteSyncControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NoteService noteService;

    @MockitoBean
    private NoteTagService noteTagService;

    @MockitoBean
    private TagMapper tagMapper;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void getAllNotes_shouldReturnUnauthorized_whenRequestHasNoBearerToken() throws Exception {
        mockMvc.perform(get("/notes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createNote_shouldUseIdempotencyKeyHeader_whenBodyIdIsOmitted() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();
        NoteDto dto = new NoteDto();
        dto.setId(idempotencyKey);
        dto.setTitle("Offline draft");
        dto.setVersion(0L);
        when(noteService.createNote(any(CreateNoteRequest.class))).thenReturn(dto);

        mockMvc.perform(post("/notes")
                        .with(authenticatedUser())
                        .header("Idempotency-Key", idempotencyKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Offline draft","content":"{}"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(idempotencyKey.toString()));

        ArgumentCaptor<CreateNoteRequest> captor = ArgumentCaptor.forClass(CreateNoteRequest.class);
        verify(noteService).createNote(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(idempotencyKey);
    }

    @Test
    void getAllNotes_shouldPassUpdatedAfterToService_whenProvided() throws Exception {
        OffsetDateTime cursor = OffsetDateTime.parse("2026-12-06T08:00:00Z");
        when(noteService.findAllActive(cursor)).thenReturn(List.of());

        mockMvc.perform(get("/notes")
                        .with(authenticatedUser())
                        .param("updatedAfter", cursor.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(noteService).findAllActive(cursor);
    }

    @Test
    void setNotePinned_shouldReturnConflict_whenVersionIsStale() throws Exception {
        UUID noteId = UUID.randomUUID();
        when(noteService.setPinned(noteId, true, 1L)).thenThrow(new StaleNoteVersionException());

        mockMvc.perform(patch("/notes/{id}/pin", noteId)
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pinned":true,"version":1}
                                """))
                .andExpect(status().isConflict());
    }

    private RequestPostProcessor authenticatedUser() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                UUID.randomUUID(), null, List.of()));
    }
}
