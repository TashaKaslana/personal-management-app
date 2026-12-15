package com.example.personal_management_app.feedback.core.infrastructure.persistence.repositories;

import com.example.personal_management_app.feedback.core.enums.FeedbackStatus;
import com.example.personal_management_app.feedback.core.enums.FeedbackType;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.entities.Feedback;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.projections.FeedbackStatusCount;
import com.example.personal_management_app.feedback.core.infrastructure.persistence.projections.FeedbackTypeCount;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {

    List<Feedback> findByUserIdOrderByCreatedAtDesc(UUID userId);

    @Query("""
            SELECT f FROM Feedback f
            WHERE (:status IS NULL OR f.status = :status)
              AND (:feedbackType IS NULL OR f.feedbackType = :feedbackType)
            """)
    Page<Feedback> findAllFiltered(
            @Param("status") FeedbackStatus status,
            @Param("feedbackType") FeedbackType feedbackType,
            Pageable pageable);

    long countByCreatedAtGreaterThanEqual(OffsetDateTime since);

    @Query("SELECT COUNT(DISTINCT f.userId) FROM Feedback f")
    long countDistinctUsers();

    @Query("SELECT f.status AS status, COUNT(f) AS count FROM Feedback f GROUP BY f.status")
    List<FeedbackStatusCount> countGroupedByStatus();

    @Query("SELECT f.feedbackType AS feedbackType, COUNT(f) AS count FROM Feedback f GROUP BY f.feedbackType")
    List<FeedbackTypeCount> countGroupedByType();
}
