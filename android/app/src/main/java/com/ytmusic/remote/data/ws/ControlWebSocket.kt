package com.ytmusic.remote.data.ws

import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * One OkHttp `WebSocket` plus listener, normalised into the few callbacks the
 * manager's reconnect state machine cares about.
 *
 * Kept apart from [WebSocketManager] so the manager never touches OkHttp's
 * listener signatures or checks the identity of raw sockets: it compares
 * [ControlWebSocket] instances, and each reconnect creates a fresh one, so a
 * stale socket's late callbacks can never drive the state of its successor.
 */
internal class ControlWebSocket(
    private val factory: WebSocket.Factory,
    private val request: Request,
    private val callbacks: Callbacks,
) {

    interface Callbacks {
        fun onOpened(socket: ControlWebSocket)
        fun onText(socket: ControlWebSocket, text: String)
        fun onClosedByPeer(socket: ControlWebSocket)
        fun onFailed(socket: ControlWebSocket, error: Throwable)
    }

    private var socket: WebSocket? = null

    fun open() {
        socket = factory.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    callbacks.onOpened(this@ControlWebSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    callbacks.onText(this@ControlWebSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    // The contract's frames are text JSON; binary frames are ignored.
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    // Acknowledge the peer's close frame so the server sees a
                    // clean shutdown, then treat it like any other drop.
                    webSocket.close(code, reason)
                    callbacks.onClosedByPeer(this@ControlWebSocket)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    callbacks.onClosedByPeer(this@ControlWebSocket)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    callbacks.onFailed(this@ControlWebSocket, t)
                }
            },
        )
    }

    fun send(text: String): Boolean = socket?.send(text) ?: false

    fun close(code: Int, reason: String) {
        socket?.close(code, reason)
    }

    fun cancel() {
        socket?.cancel()
    }
}
