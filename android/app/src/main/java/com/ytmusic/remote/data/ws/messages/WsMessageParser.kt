package com.ytmusic.remote.data.ws.messages

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.Moshi
import okio.Buffer

/**
 * Parses an incoming text frame into a [WsMessage].
 *
 * Deliberately total: anything the server or the network can produce turns
 * into `null` instead of an exception. The contract lists exactly what that
 * covers (empty text, non-JSON, non-object roots, a missing/non-string/empty
 * `type`, unknown types, and non-object payloads), and the socket's
 * `onMessage` callback must never be the place a new server field takes the
 * app down.
 *
 * The envelope is read as a plain JSON tree first so an unknown `type` or a
 * malformed payload is rejected before any typed adapter runs. The payload is
 * then handed to the same generated Moshi adapters the REST layer uses for the
 * identical shapes (`PlaybackStateResponse`, `PlaybackDto`, `QueueDto`), so
 * `STATE` and `/api/playback/state` cannot drift apart.
 */
class WsMessageParser(moshi: Moshi) {

    private val stateAdapter: JsonAdapter<com.ytmusic.remote.data.api.dto.PlaybackStateResponse> =
        moshi.adapter(com.ytmusic.remote.data.api.dto.PlaybackStateResponse::class.java)
    private val playbackAdapter: JsonAdapter<com.ytmusic.remote.data.api.dto.PlaybackDto> =
        moshi.adapter(com.ytmusic.remote.data.api.dto.PlaybackDto::class.java)
    private val queueAdapter: JsonAdapter<com.ytmusic.remote.data.api.dto.QueueDto> =
        moshi.adapter(com.ytmusic.remote.data.api.dto.QueueDto::class.java)
    private val errorAdapter: JsonAdapter<WsErrorPayload> = moshi.adapter(WsErrorPayload::class.java)
    private val pongAdapter: JsonAdapter<PongPayload> = moshi.adapter(PongPayload::class.java)

    fun parse(text: String): WsMessage? {
        if (text.isBlank()) return null

        // `[]`, `null`, `"str"` and numbers are not frames: only an object
        // with a non-empty string `type` can reach the typed adapters.
        val tree = try {
            JsonReader.of(Buffer().writeUtf8(text)).readJsonValue()
        } catch (_: Exception) {
            return null
        } as? Map<*, *> ?: return null

        val type = tree["type"] as? String
        if (type.isNullOrEmpty()) return null

        val requestId = tree["requestId"] as? String
        val rawPayload = tree["payload"]
        if (rawPayload != null && rawPayload !is Map<*, *>) return null
        @Suppress("UNCHECKED_CAST")
        val payload = normalize(rawPayload as? Map<*, *>) as? Map<String, Any?> ?: emptyMap()

        return try {
            when (type) {
                "STATE" -> decode(stateAdapter, payload)?.let { WsMessage.State(it, requestId) }
                "PLAYBACK_UPDATE" -> decode(playbackAdapter, payload)?.let { WsMessage.PlaybackUpdate(it, requestId) }
                "QUEUE_UPDATE" -> decode(queueAdapter, payload)?.let { WsMessage.QueueUpdate(it, requestId) }
                "ERROR" -> {
                    val body = decode(errorAdapter, payload) ?: return null
                    val code = body.code ?: return null
                    WsMessage.Error(WsError(code, body.message.orEmpty()), requestId)
                }
                "PONG" -> {
                    val body = decode(pongAdapter, payload) ?: return null
                    WsMessage.Pong(body.timestamp ?: return null, requestId)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * The generated adapters read the same tree their `fromJson` path would
     * have produced from the wire: a fractional `volume` stays a double, an
     * integer `durationMs` is a long.
     */
    private fun <T> decode(adapter: JsonAdapter<T>, payload: Map<String, Any?>): T? =
        adapter.fromJsonValue(payload)

    /**
     * `readJsonValue` hands every JSON number back as a `Double`; folding whole
     * values back to `Long` keeps timestamps and durations integral, which the
     * generated `Long`/`Int` readers expect.
     */
    private fun normalize(value: Any?): Any? = when (value) {
        is Map<*, *> -> value.entries.associate { (k, v) -> k.toString() to normalize(v) }
        is List<*> -> value.map { normalize(it) }
        is Double -> if (value == Math.rint(value) && !value.isInfinite()) value.toLong() else value
        else -> value
    }
}
