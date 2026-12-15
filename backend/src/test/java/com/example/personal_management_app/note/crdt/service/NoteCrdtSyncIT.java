package com.example.personal_management_app.note.crdt.service;

import com.example.personal_management_app.TestcontainersConfiguration;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.service.NoteCollaborationService;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.core.dtos.UpdateNoteRequest;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtStateResponse;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtSyncRequest;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtSyncResponse;
import org.automerge.AmValue;
import org.automerge.ChangeHash;
import org.automerge.Document;
import org.automerge.ExpandMark;
import org.automerge.ObjectId;
import org.automerge.Transaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NoteCrdtSyncIT {

    @Autowired NoteService noteService;
    @Autowired NoteCollaborationService collaborationService;
    @Autowired NoteCrdtService noteCrdtService;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper jsonMapper;

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void concurrentCrdtSyncFromOwnerAndEditorMergesSameBlockAndUpdatesSearchText() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID editor = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        insertUsers(owner, editor, viewer, outsider);

        signIn(owner);
        CreateNoteRequest create = new CreateNoteRequest();
        create.setTitle("Shared CRDT Note");
        create.setContent("""
                {"version":2,"titleSpans":[],"blocks":[{"type":"Text","id":"b1","text":"Hello world","heading":"Normal","spans":[]}]}
                """.trim());
        UUID noteId = noteService.createNote(create).getId();

        // Initially crdt_state is NULL until lazily initialized
        byte[] initialCrdtColumn = jdbc.queryForObject(
                "select crdt_state from notes where id = ?", byte[].class, noteId);
        assertThat(initialCrdtColumn).isNull();

        collaborationService.setCollaborator(noteId, editor, CollaboratorRole.EDITOR);
        collaborationService.setCollaborator(noteId, viewer, CollaboratorRole.VIEWER);

        signIn(editor);
        collaborationService.acceptInvitation(noteId);
        signIn(viewer);
        collaborationService.acceptInvitation(noteId);

        // Outsider cannot read state
        signIn(outsider);
        assertThatThrownBy(() -> noteCrdtService.getState(noteId))
                .isInstanceOf(NoteNotFoundException.class);

        // Viewer can read state (triggers lazy bootstrap), but cannot push sync
        signIn(viewer);
        NoteCrdtStateResponse stateResp = noteCrdtService.getState(noteId);
        assertThat(stateResp.crdtStateBase64()).isNotBlank();
        byte[] baseBytes = Base64.getDecoder().decode(stateResp.crdtStateBase64());

        assertThatThrownBy(() -> noteCrdtService.sync(noteId, new NoteCrdtSyncRequest(stateResp.crdtStateBase64(), null)))
                .isInstanceOf(NoteAccessDeniedException.class);

        // Build two divergent offline edits on the exact same text block "b1"
        byte[] ownerDelta;
        Document ownerDoc = Document.load(baseBytes);
        try {
            ChangeHash[] before = ownerDoc.getHeads();
            ObjectId textObj = firstBlockTextId(ownerDoc);
            try (Transaction tx = ownerDoc.startTransaction()) {
                // Owner bolds "world" [6, 11) and prepends "Quick " at index 0
                tx.mark(textObj, 6L, 11L, NoteCrdtProjector.MARK_BOLD, true, ExpandMark.AFTER);
                tx.spliceText(textObj, 0L, 0L, "Quick ");
                tx.commit();
            }
            ownerDelta = ownerDoc.encodeChangesSince(before);
        } finally {
            ownerDoc.free();
        }

        byte[] editorDelta;
        Document editorDoc = Document.load(baseBytes);
        try {
            ChangeHash[] before = editorDoc.getHeads();
            ObjectId textObj = firstBlockTextId(editorDoc);
            try (Transaction tx = editorDoc.startTransaction()) {
                // Editor appends Vietnamese search phrase at end of "Hello world"
                tx.spliceText(textObj, 11L, 0L, "! Tìm kiếm tiếng Việt");
                tx.commit();
            }
            editorDelta = editorDoc.encodeChangesSince(before);
        } finally {
            editorDoc.free();
        }

        // Push both syncs concurrently to verify PESSIMISTIC_WRITE serialization
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<NoteCrdtSyncResponse> ownerFuture = pool.submit(() -> {
                signIn(owner);
                ready.countDown();
                go.await();
                try {
                    return noteCrdtService.sync(
                            noteId,
                            new NoteCrdtSyncRequest(Base64.getEncoder().encodeToString(ownerDelta), null)
                    );
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            Future<NoteCrdtSyncResponse> editorFuture = pool.submit(() -> {
                signIn(editor);
                ready.countDown();
                go.await();
                try {
                    return noteCrdtService.sync(
                            noteId,
                            new NoteCrdtSyncRequest(Base64.getEncoder().encodeToString(editorDelta), null)
                    );
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            ready.await();
            go.countDown();

            NoteCrdtSyncResponse resp1 = ownerFuture.get();
            NoteCrdtSyncResponse resp2 = editorFuture.get();
            assertThat(resp1.version()).isNotEqualTo(resp2.version());
        } finally {
            pool.shutdownNow();
        }

        // Verify final merged projection on the server
        signIn(owner);
        NoteDto merged = noteService.getNoteById(noteId);
        JsonNode contentJson = jsonMapper.readTree(merged.getContent());
        JsonNode block0 = contentJson.get("blocks").get(0);
        assertThat(block0.get("text").asString()).isEqualTo("Quick Hello world! Tìm kiếm tiếng Việt");

        // Verify bold span shifted from [6, 11) -> [12, 17) ("world")
        JsonNode spans = block0.get("spans");
        assertThat(spans.size()).isEqualTo(1);
        assertThat(spans.get(0).get("start").asInt()).isEqualTo(12);
        assertThat(spans.get(0).get("end").asInt()).isEqualTo(17);
        assertThat(spans.get(0).get("bold").asBoolean()).isTrue();

        // Verify derived search_text finds both users' edits immediately
        assertThat(noteService.searchActive("Tìm kiếm")).extracting(NoteDto::getId).containsExactly(noteId);
        assertThat(noteService.searchActive("Quick")).extracting(NoteDto::getId).containsExactly(noteId);

        // Verify revoked editor gets 403 on CRDT sync
        collaborationService.removeCollaborator(noteId, editor);
        signIn(editor);
        assertThatThrownBy(() -> noteCrdtService.sync(
                noteId,
                new NoteCrdtSyncRequest(Base64.getEncoder().encodeToString(editorDelta), null)
        )).isInstanceOf(NoteAccessDeniedException.class);
    }

    @Test
    void legacyUpdateNoteInvalidatesCrdtStateSoNextReadRebuildsFromLatestContent() {
        UUID owner = UUID.randomUUID();
        insertUsers(owner);
        signIn(owner);

        CreateNoteRequest create = new CreateNoteRequest();
        create.setTitle("Initial Title");
        create.setContent("""
                {"version":2,"titleSpans":[],"blocks":[{"type":"Text","id":"b1","text":"Old text","heading":"Normal","spans":[]}]}
                """.trim());
        UUID noteId = noteService.createNote(create).getId();

        // Initialize CRDT state
        NoteCrdtStateResponse firstState = noteCrdtService.getState(noteId);
        assertThat(firstState.crdtStateBase64()).isNotBlank();

        // Legacy PUT updates title & content -> invalidates crdt_state
        UpdateNoteRequest legacyUpdate = new UpdateNoteRequest();
        legacyUpdate.setTitle("Legacy Override");
        legacyUpdate.setContent("""
                {"version":2,"titleSpans":[],"blocks":[{"type":"Text","id":"b1","text":"Fresh legacy text","heading":"Normal","spans":[]}]}
                """.trim());
        legacyUpdate.setVersion(noteService.getNoteById(noteId).getVersion());
        noteService.updateNote(noteId, legacyUpdate);

        byte[] afterLegacyPut = jdbc.queryForObject(
                "select crdt_state from notes where id = ?", byte[].class, noteId);
        assertThat(afterLegacyPut).isNull();

        // Next CRDT state read lazily rebuilds from the legacy PUT content
        NoteCrdtStateResponse rebuilt = noteCrdtService.getState(noteId);
        Document doc = Document.load(Base64.getDecoder().decode(rebuilt.crdtStateBase64()));
        try {
            AmValue.Text titleVal = (AmValue.Text) doc.get(ObjectId.ROOT, NoteCrdtProjector.KEY_TITLE).orElseThrow();
            assertThat(doc.text(titleVal.getId()).orElse("")).isEqualTo("Legacy Override");
            assertThat(doc.text(firstBlockTextId(doc)).orElse("")).isEqualTo("Fresh legacy text");
        } finally {
            doc.free();
        }
    }

    private ObjectId firstBlockTextId(Document doc) {
        AmValue.List blocksList = (AmValue.List) doc.get(ObjectId.ROOT, NoteCrdtProjector.KEY_BLOCKS).orElseThrow();
        AmValue[] items = doc.listItems(blocksList.getId()).orElseThrow();
        AmValue.Map block0 = (AmValue.Map) items[0];
        AmValue.Text textVal = (AmValue.Text) doc.get(block0.getId(), NoteCrdtProjector.KEY_TEXT).orElseThrow();
        return textVal.getId();
    }

    private void insertUsers(UUID... ids) {
        for (UUID id : ids) {
            jdbc.update("""
                    insert into users (id, created_at, updated_at, name, username, email, password_hash)
                    values (?, now(), now(), ?, ?, ?, 'unused')
                    """, id, "User-" + id.toString().substring(0, 6), id.toString(), id + "@example.org");
        }
    }

    private void signIn(UUID id) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(id, null, List.of()));
    }
}
