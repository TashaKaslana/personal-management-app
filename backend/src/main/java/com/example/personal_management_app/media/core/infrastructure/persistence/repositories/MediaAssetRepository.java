package com.example.personal_management_app.media.core.infrastructure.persistence.repositories;

import com.example.personal_management_app.media.core.enums.MediaScope;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.infrastructure.persistence.entities.MediaAsset;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, UUID> {

    @Query("""
            SELECT m FROM MediaAsset m
            WHERE m.status = :pendingStatus
              AND m.createdAt < :cutoff
            ORDER BY m.createdAt ASC
            """)
    List<MediaAsset> findExpiredPending(@Param("pendingStatus") MediaStatus pendingStatus,
                                        @Param("cutoff") OffsetDateTime cutoff,
                                        Pageable pageable);

    @Query("""
            SELECT m FROM MediaAsset m
            WHERE m.status = :deletedStatus
               OR (m.scope <> :avatarScope AND m.noteId IS NULL)
            ORDER BY m.updatedAt ASC
            """)
    List<MediaAsset> findCleanupCandidates(@Param("deletedStatus") MediaStatus deletedStatus,
                                           @Param("avatarScope") MediaScope avatarScope,
                                           Pageable pageable);

    @Query("""
            SELECT COUNT(m) FROM MediaAsset m
            WHERE m.status <> :deletedStatus
              AND m.deletedAt IS NULL
            """)
    long countActiveAssets(@Param("deletedStatus") MediaStatus deletedStatus);

    @Query("""
            SELECT COALESCE(SUM(m.sizeBytes), 0) FROM MediaAsset m
            WHERE m.status <> :deletedStatus
              AND m.deletedAt IS NULL
            """)
    long sumActiveStorageBytes(@Param("deletedStatus") MediaStatus deletedStatus);
}
