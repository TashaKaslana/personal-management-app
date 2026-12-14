package com.example.personal_management_app.data.realtime

import android.util.Log
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.repositories.payload
import io.ably.pubsub.device.PubSubDevice
import io.ably.pubsub.http.Auth
import io.ably.pubsub.realtime.Channel
import io.ably.pubsub.realtime.ConnectionState
import io.ably.pubsub.realtime.PubSubRealtimeClient
import io.ably.pubsub.types.AblyException
import io.ably.pubsub.types.ClientOptions
import io.ably.pubsub.types.ErrorInfo
import io.ably.pubsub.types.PresenceMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AblyLiveNoteSessionFactory @Inject constructor(
    private val backendApi: BackendApi
) {
    fun create(): LiveNoteSession = AblyLiveNoteSession(backendApi)
}

private class AblyLiveNoteSession(
    private val backendApi: BackendApi
) : LiveNoteSession {

    companion object {
        private const val TAG = "AblyLiveNoteSession"
        const val EVENT_OP_SYNC = "op.sync"
        const val EVENT_NOTE_COMMITTED = "note.committed"
        const val EVENT_ACCESS_CHANGED = "access.changed"
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(LiveConnectionState.IDLE)
    override val connectionState: StateFlow<LiveConnectionState> = _connectionState.asStateFlow()

    private val _activeCollaborators = MutableStateFlow<List<CollaboratorPresence>>(emptyList())
    override val activeCollaborators: StateFlow<List<CollaboratorPresence>> = _activeCollaborators.asStateFlow()

    private val _remoteOps = MutableSharedFlow<LiveNoteOp>(extraBufferCapacity = 64)
    override val remoteOps: SharedFlow<LiveNoteOp> = _remoteOps.asSharedFlow()

    private val _committedEvents = MutableSharedFlow<NoteCommittedPayload>(extraBufferCapacity = 32)
    override val committedEvents: SharedFlow<NoteCommittedPayload> = _committedEvents.asSharedFlow()

    private val _accessChangedEvents = MutableSharedFlow<NoteAccessChangedPayload>(extraBufferCapacity = 16)
    override val accessChangedEvents: SharedFlow<NoteAccessChangedPayload> = _accessChangedEvents.asSharedFlow()

    @Volatile
    private var client: PubSubRealtimeClient? = null

    @Volatile
    private var channel: Channel? = null

    @Volatile
    private var currentPresence: CollaboratorPresence? = null

    @Volatile
    private var canPublish: Boolean = false

    @Volatile
    private var closed: Boolean = false

    override fun start(noteId: String, myPresence: CollaboratorPresence, canPublish: Boolean) {
        if (closed || client != null) return
        this.currentPresence = myPresence
        this.canPublish = canPublish
        _connectionState.value = LiveConnectionState.CONNECTING

        scope.launch {
            try {
                val options = ClientOptions().apply {
                    clientId = myPresence.userId
                    authCallback = Auth.TokenCallback {
                        val response = runBlocking { backendApi.noteRealtime.issueToken(noteId) }
                        if (!response.isSuccessful) {
                            when (response.code()) {
                                403, 404 -> _connectionState.value = LiveConnectionState.REVOKED
                                503 -> _connectionState.value = LiveConnectionState.UNAVAILABLE
                            }
                            throw AblyException.fromErrorInfo(
                                ErrorInfo("Token request failed (${response.code()})", response.code())
                            )
                        }
                        val dto = response.payload()
                        Auth.TokenRequest().apply {
                            keyName = dto.keyName
                            ttl = dto.ttl
                            timestamp = dto.timestamp
                            capability = dto.capability
                            clientId = dto.clientId
                            nonce = dto.nonce
                            mac = dto.mac
                        }
                    }
                }

                val realtime = PubSubDevice.clientBuilder(options)
                    .echoMessages(false)
                    .build()
                if (closed) {
                    realtime.close()
                    return@launch
                }
                client = realtime

                realtime.connection.on { stateChange ->
                    _connectionState.value = when (stateChange.current) {
                        ConnectionState.connected -> LiveConnectionState.CONNECTED
                        ConnectionState.connecting -> LiveConnectionState.CONNECTING
                        ConnectionState.disconnected, ConnectionState.suspended -> LiveConnectionState.OFFLINE
                        ConnectionState.failed -> {
                            val code = stateChange.reason?.statusCode
                            if (code == 403 || code == 401) LiveConnectionState.REVOKED
                            else LiveConnectionState.OFFLINE
                        }
                        ConnectionState.closed -> LiveConnectionState.IDLE
                        else -> _connectionState.value
                    }
                }

                val ch = realtime.channels.get("note:$noteId")
                channel = ch

                ch.subscribe(EVENT_OP_SYNC) { message ->
                    val raw = message.data?.toString() ?: return@subscribe
                    runCatching { json.decodeFromString<LiveNoteOp>(raw) }
                        .onSuccess { op ->
                            if (op.clientId != myPresence.userId) {
                                _remoteOps.tryEmit(op)
                            }
                        }
                        .onFailure { Log.w(TAG, "Failed to parse live op", it) }
                }

                ch.subscribe(EVENT_NOTE_COMMITTED) { message ->
                    val raw = message.data?.toString() ?: return@subscribe
                    runCatching { json.decodeFromString<NoteCommittedPayload>(raw) }
                        .onSuccess { _committedEvents.tryEmit(it) }
                        .onFailure { Log.w(TAG, "Failed to parse note.committed", it) }
                }

                ch.subscribe(EVENT_ACCESS_CHANGED) { message ->
                    val raw = message.data?.toString() ?: return@subscribe
                    runCatching { json.decodeFromString<NoteAccessChangedPayload>(raw) }
                        .onSuccess { _accessChangedEvents.tryEmit(it) }
                        .onFailure { Log.w(TAG, "Failed to parse access.changed", it) }
                }

                ch.presence.subscribe { _ ->
                    refreshPresenceList(ch, myPresence.userId)
                }

                ch.presence.enter(json.encodeToString(myPresence), null)
                refreshPresenceList(ch, myPresence.userId)
            } catch (ex: Exception) {
                Log.w(TAG, "Failed to start live note session for $noteId", ex)
                if (_connectionState.value == LiveConnectionState.CONNECTING) {
                    _connectionState.value = LiveConnectionState.OFFLINE
                }
            }
        }
    }

    override fun updatePresence(focusedBlockId: String?, isTyping: Boolean) {
        val ch = channel ?: return
        val base = currentPresence ?: return
        if (_connectionState.value != LiveConnectionState.CONNECTED) return
        val updated = base.copy(focusedBlockId = focusedBlockId, isTyping = isTyping)
        if (updated == base) return
        currentPresence = updated

        scope.launch {
            runCatching {
                ch.presence.update(json.encodeToString(updated), null)
            }.onFailure { Log.d(TAG, "Presence update skipped: ${it.message}") }
        }
    }

    override fun publishOp(op: LiveNoteOp) {
        if (!canPublish) return
        val ch = channel ?: return
        if (_connectionState.value != LiveConnectionState.CONNECTED) return

        scope.launch {
            runCatching {
                ch.publish(EVENT_OP_SYNC, json.encodeToString(op))
            }.onFailure { Log.d(TAG, "Op publish failed: ${it.message}") }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val ch = channel
        val rt = client
        channel = null
        client = null
        scope.launch {
            runCatching { ch?.presence?.leave(null) }
            runCatching { ch?.presence?.unsubscribe() }
            runCatching { ch?.unsubscribe() }
            runCatching { ch?.detach() }
            runCatching { rt?.close() }
            scope.cancel()
        }
        _connectionState.value = LiveConnectionState.IDLE
        _activeCollaborators.value = emptyList()
    }

    private fun refreshPresenceList(ch: Channel, myUserId: String) {
        scope.launch {
            runCatching {
                val members: Array<PresenceMessage> = ch.presence.get(false)
                val others = members
                    .mapNotNull { msg ->
                        val raw = msg.data?.toString()
                        if (!raw.isNullOrBlank()) {
                            runCatching { json.decodeFromString<CollaboratorPresence>(raw) }.getOrNull()
                        } else {
                            msg.clientId?.let {
                                CollaboratorPresence(userId = it, displayName = it.take(6), role = "EDITOR")
                            }
                        }
                    }
                    .filter { it.userId != myUserId }
                    .distinctBy { it.userId }
                _activeCollaborators.value = others
            }.onFailure { Log.d(TAG, "Presence get failed: ${it.message}") }
        }
    }
}
