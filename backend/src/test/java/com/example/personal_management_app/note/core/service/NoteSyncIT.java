package com.example.personal_management_app.note.core.service;

import com.example.personal_management_app.TestcontainersConfiguration;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.exception.StaleNoteVersionException;
import com.example.personal_management_app.note.reminder.enums.ReminderRepeat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NoteSyncIT {

    @Autowired
    private NoteService noteService;

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createNote_shouldHonorClientUuidBeIdempotentAndBlockForeignUserCollision() {
        UUID owner = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        UUID clientId = UUID.randomUUID();

        signIn(owner);
        CreateNoteRequest first = new CreateNoteRequest();
        first.setId(clientId);
        first.setTitle("Offline Note");
        first.setContent("{}");

        NoteDto created = noteService.createNote(first);
        assertThat(created.getId()).isEqualTo(clientId);
        assertThat(created.getVersion()).isZero();
        assertThat(created.getTitle()).isEqualTo("Offline Note");

        // Idempotent retry by the same owner returns the existing note without duplicating or bumping version.
        CreateNoteRequest retry = new CreateNoteRequest();
        retry.setId(clientId);
        retry.setTitle("Retry Payload");
        retry.setContent("{}");

        NoteDto retried = noteService.createNote(retry);
        assertThat(retried.getId()).isEqualTo(clientId);
        assertThat(retried.getTitle()).isEqualTo("Offline Note");
        assertThat(retried.getVersion()).isZero();
        assertThat(noteService.findAllActive()).hasSize(1);

        // Creating without client ID still generates a server UUID.
        CreateNoteRequest serverIdReq = new CreateNoteRequest();
        serverIdReq.setTitle("Server Generated");
        serverIdReq.setContent("{}");
        NoteDto serverCreated = noteService.createNote(serverIdReq);
        assertThat(serverCreated.getId()).isNotNull().isNotEqualTo(clientId);

        // Another user reusing the same UUID is rejected and cannot read or overwrite the owner's note.
        signIn(otherUser);
        CreateNoteRequest foreignCollision = new CreateNoteRequest();
        foreignCollision.setId(clientId);
        foreignCollision.setTitle("Malicious");
        foreignCollision.setContent("{}");
        assertThatThrownBy(() -> noteService.createNote(foreignCollision))
                .isInstanceOf(NoteAccessDeniedException.class);
    }

    @Test
    void createNotesBulk_shouldSupportClientUuidsAndDeduplicateRetries() {
        UUID owner = UUID.randomUUID();
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        signIn(owner);

        CreateNoteRequest req1 = new CreateNoteRequest();
        req1.setId(id1);
        req1.setTitle("Bulk 1");
        req1.setContent("{}");

        CreateNoteRequest req2 = new CreateNoteRequest();
        req2.setId(id2);
        req2.setTitle("Bulk 2");
        req2.setContent("{}");

        List<NoteDto> results = noteService.createNotes(List.of(req1, req2, req1));
        assertThat(results).extracting(NoteDto::getId).containsExactly(id1, id2, id1);
        assertThat(noteService.findAllActive()).hasSize(2);
    }

    @Test
    void lifecycleEndpoints_shouldEnforceOptionalVersionAndDeltaSyncShouldFilterByUpdatedAfter() {
        UUID owner = UUID.randomUUID();
        signIn(owner);

        CreateNoteRequest req = new CreateNoteRequest();
        req.setTitle("Lifecycle");
        req.setContent("{}");
        NoteDto created = noteService.createNote(req);
        OffsetDateTime afterCreate = created.getUpdatedAt();

        // Matching version succeeds and increments version.
        NoteDto pinned = noteService.setPinned(created.getId(), true, created.getVersion());
        assertThat(pinned.isPinned()).isTrue();
        assertThat(pinned.getVersion()).isGreaterThan(created.getVersion());

        // Stale version fails with StaleNoteVersionException.
        assertThatThrownBy(() -> noteService.setArchived(created.getId(), true, created.getVersion()))
                .isInstanceOf(StaleNoteVersionException.class);

        // Matching version for archive, reminder, and clear reminder succeeds.
        NoteDto archived = noteService.setArchived(created.getId(), true, pinned.getVersion());
        assertThat(archived.getArchivedAt()).isNotNull();

        NoteDto reminded = noteService.setReminder(
                created.getId(), OffsetDateTime.now().plusHours(2), ReminderRepeat.DAILY, archived.getVersion());
        assertThat(reminded.getReminderAt()).isNotNull();

        NoteDto cleared = noteService.clearReminder(created.getId(), reminded.getVersion());
        assertThat(cleared.getReminderAt()).isNull();

        // Delta sync returns the updated note for cursor before the latest update, and empty for cursor after it.
        assertThat(noteService.findAllActive(afterCreate))
                .extracting(NoteDto::getId)
                .containsExactly(created.getId());
        assertThat(noteService.findAllActive(cleared.getUpdatedAt().plusSeconds(1))).isEmpty();
    }

    private void signIn(UUID user) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }
}
