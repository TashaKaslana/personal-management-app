package com.example.personal_management_app.media.core.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.media.core.dtos.ConfirmMediaResponse;
import com.example.personal_management_app.media.core.dtos.PresignUploadRequest;
import com.example.personal_management_app.media.core.dtos.PresignUploadResponse;
import com.example.personal_management_app.media.core.enums.MediaScope;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.exception.MediaAccessDeniedException;
import com.example.personal_management_app.media.core.exception.MediaNotReadyException;
import com.example.personal_management_app.media.core.exception.MediaValidationException;
import com.example.personal_management_app.media.core.infrastructure.config.R2StorageProperties;
import com.example.personal_management_app.media.core.infrastructure.mapstruct.MediaMapper;
import com.example.personal_management_app.media.core.infrastructure.persistence.entities.MediaAsset;
import com.example.personal_management_app.media.core.infrastructure.persistence.repositories.MediaAssetRepository;
import com.example.personal_management_app.note.collaboration.enums.NoteAccessRole;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.service.NoteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaServiceTest {

    @Mock
    private MediaAssetRepository mediaAssetRepository;

    @Mock
    private MediaStorageClient storageClient;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private NoteService noteService;

    private MediaService mediaService;
    private UUID userId;

    @BeforeEach
    void setUp() {
        R2StorageProperties properties = new R2StorageProperties();
        properties.setPresignPutTtlSeconds(600);
        properties.setPresignGetTtlSeconds(1800);
        MediaMapper mapper = Mappers.getMapper(MediaMapper.class);

        mediaService = new MediaService(
                mediaAssetRepository,
                storageClient,
                properties,
                currentUserProvider,
                noteService,
                mapper
        );
        userId = UUID.randomUUID();
    }

    @Test
    void presignUpload_shouldRejectUnsupportedMimeType() {
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        PresignUploadRequest request = new PresignUploadRequest(
                null, MediaScope.AVATAR, null, "application/pdf", 1024L
        );

        assertThatThrownBy(() -> mediaService.presignUpload(request))
                .isInstanceOf(MediaValidationException.class)
                .hasMessageContaining("Unsupported mimeType");
    }

    @Test
    void presignUpload_shouldRejectOversizedAvatar() {
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        PresignUploadRequest request = new PresignUploadRequest(
                null, MediaScope.AVATAR, null, "image/jpeg", 6L * 1024 * 1024
        );

        assertThatThrownBy(() -> mediaService.presignUpload(request))
                .isInstanceOf(MediaValidationException.class)
                .hasMessageContaining("File size");
    }

    @Test
    void presignUpload_shouldRejectViewerUploadingToNote() {
        UUID noteId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(noteService.resolveActiveAccessRole(noteId)).thenReturn(NoteAccessRole.VIEWER);

        PresignUploadRequest request = new PresignUploadRequest(
                null, MediaScope.NOTE_IMAGE, noteId, "image/png", 2048L
        );

        assertThatThrownBy(() -> mediaService.presignUpload(request))
                .isInstanceOf(MediaAccessDeniedException.class)
                .hasMessageContaining("Viewers cannot upload");
    }

    @Test
    void presignUpload_shouldAllowEditorUploadingNoteAudio() {
        UUID noteId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(noteService.resolveActiveAccessRole(noteId)).thenReturn(NoteAccessRole.EDITOR);
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.empty());
        when(mediaAssetRepository.save(any(MediaAsset.class))).thenAnswer(inv -> inv.getArgument(0));
        when(storageClient.presignPut(anyString(), eq("audio/mp4"), eq(4096L), any()))
                .thenReturn(new MediaStorageClient.PresignedUpload(
                        "https://r2.example/put",
                        Map.of("Content-Type", "audio/mp4", "Content-Length", "4096"),
                        OffsetDateTime.now().plusMinutes(10)
                ));

        PresignUploadResponse response = mediaService.presignUpload(new PresignUploadRequest(
                mediaId, MediaScope.NOTE_AUDIO, noteId, "audio/mp4", 4096L
        ));

        assertThat(response.mediaId()).isEqualTo(mediaId);
        assertThat(response.mediaRef()).isEqualTo("media://" + mediaId);
        assertThat(response.uploadUrl()).isEqualTo("https://r2.example/put");

        ArgumentCaptor<MediaAsset> captor = ArgumentCaptor.forClass(MediaAsset.class);
        verify(mediaAssetRepository).save(captor.capture());
        assertThat(captor.getValue().getObjectKey())
                .isEqualTo("notes/" + noteId + "/audio/" + mediaId + ".m4a");
        assertThat(captor.getValue().getStatus()).isEqualTo(MediaStatus.PENDING);
    }

    @Test
    void presignUpload_shouldBeIdempotentForExistingPendingUpload() {
        UUID mediaId = UUID.randomUUID();
        MediaAsset existing = MediaAsset.builder()
                .id(mediaId)
                .ownerId(userId)
                .scope(MediaScope.AVATAR)
                .objectKey("avatars/" + userId + "/" + mediaId + ".jpg")
                .mimeType("image/jpeg")
                .sizeBytes(1000L)
                .status(MediaStatus.PENDING)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.of(existing));
        when(mediaAssetRepository.save(any(MediaAsset.class))).thenAnswer(inv -> inv.getArgument(0));
        when(storageClient.presignPut(eq(existing.getObjectKey()), eq("image/jpeg"), eq(2000L), any()))
                .thenReturn(new MediaStorageClient.PresignedUpload(
                        "https://r2.example/put-retry",
                        Map.of("Content-Type", "image/jpeg", "Content-Length", "2000"),
                        OffsetDateTime.now().plusMinutes(10)
                ));

        PresignUploadResponse response = mediaService.presignUpload(new PresignUploadRequest(
                mediaId, MediaScope.AVATAR, null, "image/jpeg", 2000L
        ));

        assertThat(response.uploadUrl()).isEqualTo("https://r2.example/put-retry");
        assertThat(existing.getSizeBytes()).isEqualTo(2000L);
    }

    @Test
    void confirmUpload_shouldVerifyHeadObjectAndMarkReady() {
        UUID mediaId = UUID.randomUUID();
        MediaAsset pending = MediaAsset.builder()
                .id(mediaId)
                .ownerId(userId)
                .scope(MediaScope.AVATAR)
                .objectKey("avatars/" + userId + "/" + mediaId + ".jpg")
                .mimeType("image/jpeg")
                .sizeBytes(1500L)
                .status(MediaStatus.PENDING)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.of(pending));
        when(storageClient.headObject(pending.getObjectKey()))
                .thenReturn(Optional.of(new MediaStorageClient.StoredObjectMetadata(1500L, "image/jpeg", "\"etag-123\"")));
        when(mediaAssetRepository.save(any(MediaAsset.class))).thenAnswer(inv -> inv.getArgument(0));

        ConfirmMediaResponse response = mediaService.confirmUpload(mediaId);

        assertThat(response.status()).isEqualTo(MediaStatus.READY);
        assertThat(response.etag()).isEqualTo("\"etag-123\"");
        assertThat(response.mediaRef()).isEqualTo("media://" + mediaId);
    }

    @Test
    void confirmUpload_shouldFailWhenObjectMissingInStorage() {
        UUID mediaId = UUID.randomUUID();
        MediaAsset pending = MediaAsset.builder()
                .id(mediaId)
                .ownerId(userId)
                .scope(MediaScope.AVATAR)
                .objectKey("avatars/" + userId + "/" + mediaId + ".jpg")
                .mimeType("image/jpeg")
                .sizeBytes(1500L)
                .status(MediaStatus.PENDING)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.of(pending));
        when(storageClient.headObject(pending.getObjectKey())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.confirmUpload(mediaId))
                .isInstanceOf(MediaValidationException.class)
                .hasMessageContaining("not found in cloud storage");
    }

    @Test
    void presignDownload_shouldThrowNotReadyWhenAssetIsPending() {
        UUID mediaId = UUID.randomUUID();
        MediaAsset pending = MediaAsset.builder()
                .id(mediaId)
                .ownerId(userId)
                .scope(MediaScope.AVATAR)
                .objectKey("avatars/" + userId + "/" + mediaId + ".jpg")
                .mimeType("image/jpeg")
                .sizeBytes(1500L)
                .status(MediaStatus.PENDING)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> mediaService.presignDownload(mediaId))
                .isInstanceOf(MediaNotReadyException.class);
    }

    @Test
    void presignDownload_shouldRejectUnauthorizedNoteReader() {
        UUID mediaId = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        MediaAsset ready = MediaAsset.builder()
                .id(mediaId)
                .ownerId(UUID.randomUUID())
                .noteId(noteId)
                .scope(MediaScope.NOTE_IMAGE)
                .objectKey("notes/" + noteId + "/images/" + mediaId + ".png")
                .mimeType("image/png")
                .sizeBytes(1500L)
                .status(MediaStatus.READY)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.of(ready));
        doThrow(new NoteNotFoundException(noteId.toString())).when(noteService).requireVisible(noteId);

        assertThatThrownBy(() -> mediaService.presignDownload(mediaId))
                .isInstanceOf(MediaAccessDeniedException.class);
    }

    @Test
    void deleteMedia_shouldAllowNoteOwnerToDeleteCollaboratorUpload() {
        UUID mediaId = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        MediaAsset asset = MediaAsset.builder()
                .id(mediaId)
                .ownerId(UUID.randomUUID())
                .noteId(noteId)
                .scope(MediaScope.NOTE_IMAGE)
                .objectKey("notes/" + noteId + "/images/" + mediaId + ".jpg")
                .mimeType("image/jpeg")
                .sizeBytes(1024L)
                .status(MediaStatus.READY)
                .build();

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(userId));
        when(mediaAssetRepository.findById(mediaId)).thenReturn(Optional.of(asset));
        when(noteService.isOwner(noteId)).thenReturn(true);
        when(storageClient.isEnabled()).thenReturn(true);

        mediaService.deleteMedia(mediaId);

        assertThat(asset.getStatus()).isEqualTo(MediaStatus.DELETED);
        assertThat(asset.getDeletedAt()).isNotNull();
        verify(mediaAssetRepository).save(asset);
        verify(storageClient).deleteObject(asset.getObjectKey());
    }
}
