package com.example.personal_management_app.data.sync

import com.example.personal_management_app.core.service.MaintenanceManager
import com.example.personal_management_app.data.remote.BackendApi
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Checks the backend's public maintenance status endpoint and updates [MaintenanceManager]. */
interface MaintenanceStatusChecker {
    /**
     * Queries `GET /system/maintenance`.
     * @return `true` if the backend is still under maintenance, `false` if it is back online.
     */
    suspend fun refreshStatus(): Boolean
}

object NoOpMaintenanceStatusChecker : MaintenanceStatusChecker {
    override suspend fun refreshStatus(): Boolean = false
}

@Singleton
class BackendMaintenanceStatusChecker @Inject constructor(
    private val api: BackendApi,
    private val maintenanceManager: MaintenanceManager,
) : MaintenanceStatusChecker {
    override suspend fun refreshStatus(): Boolean {
        return try {
            val response = api.maintenance.getMaintenanceStatus()
            val dto = response.body()?.data
            if (response.isSuccessful && dto != null) {
                maintenanceManager.updateFromDto(dto)
                dto.enabled
            } else {
                maintenanceManager.isUnderMaintenance
            }
        } catch (_: IOException) {
            maintenanceManager.isUnderMaintenance
        } catch (_: Exception) {
            maintenanceManager.isUnderMaintenance
        }
    }
}
