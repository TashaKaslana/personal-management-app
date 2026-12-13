package com.example.personal_management_app.note.core.service;

import lombok.RequiredArgsConstructor;
import com.example.personal_management_app.note.collaboration.service.NoteMembershipService;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.exception.NoteTagAlreadyAssignedException;
import com.example.personal_management_app.note.core.exception.NoteTagNotAssignedException;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.Note;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.NoteTag;
import com.example.personal_management_app.note.core.infrastructure.persistence.key.NoteTagId;
import com.example.personal_management_app.note.core.infrastructure.persistence.repositories.NoteRepository;
import com.example.personal_management_app.note.core.infrastructure.persistence.repositories.NoteTagRepository;
import com.example.personal_management_app.note.tag.enums.TagError;
import com.example.personal_management_app.note.tag.exception.TagNotFoundException;
import com.example.personal_management_app.note.tag.infrastructure.persistence.entities.Tag;
import com.example.personal_management_app.note.tag.infrastructure.persistence.repositories.TagRepository;
import org.springframework.stereotype.Service;
import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.note.tag.exception.TagOwnerUnavailableException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Manages the note <-> tag join table (explicit NoteTag entity, following the RolePermission pattern)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteTagService {

    private final NoteTagRepository noteTagRepository;
    private final NoteRepository noteRepository;
    private final TagRepository tagRepository;
    private final NoteMembershipService memberships;
    private final CurrentUserProvider currentUserProvider;

    /**
     * Assign tag to note (per-user personal tags: any visible member can attach their own tags).
     */
    @Transactional
    public void assignTagToNote(UUID noteId, UUID tagId) {
        Note note = visibleNote(noteId);

        Tag tag = tagRepository.findByIdAndOwnerId(tagId, currentOwnerId())
            .orElseThrow(() -> new TagNotFoundException(tagId.toString()));

        NoteTagId id = new NoteTagId();
        id.setNoteId(noteId);
        id.setTagId(tagId);

        // Check if the assignment already exists
        if (noteTagRepository.existsById(id)) {
            throw new NoteTagAlreadyAssignedException(noteId.toString(), tagId.toString());
        }

        NoteTag noteTag = new NoteTag();
        noteTag.setId(id);
        noteTag.setNote(note);
        noteTag.setTag(tag);

        noteTagRepository.save(noteTag);
    }

    /**
     * Remove tag from note (scoped to the current user's own tags).
     */
    @Transactional
    public void removeTagFromNote(UUID noteId, UUID tagId) {
        visibleNote(noteId);
        tagRepository.findByIdAndOwnerId(tagId, currentOwnerId())
            .orElseThrow(() -> new TagNotFoundException(tagId.toString()));

        NoteTagId id = new NoteTagId();
        id.setNoteId(noteId);
        id.setTagId(tagId);

        if (!noteTagRepository.existsById(id)) {
            throw new NoteTagNotAssignedException(noteId.toString(), tagId.toString());
        }

        noteTagRepository.deleteById(id);
    }

    /**
     * Find note-tag link by composite ID
     */
    public Optional<NoteTag> findById(UUID noteId, UUID tagId) {
        NoteTagId id = new NoteTagId();
        id.setNoteId(noteId);
        id.setTagId(tagId);

        return noteTagRepository.findById(id);
    }

    /**
     * Find all tags attached to a note that belong to the current user.
     */
    public List<Tag> findTagsByNote(UUID noteId) {
        return noteTagRepository.findByIdNoteIdAndTagOwnerId(noteId, currentOwnerId()).stream()
            .map(NoteTag::getTag)
            .toList();
    }

    /**
     * Bulk: group current user's tags by note ID (used to enrich note lists without N+1 queries)
     */
    public Map<UUID, List<Tag>> findTagsByNoteIds(List<UUID> noteIds) {
        if (noteIds == null || noteIds.isEmpty()) {
            return Map.of();
        }
        return noteTagRepository.findByIdNoteIdInAndTagOwnerId(noteIds, currentOwnerId()).stream()
            .collect(Collectors.groupingBy(
                noteTag -> noteTag.getId().getNoteId(),
                Collectors.mapping(NoteTag::getTag, Collectors.toList())
            ));
    }

    /**
     * Find all (non-deleted) notes that have a specific tag
     */
    public List<Note> findActiveNotesByTag(UUID tagId) {
        return noteRepository.findActiveByTagId(currentOwnerId(), tagId);
    }

    /**
     * Check if a tag is assigned to a note
     */
    public boolean isTagAssignedToNote(UUID noteId, UUID tagId) {
        NoteTagId id = new NoteTagId();
        id.setNoteId(noteId);
        id.setTagId(tagId);

        return noteTagRepository.existsById(id);
    }

    /**
     * Count non-deleted notes linked to a tag
     */
    public long countActiveNotesByTag(UUID tagId) {
        return noteRepository.countActiveByTagId(currentOwnerId(), tagId);
    }

    /**
     * Count all note links for a tag (including trashed notes)
     */
    public long countNoteLinksByTag(UUID tagId) {
        return noteTagRepository.countByIdTagId(tagId);
    }

    /**
     * Replace the current user's personal tag set on a note with the given tag ids.
     * Never modifies other users' personal tags on the same note.
     */
    @Transactional
    public void replaceTags(UUID noteId, List<UUID> tagIds) {
        Note note = visibleNote(noteId);
        UUID actor = currentOwnerId();

        List<UUID> distinctTagIds = tagIds.stream().distinct().toList();

        if (distinctTagIds.isEmpty()) {
            noteTagRepository.deleteAllByIdNoteIdAndTagOwnerId(noteId, actor);
            return;
        }

        // Verify all tags exist and belong to the current user
        List<Tag> tags = tagRepository.findByIdInAndOwnerId(distinctTagIds, actor);
        if (tags.size() != distinctTagIds.size()) {
            throw new TagNotFoundException(TagError.TAG_LIST_NOT_FOUND, distinctTagIds.toString());
        }
        Map<UUID, Tag> tagsById = tags.stream()
            .collect(Collectors.toMap(Tag::getId, tag -> tag));

        List<NoteTag> existingOwnedLinks = noteTagRepository.findByIdNoteIdAndTagOwnerId(noteId, actor);
        Set<UUID> existingTagIds = existingOwnedLinks.stream()
            .map(noteTag -> noteTag.getId().getTagId())
            .collect(Collectors.toSet());

        // Add missing links
        List<NoteTag> toAdd = distinctTagIds.stream()
            .filter(tagId -> !existingTagIds.contains(tagId))
            .map(tagId -> {
                NoteTagId id = new NoteTagId();
                id.setNoteId(noteId);
                id.setTagId(tagId);

                NoteTag noteTag = new NoteTag();
                noteTag.setId(id);
                noteTag.setNote(note);
                noteTag.setTag(tagsById.get(tagId));
                return noteTag;
            })
            .toList();
        if (!toAdd.isEmpty()) {
            noteTagRepository.saveAll(toAdd);
        }

        // Remove links belonging to the current user that are no longer wanted
        List<NoteTag> toRemove = existingOwnedLinks.stream()
            .filter(noteTag -> !distinctTagIds.contains(noteTag.getId().getTagId()))
            .toList();
        if (!toRemove.isEmpty()) {
            noteTagRepository.deleteAll(toRemove);
        }
    }

    /**
     * Remove a specific user's personal tag links from a note (e.g. when removed as a collaborator).
     */
    @Transactional
    public int removeUserTagsFromNote(UUID noteId, UUID userId) {
        return noteTagRepository.deleteAllByIdNoteIdAndTagOwnerId(noteId, userId);
    }

    /**
     * Remove all tag links from a note (used when a note is permanently deleted)
     */
    @Transactional
    public int removeAllTagsFromNote(UUID noteId) {
        return noteTagRepository.deleteAllByIdNoteId(noteId);
    }

    /**
     * Bulk: remove all tag links from multiple notes (used by trash purge / empty trash)
     */
    @Transactional
    public int removeAllTagsFromNotes(List<UUID> noteIds) {
        if (noteIds == null || noteIds.isEmpty()) {
            return 0;
        }
        return noteTagRepository.deleteAllByIdNoteIdIn(noteIds);
    }

    /**
     * Remove all note links from a tag (used by clearTag / deleteTag)
     */
    @Transactional
    public int removeAllNoteLinksFromTag(UUID tagId) {
        return noteTagRepository.deleteAllByIdTagId(tagId);
    }

    /**
     * Count all note-tag links
     */
    public long count() {
        return noteTagRepository.count();
    }
    private Note visibleNote(UUID noteId) {
        UUID actor = currentOwnerId();
        return noteRepository.findById(noteId)
                .filter(note -> actor.equals(note.getCreatedBy())
                        || (note.getDeletedAt() == null && memberships.contains(note.getId(), actor)))
                .orElseThrow(() -> new NoteNotFoundException(noteId.toString()));
    }

    private UUID currentOwnerId() {
        return currentUserProvider.getCurrentUserId()
            .filter(id -> !new UUID(0, 0).equals(id))
            .orElseThrow(TagOwnerUnavailableException::new);
    }
}
