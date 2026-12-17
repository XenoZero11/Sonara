package com.ytmusic.remote.data.prefs

/**
 * Persistent pairing/session state.
 *
 * Reads are synchronous on purpose: [com.ytmusic.remote.data.api.interceptors.AuthInterceptor]
 * needs the cookie inside `Interceptor.intercept`, which cannot suspend.
 */
interface PreferencesManager {
    var serverUrl: String?
    var roomId: String?
    var cookie: String?

    fun saveServerUrl(url: String)
    fun saveRoomId(roomId: String)
    fun saveCookie(cookie: String)
    fun clearSession()
}
