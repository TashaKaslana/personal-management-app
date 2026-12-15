package com.example.personal_management_app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personal_management_app.core.service.MaintenanceState
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.entities.PanelUserMetaEntity
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.repositories.NoteRepository
import com.example.personal_management_app.data.repositories.PanelUserMetaRepository
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.data.sync.SyncEvent
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.extractPinnedPanels
import com.example.personal_management_app.ui.components.note.flattenBlocks
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.utils.matchesQuery
import com.example.personal_management_app.utils.matchesSearch
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class PinnedPanelItem(
    val note: NoteEntity,
    val panel: NoteBlock.ModelBox
)

data class PanelReminderItem(
    val note: NoteEntity,
    val panel: NoteBlock.ModelBox,
    val reminder: NoteReminder,
    val tags: List<String> = emptyList()
)

@HiltViewModel
class NoteViewModel @Inject constructor(
    private val repository: NoteRepository,
    private val panelUserMetaRepository: PanelUserMetaRepository,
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

    private val _panelUserMeta = MutableStateFlow<List<PanelUserMetaEntity>>(emptyList())
    val panelUserMeta: StateFlow<List<PanelUserMetaEntity>> = _panelUserMeta.asStateFlow()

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
        viewModelScope.launch {
            panelUserMetaRepository.observeAllForCurrentUser().collect { metas ->
                _panelUserMeta.value = metas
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
        val personalPanelTagsByNote = _panelUserMeta.value
            .groupBy { it.noteId }
            .mapValues { (_, metas) -> metas.flatMap { it.tags }.distinct() }
        return _notes.value.filter { note ->
            (note.archivedAt != null) == archived && (
                note.matchesQuery(query) ||
                    (query.isNotBlank() && personalPanelTagsByNote[note.id].orEmpty().any { it.matchesSearch(query) })
            )
        }
    }

    fun filterPinnedPanels(query: String = ""): List<PinnedPanelItem> {
        val result = mutableListOf<PinnedPanelItem>()
        for (note in _notes.value) {
            if (note.archivedAt != null || note.deletedAt != null) continue
            val pinned = loadNoteContent(note.content).extractPinnedPanels()
            for (panel in pinned) {
                val matches = query.isBlank() ||
                    panel.name.matchesSearch(query) ||
                    panel.title.matchesSearch(query) ||
                    note.title.matchesSearch(query)
                if (matches) {
                    result.add(PinnedPanelItem(note = note, panel = panel))
                }
            }
        }
        return result
    }

    fun filterReminders(query: String = ""): List<NoteEntity> {
        return _notes.value.filter { note ->
            note.reminder != null && note.archivedAt == null && note.matchesQuery(query)
        }.sortedBy { it.reminder?.atMillis }
    }

    fun filterPanelReminders(query: String = ""): List<PanelReminderItem> {
        val notesById = _notes.value
            .filter { it.archivedAt == null && it.deletedAt == null }
            .associateBy { it.id }
        val result = mutableListOf<PanelReminderItem>()
        for (meta in _panelUserMeta.value) {
            val reminder = meta.reminder ?: continue
            val note = notesById[meta.noteId] ?: continue
            val panel = loadNoteContent(note.content)
                .flattenBlocks()
                .filterIsInstance<NoteBlock.ModelBox>()
                .find { it.id == meta.panelId } ?: continue
            val matches = query.isBlank() ||
                panel.name.matchesSearch(query) ||
                panel.title.matchesSearch(query) ||
                note.title.matchesSearch(query) ||
                meta.tags.any { it.matchesSearch(query) }
            if (matches) {
                result.add(
                    PanelReminderItem(
                        note = note,
                        panel = panel,
                        reminder = reminder,
                        tags = meta.tags
                    )
                )
            }
        }
        return result.sortedBy { it.reminder.atMillis }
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

    fun pinNote(noteId: String, pinned: Boolean) {
        repository.pin(noteId, pinned)
        loadNotes()
    }

    fun duplicateNote(note: NoteEntity) {
        viewModelScope.launch {
            repository.insert(note.copy(id = UUID.randomUUID().toString(), title = "${note.title} (Bản sao)", isPinned = false, collaboratorCount = 0, ownerId = "", accessRole = "OWNER"))
            loadNotes()
        }
    }
}
