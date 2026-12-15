package com.example.personal_management_app.admin.controller;

import com.example.personal_management_app.admin.dtos.AdminOverviewStatsDto;
import com.example.personal_management_app.admin.service.AdminStatsService;
import com.example.personal_management_app.core.responses.RestApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/stats")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
public class AdminStatsController {

    private final AdminStatsService adminStatsService;

    @GetMapping("/overview")
    public ResponseEntity<RestApiResponse<AdminOverviewStatsDto>> getOverviewStats() {
        AdminOverviewStatsDto stats = adminStatsService.getOverviewStats();
        return RestApiResponse.success(stats, "Admin overview statistics retrieved successfully");
    }
}
