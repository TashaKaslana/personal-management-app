package com.example.personal_management_app.note.crdt.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.service.NoteMembershipService;
import com.example.personal_management_app.note.core.enums.NoteError;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.exception.NoteDomainException;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.Note;
import com.example.personal_management_app.note.core.infrastructure.persistence.repositories.NoteRepository;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtStateResponse;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtSyncRequest;
import com.example.personal_management_app.note.crdt.dtos.NoteCrdtSyncResponse;
import com.example.personal_management_app.note.realtime.events.NoteCrdtCheckpointEvent;
import lombok.RequiredArgsConstructor;
import org.automerge.ChangeHash;
import org.automerge.Document;
import org.automerge.SyncState;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * Server-side Automerge CRDT merge and state service.
 * Serializes concurrent syncs per note via {@code PESSIMISTIC_WRITE} row lock,
 * applies incoming binary deltas, persists compacted {@code crdt_state}, rebuilds
 * relational/JSONB/search projections, and emits an after-commit {@code crdt.checkpoint}.
 */
@Service
@RequiredArgsConstructor
public class NoteCrdtService {

    public static final int MAX_CRDT_STATE_BYTES = 2 * 1024 * 1024; // 2 MB guardrail

    private final NoteRepository noteRepository;
    private final NoteMembershipService memberships;
    private final CurrentUserProvider currentUserProvider;
    private final NoteCrdtProjector projector;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Merges incoming CRDT changes (or SyncState message) into the authoritative server
     * Automerge document for {@code noteId}. Requires OWNER or EDITOR access.
     */
    @Transactional
    public NoteCrdtSyncResponse sync(UUID noteId, NoteCrdtSyncRequest request) {
        UUID actor = getActorOrThrow();
        if (request == null || (isBlank(request.changesBase64()) && isBlank(request.syncMessageBase64()))) {
            throw new NoteDomainException(NoteError.INVALID_CRDT_PAYLOAD, "Either changesBase64 or syncMessageBase64 must be provided");
        }

        byte[] incomingChanges = decodeBase64IfPresent(request.changesBase64(), "changesBase64");
        byte[] incomingSyncMsg = decodeBase64IfPresent(request.syncMessageBase64(), "syncMessageBase64");

        Note note = noteRepository.findByIdForUpdate(noteId)
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));

        boolean owner = actor.equals(note.getCreatedBy());
        if (!owner && (note.getDeletedAt() != null || !memberships.hasRole(noteId, actor, CollaboratorRole.EDITOR))) {
            throw new NoteAccessDeniedException("Syncing CRDT edits requires editor access");
        }

        Document doc = loadOrBootstrap(note);
        try {
            ChangeHash[] headsBefore = doc.getHeads();

            if (incomingChanges != null && incomingChanges.length > 0) {
                try {
                    doc.applyEncodedChanges(incomingChanges);
                } catch (RuntimeException ex) {
                    throw new NoteDomainException(NoteError.INVALID_CRDT_PAYLOAD, "Invalid Automerge changes payload: " + ex.getMessage());
                }
            }

            String replySyncMsgBase64 = null;
            if (incomingSyncMsg != null && incomingSyncMsg.length > 0) {
                SyncState syncState = new SyncState();
                try {
                    doc.receiveSyncMessage(syncState, incomingSyncMsg);
                    byte[] reply = doc.generateSyncMessage(syncState).orElse(null);
                    if (reply != null && reply.length > 0) {
                        replySyncMsgBase64 = Base64.getEncoder().encodeToString(reply);
                    }
                } catch (RuntimeException ex) {
                    throw new NoteDomainException(NoteError.INVALID_CRDT_PAYLOAD, "Invalid Automerge sync message: " + ex.getMessage());
                } finally {
                    syncState.free();
                }
            }

            byte[] savedState = doc.save();
            if (savedState.length > MAX_CRDT_STATE_BYTES) {
                throw new NoteDomainException(NoteError.INVALID_CRDT_PAYLOAD, "Note CRDT state exceeds maximum allowed size of 2 MB");
            }

            byte[] appliedDelta = doc.encodeChangesSince(headsBefore);
            OffsetDateTime now = OffsetDateTime.now();

            note.setCrdtState(savedState);
            note.setCrdtUpdatedAt(now);
            projector.applyProjectionToNote(doc, note);

            Note savedNote = noteRepository.saveAndFlush(note);

            eventPublisher.publishEvent(new NoteCrdtCheckpointEvent(
                    savedNote.getId(),
                    savedNote.getVersion(),
                    actor,
                    savedNote.getCrdtUpdatedAt(),
                    appliedDelta
            ));

            return new NoteCrdtSyncResponse(
                    savedNote.getId(),
                    savedNote.getVersion(),
                    Base64.getEncoder().encodeToString(savedState),
                    replySyncMsgBase64,
                    savedNote.getTitle(),
                    savedNote.getContent(),
                    savedNote.getCrdtUpdatedAt()
            );
        } finally {
            doc.free();
        }
    }

    /**
     * Returns the full compacted Automerge CRDT state for {@code noteId}, lazily initializing
     * {@code crdt_state} from the note's existing JSONB/relational fields if null.
     * Allowed for OWNER, EDITOR, and VIEWER.
     */
    @Transactional
    public NoteCrdtStateResponse getState(UUID noteId) {
        UUID actor = getActorOrThrow();
        Note note = noteRepository.findByIdForUpdate(noteId)
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));

        boolean visible = actor.equals(note.getCreatedBy())
                || (note.getDeletedAt() == null && memberships.contains(noteId, actor));
        if (!visible) {
            throw new NoteNotFoundException(noteId.toString());
        }

        byte[] state = note.getCrdtState();
        if (state == null || state.length == 0) {
            Document doc = projector.bootstrapFromNote(note);
            try {
                state = doc.save();
                note.setCrdtState(state);
                note.setCrdtUpdatedAt(OffsetDateTime.now());
                note = noteRepository.saveAndFlush(note);
            } finally {
                doc.free();
            }
        }

        return new NoteCrdtStateResponse(
                note.getId(),
                note.getVersion(),
                Base64.getEncoder().encodeToString(state),
                note.getCrdtUpdatedAt()
        );
    }

    private Document loadOrBootstrap(Note note) {
        byte[] existing = note.getCrdtState();
        if (existing != null && existing.length > 0) {
            return Document.load(existing);
        }
        return projector.bootstrapFromNote(note);
    }

    private byte[] decodeBase64IfPresent(String encoded, String fieldName) {
        if (isBlank(encoded)) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(encoded.trim());
            if (decoded.length > MAX_CRDT_STATE_BYTES) {
                throw new NoteDomainException(NoteError.INVALID_CRDT_PAYLOAD, fieldName + " exceeds maximum allowed size of 2 MB");
            }
            return decoded;
        } catch (IllegalArgumentException ex) {
            throw new NoteDomainException(NoteError.INVALID_CRDT_PAYLOAD, "Invalid Base64 in " + fieldName);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private UUID getActorOrThrow() {
        return currentUserProvider.getCurrentUserId()
                .orElseThrow(() -> new NoteAccessDeniedException("Authenticated user required"));
    }
}
