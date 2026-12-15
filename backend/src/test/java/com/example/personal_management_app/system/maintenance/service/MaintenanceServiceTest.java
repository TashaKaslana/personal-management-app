package com.example.personal_management_app.system.maintenance.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.system.maintenance.dtos.MaintenanceStatusDto;
import com.example.personal_management_app.system.maintenance.dtos.UpdateMaintenanceRequest;
import com.example.personal_management_app.system.maintenance.infrastructure.persistence.entities.SystemMaintenance;
import com.example.personal_management_app.system.maintenance.infrastructure.persistence.repositories.SystemMaintenanceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MaintenanceServiceTest {

    @Mock private SystemMaintenanceRepository repository;
    @Mock private CurrentUserProvider currentUserProvider;

    @InjectMocks
    private MaintenanceService service;

    @Test
    void getStatus_shouldCacheResultAfterFirstRead() {
        SystemMaintenance entity = new SystemMaintenance();
        entity.setId(SystemMaintenance.SINGLETON_ID);
        entity.setEnabled(false);
        entity.setMessage("OK");
        entity.setUpdatedAt(OffsetDateTime.now());
        when(repository.findById(SystemMaintenance.SINGLETON_ID)).thenReturn(Optional.of(entity));

        MaintenanceStatusDto first = service.getStatus();
        MaintenanceStatusDto second = service.getStatus();

        assertThat(first.enabled()).isFalse();
        assertThat(second).isSameAs(first);
        verify(repository, times(1)).findById(SystemMaintenance.SINGLETON_ID);
    }

    @Test
    void updateMaintenance_shouldPersistAndRefreshCache() {
        UUID actorId = UUID.randomUUID();
        OffsetDateTime eta = OffsetDateTime.now().plusHours(1);
        when(repository.findById(SystemMaintenance.SINGLETON_ID)).thenReturn(Optional.empty());
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));
        when(repository.save(any(SystemMaintenance.class))).thenAnswer(inv -> inv.getArgument(0));

        MaintenanceStatusDto updated = service.updateMaintenance(
                new UpdateMaintenanceRequest(true, "Deploying v2", eta));

        assertThat(updated.enabled()).isTrue();
        assertThat(updated.message()).isEqualTo("Deploying v2");
        assertThat(updated.estimatedEndAt()).isEqualTo(eta);
        assertThat(updated.updatedBy()).isEqualTo(actorId);
        assertThat(service.getStatus().enabled()).isTrue();
        assertThat(service.getSnapshot().enabled()).isTrue();
    }
}
