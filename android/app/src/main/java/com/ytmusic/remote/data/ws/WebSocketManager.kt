package com.ytmusic.remote.data.ws

import com.squareup.moshi.Moshi
import com.ytmusic.remote.data.api.dto.toTrack
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.QueueState
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.prefs.PreferencesManager
import com.ytmusic.remote.data.ws.messages.WsCommandEncoder
import com.ytmusic.remote.data.ws.messages.WsError
import com.ytmusic.remote.data.ws.messages.WsMessage
import com.ytmusic.remote.data.ws.messages.WsMessageParser
import com.ytmusic.remote.di.ApplicationScope
import com.ytmusic.remote.domain.PlaybackTransport
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.WebSocket

/**
 * Owns the control WebSocket: one open socket at a time, exponential backoff
 * on drops, and the server's frames mapped onto the shared snapshot.
 *
 * The contract's lifecycle, and where each piece is handled:
 * - the URL is `ws://<host>:<port>/ws/control?role=mobile&roomId=…`; an `https`
 *   server maps to `wss`. A session without a saved server/room opens nothing;
 * - the server sends a full `STATE` immediately on connect, and the client asks
 *   for one again after every reconnect (`REQUEST_STATE`) so deltas missed while
 *   the socket was down cannot leave the UI stale;
 * - `PLAYBACK_UPDATE` and `QUEUE_UPDATE` are partial deltas, but the server's
 *   `StateStore.patch` *replaces* the `playback` object wholesale while merging
 *   `queue.currentIndex ?? current` and replacing `tracks` only when present.
 *   The manager mirrors exactly that, so socket state cannot drift from REST;
 * - `ERROR` frames (including `EXTENSION_OFFLINE`) are surfaced on [errors]
 *   without tearing down a healthy socket; `PONG` updates [lastPong];
 * - malformed or unknown frames are ignored, never fatal.
 *
 * `state`, `queue` and `errors` are replay-1 [MutableSharedFlow]s rather than
 * `StateFlow`s: a collector must see "nothing yet" until the first real frame
 * arrives, and the frames are emitted from OkHttp's non-suspending callbacks
 * via `tryEmit`. Reconnection runs in the injected application [scope] so a
 * screen rotation cannot cancel it; the backoff wait goes through
 * [BackoffSleeper] so tests need no wall clock.
 */
