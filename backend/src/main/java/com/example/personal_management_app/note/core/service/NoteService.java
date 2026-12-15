package com.example.personal_management_app.note.core.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.enums.NoteAccessRole;
import com.example.personal_management_app.note.collaboration.infrastructure.persistence.entities.NoteCollaborator;
import com.example.personal_management_app.note.core.dtos.UpdateNoteRequest;
import com.example.personal_management_app.note.collaboration.service.NoteMembershipService;
import com.example.personal_management_app.note.core.exception.StaleNoteVersionException;
import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.reminder.enums.ReminderRepeat;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.infrastructure.mapstruct.NoteMapper;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.Note;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.NoteTextStyle;
import com.example.personal_management_app.note.core.infrastructure.persistence.repositories.NoteRepository;
import com.example.personal_management_app.note.realtime.events.NoteCommittedEvent;
import com.example.personal_management_app.note.tag.infrastructure.mapstruct.TagMapper;
import com.example.personal_management_app.note.tag.infrastructure.persistence.entities.Tag;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.transaction.annotation.Propagation;
import java.util.UUID;

/**
 * Core note CRUD + lifecycle operations (pin / archive / trash / reminder), data only.
 * Trash retention: soft-deleted notes are purged after {@link #TRASH_RETENTION_DAYS} days
 * (call {@link #purgeExpiredTrash()} - e.g. from a Quartz job - or POST /notes/trash/purge).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteService {

    public static final int TRASH_RETENTION_DAYS = 30;

    private final EntityManager entityManager;
    private final NoteMembershipService memberships;
    private final NoteRepository noteRepository;
    private final CurrentUserProvider currentUserProvider;
    private final NoteTagService noteTagService;
    private final NoteSearchTextExtractor noteSearchTextExtractor;
    private final NoteMapper noteMapper;
    private final TagMapper tagMapper;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Create a new note using DTO. If {@code request.id} is supplied and a note with that ID
     * already exists for the current user, returns the existing note idempotently.
     */
    @Transactional
    public NoteDto createNote(CreateNoteRequest request) {
        UUID actor = getActorOrThrow();
        UUID requestedId = request.getId();
        if (requestedId != null) {
            Optional<Note> existing = noteRepository.findById(requestedId);
            if (existing.isPresent()) {
                if (actor.equals(existing.get().getCreatedBy())) {
                    return toDtoWithTags(existing.get());
                }
                throw new NoteAccessDeniedException("Note ID is already in use");
            }
        }

        Note note = noteMapper.toEntity(request);
        note.setSearchText(noteSearchTextExtractor.extract(request.getTitle(), request.getContent()));

        Note savedNote;
        if (requestedId != null) {
            note.setId(requestedId);
            entityManager.persist(note);
            entityManager.flush();
            savedNote = note;
        } else {
            savedNote = noteRepository.saveAndFlush(note);
        }

        if (request.getTagIds() != null) {
            noteTagService.replaceTags(savedNote.getId(), request.getTagIds());
        }

        return getNoteById(savedNote.getId());
    }

    /**
     * Create multiple notes in bulk
     */
    @Transactional
    public List<NoteDto> createNotes(List<CreateNoteRequest> requests) {
        return requests.stream()
            .map(this::createNote)
            .toList();
    }

    /**
     * Find a note by ID
     */
    public NoteDto getNoteById(UUID id) {
        Note note = getNoteEntity(id);
        if (!visible(note)) {
            throw new NoteNotFoundException(id.toString());
        }
        return toDtoWithTags(note);
    }

    /**
     * Find all non-deleted notes (active + archived, pinned first)
     */
    public List<NoteDto> findAllActive() {
        return toDtoListWithTags(noteRepository.findAllActive(getActorOrThrow()));
    }

    /** Returns every note for the separately protected administration API. */
    public List<NoteDto> findAllForAdmin() {
        return toDtoListWithTags(noteRepository.findAll(Sort.by(Sort.Direction.DESC, "updatedAt")));
    }

    @Transactional
    public NoteDto setPinnedForAdmin(UUID id, boolean pinned, Long expectedVersion) {
        Note note = getNoteEntity(id);
        verifyVersionIfPresent(note, expectedVersion);
        note.setPinned(pinned);
        Note saved = noteRepository.saveAndFlush(note);
        publishCommitted(saved);
        return toDtoWithTags(saved);
    }

    @Transactional
    public NoteDto setArchivedForAdmin(UUID id, boolean archived, Long expectedVersion) {
        Note note = getNoteEntity(id);
        verifyVersionIfPresent(note, expectedVersion);
        note.setArchivedAt(archived ? OffsetDateTime.now() : null);
        Note saved = noteRepository.saveAndFlush(note);
        publishCommitted(saved);
        return toDtoWithTags(saved);
    }

    @Transactional
    public NoteDto deleteNoteForAdmin(UUID id) {
        Note note = getNoteEntity(id);
        note.setDeletedAt(OffsetDateTime.now());
        note.setPinned(false);
        note.setArchivedAt(null);
        Note saved = noteRepository.saveAndFlush(note);
        publishCommitted(saved);
        return toDtoWithTags(saved);
    }

    @Transactional
    public NoteDto restoreNoteForAdmin(UUID id) {
        Note note = getNoteEntity(id);
        note.setDeletedAt(null);
        Note saved = noteRepository.saveAndFlush(note);
        publishCommitted(saved);
        return toDtoWithTags(saved);
    }

    @Transactional
    public void deleteNotePermanentlyForAdmin(UUID id) {
        Note note = getNoteEntity(id);
        noteTagService.removeAllTagsFromNote(id);
        noteRepository.delete(note);
    }

    /**
     * Find all non-deleted notes, optionally filtered to those updated after {@code updatedAfter}.
     */
    public List<NoteDto> findAllActive(OffsetDateTime updatedAfter) {
        if (updatedAfter == null) {
            return findAllActive();
        }
        return toDtoListWithTags(noteRepository.findAllActiveUpdatedAfter(getActorOrThrow(), updatedAfter));
    }

    public List<NoteDto> findByUserId(UUID userId) {
        return toDtoListWithTags(noteRepository.findActiveByUserId(getActorOrThrow(), userId));
    }

    /**
     * Find all non-deleted, non-archived notes (the main note grid)
     */
    public List<NoteDto> findAllUnarchived() {
        return toDtoListWithTags(noteRepository.findAllUnarchived(getActorOrThrow()));
    }

    /**
     * Find all archived notes (not in trash)
     */
    public List<NoteDto> findAllArchived() {
        return toDtoListWithTags(noteRepository.findAllArchived(getActorOrThrow()));
    }

    /**
     * Find all pinned notes (not in trash)
     */
    public List<NoteDto> findAllPinned() {
        return toDtoListWithTags(noteRepository.findAllPinned(getActorOrThrow()));
    }

    /**
     * Find all notes with pagination
     */
    public Page<NoteDto> findAll(Pageable pageable) {
        return noteRepository.findVisible(getActorOrThrow(), pageable)
            .map(noteMapper::toDto);
    }

    /**
     * Find trashed notes, optionally filtered by a query (visible text or tag name)
     */
    public List<NoteDto> findAllTrashed(String query) {
        return findAllTrashed(query, null);
    }

    /**
     * Find trashed notes, optionally filtered by a query and/or {@code updatedAfter}.
     */
    public List<NoteDto> findAllTrashed(String query, OffsetDateTime updatedAfter) {
        UUID actor = getActorOrThrow();
        boolean hasQuery = query != null && !query.isBlank();
        List<Note> trashed;
        if (updatedAfter == null) {
            trashed = hasQuery
                ? noteRepository.searchTrashed(actor, query.trim())
                : noteRepository.findAllTrashed(actor);
        } else {
            trashed = hasQuery
                ? noteRepository.searchTrashedUpdatedAfter(actor, query.trim(), updatedAfter)
                : noteRepository.findAllTrashedUpdatedAfter(actor, updatedAfter);
        }

        return toDtoListWithTags(trashed);
    }

    /**
     * Search non-deleted notes by visible text (title + block text) or tag name
     */
    public List<NoteDto> searchActive(String query) {
        if (query == null || query.isBlank()) {
            return findAllActive();
        }

        return toDtoListWithTags(noteRepository.searchActive(getActorOrThrow(), query.trim()));
    }

    /**
     * Find all non-deleted notes that have the given tag
     */
    public List<NoteDto> findActiveByTagId(UUID tagId) {
        return toDtoListWithTags(noteTagService.findActiveNotesByTag(tagId));
    }

    /**
     * Update a note (full replace). A null {@code tagIds} keeps the existing tags.
     */
    @Transactional
    public NoteDto updateNote(UUID id, UpdateNoteRequest request) {
        Note note = getNoteEntity(id);
        boolean owner = getActorOrThrow().equals(note.getCreatedBy());
        if (!owner && (note.getDeletedAt() != null || !memberships.hasRole(id, getActorOrThrow(), CollaboratorRole.EDITOR))) {
            throw new NoteAccessDeniedException("Editing this note requires editor access");
        }
        if (request.getVersion() == null || request.getVersion() != note.getVersion()) {
            throw new StaleNoteVersionException();
        }
        if (owner) {
            noteMapper.updateEntity(request, note);
        } else {
            noteMapper.updateEditorFields(request, note);
        }
        note.setSearchText(noteSearchTextExtractor.extract(request.getTitle(), request.getContent()));
        // Invalidate CRDT snapshot on legacy full-replace PUT so next CRDT sync lazily rebuilds it.
        note.setCrdtState(null);
        note.setCrdtUpdatedAt(null);

        if (request.getTagIds() != null) {
            noteTagService.replaceTags(id, request.getTagIds());
        }

        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);
        return toDtoWithTags(savedNote);
    }

    /**
     * Soft delete a note (move to trash). Unpins and unarchives it, mirroring the frontend behavior.
     */
    @Transactional
    public void deleteNote(UUID id) {
        Note note = getNoteEntity(id);
        requireOwner(note);

        note.setDeletedAt(OffsetDateTime.now());
        note.setPinned(false);
        note.setArchivedAt(null);
        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);
    }

    /**
     * Soft delete multiple notes in bulk (move to trash)
     */
    @Transactional
    public void deleteNotes(List<UUID> ids) {
        ids.forEach(this::deleteNote);
    }

    /**
     * Restore a note from trash
     */
    @Transactional
    public NoteDto restoreNote(UUID id) {
        Note note = getNoteEntity(id);
        requireOwner(note);

        note.setDeletedAt(null);
        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);
        return toDtoWithTags(savedNote);
    }

    /**
     * Permanently delete a note (also removes its tag links)
     */
    @Transactional
    public void deleteNotePermanently(UUID id) {
        Note note = getNoteEntity(id);
        requireOwner(note);

        noteTagService.removeAllTagsFromNote(id);
        noteRepository.delete(note);
    }

    /**
     * Permanently delete all trashed notes. Returns the number of purged notes.
     */
    @Transactional
    public int emptyTrash() {
        List<Note> trashed = noteRepository.findAllTrashed(getActorOrThrow());
        if (trashed.isEmpty()) {
            return 0;
        }

        List<UUID> noteIds = trashed.stream().map(Note::getId).toList();
        noteTagService.removeAllTagsFromNotes(noteIds);
        noteRepository.deleteAllById(noteIds);
        return trashed.size();
    }

    /**
     * Permanently delete notes that have been in the trash longer than
     * {@link #TRASH_RETENTION_DAYS}. Returns the number of purged notes.
     */
    @Transactional
    public int purgeExpiredTrash() {
        OffsetDateTime threshold = OffsetDateTime.now().minusDays(TRASH_RETENTION_DAYS);
        List<Note> expired = noteRepository.findByCreatedByAndDeletedAtBefore(getActorOrThrow(), threshold);
        if (expired.isEmpty()) {
            return 0;
        }

        List<UUID> noteIds = expired.stream().map(Note::getId).toList();
        noteTagService.removeAllTagsFromNotes(noteIds);
        noteRepository.deleteAllById(noteIds);

        return expired.size();
    }

    /**
     * Pin or unpin a note
     */
    @Transactional
    public NoteDto setPinned(UUID id, boolean pinned) {
        return setPinned(id, pinned, null);
    }

    /**
     * Pin or unpin a note, optionally enforcing optimistic locking when {@code expectedVersion} is provided.
     */
    @Transactional
    public NoteDto setPinned(UUID id, boolean pinned, Long expectedVersion) {
        Note note = getNoteEntity(id);
        requireOwner(note);
        verifyVersionIfPresent(note, expectedVersion);

        note.setPinned(pinned);
        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);

        return toDtoWithTags(savedNote);
    }

    /**
     * Archive or unarchive a note (independent of the trash state)
     */
    @Transactional
    public NoteDto setArchived(UUID id, boolean archived) {
        return setArchived(id, archived, null);
    }

    /**
     * Archive or unarchive a note, optionally enforcing optimistic locking when {@code expectedVersion} is provided.
     */
    @Transactional
    public NoteDto setArchived(UUID id, boolean archived, Long expectedVersion) {
        Note note = getNoteEntity(id);
        requireOwner(note);
        verifyVersionIfPresent(note, expectedVersion);

        note.setArchivedAt(archived ? OffsetDateTime.now() : null);
        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);

        return toDtoWithTags(savedNote);
    }

    /**
     * Set a reminder on a note. A null {@code repeat} defaults to ONCE.
     */
    @Transactional
    public NoteDto setReminder(UUID id, OffsetDateTime at, ReminderRepeat repeat) {
        return setReminder(id, at, repeat, null);
    }

    /**
     * Set a reminder on a note, optionally enforcing optimistic locking when {@code expectedVersion} is provided.
     */
    @Transactional
    public NoteDto setReminder(UUID id, OffsetDateTime at, ReminderRepeat repeat, Long expectedVersion) {
        Note note = getNoteEntity(id);
        requireOwner(note);
        verifyVersionIfPresent(note, expectedVersion);

        note.setReminderAt(at);
        note.setReminderRepeat(at != null ? (repeat != null ? repeat : ReminderRepeat.ONCE) : null);
        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);

        return toDtoWithTags(savedNote);
    }

    /**
     * Clear the reminder of a note
     */
    @Transactional
    public NoteDto clearReminder(UUID id) {
        return clearReminder(id, null);
    }

    /**
     * Clear the reminder of a note, optionally enforcing optimistic locking when {@code expectedVersion} is provided.
     */
    @Transactional
    public NoteDto clearReminder(UUID id, Long expectedVersion) {
        Note note = getNoteEntity(id);
        requireOwner(note);
        verifyVersionIfPresent(note, expectedVersion);

        note.setReminderAt(null);
        note.setReminderRepeat(null);
        Note savedNote = noteRepository.saveAndFlush(note);
        publishCommitted(savedNote);

        return toDtoWithTags(savedNote);
    }

    public List<UUID> findDueReminderIds(OffsetDateTime now) {
        return noteRepository.findDueReminderIds(now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<NoteDto> lockDueReminder(UUID id, OffsetDateTime now) {
        return noteRepository.lockDueReminder(id, now).map(noteMapper::toDto);
    }

    /** Advance the occurrence while the delivery transaction still owns the note lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void advanceLockedReminder(UUID id, OffsetDateTime next) {
        Note note = getNoteEntity(id);
        note.setReminderAt(next);
        if (next == null) {
            note.setReminderRepeat(null);
        }
    }

    private UUID getActorOrThrow() {
        return currentUserProvider.getCurrentUserId()
                .filter(id -> !new UUID(0, 0).equals(id))
                .orElseThrow(() -> new NoteAccessDeniedException("Sign in to access notes"));
    }

    private boolean visible(Note note) {
        UUID userId = getActorOrThrow();
        return userId.equals(note.getCreatedBy())
                || (note.getDeletedAt() == null && memberships.contains(note.getId(), userId));
    }

    public void requireOwner(UUID noteId) {
        requireOwner(getNoteEntity(noteId));
    }

    public void requireVisible(UUID noteId) {
        Note note = getNoteEntity(noteId);
        if (!visible(note)) {
            throw new NoteNotFoundException(noteId.toString());
        }
    }

    /**
     * Returns true when the note exists and is owned by the current authenticated user.
     */
    public boolean isOwner(UUID noteId) {
        UUID actor = getActorOrThrow();
        return noteRepository.findById(noteId)
                .map(note -> actor.equals(note.getCreatedBy()))
                .orElse(false);
    }

    /**
     * Resolve the caller's role for an active (non-trashed) note.
     * Throws {@link NoteNotFoundException} if the note is invisible or in trash.
     */
    public NoteAccessRole resolveActiveAccessRole(UUID noteId) {
        Note note = getNoteEntity(noteId);
        if (note.getDeletedAt() != null || !visible(note)) {
            throw new NoteNotFoundException(noteId.toString());
        }
        UUID actor = getActorOrThrow();
        if (actor.equals(note.getCreatedBy())) {
            return NoteAccessRole.OWNER;
        }
        CollaboratorRole memberRole = memberships.findRole(noteId, actor)
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));
        return memberRole == CollaboratorRole.EDITOR ? NoteAccessRole.EDITOR : NoteAccessRole.VIEWER;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID lockOwnedNoteForSharing(UUID noteId) {
        Note note = getNoteEntity(noteId);
        requireOwner(note);
        entityManager.lock(note, LockModeType.PESSIMISTIC_WRITE);
        return note.getCreatedBy();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID lockActiveNoteForMembershipChange(UUID noteId) {
        Note note = getNoteEntity(noteId);
        if (note.getDeletedAt() != null) {
            throw new NoteNotFoundException(noteId.toString());
        }
        entityManager.lock(note, LockModeType.PESSIMISTIC_WRITE);
        return note.getCreatedBy();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long advanceSharingVersion(UUID noteId) {
        Note note = getNoteEntity(noteId);
        requireOwner(note);
        entityManager.lock(note, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        entityManager.flush();
        return note.getVersion();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long advanceMembershipVersion(UUID noteId) {
        Note note = getNoteEntity(noteId);
        entityManager.lock(note, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        entityManager.flush();
        return note.getVersion();
    }

    public String getNoteTitle(UUID noteId) {
        Note note = getNoteEntity(noteId);
        String title = note.getTitle();
        return (title != null && !title.isBlank()) ? title.trim() : "Ghi chú không tiêu đề";
    }

    private void requireOwner(Note note) {
        if (!getActorOrThrow().equals(note.getCreatedBy())) {
            throw new NoteAccessDeniedException("Only the note owner can perform this action");
        }
    }

    private void verifyVersionIfPresent(Note note, Long expectedVersion) {
        if (expectedVersion != null && expectedVersion != note.getVersion()) {
            throw new StaleNoteVersionException();
        }
    }

    /**
     * Check if a note exists
     */
    public boolean existsById(UUID id) {
        return noteRepository.findById(id).filter(this::visible).isPresent();
    }

    /**
     * Count all notes (including trashed)
     */
    public long count() {
        return noteRepository.countVisible(getActorOrThrow());
    }

    /**
     * Count non-deleted notes
     */
    public long countActive() {
        return noteRepository.countByDeletedAtIsNull(getActorOrThrow());
    }

    /**
     * Count archived notes (not in trash)
     */
    public long countArchived() {
        return noteRepository.countByDeletedAtIsNullAndArchivedAtIsNotNull(getActorOrThrow());
    }

    /**
     * Count trashed notes
     */
    public long countTrashed() {
        return noteRepository.countByDeletedAtIsNotNull(getActorOrThrow());
    }

    /**
     * Count non-deleted notes linked to a tag
     */
    public long countActiveByTagId(UUID tagId) {
        return noteRepository.countActiveByTagId(getActorOrThrow(), tagId);
    }

    // Internal method for getting entity (used by other services)
    Note getNoteEntity(UUID id) {
        return noteRepository.findById(id)
            .orElseThrow(() -> new NoteNotFoundException(id.toString()));
    }

    private NoteDto toDtoWithTags(Note note) {
        UUID actor = getActorOrThrow();
        List<Tag> tags = noteTagService.findTagsByNote(note.getId());
        NoteDto dto = noteMapper.toDto(note, tagMapper.toDtoList(tags));
        dto.setAccessRole(resolveAccessRole(note, actor, memberships.findRole(note.getId(), actor).orElse(null)));
        dto.setCollaboratorCount((int) memberships.countByNoteId(note.getId()));
        return dto;
    }

    private List<NoteDto> toDtoListWithTags(List<Note> notes) {
        if (notes.isEmpty()) {
            return List.of();
        }

        UUID actor = getActorOrThrow();
        List<UUID> noteIds = notes.stream().map(Note::getId).toList();
        Map<UUID, List<Tag>> tagsByNoteId = noteTagService.findTagsByNoteIds(noteIds);
        List<NoteCollaborator> allMembers = memberships.findByNoteIds(noteIds);
        Map<UUID, Long> countByNoteId = allMembers.stream()
            .collect(Collectors.groupingBy(m -> m.getId().noteId(), Collectors.counting()));
        Map<UUID, CollaboratorRole> myRoleByNoteId = allMembers.stream()
            .filter(m -> actor.equals(m.getId().userId()))
            .collect(Collectors.toMap(m -> m.getId().noteId(), NoteCollaborator::getRole, (a, b) -> a));

        return notes.stream()
            .map(note -> {
                NoteDto dto = noteMapper.toDto(note, tagMapper.toDtoList(tagsByNoteId.getOrDefault(note.getId(), List.of())));
                dto.setAccessRole(resolveAccessRole(note, actor, myRoleByNoteId.get(note.getId())));
                dto.setCollaboratorCount(countByNoteId.getOrDefault(note.getId(), 0L).intValue());
                return dto;
            })
            .toList();
    }

    private NoteAccessRole resolveAccessRole(Note note, UUID actor, CollaboratorRole memberRole) {
        if (actor.equals(note.getCreatedBy())) {
            return NoteAccessRole.OWNER;
        }
        if (memberRole == CollaboratorRole.EDITOR) {
            return NoteAccessRole.EDITOR;
        }
        return NoteAccessRole.VIEWER;
    }

    private void publishCommitted(Note savedNote) {
        if (eventPublisher == null || savedNote.getId() == null) {
            return;
        }
        eventPublisher.publishEvent(new NoteCommittedEvent(
                savedNote.getId(),
                savedNote.getVersion(),
                getActorOrThrow(),
                savedNote.getUpdatedAt() != null ? savedNote.getUpdatedAt() : OffsetDateTime.now(),
                computeContentHash(savedNote)
        ));
    }

    private String computeContentHash(Note note) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String material = String.join("|",
                    String.valueOf(note.getTitle()),
                    String.valueOf(note.getContent()),
                    String.valueOf(note.getBackgroundColor()),
                    styleKey(note.getTitleStyle()),
                    styleKey(note.getContentStyle())
            );
            byte[] hash = digest.digest(material.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private String styleKey(NoteTextStyle style) {
        if (style == null) {
            return "";
        }
        return style.getFontSize() + ":" + style.isBold() + ":" + style.isItalic() + ":" + style.isUnderline();
    }
}
