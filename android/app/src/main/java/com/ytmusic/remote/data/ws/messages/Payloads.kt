package com.ytmusic.remote.data.ws.messages

import com.squareup.moshi.JsonClass

/** `PONG` payload: the server clock, so the client can estimate drift. */
@JsonClass(generateAdapter = true)
data class PongPayload(
    val timestamp: Long? = null,
)

/** `ERROR` payload as it arrives on the wire. */
@JsonClass(generateAdapter = true)
data class WsErrorPayload(
    val code: String? = null,
    val message: String? = null,
)
