package com.example.personal_management_app.core.service

import com.example.personal_management_app.data.remote.MaintenanceStatusDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class MaintenanceState(
    val isUnderMaintenance: Boolean = false,
    val message: String? = null,
    val estimatedEndAt: String? = null,
)

@Singleton
class MaintenanceManager @Inject constructor() {
    private val _state = MutableStateFlow(MaintenanceState())
    val state: StateFlow<MaintenanceState> = _state.asStateFlow()

    val isUnderMaintenance: Boolean
        get() = _state.value.isUnderMaintenance

    fun markUnderMaintenance(message: String? = null, estimatedEndAt: String? = null) {
        val current = _state.value
        _state.value = MaintenanceState(
            isUnderMaintenance = true,
            message = message?.takeIf { it.isNotBlank() } ?: current.message,
            estimatedEndAt = estimatedEndAt ?: current.estimatedEndAt,
        )
    }

    fun clearMaintenance() {
        if (_state.value.isUnderMaintenance) {
            _state.value = MaintenanceState(isUnderMaintenance = false)
        }
    }

    fun updateFromDto(dto: MaintenanceStatusDto) {
        if (dto.enabled) {
            markUnderMaintenance(dto.message, dto.estimatedEndAt)
        } else {
            clearMaintenance()
        }
    }
}
