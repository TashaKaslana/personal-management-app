package com.example.personal_management_app.data.realtime

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface LiveNoteSession {
    val connectionState: StateFlow<LiveConnectionState>
    val activeCollaborators: StateFlow<List<CollaboratorPresence>>
    val committedEvents: SharedFlow<NoteCommittedPayload>
    val accessChangedEvents: SharedFlow<NoteAccessChangedPayload>
    val crdtDeltas: SharedFlow<CrdtDeltaPayload>
    val crdtSyncRequests: SharedFlow<CrdtSyncReqPayload>
    val crdtSyncResponses: SharedFlow<CrdtSyncResPayload>
    val crdtCheckpoints: SharedFlow<CrdtCheckpointPayload>

    fun start(noteId: String, myPresence: CollaboratorPresence, canPublish: Boolean)
    fun updatePresence(
        focusedBlockId: String?,
        isTyping: Boolean,
        focusTarget: String? = null,
        selectionStart: Int? = null,
        selectionEnd: Int? = null
    )
    fun publishCrdtDelta(payload: CrdtDeltaPayload): Boolean
    fun publishCrdtSyncReq(payload: CrdtSyncReqPayload)
    fun publishCrdtSyncRes(payload: CrdtSyncResPayload): Boolean
    fun close()
}
