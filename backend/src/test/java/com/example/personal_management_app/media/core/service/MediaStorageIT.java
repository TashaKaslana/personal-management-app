package com.example.personal_management_app.media.core.service;

import com.example.personal_management_app.TestcontainersConfiguration;
import com.example.personal_management_app.media.core.dtos.BatchPresignDownloadRequest;
import com.example.personal_management_app.media.core.dtos.BatchPresignDownloadResponse;
import com.example.personal_management_app.media.core.dtos.ConfirmMediaResponse;
import com.example.personal_management_app.media.core.dtos.PresignDownloadResponse;
import com.example.personal_management_app.media.core.dtos.PresignUploadRequest;
import com.example.personal_management_app.media.core.dtos.PresignUploadResponse;
import com.example.personal_management_app.media.core.enums.MediaScope;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.exception.MediaAccessDeniedException;
import com.example.personal_management_app.note.collaboration.enums.CollaboratorRole;
import com.example.personal_management_app.note.collaboration.service.NoteCollaborationService;
import com.example.personal_management_app.note.core.dtos.CreateNoteRequest;
import com.example.personal_management_app.note.core.dtos.NoteDto;
import com.example.personal_management_app.note.core.service.NoteService;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.exception.UserAccessDeniedException;
import com.example.personal_management_app.user.core.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MediaStorageIT {

    @Autowired
    private MediaService mediaService;

    @Autowired
    private MediaCleanupService cleanupService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private NoteCollaborationService collaborationService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private MediaStorageClient storageClient;

    @BeforeEach
    void configureStubStorage() {
        when(storageClient.isEnabled()).thenReturn(true);
        when(storageClient.presignPut(anyString(), anyString(), anyLong(), any()))
                .thenAnswer(inv -> {
                    String objectKey = inv.getArgument(0, String.class);
                    String mimeType = inv.getArgument(1, String.class);
                    Long sizeBytes = inv.getArgument(2, Long.class);
                    return new MediaStorageClient.PresignedUpload(
                            "https://r2.test/put/" + objectKey,
                            Map.of(
                                    "Content-Type", mimeType,
                                    "Content-Length", Long.toString(sizeBytes)
                            ),
                            OffsetDateTime.now().plusMinutes(10)
                    );
                });
        when(storageClient.presignGet(anyString(), any()))
                .thenAnswer(inv -> new MediaStorageClient.PresignedDownload(
                        "https://r2.test/get/" + inv.getArgument(0, String.class),
                        OffsetDateTime.now().plusMinutes(30)
                ));
        when(storageClient.headObject(anyString()))
                .thenReturn(Optional.of(new MediaStorageClient.StoredObjectMetadata(2048L, "image/jpeg", "\"etag-1\"")));
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void mediaLifecycle_shouldSupportNoteImagesThemesAvatarsAndCollaboratorPermissions() {
        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID outsiderId = UUID.randomUUID();
        insertUser(ownerId, "Owner");
        insertUser(viewerId, "Viewer");
        insertUser(outsiderId, "Outsider");

        signIn(ownerId);
        UUID themeMediaId = UUID.randomUUID();
        CreateNoteRequest createNote = new CreateNoteRequest();
        createNote.setTitle("Photo Note");
        createNote.setContent("{}");
        createNote.setBackgroundColor("image:media://" + themeMediaId);
        NoteDto note = noteService.createNote(createNote);
        assertThat(note.getBackgroundColor()).isEqualTo("image:media://" + themeMediaId);

        // Owner uploads and confirms note theme image
        PresignUploadResponse upload = mediaService.presignUpload(new PresignUploadRequest(
                themeMediaId, MediaScope.NOTE_THEME, note.getId(), "image/jpeg", 2048L
        ));
        assertThat(upload.mediaRef()).isEqualTo("media://" + themeMediaId);

        ConfirmMediaResponse confirmed = mediaService.confirmUpload(themeMediaId);
        assertThat(confirmed.status()).isEqualTo(MediaStatus.READY);

        // Share note with VIEWER (must accept invitation before accessing note media)
        collaborationService.setCollaborator(note.getId(), viewerId, CollaboratorRole.VIEWER);

        signIn(viewerId);
        assertThatThrownBy(() -> mediaService.presignDownload(themeMediaId))
                .isInstanceOf(MediaAccessDeniedException.class);
        collaborationService.acceptInvitation(note.getId());

        // Accepted VIEWER can presign-download, cannot presign-upload
        PresignDownloadResponse viewerDownload = mediaService.presignDownload(themeMediaId);
        assertThat(viewerDownload.downloadUrl()).contains(themeMediaId.toString());

        assertThatThrownBy(() -> mediaService.presignUpload(new PresignUploadRequest(
                null, MediaScope.NOTE_IMAGE, note.getId(), "image/png", 1024L
        ))).isInstanceOf(MediaAccessDeniedException.class);

        // Outsider cannot download
        signIn(outsiderId);
        assertThatThrownBy(() -> mediaService.presignDownload(themeMediaId))
                .isInstanceOf(MediaAccessDeniedException.class);

        // Batch presign handles ready + unavailable IDs
        signIn(ownerId);
        UUID missingId = UUID.randomUUID();
        BatchPresignDownloadResponse batch = mediaService.presignDownloads(
                new BatchPresignDownloadRequest(List.of(themeMediaId, missingId))
        );
        assertThat(batch.items()).hasSize(1);
        assertThat(batch.unavailableIds()).containsExactly(missingId);

        // Avatar upload + updateAvatar + replacement marks old avatar DELETED
        PresignUploadResponse avatar1 = mediaService.presignUpload(new PresignUploadRequest(
                null, MediaScope.AVATAR, null, "image/webp", 1024L
        ));
        mediaService.confirmUpload(avatar1.mediaId());
        UserDto updatedUser = userService.updateAvatar(ownerId, avatar1.mediaRef());
        assertThat(updatedUser.getAvatarUrl()).isEqualTo(avatar1.mediaRef());

        // Another user cannot update owner's avatar
        signIn(outsiderId);
        assertThatThrownBy(() -> userService.updateAvatar(ownerId, null))
                .isInstanceOf(UserAccessDeniedException.class);

        // Owner clears avatar -> old avatar becomes DELETED -> cleanup purges it
        signIn(ownerId);
        UserDto cleared = userService.updateAvatar(ownerId, null);
        assertThat(cleared.getAvatarUrl()).isNull();

        int purged = cleanupService.cleanupExpiredAndOrphaned();
        assertThat(purged).isGreaterThanOrEqualTo(1);
    }

    private void insertUser(UUID id, String name) {
        jdbc.update("""
                insert into users (id, created_at, updated_at, name, username, email, password_hash)
                values (?, now(), now(), ?, ?, ?, 'unused')
                """, id, name, id.toString(), id + "@example.org");
    }

    private void signIn(UUID userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, List.of())
        );
    }
}
