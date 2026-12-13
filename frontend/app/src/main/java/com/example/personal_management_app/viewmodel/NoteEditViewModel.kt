package com.example.personal_management_app.viewmodel

import javax.inject.Inject

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.crdt.CrdtFeatureFlags
import com.example.personal_management_app.data.crdt.CrdtRemoteApplyResult
import com.example.personal_management_app.data.crdt.NoteCaretOverride
import com.example.personal_management_app.data.crdt.NoteCrdtDocument
import com.example.personal_management_app.data.crdt.NoteCrdtEditorEngine
import com.example.personal_management_app.data.crdt.NoteCrdtProjection
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.mapper.NoteMapper
import com.example.personal_management_app.data.realtime.AblyLiveNoteSessionFactory
import com.example.personal_management_app.data.realtime.CollaboratorPresence
import com.example.personal_management_app.data.realtime.CrdtCheckpointPayload
import com.example.personal_management_app.data.realtime.CrdtDeltaPayload
import com.example.personal_management_app.data.realtime.CrdtSyncReqPayload
import com.example.personal_management_app.data.realtime.CrdtSyncResPayload
import com.example.personal_management_app.data.realtime.LiveConnectionState
import com.example.personal_management_app.data.realtime.LiveMergeOutcome
import com.example.personal_management_app.data.realtime.LiveNoteConflictEngine
import com.example.personal_management_app.data.realtime.LiveNoteOp
import com.example.personal_management_app.data.realtime.LiveNoteSession
import com.example.personal_management_app.data.realtime.MAX_ABLY_CRDT_DELTA_BASE64_CHARS
import com.example.personal_management_app.data.realtime.NoteSnapshot
import com.example.personal_management_app.data.remote.CollaboratorDto
import com.example.personal_management_app.data.repositories.NoteCollaboratorRepository
import com.example.personal_management_app.data.repositories.NoteRepository
import com.example.personal_management_app.data.sync.NoteConflictResolver
import com.example.personal_management_app.data.sync.SyncEngine
import com.example.personal_management_app.dtos.NoteEditDto
import com.example.personal_management_app.dtos.NoteTextStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteCaret
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteHeading
import com.example.personal_management_app.ui.components.note.NoteInlineStyle
import com.example.personal_management_app.ui.components.note.NotePanelType
import com.example.personal_management_app.ui.components.note.NoteStyleTarget
import com.example.personal_management_app.ui.components.note.adjustSpans
import com.example.personal_management_app.ui.components.note.clearInline
import com.example.personal_management_app.ui.components.note.containsBlock
import com.example.personal_management_app.ui.components.note.flattenBlocks
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.loadTitleSpans
import com.example.personal_management_app.ui.components.note.newNoteBlockId
import com.example.personal_management_app.ui.components.note.saveNoteContent
import com.example.personal_management_app.ui.components.note.selectionHasStyle
import com.example.personal_management_app.ui.components.note.toggleInline
import kotlin.math.max
import kotlin.math.min
import dagger.hilt.android.lifecycle.HiltViewModel
import org.automerge.ChangeHash
import java.util.Base64
import java.util.UUID

