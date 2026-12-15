package com.example.personal_management_app.admin.dtos;

import com.example.personal_management_app.feedback.core.dtos.FeedbackStatsDto;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;

import java.util.Map;

public record AdminOverviewStatsDto(
        UserStats users,
        NoteStats notes,
        MediaStats media,
        FeedbackStatsDto feedbacks
) {
    public record UserStats(
            long totalUsers,
            long activeUsers,
            long deletedUsers,
            long newUsersLast7Days,
            long newUsersLast30Days,
            Map<UserRoleEnum, Long> usersByRole
    ) {
    }

    public record NoteStats(
            long totalNotes,
            long activeNotes,
            long newNotesLast7Days
    ) {
    }

    public record MediaStats(
            long totalMediaAssets,
            long totalStorageBytes
    ) {
    }
}