@Singleton
class WebSocketManager @Inject constructor(
    private val webSocketFactory: WebSocket.Factory,
    moshi: Moshi,
    private val prefs: PreferencesManager,
    @ApplicationScope private val scope: CoroutineScope,
    private val sleeper: BackoffSleeper,
) : PlaybackTransport {

    private val encoder = WsCommandEncoder()
    private val parser = WsMessageParser(moshi)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)

    /** Connecting / Connected / Reconnecting(attempt) / Disconnected. */
    val connectionStateFlow: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _state = MutableSharedFlow<PlaybackSnapshot>(
        replay = 1,
        extraBufferCapacity = EMIT_BUFFER,
    )
    override val state: Flow<PlaybackSnapshot> = _state.asSharedFlow()

    private val _queue = MutableSharedFlow<QueueState>(
        replay = 1,
        extraBufferCapacity = EMIT_BUFFER,
    )
    override val queue: Flow<QueueState> = _queue.asSharedFlow()

    private val _errors = MutableSharedFlow<WsError>(
        replay = 1,
        extraBufferCapacity = EMIT_BUFFER,
    )

    /** Server `ERROR` frames; `EXTENSION_OFFLINE` carries an actionable hint. */
    val errors: Flow<WsError> = _errors.asSharedFlow()

    private val _lastPong = MutableStateFlow<Long?>(null)

    /** Server clock from the most recent `PONG`, or null before one arrives. */
    val lastPong: StateFlow<Long?> = _lastPong.asStateFlow()

    private var currentSocket: ControlWebSocket? = null
    private var reconnectJob: Job? = null
    private var activeBaseUrl: String? = null
    private var activeRoomId: String? = null
    private var consecutiveFailures = 0

    private var lastSnapshot: PlaybackSnapshot? = null
    private var lastQueue: QueueState? = null

    private val callbacks = object : ControlWebSocket.Callbacks {
        override fun onOpened(socket: ControlWebSocket) = handleOpened(socket)
        override fun onText(socket: ControlWebSocket, text: String) = handleText(socket, text)
        override fun onClosedByPeer(socket: ControlWebSocket) = handleDisconnected(socket)
        override fun onFailed(socket: ControlWebSocket, error: Throwable) = handleDisconnected(socket)
    }

    /**
     * Opens the control socket for [baseUrl]/[roomId], falling back to the
     * paired server and room from [prefs] (the explicit pair is what the
     * pairing screen passes right after saving them). The room id is sent as-is:
     * the server owns its `/^ytm_[a-z0-9]{6}$/` policy and closes the socket
     * with 1008 when it disagrees, which is a more useful failure than a
     * client-side regex silently refusing to connect.
     *
     * Idempotent: if a socket is already Connecting or Connected AND the
     * normalized base URL + roomId match the active pair, return without
     * closing/reopening.
     */
    @Synchronized
    fun connect(baseUrl: String? = null, roomId: String? = null) {
        val base = (baseUrl ?: prefs.serverUrl)?.trim()?.takeIf { it.isNotEmpty() }
        val room = (roomId ?: prefs.roomId)?.trim()?.takeIf { it.isNotEmpty() }
        val normalized = if (base != null) normalizeBaseUrl(base) else null

        // Idempotent guard: if already connected/connecting with the same
        // normalized base+room, do nothing.
        if (normalized != null && room != null) {
            if (_connectionState.value is ConnectionState.Connected
                || _connectionState.value is ConnectionState.Connecting
            ) {
                if (activeBaseUrl == normalized.toString() && activeRoomId == room) {
                    return
                }
            }
        }

        val request = if (base != null && room != null && normalized != null) {
            buildRequest(base, room)
        } else {
            null
        }
        if (request == null) {
            cancelReconnect()
            val previous = currentSocket
            currentSocket = null
            previous?.close(CLOSE_NORMAL, "Disconnected")
            activeBaseUrl = null
            activeRoomId = null
            consecutiveFailures = 0
            _connectionState.value = ConnectionState.Disconnected
            return
        }

        cancelReconnect()
        val previous = currentSocket
        currentSocket = null
        previous?.close(CLOSE_NORMAL, "Reconnecting")

        activeBaseUrl = normalized.toString()
        activeRoomId = room!!
        consecutiveFailures = 0
        _connectionState.value = ConnectionState.Connecting
        openSocket(request)
    }

    /** Closes the socket deliberately; late callbacks from it are ignored. */
    @Synchronized
    fun disconnect() {
        cancelReconnect()
        val socket = currentSocket
        currentSocket = null
        socket?.close(CLOSE_NORMAL, "Client disconnect")
        activeBaseUrl = null
        activeRoomId = null
        consecutiveFailures = 0
        _connectionState.value = ConnectionState.Disconnected
    }

    override fun send(command: PlaybackCommand): Result<Unit> = synchronized(this) {
        val socket = currentSocket
        if (socket == null || _connectionState.value != ConnectionState.Connected) {
            return Result.failure(IllegalStateException(SOCKET_NOT_CONNECTED))
        }
        val frame = encoder.encode(command)
        if (socket.send(frame)) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(SOCKET_NOT_CONNECTED))
        }
    }

    // ---- Socket callbacks -----------------------------------------------------

    @Synchronized
    private fun handleOpened(socket: ControlWebSocket) {
        if (socket !== currentSocket) return
        consecutiveFailures = 0
        _connectionState.value = ConnectionState.Connected
        // Catch up on anything missed while disconnected.
        socket.send(encoder.encode(PlaybackCommand.RequestState))
    }

    @Synchronized
    private fun handleDisconnected(socket: ControlWebSocket) {
        // Identity check doubles as the generation guard: `disconnect()` and a
        // new `connect()` both clear `currentSocket`, so a stale socket's
        // onClosing/onClosed/onFailure can never schedule a reconnect.
        if (socket !== currentSocket) return
        currentSocket = null
        consecutiveFailures += 1
        scheduleReconnect(consecutiveFailures)
    }

    private fun scheduleReconnect(attempt: Int) {
        val base = activeBaseUrl
        val room = activeRoomId
        if (base == null || room == null) {
            _connectionState.value = ConnectionState.Disconnected
            return
        }
        _connectionState.value = ConnectionState.Reconnecting(attempt)
        reconnectJob?.cancel()
        val waitMs = backoffDelayMs(attempt)
        reconnectJob = scope.launch {
            sleeper.sleep(waitMs)
            reconnectNow(base, room, attempt)
        }
    }

    @Synchronized
    private fun reconnectNow(baseUrl: String, roomId: String, attempt: Int) {
        // An explicit disconnect() or connect() while we were waiting wins.
        if (_connectionState.value !is ConnectionState.Reconnecting) return
        val request = buildRequest(baseUrl, roomId)
        if (request == null) {
            currentSocket = null
            activeBaseUrl = null
            activeRoomId = null
            _connectionState.value = ConnectionState.Disconnected
            return
        }
        _connectionState.value = ConnectionState.Reconnecting(attempt)
        openSocket(request)
    }

    @Synchronized
    private fun handleText(socket: ControlWebSocket, text: String) {
        if (socket !== currentSocket) return
        when (val message = parser.parse(text) ?: return) {
            is WsMessage.State -> {
                val snapshot = message.payload.toPlaybackSnapshot()
                val queueState = QueueState(
                    tracks = snapshot.queue,
                    currentIndex = snapshot.currentIndex,
                )
                lastSnapshot = snapshot
                lastQueue = queueState
                _state.tryEmit(snapshot)
                _queue.tryEmit(queueState)
            }

            is WsMessage.PlaybackUpdate -> {
                // The server replaces its `playback` object with the delta, so
                // fields the frame omits fall back to defaults rather than
                // keeping the previous snapshot's values.
                val payload = message.payload
                val base = lastSnapshot ?: PlaybackSnapshot(track = null)
                val updated = base.copy(
                    isPlaying = payload.isPlaying ?: false,
                    positionMs = payload.positionMs ?: 0L,
                    volume = payload.volume ?: 1f,
                    muted = payload.muted ?: false,
                    shuffle = payload.shuffle ?: false,
                    repeatMode = RepeatMode.fromWire(payload.repeatMode),
                )
                lastSnapshot = updated
                _state.tryEmit(updated)
            }

            is WsMessage.QueueUpdate -> {
                val payload = message.payload
                val current = lastQueue ?: QueueState(
                    tracks = lastSnapshot?.queue.orEmpty(),
                    currentIndex = lastSnapshot?.currentIndex ?: 0,
                )
                val tracks = payload.tracks?.map { it.toTrack() } ?: current.tracks
                val index = payload.currentIndex ?: current.currentIndex
                val updatedQueue = QueueState(tracks = tracks, currentIndex = index)
                val updatedSnapshot = (lastSnapshot ?: PlaybackSnapshot(track = null))
                    .copy(queue = tracks, currentIndex = index)
                lastQueue = updatedQueue
                lastSnapshot = updatedSnapshot
                _queue.tryEmit(updatedQueue)
                _state.tryEmit(updatedSnapshot)
            }

            is WsMessage.Error -> _errors.tryEmit(message.payload)

            is WsMessage.Pong -> _lastPong.value = message.timestamp
        }
    }

    // ---- Helpers --------------------------------------------------------------

    private fun openSocket(request: Request) {
        val socket = ControlWebSocket(webSocketFactory, request, callbacks)
        currentSocket = socket
        socket.open()
    }

    private fun cancelReconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
    }

    private fun buildRequest(baseUrl: String, roomId: String): Request? {
        val httpBase = normalizeBaseUrl(baseUrl) ?: return null
        val scheme = when (httpBase.scheme) {
            "http" -> "ws"
            "https" -> "wss"
            else -> return null
        }
        // OkHttp's HttpUrl only knows http/https; build the query there and
        // swap the scheme afterwards. Request.Builder.url(String) normalises
        // ws/wss back to http/https on the Request, which is also what
        // OkHttp's WebSocket client expects.
        val httpStyle = httpBase.newBuilder()
            .encodedPath(CONTROL_PATH)
            .query(null)
            .addQueryParameter("role", ROLE_MOBILE)
            .addQueryParameter("roomId", roomId)
            .build()
        val wsUrl = httpStyle.toString().replaceFirst(
            if (scheme == "wss") "https://" else "http://",
            "$scheme://",
        )
        return Request.Builder().url(wsUrl).build()
    }

    /**
     * Coerce a base URL's scheme from ws/wss to http/https.
     *
     * OkHttp's `HttpUrl` only parses http/https, so a base URL stored as
     * `ws://host:port` or `wss://host:port` would otherwise fail to parse and
     * the manager would silently stay `Disconnected`. The mapping is
     * case-insensitive; an otherwise invalid URL still returns null.
     */
    private fun normalizeBaseUrl(baseUrl: String): HttpUrl? {
        val trimmed = baseUrl.trim()
        val lower = trimmed.lowercase()
        val coerced = when {
            lower.startsWith("ws://") -> "http://" + trimmed.substring(WS_SCHEME.length)
            lower.startsWith("wss://") -> "https://" + trimmed.substring(WSS_SCHEME.length)
            else -> trimmed
        }
        return coerced.toHttpUrlOrNull()
    }

    private fun backoffDelayMs(attempt: Int): Long {
        var delay = INITIAL_BACKOFF_MS
        repeat((attempt - 1).coerceAtLeast(0)) {
            delay = (delay * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
        return delay
    }

    private companion object {
        const val CONTROL_PATH = "/ws/control"
        const val ROLE_MOBILE = "mobile"
        const val INITIAL_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L
        const val CLOSE_NORMAL = 1000
        const val SOCKET_NOT_CONNECTED = "Socket is not connected"
        const val EMIT_BUFFER = 16
        const val WS_SCHEME = "ws://"
        const val WSS_SCHEME = "wss://"
    }
}