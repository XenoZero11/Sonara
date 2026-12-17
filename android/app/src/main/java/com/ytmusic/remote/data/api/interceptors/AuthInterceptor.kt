package com.ytmusic.remote.data.api.interceptors

import com.ytmusic.remote.data.prefs.PreferencesManager
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject

/**
 * Attaches the YouTube cookie the pairing flow stored.
 *
 * Without a cookie the request still goes out unauthenticated: that is exactly
 * how the server answers 401 `UNAUTHENTICATED`, which the UI turns into
 * "re-pair your extension" instead of a generic network error.
 */
class AuthInterceptor @Inject constructor(
    private val prefs: PreferencesManager,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val cookie = prefs.cookie
        if (cookie.isNullOrBlank()) return chain.proceed(chain.request())

        return chain.proceed(
            chain.request().newBuilder()
                .header("Cookie", cookie)
                .build(),
        )
    }
}
