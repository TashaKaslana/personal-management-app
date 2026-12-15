package com.example.personal_management_app.notification.infrastructure.persistence.repositories;

import com.example.personal_management_app.notification.enums.NotificationActionStatus;
import com.example.personal_management_app.notification.enums.NotificationCategory;
import com.example.personal_management_app.notification.enums.NotificationPushStatus;
import com.example.personal_management_app.notification.enums.NotificationReferenceType;
import com.example.personal_management_app.notification.infrastructure.persistence.entities.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    @Query("""
            SELECT n FROM Notification n
            WHERE n.recipientId = :recipientId
              AND (:unreadOnly = false OR n.readAt IS NULL)
              AND (:category IS NULL OR n.category = :category)
            ORDER BY n.createdAt DESC
            """)
    Page<Notification> findFiltered(
            @Param("recipientId") UUID recipientId,
            @Param("unreadOnly") boolean unreadOnly,
            @Param("category") NotificationCategory category,
            Pageable pageable);

    Optional<Notification> findByIdAndRecipientId(UUID id, UUID recipientId);

    long countByRecipientIdAndReadAtIsNull(UUID recipientId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.readAt = :now, n.updatedAt = :now WHERE n.recipientId = :recipientId AND n.readAt IS NULL")
    int markAllAsRead(@Param("recipientId") UUID recipientId, @Param("now") OffsetDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.pushStatus = :status, n.pushSentAt = :sentAt, n.updatedAt = :now WHERE n.id = :id")
    int updatePushResult(
            @Param("id") UUID id,
            @Param("status") NotificationPushStatus status,
            @Param("sentAt") OffsetDateTime sentAt,
            @Param("now") OffsetDateTime now);

    List<Notification> findByRecipientIdAndReferenceTypeAndReferenceIdAndActionStatus(
            UUID recipientId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            NotificationActionStatus actionStatus);
}
