package com.ytmusic.remote.data.api.interceptors

import com.ytmusic.remote.data.prefs.PreferencesManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject

/**
 * Points every REST request at the server the user actually paired with.
 *
 * Retrofit bakes its base URL in at construction time, but the LAN address is
 * only known after scanning the QR code, so the client is built against a
 * placeholder and the host is swapped here on each call. Once a user re-pairs
 * with a different machine, the very next request follows without rebuilding
 * the graph.
 *
 * WebSocket URLs are left alone: they carry their own host and must not be
 * rewritten onto an http scheme.
 */
class ServerUrlInterceptor @Inject constructor(
    private val prefs: PreferencesManager,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val base = prefs.serverUrl?.toHttpUrlOrNull()
        if (base == null) return chain.proceed(request)
        if (request.url.scheme == "ws" || request.url.scheme == "wss") {
            return chain.proceed(request)
        }
        if (request.url.host == base.host && request.url.port == base.port) {
            return chain.proceed(request) // already aimed at the paired server
        }

        // Keep the path and query the caller asked for; only the origin moves.
        val rewritten = base.newBuilder()
            .encodedPath(request.url.encodedPath)
            .encodedQuery(request.url.encodedQuery)
            .build()

        return chain.proceed(request.newBuilder().url(rewritten).build())
    }
}
