package com.example.personal_management_app.admin.service;

import com.example.personal_management_app.admin.dtos.AdminOverviewStatsDto;
import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.feedback.core.service.FeedbackService;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.infrastructure.persistence.repositories.MediaAssetRepository;
import com.example.personal_management_app.note.core.infrastructure.persistence.repositories.NoteRepository;
import com.example.personal_management_app.user.core.infrastructure.persistence.projections.UserRoleCountProjection;
import com.example.personal_management_app.user.core.infrastructure.persistence.repositories.UserRepository;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminStatsService {

    private final UserRepository userRepository;
    private final NoteRepository noteRepository;
    private final MediaAssetRepository mediaAssetRepository;
    private final FeedbackService feedbackService;

    public AdminOverviewStatsDto getOverviewStats() {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime last7Days = now.minusDays(7);
        OffsetDateTime last30Days = now.minusDays(30);

        Map<UserRoleEnum, Long> usersByRole = new EnumMap<>(UserRoleEnum.class);
        for (UserRoleEnum role : UserRoleEnum.values()) {
            usersByRole.put(role, 0L);
        }
        for (UserRoleCountProjection row : userRepository.countActiveGroupedByRole()) {
            if (row.getRoleName() != null) {
                usersByRole.put(row.getRoleName(), row.getCount());
            }
        }

        AdminOverviewStatsDto.UserStats userStats = new AdminOverviewStatsDto.UserStats(
                userRepository.count(),
                userRepository.countActiveUsers(),
                userRepository.countDeletedUsers(),
                userRepository.countCreatedSince(last7Days),
                userRepository.countCreatedSince(last30Days),
                usersByRole
        );

        AdminOverviewStatsDto.NoteStats noteStats = new AdminOverviewStatsDto.NoteStats(
                noteRepository.count(),
                noteRepository.countAllActiveNotes(),
                noteRepository.countCreatedSince(last7Days)
        );

        AdminOverviewStatsDto.MediaStats mediaStats = new AdminOverviewStatsDto.MediaStats(
                mediaAssetRepository.countActiveAssets(MediaStatus.DELETED),
                mediaAssetRepository.sumActiveStorageBytes(MediaStatus.DELETED)
        );

        FeedbackStatsDto feedbackStats = feedbackService.getStatistics();

        return new AdminOverviewStatsDto(userStats, noteStats, mediaStats, feedbackStats);
    }
}
