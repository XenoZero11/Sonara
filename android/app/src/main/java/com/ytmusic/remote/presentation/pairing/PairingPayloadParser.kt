package com.ytmusic.remote.presentation.pairing

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where the desktop extension points this phone; validated before use. */
data class PairingTarget(
    val baseUrl: String,
    val roomId: String,
)

/**
 * Parses pairing links, from QR codes or typed by hand.
 *
 * Canonical QR payload (extension): `http://<ip>:8766/#room=ytm_xxxxxx`.
 * The server closes the socket with 1008 for any room other than
 * `ytm_[a-z0-9]{6}`, so validation happens here before anything is saved.
 */
object PairingPayloadParser {

    private val ROOM_ID = Regex("^ytm_[a-z0-9]{6}$")
    const val DEFAULT_PORT = 8766

    fun isValidRoomId(value: String): Boolean = ROOM_ID.matches(value.trim())

    fun parseQr(raw: String): PairingTarget? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        if (url.scheme != "http" && url.scheme != "https") return null
        if (url.host.isBlank()) return null
        val roomId = roomIdFromFragment(url.fragment) ?: return null
        if (!isValidRoomId(roomId)) return null
        val baseUrl = url.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
        return PairingTarget(baseUrl = baseUrl, roomId = roomId.trim())
    }

    /**
     * Manual entry: a host/IP (`192.168.1.50`, `192.168.1.50:8766`), optionally
     * with scheme, and a room id. A bare host gets the server's default port.
     */
    fun parseManual(serverInput: String, roomInput: String): PairingTarget? {
        val roomId = roomInput.trim()
        if (!isValidRoomId(roomId)) return null
        val baseUrl = normalizeServerUrl(serverInput) ?: return null
        return PairingTarget(baseUrl = baseUrl, roomId = roomId)
    }

    /**
     * Normalizes a server address on its own (Settings' manual override): a
     * bare host gets `http://` and the default port, an explicit `https://`
     * origin keeps its scheme and port, and path/query/fragment are dropped.
     * Returns null when the input is not a usable origin.
     */
    fun normalizeServerUrl(serverInput: String): String? {
        val rawServer = serverInput.trim()
        if (rawServer.isEmpty()) return null
        val withScheme = if (rawServer.startsWith("http://") || rawServer.startsWith("https://")) {
            rawServer
        } else {
            "http://$rawServer"
        }
        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        if (parsed.host.isBlank()) return null
        val scheme = parsed.scheme
        val base = if (explicitPort(rawServer) || (scheme == "https" && rawServer.startsWith("https://"))) {
            parsed
        } else {
            parsed.newBuilder().port(DEFAULT_PORT).build()
        }
        return base.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
    }

    private fun roomIdFromFragment(fragment: String?): String? {
        if (fragment.isNullOrBlank()) return null
        return fragment.split('&')
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
            }
            .firstOrNull { it.first == "room" }
            ?.second
            ?.takeIf { it.isNotBlank() }
    }

    private fun explicitPort(raw: String): Boolean {
        val afterScheme = raw.substringAfter("://", raw)
        val authority = afterScheme.substringBefore('/')
        return authority.contains(':')
    }
}
