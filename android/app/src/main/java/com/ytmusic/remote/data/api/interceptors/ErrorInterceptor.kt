package com.ytmusic.remote.data.api.interceptors

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.ytmusic.remote.data.api.ApiException
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject

/**
 * Turns every non-2xx response into an [ApiException] so callers never see a
 * bare `HttpException` and never re-derive the error code.
 *
 * The server's error body is `{"code": "...", "message": "..."}` — the same
 * envelope the socket uses — but it is not guaranteed (a proxy or a crash can
 * answer with HTML), so the status line is the fallback.
 *
 * The client is built without this interceptor for raw calls, so throwing here
 * only affects Retrofit traffic; Retrofit's suspend bridge rethrows it as-is,
 * which is what the repositories catch.
 */
class ErrorInterceptor @Inject constructor(
    moshi: Moshi,
) : Interceptor {

    /* Moshi rather than org.json: org.json is a stub on the JVM and would make
       this branch untestable in unit tests. */
    private val adapter = moshi.adapter(ErrorBody::class.java)

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        // 101 Switching Protocols is the success reply to a WebSocket upgrade,
        // not an error: OkHttp's isSuccessful only covers 200..299. Rejecting
        // it here turned every control-socket handshake into a failure while
        // the server kept its half-open socket until the pong timeout.
        if (response.code == 101 || response.isSuccessful) return response

        val status = response.code
        val body = runCatching { response.peekBody(MAX_ERROR_BODY_BYTES).string() }.getOrNull()
        val parsed = body?.let { runCatching { adapter.fromJson(it) }.getOrNull() }
        response.close()

        throw ApiException(
            code = parsed?.code?.takeIf { it.isNotBlank() } ?: ApiException.codeForStatus(status),
            message = parsed?.message?.takeIf { it.isNotBlank() }
                ?: response.message.ifBlank { "HTTP $status" },
            httpStatus = status,
        )
    }

    @JsonClass(generateAdapter = true)
    data class ErrorBody(
        val code: String? = null,
        val message: String? = null,
    )

    private companion object {
        const val MAX_ERROR_BODY_BYTES = 64L * 1024
    }
}
