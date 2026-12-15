package com.example.personal_management_app.notification.infrastructure.persistence.repositories;

import com.example.personal_management_app.notification.infrastructure.persistence.entities.UserFcmToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserFcmTokenRepository extends JpaRepository<UserFcmToken, UUID> {
    Optional<UserFcmToken> findByToken(String token);

    List<UserFcmToken> findByUserIdAndActiveTrue(UUID userId);

    long deleteByUserIdAndToken(UUID userId, String token);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserFcmToken t set t.active = false, t.updatedAt = :now where t.token in :tokens")
    int deactivateByTokens(@Param("tokens") Collection<String> tokens, @Param("now") OffsetDateTime now);
}
