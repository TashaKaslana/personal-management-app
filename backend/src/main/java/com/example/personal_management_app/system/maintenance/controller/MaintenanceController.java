package com.example.personal_management_app.system.maintenance.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.system.maintenance.dtos.MaintenanceStatusDto;
import com.example.personal_management_app.system.maintenance.dtos.UpdateMaintenanceRequest;
import com.example.personal_management_app.system.maintenance.service.MaintenanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class MaintenanceController {

    private final MaintenanceService maintenanceService;

    @GetMapping("/system/maintenance")
    public ResponseEntity<RestApiResponse<MaintenanceStatusDto>> getMaintenanceStatus() {
        MaintenanceStatusDto status = maintenanceService.getStatus();
        return RestApiResponse.success(status, "Maintenance status retrieved successfully");
    }

    @PutMapping("/admin/maintenance")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<RestApiResponse<MaintenanceStatusDto>> updateMaintenanceStatus(
            @Valid @RequestBody UpdateMaintenanceRequest request) {
        MaintenanceStatusDto updated = maintenanceService.updateMaintenance(request);
        return RestApiResponse.success(updated, "Maintenance status updated successfully");
    }
}
