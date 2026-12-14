package com.example.personal_management_app.note.collaboration.service;

import com.example.personal_management_app.note.core.service.NoteService;

import com.example.personal_management_app.TestcontainersConfiguration;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.UpdateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteTextStyleDto;
import com.example.personal_management_app.note.collaboration.dtos.CollaboratorDto;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.enums.NoteAccessRole;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.service.NoteTagService;
import com.example.personal_management_app.note.tag.dtos.CreateTagRequest;
import com.example.personal_management_app.note.tag.service.TagService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import com.example.personal_management_app.note.core.exception.StaleNoteVersionException;
import org.springframework.jdbc.core.JdbcTemplate;
import com.example.personal_management_app.note.core.exception.NoteAccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NoteCollaborationIT {
    @Autowired NoteService notes;
    @Autowired NoteCollaborationService sharing;
    @Autowired NoteTagService noteTags;
    @Autowired TagService tags;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void sharingControlsDiscoveryEditingAndConflictRecovery() {
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, created_at, updated_at, name, username, email, password_hash)
                values (?, now(), now(), 'Owner', ?, ?, 'unused'),
                       (?, now(), now(), 'Member', ?, ?, 'unused')
                """, owner, owner.toString(), owner + "@example.org", member, member.toString(), member + "@example.org");
        signIn(owner);
        CreateNoteRequest create = new CreateNoteRequest();
        create.setTitle("Draft");
        create.setPinned(true);
        NoteTextStyleDto titleStyle = new NoteTextStyleDto();
        titleStyle.setBold(true);
        create.setTitleStyle(titleStyle);
        create.setContent("{}");
        UUID id = notes.createNote(create).getId();

        signIn(member);
        assertThat(notes.findAllActive()).isEmpty();
        assertThat(notes.findByUserId(owner)).isEmpty();
        assertThatThrownBy(() -> notes.getNoteById(id)).isInstanceOf(NoteNotFoundException.class);

        signIn(owner);
        sharing.setCollaborator(id, member, CollaboratorRole.VIEWER);
        assertThat(sharing.collaborators(id))
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.userId()).isEqualTo(member);
                    assertThat(c.role()).isEqualTo(CollaboratorRole.VIEWER);
                    assertThat(c.email()).isEqualTo(member + "@example.org");
                });
        assertThat(notes.getNoteById(id).getAccessRole()).isEqualTo(NoteAccessRole.OWNER);
        assertThat(notes.getNoteById(id).getCollaboratorCount()).isEqualTo(1);

        signIn(member);
        assertThat(sharing.collaborators(id)).hasSize(1);
        assertThat(notes.findAllActive()).singleElement().satisfies(n -> {
            assertThat(n.getId()).isEqualTo(id);
            assertThat(n.getAccessRole()).isEqualTo(NoteAccessRole.VIEWER);
            assertThat(n.getCollaboratorCount()).isEqualTo(1);
        });
        assertThat(notes.findByUserId(owner)).singleElement().satisfies(note -> assertThat(note.getId()).isEqualTo(id));
        assertThat(notes.findByUserId(member)).isEmpty();
        UpdateNoteRequest edit = new UpdateNoteRequest();
        edit.setTitle("Revised");
        edit.setContent("{}");
        edit.setVersion(notes.getNoteById(id).getVersion());
        assertThatThrownBy(() -> notes.updateNote(id, edit)).isInstanceOf(NoteAccessDeniedException.class);

        signIn(owner);
        sharing.setCollaborator(id, member, CollaboratorRole.EDITOR);
        signIn(member);
        assertThat(notes.getNoteById(id).getAccessRole()).isEqualTo(NoteAccessRole.EDITOR);
        assertThatThrownBy(() -> notes.deleteNote(id)).isInstanceOf(NoteAccessDeniedException.class);
        edit.setVersion(notes.getNoteById(id).getVersion());
        var updated = notes.updateNote(id, edit);
        assertThat(updated.getVersion()).isGreaterThan(edit.getVersion());
        assertThat(updated.isPinned()).isTrue();
        assertThat(updated.getTitleStyle().isBold()).isFalse();
        assertThat(updated.getTitleStyle().getFontSize()).isEqualTo(16f);

        // Option B: Per-user personal tags isolation
        signIn(owner);
        CreateTagRequest ownerTagReq = new CreateTagRequest();
        ownerTagReq.setName("OwnerPrivateTag");
        UUID ownerTagId = tags.createTag(ownerTagReq).getId();
        noteTags.assignTagToNote(id, ownerTagId);

        signIn(member);
        assertThat(notes.getNoteById(id).getTags()).isEmpty();
        CreateTagRequest memberTagReq = new CreateTagRequest();
        memberTagReq.setName("MemberPersonalTag");
        UUID memberTagId = tags.createTag(memberTagReq).getId();
        noteTags.assignTagToNote(id, memberTagId);
        assertThat(notes.getNoteById(id).getTags()).extracting("name").containsExactly("MemberPersonalTag");
        assertThat(notes.searchActive("OwnerPrivateTag")).isEmpty();
        assertThat(notes.searchActive("MemberPersonalTag")).hasSize(1);

        signIn(owner);
        assertThat(notes.getNoteById(id).getTags()).extracting("name").containsExactly("OwnerPrivateTag");
        assertThatThrownBy(() -> notes.updateNote(id, edit)).isInstanceOf(StaleNoteVersionException.class);
        assertThat(notes.getNoteById(id).getTitle()).isEqualTo("Revised");
        sharing.removeCollaborator(id, member);
        signIn(member);
        assertThat(notes.count()).isZero();
        // Owner's tag must still remain intact after member removal
        signIn(owner);
        assertThat(notes.getNoteById(id).getTags()).extracting("name").containsExactly("OwnerPrivateTag");
    }

    private void signIn(UUID user) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }
}