@HiltViewModel
class NoteEditViewModel @Inject constructor(
    private val mapper: NoteMapper,
    private val noteRepository: NoteRepository,
    private val collaboratorRepository: NoteCollaboratorRepository,
    private val liveSessionFactory: AblyLiveNoteSessionFactory,
    private val sessionManager: SessionManager,
    private val syncEngine: SyncEngine,
    savedStateHandle: SavedStateHandle
) : ViewModel() {
    val isOnline get() = syncEngine.isOnline
    private val noteId: String? = savedStateHandle.get<String>("noteId")

    private val _liveConnectionState = MutableStateFlow(LiveConnectionState.IDLE)
    val liveConnectionState: StateFlow<LiveConnectionState> = _liveConnectionState.asStateFlow()

    private val _activeCollaborators = MutableStateFlow<List<CollaboratorPresence>>(emptyList())
    val activeCollaborators: StateFlow<List<CollaboratorPresence>> = _activeCollaborators.asStateFlow()

    var liveAccessNotice by mutableStateOf<String?>(null)
        private set

    private var liveSession: LiveNoteSession? = null
    private var liveSessionCollectorsJob: Job? = null
    private var opPublishJob: Job? = null
    private var autoSaveJob: Job? = null
    private var currentServerVersion: Long? = noteId?.let { noteRepository.get(it)?.serverVersion }
    private var lastSyncedSnapshot: NoteSnapshot? = noteId?.let { id ->
        noteRepository.get(id)?.let { e ->
            e.serverVersion?.let { v ->
                NoteSnapshot(e.title, e.content, e.backgroundColor, v)
            }
        }
    }
    private var localLiveSeq: Long = 0L
    private var hasLocalDirtyEdits: Boolean = false
    private var applyingRemoteUpdate: Boolean = false
    private var previousCollaboratorIds: Set<String> = emptySet()

    private val useCrdtCollab: Boolean
        get() = CrdtFeatureFlags.useCrdtCollab

    private var initialCrdtState: ByteArray? = noteId?.let { noteRepository.get(it)?.crdtState }
    private var crdtEngine: NoteCrdtEditorEngine? = null
    private var lastPublishedCrdtHeads: Array<ChangeHash>? = null

    var caretOverride by mutableStateOf<NoteCaretOverride?>(null)
        private set

    fun onFieldCompositionChanged(composing: Boolean) {
        val result = crdtEngine?.setComposing(composing, caret) ?: return
        applyRemoteCrdtResult(result)
    }

    /**
     * Applies an incoming binary Automerge delta from a peer or server.
     * Buffers automatically if the focused Compose field has an active IME composition.
     */
    fun applyRemoteCrdtDelta(delta: ByteArray) {
        val engine = ensureCrdtEngine() ?: return
        val result = engine.receiveRemoteDelta(delta, caret) ?: return
        applyRemoteCrdtResult(result)
    }

    fun consumeLiveAccessNotice() {
        liveAccessNotice = null
    }

    var collaborators by mutableStateOf<List<CollaboratorDto>>(emptyList())
        private set

    var collaboratorsLoading by mutableStateOf(false)
        private set

    var collaboratorError by mutableStateOf<String?>(null)
        private set

    fun loadCollaborators() {
        val current = note ?: return
        viewModelScope.launch {
            collaboratorsLoading = true
            collaboratorError = null
            collaboratorRepository.listCollaborators(current.id)
                .onSuccess { list ->
                    collaborators = list
                    note = note?.copy(collaboratorCount = list.size)
                }
                .onFailure { err ->
                    collaboratorError = err.message ?: "Không thể tải danh sách cộng tác viên"
                }
            collaboratorsLoading = false
        }
    }

    fun inviteCollaborator(emailOrUsername: String, role: String) {
        val current = note ?: return
        viewModelScope.launch {
            collaboratorsLoading = true
            collaboratorError = null
            if (noteId == null) {
                saveDraft()
            }
            collaboratorRepository.inviteByIdentifier(current.id, emailOrUsername, role)
                .onSuccess { list ->
                    collaborators = list
                    note = note?.copy(collaboratorCount = list.size)
                }
                .onFailure { err ->
                    collaboratorError = err.message ?: "Không thể mời cộng tác viên"
                }
            collaboratorsLoading = false
        }
    }

    fun updateCollaboratorRole(userId: String, role: String) {
        val current = note ?: return
        viewModelScope.launch {
            collaboratorsLoading = true
            collaboratorError = null
            collaboratorRepository.updateRole(current.id, userId, role)
                .onSuccess { list ->
                    collaborators = list
                    note = note?.copy(collaboratorCount = list.size)
                }
                .onFailure { err ->
                    collaboratorError = err.message ?: "Không thể cập nhật quyền"
                }
            collaboratorsLoading = false
        }
    }

    fun removeCollaborator(userId: String) {
        val current = note ?: return
        viewModelScope.launch {
            collaboratorsLoading = true
            collaboratorError = null
            collaboratorRepository.removeCollaborator(current.id, userId)
                .onSuccess { list ->
                    collaborators = list
                    note = note?.copy(collaboratorCount = list.size)
                }
                .onFailure { err ->
                    collaboratorError = err.message ?: "Không thể xóa cộng tác viên"
                }
            collaboratorsLoading = false
        }
    }

    var newNote: NoteEditDto = NoteEditDto(
        id = UUID.randomUUID().toString(),
        title = "Untitled",
        titleStyle = NoteTextStyle(
            fontSize = 24f,
            bold = true
        ),
        content = "",
        contentStyle = NoteTextStyle(
            fontSize = 16f
        ),
        backgroundColor = "0xFFFFF8D6"
    )
        private set

    var note: NoteEditDto? by mutableStateOf(
        if (noteId != null) mapper.toEditDto(noteRepository.get(noteId)) else newNote
    )
        private set

    var blocks by mutableStateOf(loadNoteContent(note?.content.orEmpty()))
        private set

    var titleSpans by mutableStateOf(loadTitleSpans(note?.content.orEmpty()))
        private set

    var caret by mutableStateOf(NoteCaret())
        private set

    /** Panel that should grab focus once, right after it got inserted. */
    var pendingPanelFocusId by mutableStateOf<String?>(null)
        private set

    /** Every block of the note, panels included, flattened depth first. */
    private val allBlocks: List<NoteBlock>
        get() = blocks.flattenBlocks()

    val showCheckbox: Boolean
        get() = allBlocks.any { it is NoteBlock.Checkbox }

    /** Innermost panel holding the caret, null when the caret sits outside of any panel. */
    fun focusedPanelId(): String? {
        if (caret.blockId.isBlank()) return null
        return allBlocks
            .filterIsInstance<NoteBlock.ModelBox>()
            .lastOrNull { it.containsBlock(caret.blockId) }
            ?.id
    }

    fun panelType(id: String): NotePanelType? =
        allBlocks.filterIsInstance<NoteBlock.ModelBox>().find { it.id == id }?.type

    fun panelBackground(id: String): String? =
        allBlocks.filterIsInstance<NoteBlock.ModelBox>().find { it.id == id }?.backgroundColor

    fun consumePanelFocus() {
        pendingPanelFocusId = null
    }

    fun updateTitle(title: String, start: Int = title.length, end: Int = title.length) {
        val current = note ?: return
        caret = NoteCaret(NoteStyleTarget.Title, current.id, start, end)
        if (title == current.title) return
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.applyTitleDiff(current.title, title)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        titleSpans = adjustSpans(current.title, title, titleSpans)
        note = current.copy(title = title)
        commit(blocks)
    }

    fun updateContent(content: String) {
        val nextSpans = loadTitleSpans(content)
        val nextBlocks = loadNoteContent(content)
        val engine = ensureCrdtEngine()
        if (engine != null) {
            titleSpans = nextSpans
            val res = engine.replaceAllBlocks(nextBlocks)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        titleSpans = nextSpans
        commit(nextBlocks)
    }

    fun applyHeading(heading: NoteHeading) {
        val currentCaret = caret
        when (currentCaret.target) {
            NoteStyleTarget.Title -> {
                val updatedStyle = note?.titleStyle?.copy(fontSize = heading.fontSize) ?: return
                val engine = ensureCrdtEngine()
                if (engine != null) {
                    val res = engine.updateTitleStyle(updatedStyle)
                    applyCrdtProjection(res.projection, markLocalDirty = true)
                } else {
                    note = note?.copy(titleStyle = updatedStyle)
                }
            }
            NoteStyleTarget.Text -> updateTextHeading(currentCaret.blockId, heading)
            NoteStyleTarget.Checkbox -> updateCheckboxHeading(currentCaret.blockId, heading)
            NoteStyleTarget.PanelTitle -> updatePanelHeading(currentCaret.blockId, heading)
            NoteStyleTarget.None -> Unit
        }
    }

    fun toggleInlineStyle(style: NoteInlineStyle) {
        val currentCaret = caret
        val start = min(currentCaret.start, currentCaret.end)
        val end = max(currentCaret.start, currentCaret.end)
        if (start == end) return
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val enable = !selectionHas(style)
            val res = when (currentCaret.target) {
                NoteStyleTarget.Title -> engine.applyTitleInlineMark(start, end, style, enable)
                NoteStyleTarget.Text,
                NoteStyleTarget.Checkbox,
                NoteStyleTarget.PanelTitle -> engine.applyInlineMark(currentCaret.blockId, start, end, style, enable)
                NoteStyleTarget.None -> null
            }
            if (res != null) {
                applyCrdtProjection(res.projection, markLocalDirty = true)
            }
            return
        }
        when (currentCaret.target) {
            NoteStyleTarget.Title -> {
                val current = note ?: return
                titleSpans = toggleInline(current.title.length, titleSpans, start, end, style)
                commit(blocks)
            }
            NoteStyleTarget.Text -> mapText(currentCaret.blockId) { block ->
                block.copy(spans = toggleInline(block.text.length, block.spans, start, end, style))
            }
            NoteStyleTarget.Checkbox -> mapCheckbox(currentCaret.blockId) { block ->
                block.copy(spans = toggleInline(block.label.length, block.spans, start, end, style))
            }
            NoteStyleTarget.PanelTitle -> mapPanel(currentCaret.blockId) { block ->
                block.copy(titleSpans = toggleInline(block.title.length, block.titleSpans, start, end, style))
            }
            NoteStyleTarget.None -> Unit
        }
    }

    fun removeFormat() {
        val currentCaret = caret
        val start = min(currentCaret.start, currentCaret.end)
        val end = max(currentCaret.start, currentCaret.end)
        if (start != end) {
            clearSelection(currentCaret, start, end)
            return
        }
        val engine = ensureCrdtEngine()
        if (engine != null) {
            when (currentCaret.target) {
                NoteStyleTarget.Title -> {
                    val resetStyle = note?.titleStyle?.copy(
                        fontSize = NoteHeading.Normal.fontSize,
                        bold = false,
                        italic = false,
                        underline = false
                    ) ?: return
                    engine.updateTitleStyle(resetStyle)
                    val res = engine.clearAllTitleInlineMarks()
                    applyCrdtProjection(res.projection, markLocalDirty = true)
                }
                NoteStyleTarget.Text,
                NoteStyleTarget.Checkbox,
                NoteStyleTarget.PanelTitle -> {
                    engine.updateBlockHeading(currentCaret.blockId, NoteHeading.Normal)
                    val res = engine.clearAllBlockInlineMarks(currentCaret.blockId)
                    applyCrdtProjection(res.projection, markLocalDirty = true)
                }
                NoteStyleTarget.None -> Unit
            }
            return
        }
        when (currentCaret.target) {
            NoteStyleTarget.Title -> {
                note = note?.copy(
                    titleStyle = note?.titleStyle?.copy(
                        fontSize = NoteHeading.Normal.fontSize,
                        bold = false,
                        italic = false,
                        underline = false
                    ) ?: return
                )
                titleSpans = emptyList()
                commit(blocks)
            }
            NoteStyleTarget.Text -> mapText(currentCaret.blockId) { block ->
                block.copy(heading = NoteHeading.Normal, spans = emptyList())
            }
            NoteStyleTarget.Checkbox -> mapCheckbox(currentCaret.blockId) { block ->
                block.copy(heading = NoteHeading.Normal, spans = emptyList())
            }
            NoteStyleTarget.PanelTitle -> mapPanel(currentCaret.blockId) { block ->
                block.copy(titleHeading = NoteHeading.Normal, titleSpans = emptyList())
            }
            NoteStyleTarget.None -> Unit
        }
    }

    fun focusedHeading(): NoteHeading? {
        return when (caret.target) {
            NoteStyleTarget.Title -> when (note?.titleStyle?.fontSize) {
                NoteHeading.H1.fontSize -> NoteHeading.H1
                NoteHeading.H2.fontSize -> NoteHeading.H2
                NoteHeading.Normal.fontSize -> NoteHeading.Normal
                else -> null
            }
            NoteStyleTarget.Text -> allBlocks.filterIsInstance<NoteBlock.Text>()
                .find { it.id == caret.blockId }?.heading
            NoteStyleTarget.Checkbox -> allBlocks.filterIsInstance<NoteBlock.Checkbox>()
                .find { it.id == caret.blockId }?.heading
            NoteStyleTarget.PanelTitle -> allBlocks.filterIsInstance<NoteBlock.ModelBox>()
                .find { it.id == caret.blockId }?.titleHeading
            NoteStyleTarget.None -> null
        }
    }

    fun selectionHas(style: NoteInlineStyle): Boolean {
        val start = min(caret.start, caret.end)
        val end = max(caret.start, caret.end)
        return when (caret.target) {
            NoteStyleTarget.Title -> selectionHasStyle(note?.title?.length ?: 0, titleSpans, start, end, style)
            NoteStyleTarget.Text -> allBlocks.filterIsInstance<NoteBlock.Text>()
                .find { it.id == caret.blockId }
                ?.let { selectionHasStyle(it.text.length, it.spans, start, end, style) } == true
            NoteStyleTarget.Checkbox -> allBlocks.filterIsInstance<NoteBlock.Checkbox>()
                .find { it.id == caret.blockId }
                ?.let { selectionHasStyle(it.label.length, it.spans, start, end, style) } == true
            NoteStyleTarget.PanelTitle -> allBlocks.filterIsInstance<NoteBlock.ModelBox>()
                .find { it.id == caret.blockId }
                ?.let { selectionHasStyle(it.title.length, it.titleSpans, start, end, style) } == true
            NoteStyleTarget.None -> false
        }
    }

    fun toggleTag(tag: String) {
        val current = note ?: return
        val next = if (tag in current.tags) current.tags.filterNot { it == tag } else current.tags + tag
        note = current.copy(tags = next)
    }

    fun clearTags() {
        note = note?.copy(tags = emptyList())
    }

    fun updateBackground(background: String) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updateBackgroundColor(background)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        note = note?.copy(backgroundColor = background)
        onLocalMutation()
    }

    fun pin() {
        val currentNote = note ?: return

        note?.let { thisNote ->
            note = thisNote.copy(isPinned = !thisNote.isPinned)
        }

        if (noteId != null) {
            noteRepository.pin(noteId, !currentNote.isPinned)
        }
    }

    fun setReminder(reminder: NoteReminder) {
        note = note?.copy(reminder = reminder)
        if (noteId != null) {
            noteRepository.setReminder(noteId, reminder)
        }
    }

    fun clearReminder() {
        note = note?.copy(reminder = null)
        if (noteId != null) {
            noteRepository.setReminder(noteId, null)
        }
    }

    fun setArchived() {
        val currentNote = note ?: return
        val newArchivedAt = if (currentNote.archivedAt == null) System.currentTimeMillis() else null

        note = currentNote.copy(archivedAt = newArchivedAt)

        if (noteId != null) {
            noteRepository.setArchived(noteId, newArchivedAt)
        }
    }

    fun saveTagsIfExisting() {
        if (noteId != null) mapper.toEntity(note)?.let(noteRepository::update)
    }

    suspend fun saveDraft() {
        if (crdtEngine?.hasPendingRemoteDeltas == true) {
            crdtEngine?.flushPendingRemoteDeltas(caret)?.let { applyRemoteCrdtResult(it) }
        }
        val baseEntity = mapper.toEntity(note) ?: return
        val entity = if (useCrdtCollab) {
            baseEntity.copy(crdtState = ensureCrdtEngine()?.save())
        } else {
            baseEntity
        }
        if (noteId == null && entity.title == newNote.title && entity.content == newNote.content) return
        autoSaveJob?.cancel()
        noteRepository.saveDraft(entity, noteId == null)
        hasLocalDirtyEdits = false
    }

    fun delete() {
        if (noteId != null && noteId != newNote.id) {
            noteRepository.delete(noteId)
        }

        note = note?.copy(deletedAt = System.currentTimeMillis())
    }

    fun restore() {
        if (noteId != null && noteId != newNote.id) {
            noteRepository.restore(noteId)
            note = note?.copy(deletedAt = null)
        }
    }

    fun deleteForever() {
        if (noteId != null && noteId != newNote.id) {
            noteRepository.deleteForever(noteId)
            note = null
        }
    }

    fun copy() {
        val currentNote = note
        val copied = mapper.toEntity(currentNote)?.copy(
            id = UUID.randomUUID().toString()
        ) ?: return

        noteRepository.insert(copied)
    }

    fun toggleShowCheckbox() {
        val next = if (showCheckbox) {
            blocks.map { block -> block.toPlainText() }
        } else {
            blocks.flatMap { block -> block.toCheckboxes() }
        }
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.replaceAllBlocks(next)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        commit(next)
    }

    fun addCheckbox() {
        val checkbox = NoteBlock.Checkbox(
            id = newNoteBlockId(),
            checked = false,
            label = ""
        )
        insertAtCaret(checkbox, keepTrailingText = true)
        caret = NoteCaret(NoteStyleTarget.Checkbox, checkbox.id, 0, 0)
    }

    fun addImage(uri: String) {
        if (uri.isBlank()) return
        insertAtCaret(NoteBlock.Image(id = newNoteBlockId(), uri = uri), keepTrailingText = true)
    }

    fun addModelBox() {
        val panel = NoteBlock.ModelBox(id = newNoteBlockId())
        insertAtCaret(panel, keepTrailingText = true)
        caret = NoteCaret(NoteStyleTarget.PanelTitle, panel.id, 0, 0)
        pendingPanelFocusId = panel.id
    }

    fun updateTextBlock(id: String, text: String, start: Int = text.length, end: Int = text.length) {
        caret = NoteCaret(NoteStyleTarget.Text, id, start, end)
        val current = allBlocks.filterIsInstance<NoteBlock.Text>().find { it.id == id } ?: return
        if (current.text == text) return
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.applyTextDiff(id, current.text, text)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapText(id) { block ->
            block.copy(text = text, spans = adjustSpans(block.text, text, block.spans))
        }
    }

    fun setCheckboxChecked(id: String, checked: Boolean) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updateCheckboxChecked(id, checked)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        commit(updateBlock(id) { block ->
            if (block is NoteBlock.Checkbox && block.id == id) block.copy(checked = checked) else block
        })
    }

    fun updateCheckboxLabel(id: String, label: String, start: Int = label.length, end: Int = label.length) {
        caret = NoteCaret(NoteStyleTarget.Checkbox, id, start, end)
        val current = allBlocks.filterIsInstance<NoteBlock.Checkbox>().find { it.id == id } ?: return
        if (current.label == label) return
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.applyTextDiff(id, current.label, label)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapCheckbox(id) { block ->
            block.copy(label = label, spans = adjustSpans(block.label, label, block.spans))
        }
    }

    fun updateModelTitle(id: String, title: String, start: Int = title.length, end: Int = title.length) {
        caret = NoteCaret(NoteStyleTarget.PanelTitle, id, start, end)
        val current = allBlocks.filterIsInstance<NoteBlock.ModelBox>().find { it.id == id } ?: return
        if (current.title == title) return
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.applyTextDiff(id, current.title, title)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapPanel(id) { block ->
            block.copy(title = title, titleSpans = adjustSpans(block.title, title, block.titleSpans))
        }
    }

    fun updatePanelType(id: String, type: NotePanelType) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updatePanelType(id, type)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapPanel(id) { it.copy(type = type) }
    }

    fun updatePanelBackground(id: String, background: String?) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updatePanelBackground(id, background)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapPanel(id) { it.copy(backgroundColor = background?.takeIf { color -> color.isNotBlank() }) }
    }

    private fun updateTextHeading(id: String, heading: NoteHeading) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updateBlockHeading(id, heading)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapText(id) { it.copy(heading = heading) }
    }

    private fun updateCheckboxHeading(id: String, heading: NoteHeading) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updateBlockHeading(id, heading)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapCheckbox(id) { it.copy(heading = heading) }
    }

    private fun updatePanelHeading(id: String, heading: NoteHeading) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = engine.updateBlockHeading(id, heading)
            applyCrdtProjection(res.projection, markLocalDirty = true)
            return
        }
        mapPanel(id) { it.copy(titleHeading = heading) }
    }

    private fun clearSelection(currentCaret: NoteCaret, start: Int, end: Int) {
        val engine = ensureCrdtEngine()
        if (engine != null) {
            val res = when (currentCaret.target) {
                NoteStyleTarget.Title -> engine.clearTitleInlineMarks(start, end)
                NoteStyleTarget.Text,
                NoteStyleTarget.Checkbox,
                NoteStyleTarget.PanelTitle -> engine.clearInlineMarks(currentCaret.blockId, start, end)
                NoteStyleTarget.None -> null
            }
            if (res != null) {
                applyCrdtProjection(res.projection, markLocalDirty = true)
            }
            return
        }
        when (currentCaret.target) {
            NoteStyleTarget.Title -> {
                val length = note?.title?.length ?: return
                titleSpans = clearInline(length, titleSpans, start, end)
                commit(blocks)
            }
            NoteStyleTarget.Text -> mapText(currentCaret.blockId) { block ->
                block.copy(spans = clearInline(block.text.length, block.spans, start, end))
            }
            NoteStyleTarget.Checkbox -> mapCheckbox(currentCaret.blockId) { block ->
                block.copy(spans = clearInline(block.label.length, block.spans, start, end))
            }
            NoteStyleTarget.PanelTitle -> mapPanel(currentCaret.blockId) { block ->
                block.copy(titleSpans = clearInline(block.title.length, block.titleSpans, start, end))
            }
            NoteStyleTarget.None -> Unit
        }
    }

    /**
     * Inserts a block right after the block holding the caret, inside that panel when the
     * caret already sits in one, so panels can be created exactly where the user types.
     *
     * @param keepTrailingText a boolean to control new text line after block being inserted, yes = true
     */
    private fun insertAtCaret(block: NoteBlock, keepTrailingText: Boolean = false) {
        val panelId = focusedPanelId()
        val engine = ensureCrdtEngine()
        if (engine != null) {
            if (panelId != null) {
                val panel = allBlocks.filterIsInstance<NoteBlock.ModelBox>().find { it.id == panelId } ?: return
                val at = panel.blocks.indexOfFirst { it.id == caret.blockId }
                val insertAt = if (at >= 0) at + 1 else panel.blocks.size
                var res = engine.upsertBlock(block, index = insertAt, parentModelBoxId = panelId)
                val updatedPanel = res.projection.blocks.flattenBlocks()
                    .filterIsInstance<NoteBlock.ModelBox>()
                    .find { it.id == panelId }
                val needsTrailing = keepTrailingText && updatedPanel?.blocks?.lastOrNull() !is NoteBlock.Text
                if (needsTrailing) {
                    res = engine.upsertBlock(
                        NoteBlock.Text(newNoteBlockId(), ""),
                        index = null,
                        parentModelBoxId = panelId
                    )
                }
                applyCrdtProjection(res.projection, markLocalDirty = true)
            } else {
                val at = blocks.indexOfFirst { it.id == caret.blockId }
                val insertAt = if (at >= 0) at + 1 else blocks.size
                var res = engine.upsertBlock(block, index = insertAt, parentModelBoxId = null)
                val needsTrailing = keepTrailingText && res.projection.blocks.lastOrNull() !is NoteBlock.Text
                if (needsTrailing) {
                    res = engine.upsertBlock(
                        NoteBlock.Text(newNoteBlockId(), ""),
                        index = null,
                        parentModelBoxId = null
                    )
                }
                applyCrdtProjection(res.projection, markLocalDirty = true)
            }
            return
        }
        if (panelId != null) {
            val panel = allBlocks.filterIsInstance<NoteBlock.ModelBox>().find { it.id == panelId } ?: return
            val at = panel.blocks.indexOfFirst { it.id == caret.blockId }
            val insertAt = if (at >= 0) at + 1 else panel.blocks.size
            val nextBlocks = panel.blocks.toMutableList().apply { add(insertAt, block) }
            mapPanel(panelId) { panelBlock ->
                panelBlock.copy(blocks = nextBlocks.withTrailingText(keepTrailingText))
            }
        } else {
            val at = blocks.indexOfFirst { it.id == caret.blockId }
            val insertAt = if (at >= 0) at + 1 else blocks.size
            val nextBlocks = blocks.toMutableList().apply { add(insertAt, block) }
            commit(nextBlocks.withTrailingText(keepTrailingText))
        }
    }

    private fun List<NoteBlock>.withTrailingText(enabled: Boolean): List<NoteBlock> {
        if (!enabled) return this
        val last = lastOrNull()
        return if (last == null || last is NoteBlock.Text) {
            this
        } else {
            this + NoteBlock.Text(newNoteBlockId(), "")
        }
    }

    private fun NoteBlock.toPlainText(): NoteBlock = when (this) {
        is NoteBlock.Checkbox -> NoteBlock.Text(id, label, heading, spans)
        is NoteBlock.ModelBox -> copy(blocks = blocks.map { it.toPlainText() })
        else -> this
    }

    private fun NoteBlock.toCheckboxes(): List<NoteBlock> = when (this) {
        is NoteBlock.Text -> {
            val lines = text.lines().ifEmpty { listOf("") }
            var offset = 0
            lines.map { line ->
                val lineSpans = spans.mapNotNull { span ->
                    val start = (span.start - offset).coerceAtLeast(0)
                    val end = (span.end - offset).coerceAtMost(line.length)
                    if (span.end <= offset || span.start >= offset + line.length || end <= start) {
                        null
                    } else {
                        span.copy(start = start, end = end)
                    }
                }
                offset += line.length + 1
                NoteBlock.Checkbox(
                    id = newNoteBlockId(),
                    checked = false,
                    label = line,
                    heading = heading,
                    spans = lineSpans
                )
            }
        }

        is NoteBlock.ModelBox -> listOf(copy(blocks = blocks.flatMap { it.toCheckboxes() }))
        else -> listOf(this)
    }

    private fun mapText(id: String, transform: (NoteBlock.Text) -> NoteBlock.Text) {
        commit(updateBlock(id) { block ->
            if (block is NoteBlock.Text) transform(block) else block
        })
    }

    private fun mapCheckbox(id: String, transform: (NoteBlock.Checkbox) -> NoteBlock.Checkbox) {
        commit(updateBlock(id) { block ->
            if (block is NoteBlock.Checkbox) transform(block) else block
        })
    }

    private fun mapPanel(id: String, transform: (NoteBlock.ModelBox) -> NoteBlock.ModelBox) {
        commit(updateBlock(id) { block ->
            if (block is NoteBlock.ModelBox) transform(block) else block
        })
    }

    /** Rewrites the matching block wherever it lives, top level or nested in a panel. */
    private fun updateBlock(id: String, transform: (NoteBlock) -> NoteBlock): List<NoteBlock> =
        blocks.map { block -> block.updateWithin(id, transform) }

    private fun NoteBlock.updateWithin(id: String, transform: (NoteBlock) -> NoteBlock): NoteBlock {
        if (this.id == id) return transform(this)
        if (this is NoteBlock.ModelBox && containsBlock(id)) {
            return copy(blocks = blocks.map { child -> child.updateWithin(id, transform) })
        }
        return this
    }

    private fun commit(next: List<NoteBlock>) {
        blocks = next
        note = note?.copy(content = saveNoteContent(next, titleSpans))
        if (!applyingRemoteUpdate) {
            onLocalMutation()
        }
    }

    init {
        if (useCrdtCollab) {
            ensureCrdtEngine()?.let { engine ->
                if (initialCrdtState != null) {
                    applyCrdtProjection(engine.project(), markLocalDirty = false)
                }
            }
        }
        if (noteId != null) {
            observeLocalNoteChanges(noteId)
            observeConnectivityForLiveSession(noteId)
        }
    }

    private fun ensureCrdtEngine(): NoteCrdtEditorEngine? {
        if (!useCrdtCollab) return null
        crdtEngine?.let { return it }
        val current = note ?: return null
        val contentDoc = NoteContentDocument(
            version = 2,
            titleSpans = titleSpans,
            blocks = blocks
        )
        val created = NoteCrdtEditorEngine.fromStateOrContent(
            crdtState = initialCrdtState,
            title = current.title,
            contentDocument = contentDoc,
            titleStyle = current.titleStyle,
            contentStyle = current.contentStyle,
            backgroundColor = current.backgroundColor
        )
        crdtEngine = created
        lastPublishedCrdtHeads = created.getHeads()
        return created
    }

    private fun refreshCrdtEngineFromEntity(entity: NoteEntity) {
        if (!useCrdtCollab) return
        initialCrdtState = entity.crdtState
        val contentDoc = NoteContentDocument(
            version = 2,
            titleSpans = loadTitleSpans(entity.content),
            blocks = loadNoteContent(entity.content)
        )
        val nextDoc = entity.crdtState
            ?.takeIf { it.isNotEmpty() }
            ?.let { bytes -> runCatching { NoteCrdtDocument.load(bytes) }.getOrNull() }
            ?: NoteCrdtDocument.fromContentDocument(
                title = entity.title,
                contentDocument = contentDoc,
                titleStyle = entity.titleStyle,
                contentStyle = entity.contentStyle,
                backgroundColor = entity.backgroundColor
            )
        val existing = crdtEngine
        if (existing != null) {
            existing.resetDocument(nextDoc)
            lastPublishedCrdtHeads = existing.getHeads()
        } else {
            val created = NoteCrdtEditorEngine(nextDoc)
            crdtEngine = created
            lastPublishedCrdtHeads = created.getHeads()
        }
    }

    private fun applyCrdtProjection(projection: NoteCrdtProjection, markLocalDirty: Boolean) {
        val nextBlocks = projection.blocks.ifEmpty { listOf(NoteBlock.Text(newNoteBlockId(), "")) }
        titleSpans = projection.titleSpans
        blocks = nextBlocks
        note = note?.copy(
            title = projection.title,
            titleStyle = projection.titleStyle,
            content = saveNoteContent(nextBlocks, projection.titleSpans),
            contentStyle = projection.contentStyle,
            backgroundColor = projection.backgroundColor
        )
        if (markLocalDirty && !applyingRemoteUpdate) {
            onLocalMutation()
        }
    }

    private fun applyRemoteCrdtResult(result: CrdtRemoteApplyResult) {
        applyingRemoteUpdate = true
        try {
            applyCrdtProjection(result.projection, markLocalDirty = false)
            result.caretOverride?.let { override ->
                caretOverride = override
                caret = caret.copy(start = override.start, end = override.end)
            }
        } finally {
            applyingRemoteUpdate = false
        }
    }

    private fun observeLocalNoteChanges(id: String) {
        viewModelScope.launch {
            noteRepository.observeById(id).collect { entity ->
                if (entity == null) return@collect
                currentServerVersion = entity.serverVersion
                if (!hasLocalDirtyEdits) {
                    val incoming = mapper.toEditDto(entity) ?: return@collect
                    entity.serverVersion?.let { v ->
                        lastSyncedSnapshot = NoteSnapshot(entity.title, entity.content, entity.backgroundColor, v)
                    }
                    applyingRemoteUpdate = true
                    try {
                        note = incoming
                        titleSpans = loadTitleSpans(incoming.content)
                        blocks = loadNoteContent(incoming.content)
                        if (useCrdtCollab) {
                            refreshCrdtEngineFromEntity(entity)
                        }
                    } finally {
                        applyingRemoteUpdate = false
                    }
                }
                if (isOnline.value && liveSession == null && entity.serverVersion != null && entity.deletedAt == null) {
                    startLiveSession(id)
                }
            }
        }
    }

    private fun observeConnectivityForLiveSession(id: String) {
        viewModelScope.launch {
            isOnline.collectLatest { online ->
                if (online) {
                    // Sync-first gate: flush offline edits & reconcile version before attaching Ably
                    if (hasLocalDirtyEdits) {
                        saveDraft()
                        syncEngine.syncNow(setOf(SyncDomain.NOTE))
                    }
                    val current = note
                    if (current != null && current.deletedAt == null && currentServerVersion != null) {
                        startLiveSession(id)
                    }
                } else {
                    stopLiveSession()
                    _liveConnectionState.value = LiveConnectionState.OFFLINE
                }
            }
        }
    }

    private fun startLiveSession(id: String) {
        if (liveSession != null) return
        val session = sessionManager.sessionState.value ?: return
        val current = note ?: return
        val created = liveSessionFactory.create()
        liveSession = created

        val myPresence = CollaboratorPresence(
            userId = session.userId,
            displayName = session.username.ifBlank { "User" },
            role = current.accessRole,
            focusedBlockId = caret.blockId.ifBlank { null },
            isTyping = false
        )
        created.start(
            noteId = id,
            myPresence = myPresence,
            canPublish = !current.isViewer
        )

        liveSessionCollectorsJob?.cancel()
        liveSessionCollectorsJob = viewModelScope.launch {
            launch {
                created.connectionState.collect { state ->
                    val prev = _liveConnectionState.value
                    _liveConnectionState.value = state
                    if (useCrdtCollab && state == LiveConnectionState.CONNECTED && prev != LiveConnectionState.CONNECTED) {
                        sendCrdtSyncRequest()
                    }
                }
            }
            launch {
                created.activeCollaborators.collect { members ->
                    val newIds = members.map { it.userId }.toSet()
                    val someoneJoined = (newIds - previousCollaboratorIds).isNotEmpty()
                    previousCollaboratorIds = newIds
                    _activeCollaborators.value = members
                    // In-flight catch-up for legacy op.sync; CRDT peers use crdt.sync_req/res
                    if (!useCrdtCollab && someoneJoined && hasLocalDirtyEdits) {
                        publishCurrentStateNow()
                    }
                }
            }
            launch {
                created.remoteOps.collect { op ->
                    if (!useCrdtCollab) {
                        applyRemoteOp(op)
                    }
                }
            }
            launch {
                created.crdtDeltas.collect { payload ->
                    if (useCrdtCollab) {
                        decodeBase64Safe(payload.deltaBase64)?.let { delta ->
                            applyRemoteCrdtDelta(delta)
                            crdtEngine?.let { lastPublishedCrdtHeads = it.getHeads() }
                        }
                    }
                }
            }
            launch {
                created.crdtSyncRequests.collect { req ->
                    if (useCrdtCollab) {
                        handleCrdtSyncRequest(req)
                    }
                }
            }
            launch {
                created.crdtSyncResponses.collect { res ->
                    if (useCrdtCollab) {
                        decodeBase64Safe(res.deltaBase64)?.let { delta ->
                            applyRemoteCrdtDelta(delta)
                            crdtEngine?.let { lastPublishedCrdtHeads = it.getHeads() }
                        }
                    }
                }
            }
            launch {
                created.crdtCheckpoints.collect { event ->
                    if (useCrdtCollab) {
                        handleCrdtCheckpoint(event)
                    }
                }
            }
            launch {
                created.committedEvents.collect { event ->
                    val localVer = currentServerVersion ?: -1L
                    if (event.version > localVer) {
                        if (hasLocalDirtyEdits) {
                            // Push through SyncEngine so CRDT sync (or legacy 3-way merge) handles it safely
                            saveDraft()
                        }
                        syncEngine.syncNow(setOf(SyncDomain.NOTE))
                    }
                }
            }
            launch {
                created.accessChangedEvents.collect { event ->
                    val myUid = sessionManager.sessionState.value?.userId ?: return@collect
                    if (event.targetUserId == myUid) {
                        if (event.newRole == null) {
                            if (hasLocalDirtyEdits) {
                                mapper.toEntity(note)?.let { dirty ->
                                    val rescued = NoteConflictResolver.buildRescuedCopy(dirty, myUid)
                                    noteRepository.insert(rescued)
                                }
                                hasLocalDirtyEdits = false
                            }
                            stopLiveSession()
                            _liveConnectionState.value = LiveConnectionState.REVOKED
                            liveAccessNotice = "Quyền truy cập đã bị thu hồi (bản nháp đã được lưu thành bản sao riêng)"
                        } else {
                            note = note?.copy(accessRole = event.newRole)
                            if (event.newRole.equals("VIEWER", ignoreCase = true)) {
                                liveAccessNotice = "Quyền của bạn đã chuyển sang Chỉ xem"
                            }
                        }
                    }
                }
            }
        }
    }

    private fun stopLiveSession() {
        liveSessionCollectorsJob?.cancel()
        liveSessionCollectorsJob = null
        liveSession?.close()
        liveSession = null
        _activeCollaborators.value = emptyList()
    }

    private fun onLocalMutation() {
        hasLocalDirtyEdits = true
        val current = note ?: return
        val session = sessionManager.sessionState.value
        val baseVer = currentServerVersion

        liveSession?.updatePresence(caret.blockId.ifBlank { null }, isTyping = true)

        if (noteId != null && baseVer != null && session != null && !current.isViewer) {
            opPublishJob?.cancel()
            if (useCrdtCollab) {
                opPublishJob = viewModelScope.launch {
                    delay(120L)
                    publishPendingCrdtDelta(session.userId)
                }
            } else {
                opPublishJob = viewModelScope.launch {
                    delay(200L)
                    val latest = note ?: return@launch
                    localLiveSeq += 1L
                    liveSession?.publishOp(
                        LiveNoteOp(
                            opType = "op.sync",
                            baseVersion = currentServerVersion ?: baseVer,
                            liveSeq = localLiveSeq,
                            clientId = session.userId,
                            blockId = caret.blockId.ifBlank { null },
                            title = latest.title,
                            contentJson = latest.content,
                            backgroundColor = latest.backgroundColor
                        )
                    )
                }
            }
        }

        if (noteId != null && isOnline.value && !current.isViewer) {
            autoSaveJob?.cancel()
            autoSaveJob = viewModelScope.launch {
                delay(2000L)
                saveDraft()
                liveSession?.updatePresence(caret.blockId.ifBlank { null }, isTyping = false)
            }
        }
    }

    private suspend fun publishPendingCrdtDelta(clientId: String) {
        val engine = ensureCrdtEngine() ?: return
        val delta = lastPublishedCrdtHeads?.let { engine.encodeChangesSince(it) } ?: engine.save()
        lastPublishedCrdtHeads = engine.getHeads()
        if (delta.isEmpty()) return

        val deltaBase64 = Base64.getEncoder().encodeToString(delta)
        if (deltaBase64.length > MAX_ABLY_CRDT_DELTA_BASE64_CHARS) {
            // Large payload (>48 KB): bypass Ably frame limit and checkpoint directly via HTTP
            saveDraft()
            syncEngine.syncNow(setOf(SyncDomain.NOTE))
            return
        }
        liveSession?.publishCrdtDelta(
            CrdtDeltaPayload(
                clientId = clientId,
                deltaBase64 = deltaBase64
            )
        )
    }

    private fun sendCrdtSyncRequest() {
        val session = sessionManager.sessionState.value ?: return
        val engine = ensureCrdtEngine() ?: return
        liveSession?.publishCrdtSyncReq(
            CrdtSyncReqPayload(
                clientId = session.userId,
                headsBase64 = engine.getHeadsBase64()
            )
        )
    }

    private fun handleCrdtSyncRequest(req: CrdtSyncReqPayload) {
        val current = note ?: return
        if (current.isViewer) return
        val myUid = sessionManager.sessionState.value?.userId ?: return
        val engine = ensureCrdtEngine() ?: return
        val missingDelta = engine.encodeDeltaForPeerHeads(req.headsBase64) ?: return
        val deltaBase64 = Base64.getEncoder().encodeToString(missingDelta)
        if (deltaBase64.length <= MAX_ABLY_CRDT_DELTA_BASE64_CHARS) {
            liveSession?.publishCrdtSyncRes(
                CrdtSyncResPayload(
                    clientId = myUid,
                    targetClientId = req.clientId,
                    deltaBase64 = deltaBase64
                )
            )
        }
    }

    private suspend fun handleCrdtCheckpoint(event: CrdtCheckpointPayload) {
        val localVer = currentServerVersion ?: -1L
        if (event.version > localVer) {
            currentServerVersion = event.version
        }
        val inlineDelta = event.deltaBase64?.takeIf { it.isNotBlank() }?.let(::decodeBase64Safe)
        if (inlineDelta != null && inlineDelta.isNotEmpty()) {
            applyRemoteCrdtDelta(inlineDelta)
            crdtEngine?.let { lastPublishedCrdtHeads = it.getHeads() }
            return
        }
        // Large checkpoint (>48 KB) or missing inline delta: pull authoritative state via HTTP
        if (!event.checkpointUrl.isNullOrBlank() || event.version > localVer) {
            if (hasLocalDirtyEdits) {
                saveDraft()
            }
            syncEngine.syncNow(setOf(SyncDomain.NOTE))
        }
    }

    private fun decodeBase64Safe(encoded: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(encoded.trim()) }.getOrNull()

    private fun publishCurrentStateNow() {
        val current = note ?: return
        val session = sessionManager.sessionState.value ?: return
        val baseVer = currentServerVersion ?: return
        if (current.isViewer) return
        localLiveSeq += 1L
        liveSession?.publishOp(
            LiveNoteOp(
                opType = "op.sync",
                baseVersion = baseVer,
                liveSeq = localLiveSeq,
                clientId = session.userId,
                blockId = caret.blockId.ifBlank { null },
                title = current.title,
                contentJson = current.content,
                backgroundColor = current.backgroundColor
            )
        )
    }

    private fun applyRemoteOp(op: LiveNoteOp) {
        val localVer = currentServerVersion ?: return
        val current = note ?: return
        val myUid = sessionManager.sessionState.value?.userId.orEmpty()
        val base = lastSyncedSnapshot ?: NoteSnapshot(current.title, current.content, current.backgroundColor, localVer)
        val local = NoteSnapshot(current.title, current.content, current.backgroundColor, localVer)

        when (val outcome = LiveNoteConflictEngine.mergeLiveOp(base, local, op, myUid, localLiveSeq)) {
            LiveMergeOutcome.IgnoredStale -> return
            is LiveMergeOutcome.NeedsRebase -> {
                viewModelScope.launch {
                    if (hasLocalDirtyEdits) saveDraft()
                    syncEngine.syncNow(setOf(SyncDomain.NOTE))
                }
            }
            is LiveMergeOutcome.Applied -> {
                localLiveSeq = max(localLiveSeq, op.liveSeq)
                applyingRemoteUpdate = true
                try {
                    note = current.copy(
                        title = outcome.merged.title,
                        content = outcome.merged.contentJson,
                        backgroundColor = outcome.merged.backgroundColor
                    )
                    titleSpans = loadTitleSpans(outcome.merged.contentJson)
                    blocks = loadNoteContent(outcome.merged.contentJson)
                } finally {
                    applyingRemoteUpdate = false
                }
                if (outcome.conflictNotice != null) {
                    liveAccessNotice = outcome.conflictNotice
                }
            }
        }
    }

    override fun onCleared() {
        opPublishJob?.cancel()
        autoSaveJob?.cancel()
        stopLiveSession()
        crdtEngine?.close()
        crdtEngine = null
        super.onCleared()
    }
}