package com.example.personal_management_app.media.core.service;

import com.example.personal_management_app.media.core.enums.MediaScope;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.infrastructure.persistence.entities.MediaAsset;
import com.example.personal_management_app.media.core.infrastructure.persistence.repositories.MediaAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaCleanupServiceTest {

    @Mock
    private MediaAssetRepository mediaAssetRepository;

    @Mock
    private MediaStorageClient storageClient;

    private MediaCleanupService cleanupService;

    @BeforeEach
    void setUp() {
        cleanupService = new MediaCleanupService(mediaAssetRepository, storageClient);
    }

    @Test
    void cleanupExpiredAndOrphaned_shouldSkipWhenStorageDisabled() {
        when(storageClient.isEnabled()).thenReturn(false);

        int purged = cleanupService.cleanupExpiredAndOrphaned();

        assertThat(purged).isZero();
        verifyNoInteractions(mediaAssetRepository);
    }

    @Test
    void cleanupExpiredAndOrphaned_shouldPurgeExpiredPendingAndDeletedAssets() {
        MediaAsset expiredPending = MediaAsset.builder()
                .id(UUID.randomUUID())
                .ownerId(UUID.randomUUID())
                .scope(MediaScope.AVATAR)
                .objectKey("avatars/u/pending.jpg")
                .mimeType("image/jpeg")
                .sizeBytes(100L)
                .status(MediaStatus.PENDING)
                .build();
        MediaAsset orphanedNoteImage = MediaAsset.builder()
                .id(UUID.randomUUID())
                .ownerId(UUID.randomUUID())
                .noteId(null)
                .scope(MediaScope.NOTE_IMAGE)
                .objectKey("notes/n/images/orphan.png")
                .mimeType("image/png")
                .sizeBytes(200L)
                .status(MediaStatus.READY)
                .build();

        when(storageClient.isEnabled()).thenReturn(true);
        when(mediaAssetRepository.findExpiredPending(eq(MediaStatus.PENDING), any(), any()))
                .thenReturn(List.of(expiredPending));
        when(mediaAssetRepository.findCleanupCandidates(eq(MediaStatus.DELETED), eq(MediaScope.AVATAR), any()))
                .thenReturn(List.of(orphanedNoteImage));

        int purged = cleanupService.cleanupExpiredAndOrphaned();

        assertThat(purged).isEqualTo(2);
        verify(storageClient).deleteObject("avatars/u/pending.jpg");
        verify(storageClient).deleteObject("notes/n/images/orphan.png");
        verify(mediaAssetRepository).delete(expiredPending);
        verify(mediaAssetRepository).delete(orphanedNoteImage);
    }
}
