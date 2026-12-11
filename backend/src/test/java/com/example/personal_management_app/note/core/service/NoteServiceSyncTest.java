package com.example.personal_management_app.note.core.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.collaboration.service.NoteMembershipService;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.exception.StaleNoteVersionException;
import com.example.personal_management_app.note.core.infrastructure.mapstruct.NoteMapper;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.Note;
import com.example.personal_management_app.note.core.infrastructure.persistence.repositories.NoteRepository;
import com.example.personal_management_app.note.reminder.enums.ReminderRepeat;
import com.example.personal_management_app.note.tag.infrastructure.mapstruct.TagMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoteServiceSyncTest {

    @Mock
    private EntityManager entityManager;
    @Mock
    private NoteMembershipService memberships;
    @Mock
    private NoteRepository noteRepository;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private NoteTagService noteTagService;
    @Mock
    private NoteSearchTextExtractor noteSearchTextExtractor;
    @Mock
    private NoteMapper noteMapper;
    @Mock
    private TagMapper tagMapper;

    @InjectMocks
    private NoteService noteService;

    private UUID ownerId;

    @BeforeEach
    void setUp() {
        ownerId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(ownerId));
    }

    @Test
    void createNote_shouldReturnExistingNote_whenClientIdAlreadyExistsForOwner() {
        UUID clientId = UUID.randomUUID();
        Note existing = noteOwnedBy(clientId, ownerId, 2L);
        NoteDto expectedDto = new NoteDto();
        expectedDto.setId(clientId);
        expectedDto.setVersion(2L);

        CreateNoteRequest request = new CreateNoteRequest();
        request.setId(clientId);
        request.setTitle("Offline note");
        request.setContent("{}");

        when(noteRepository.findById(clientId)).thenReturn(Optional.of(existing));
        when(noteTagService.findTagsByNote(clientId)).thenReturn(List.of());
        when(tagMapper.toDtoList(List.of())).thenReturn(List.of());
        when(noteMapper.toDto(existing, List.of())).thenReturn(expectedDto);

        NoteDto result = noteService.createNote(request);

        assertThat(result.getId()).isEqualTo(clientId);
        assertThat(result.getVersion()).isEqualTo(2L);
        verify(entityManager, never()).persist(any());
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    void createNote_shouldThrowAccessDenied_whenClientIdBelongsToAnotherUser() {
        UUID clientId = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        Note existing = noteOwnedBy(clientId, otherUser, 0L);

        CreateNoteRequest request = new CreateNoteRequest();
        request.setId(clientId);
        request.setTitle("Hijack attempt");
        request.setContent("{}");

        when(noteRepository.findById(clientId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> noteService.createNote(request))
                .isInstanceOf(NoteAccessDeniedException.class);
        verify(entityManager, never()).persist(any());
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    void setPinned_shouldThrowStaleVersion_whenExpectedVersionDoesNotMatch() {
        UUID noteId = UUID.randomUUID();
        Note note = noteOwnedBy(noteId, ownerId, 3L);
        when(noteRepository.findById(noteId)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> noteService.setPinned(noteId, true, 2L))
                .isInstanceOf(StaleNoteVersionException.class);
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    void setArchived_shouldThrowStaleVersion_whenExpectedVersionDoesNotMatch() {
        UUID noteId = UUID.randomUUID();
        Note note = noteOwnedBy(noteId, ownerId, 3L);
        when(noteRepository.findById(noteId)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> noteService.setArchived(noteId, true, 1L))
                .isInstanceOf(StaleNoteVersionException.class);
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    void setReminder_shouldThrowStaleVersion_whenExpectedVersionDoesNotMatch() {
        UUID noteId = UUID.randomUUID();
        Note note = noteOwnedBy(noteId, ownerId, 4L);
        when(noteRepository.findById(noteId)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> noteService.setReminder(noteId, OffsetDateTime.now().plusHours(1), ReminderRepeat.ONCE, 3L))
                .isInstanceOf(StaleNoteVersionException.class);
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    void clearReminder_shouldThrowStaleVersion_whenExpectedVersionDoesNotMatch() {
        UUID noteId = UUID.randomUUID();
        Note note = noteOwnedBy(noteId, ownerId, 4L);
        when(noteRepository.findById(noteId)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> noteService.clearReminder(noteId, 2L))
                .isInstanceOf(StaleNoteVersionException.class);
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    void findAllActive_shouldQueryDeltaRepository_whenUpdatedAfterIsProvided() {
        OffsetDateTime cursor = OffsetDateTime.now().minusMinutes(5);
        when(noteRepository.findAllActiveUpdatedAfter(ownerId, cursor)).thenReturn(List.of());

        List<NoteDto> result = noteService.findAllActive(cursor);

        assertThat(result).isEmpty();
        verify(noteRepository).findAllActiveUpdatedAfter(ownerId, cursor);
        verify(noteRepository, never()).findAllActive(any());
    }

    private Note noteOwnedBy(UUID id, UUID creator, long version) {
        Note note = new Note();
        note.setId(id);
        note.setVersion(version);
        ReflectionTestUtils.setField(note, "createdBy", creator);
        return note;
    }
}
