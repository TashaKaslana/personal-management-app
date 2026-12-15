package com.example.personal_management_app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personal_management_app.data.entities.TagEntity
import com.example.personal_management_app.data.entities.tagColors
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.repositories.TagRepository
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.utils.matchesSearch
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TagViewModel @Inject constructor(
    private val repository: TagRepository,
    private val syncEngine: SyncEngine
) : ViewModel() {
    val tags = repository.tags

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun refresh() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                syncEngine.syncNow(setOf(SyncDomain.TAG, SyncDomain.NOTE))
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun filter(query: String): List<TagEntity> {
        return tags.value.filter { tag ->
            query.isBlank() || tag.name.matchesSearch(query)
        }
    }

    fun noteCount(name: String): Int = repository.noteCount(name)

    suspend fun save(id: String?, name: String, color: String): String? {
        val trimmed = name.trim()

        if (trimmed.isBlank()) return "Tên nhãn không được để trống"

        val taken = tags.value.any { it.id != id && it.name.equals(trimmed, ignoreCase = true) }
        if (taken) return "Nhãn này đã tồn tại"

        val safeColor = color.takeIf { it in tagColors } ?: tagColors.first()

        if (id == null) {
            repository.add(trimmed, safeColor)
        } else {
            repository.update(id, trimmed, safeColor)
        }
        return null
    }

    fun delete(id: String) {
        repository.delete(id)
    }
}
