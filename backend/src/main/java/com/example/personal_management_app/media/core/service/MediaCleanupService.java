package com.example.personal_management_app.media.core.service;

import com.example.personal_management_app.media.core.enums.MediaScope;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.infrastructure.persistence.entities.MediaAsset;
import com.example.personal_management_app.media.core.infrastructure.persistence.repositories.MediaAssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaCleanupService {

    private static final int BATCH_SIZE = 100;

    private final MediaAssetRepository mediaAssetRepository;
    private final MediaStorageClient storageClient;

    @Value("${app.storage.cleanup.pending-expiry-hours:24}")
    private long pendingExpiryHours = 24;

    public int cleanupExpiredAndOrphaned() {
        if (!storageClient.isEnabled()) {
            return 0;
        }

        int deletedCount = 0;
        OffsetDateTime cutoff = OffsetDateTime.now().minusHours(Math.max(1, pendingExpiryHours));

        List<MediaAsset> expiredPending = mediaAssetRepository.findExpiredPending(
                MediaStatus.PENDING,
                cutoff,
                PageRequest.of(0, BATCH_SIZE)
        );
        deletedCount += purgeAssets(expiredPending);

        List<MediaAsset> candidates = mediaAssetRepository.findCleanupCandidates(
                MediaStatus.DELETED,
                MediaScope.AVATAR,
                PageRequest.of(0, BATCH_SIZE)
        );
        deletedCount += purgeAssets(candidates);

        if (deletedCount > 0) {
            log.info("Media cleanup purged {} expired/orphaned asset(s)", deletedCount);
        }
        return deletedCount;
    }

    private int purgeAssets(List<MediaAsset> assets) {
        int purged = 0;
        for (MediaAsset asset : assets) {
            try {
                storageClient.deleteObject(asset.getObjectKey());
                mediaAssetRepository.delete(asset);
                purged++;
            } catch (RuntimeException ex) {
                log.warn("Media cleanup failed for asset {} (will retry next run): {}",
                        asset.getId(), ex.getMessage());
            }
        }
        return purged;
    }
}
