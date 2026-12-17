package com.ytmusic.remote.fake

import java.io.IOException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * Hand-rolled `WebSocket.Factory` double: records every socket the manager
 * opens and lets a test drive the OkHttp listener callbacks (open, message,
 * failure, server close) without a network or a real server.
 *
 * The manager is built against OkHttp's `WebSocket.Factory` rather than a
 * `WebSocketServer` of its own: reconnection is a timing state machine, and
 * driving the listener directly lets the tests assert the backoff schedule
 * without waiting a single real millisecond.
 */
class FakeWebSocketFactory : WebSocket.Factory {
    val sockets = mutableListOf<RecordingWebSocket>()

    override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
        val socket = RecordingWebSocket(request, listener)
        sockets += socket
        return socket
    }
}

/** One fake socket; callbacks fire only when a test calls the drivers below. */
class RecordingWebSocket(
    val request: Request,
    private val listener: WebSocketListener,
) : WebSocket {

    val sentFrames = mutableListOf<String>()
    var closed = false
        private set
    var cancelled = false
        private set
    var closeCode: Int? = null
        private set

    override fun request(): Request = request

    override fun queueSize(): Long = 0L

    override fun send(text: String): Boolean {
        if (closed) return false
        sentFrames += text
        return true
    }

    override fun send(bytes: ByteString): Boolean = false

    override fun close(code: Int, reason: String?): Boolean {
        closed = true
        closeCode = code
        return true
    }

    override fun cancel() {
        cancelled = true
        closed = true
    }

    // ---- Test drivers --------------------------------------------------------

    fun open() {
        listener.onOpen(
            this,
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(101)
                .message("Switching Protocols")
                .build(),
        )
    }

    fun receive(text: String) {
        listener.onMessage(this, text)
    }

    fun fail(t: Throwable = IOException("Connection reset")) {
        closed = true
        listener.onFailure(this, t, null)
    }

    fun closeFromServer(code: Int = 1000, reason: String = "") {
        closed = true
        listener.onClosing(this, code, reason)
        listener.onClosed(this, code, reason)
    }
}
