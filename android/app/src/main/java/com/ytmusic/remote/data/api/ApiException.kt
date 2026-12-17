package com.ytmusic.remote.data.api

import java.io.IOException

/**
 * Every REST failure the app cares about, in the spec's vocabulary
 * (see "Error Codes (REST + WS)").
 *
 * Repositories map this to UI state instead of letting `HttpException` leak
 * upward, because the screen has to tell "your cookie expired, re-pair" apart
 * from "the server is rate limiting you" and "the track is unavailable".
 *
 * Extends [IOException] deliberately: OkHttp's async path (which is what a
 * Retrofit `suspend` function uses) converts any non-[IOException] throwable
 * from an interceptor into `IOException("canceled due to ...")`, which would
 * erase both the type and the code before the repository could inspect them.
 */
class ApiException(
    val code: String,
    val httpStatus: Int,
    /** The server's own wording when it sent one, so the UI can show it. */
    override val message: String,
) : IOException("$code ($httpStatus): $message") {

    companion object {
        /**
         * The spec fixes the code↔status pairs, so a body that is missing or
         * is not the contract shape still maps to a meaningful code.
         */
        fun codeForStatus(status: Int): String = when (status) {
            401 -> "UNAUTHENTICATED"
            404 -> "TRACK_UNAVAILABLE"
            429 -> "RATE_LIMITED"
            in 500..599 -> "INTERNAL_ERROR"
            else -> "HTTP_$status"
        }
    }
}
