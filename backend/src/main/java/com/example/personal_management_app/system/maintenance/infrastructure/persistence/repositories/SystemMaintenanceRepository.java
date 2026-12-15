package com.example.personal_management_app.system.maintenance.infrastructure.persistence.repositories;

import com.example.personal_management_app.system.maintenance.infrastructure.persistence.entities.SystemMaintenance;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SystemMaintenanceRepository extends JpaRepository<SystemMaintenance, Short> {
}
