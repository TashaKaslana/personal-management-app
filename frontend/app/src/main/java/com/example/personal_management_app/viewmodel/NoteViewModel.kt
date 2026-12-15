package com.example.personal_management_app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personal_management_app.core.service.MaintenanceState
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.repositories.NoteRepository
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.data.sync.SyncEvent
import com.example.personal_management_app.utils.matchesQuery
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NoteViewModel @Inject constructor(
    private val repository: NoteRepository,
    private val syncEngine: SyncEngine
) : ViewModel() {
    val syncEvents: SharedFlow<SyncEvent> = syncEngine.events
    val isOnline: StateFlow<Boolean> = syncEngine.isOnline
    val isSyncing: StateFlow<Boolean> = syncEngine.isSyncing
    val maintenanceState: StateFlow<MaintenanceState> = syncEngine.maintenanceState
    private val _notes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val notes = _notes.asStateFlow()

    private val _trashNotes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val trashNotes = _trashNotes.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        loadNotes()
        viewModelScope.launch {
            repository.getNotesFlow().collect { list ->
                _notes.value = list
            }
        }
        viewModelScope.launch {
            repository.getTrashFlow().collect { list ->
                _trashNotes.value = list
            }
        }
    }

    fun retryFromMaintenance() {
        viewModelScope.launch {
            syncEngine.checkMaintenanceAndSync()
        }
    }

    fun refresh(onComplete: (() -> Unit)? = null) {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                syncEngine.syncNow(setOf(SyncDomain.TAG, SyncDomain.NOTE))
                _notes.value = repository.getList()
                onComplete?.invoke()
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun loadNotes() {
        viewModelScope.launch {
            _notes.value = repository.getList()
        }
    }

    fun updateNote(note: NoteEntity) {
        viewModelScope.launch {
            repository.update(note)
            loadNotes()
        }
    }

    fun filterNotes(archived: Boolean, query: String = ""): List<NoteEntity> {
        return _notes.value.filter { note ->
            (note.archivedAt != null) == archived && note.matchesQuery(query)
        }
    }

    fun filterReminders(query: String = ""): List<NoteEntity> {
        return _notes.value.filter { note ->
            note.reminder != null && note.archivedAt == null && note.matchesQuery(query)
        }.sortedBy { it.reminder?.atMillis }
    }

    fun getNote(noteId: String): NoteEntity? {
        return repository.get(noteId)
    }

    fun filterTrash(query: String = ""): List<NoteEntity> {
        val list = _trashNotes.value
        return if (query.isBlank()) {
            list
        } else {
            list.filter { it.matchesQuery(query) }
        }
    }

    fun restoreNote(noteId: String) {
        viewModelScope.launch {
            repository.restore(noteId)
            loadNotes()
        }
    }

    fun deleteNoteForever(noteId: String) {
        viewModelScope.launch {
            repository.deleteForever(noteId)
            loadNotes()
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repository.emptyTrash()
            loadNotes()
        }
    }

    fun addNote(note: NoteEntity) {
        viewModelScope.launch {
            repository.insert(note)
            loadNotes()
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            repository.delete(noteId)
            loadNotes()
        }
    }
}
