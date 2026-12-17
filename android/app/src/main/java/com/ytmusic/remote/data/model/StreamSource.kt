package com.ytmusic.remote.data.model

/**
 * A playable stream handed to ExoPlayer.
 *
 * Not just a URL: `yt-dlp`-signed googlevideo URLs answer 403 unless the
 * request carries the same `User-Agent` the resolver used, so the server sends
 * both together (`GET /api/playback/stream/{videoId}` → `{url, userAgent, ...}`)
 * and they travel as one value. Keeping them apart is how one of the two gets
 * dropped at a call site.
 */
data class StreamSource(
    val videoId: String,
    val url: String,
    /** Value for `DefaultHttpDataSource.Factory.setUserAgent`; null when the server omits it. */
    val userAgent: String? = null,
    val mimeType: String? = null,
    /** Seconds until [url] expires; the spec says ~6h, so re-fetch on 403/410. */
    val expiresInSeconds: Int? = null,
)
