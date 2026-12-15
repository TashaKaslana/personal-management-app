package com.example.personal_management_app.system.maintenance.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.core.security.MaintenanceStateProvider;
import com.example.personal_management_app.system.maintenance.dtos.MaintenanceStatusDto;
import com.example.personal_management_app.system.maintenance.dtos.UpdateMaintenanceRequest;
import com.example.personal_management_app.system.maintenance.infrastructure.persistence.entities.SystemMaintenance;
import com.example.personal_management_app.system.maintenance.infrastructure.persistence.repositories.SystemMaintenanceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class MaintenanceService implements MaintenanceStateProvider {

    public static final String DEFAULT_MESSAGE =
            "System is currently under maintenance. Please try again later.";

    private final SystemMaintenanceRepository repository;
    private final CurrentUserProvider currentUserProvider;

    private volatile MaintenanceStatusDto cachedStatus;

    @Transactional(readOnly = true)
    public MaintenanceStatusDto getStatus() {
        MaintenanceStatusDto current = cachedStatus;
        if (current != null) {
            return current;
        }
        MaintenanceStatusDto loaded = repository.findById(SystemMaintenance.SINGLETON_ID)
                .map(this::toDto)
                .orElseGet(() -> new MaintenanceStatusDto(false, DEFAULT_MESSAGE, null, null, null));
        cachedStatus = loaded;
        return loaded;
    }

    @Transactional
    public MaintenanceStatusDto updateMaintenance(UpdateMaintenanceRequest request) {
        SystemMaintenance entity = repository.findById(SystemMaintenance.SINGLETON_ID)
                .orElseGet(() -> {
                    SystemMaintenance created = new SystemMaintenance();
                    created.setId(SystemMaintenance.SINGLETON_ID);
                    created.setMessage(DEFAULT_MESSAGE);
                    return created;
                });

        entity.setEnabled(Boolean.TRUE.equals(request.enabled()));
        if (request.message() != null) {
            String trimmed = request.message().trim();
            entity.setMessage(trimmed.isEmpty() ? DEFAULT_MESSAGE : trimmed);
        } else if (entity.getMessage() == null || entity.getMessage().isBlank()) {
            entity.setMessage(DEFAULT_MESSAGE);
        }
        entity.setEstimatedEndAt(request.estimatedEndAt());
        entity.setUpdatedAt(OffsetDateTime.now());
        entity.setUpdatedBy(currentUserProvider.getCurrentUserId().orElse(null));

        SystemMaintenance saved = repository.save(entity);
        MaintenanceStatusDto dto = toDto(saved);
        cachedStatus = dto;
        log.info("Maintenance mode updated: enabled={}, estimatedEndAt={}, updatedBy={}",
                dto.enabled(), dto.estimatedEndAt(), dto.updatedBy());
        return dto;
    }

    @Override
    public MaintenanceSnapshot getSnapshot() {
        MaintenanceStatusDto status = getStatus();
        return new MaintenanceSnapshot(status.enabled(), status.message(), status.estimatedEndAt());
    }

    private MaintenanceStatusDto toDto(SystemMaintenance entity) {
        return new MaintenanceStatusDto(
                entity.isEnabled(),
                entity.getMessage(),
                entity.getEstimatedEndAt(),
                entity.getUpdatedAt(),
                entity.getUpdatedBy()
        );
    }
}
