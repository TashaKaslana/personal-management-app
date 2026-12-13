package com.example.personal_management_app.data.realtime

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface LiveNoteSession {
    val connectionState: StateFlow<LiveConnectionState>
    val activeCollaborators: StateFlow<List<CollaboratorPresence>>
    val remoteOps: SharedFlow<LiveNoteOp>
    val committedEvents: SharedFlow<NoteCommittedPayload>
    val accessChangedEvents: SharedFlow<NoteAccessChangedPayload>

    fun start(noteId: String, myPresence: CollaboratorPresence, canPublish: Boolean)
    fun updatePresence(focusedBlockId: String?, isTyping: Boolean)
    fun publishOp(op: LiveNoteOp)
    fun close()
}
