package com.ytmusic.remote.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SharedPreferences-backed implementation.
 *
 * Deliberately *not* DataStore: `AuthInterceptor` runs on OkHttp's IO thread and
 * must read the cookie synchronously; DataStore's only API suspends.
 */
@Singleton
class SharedPreferencesManager @Inject constructor(
    @ApplicationContext context: Context,
) : PreferencesManager {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ytmusic_remote_prefs", Context.MODE_PRIVATE)

    override var serverUrl: String?
        get() = prefs.getString(KEY_SERVER_URL, null)
        set(value) = prefs.edit { putString(KEY_SERVER_URL, value) }

    override var roomId: String?
        get() = prefs.getString(KEY_ROOM_ID, null)
        set(value) = prefs.edit { putString(KEY_ROOM_ID, value) }

    override var cookie: String?
        get() = prefs.getString(KEY_COOKIE, null)
        set(value) = prefs.edit { putString(KEY_COOKIE, value) }

    override fun saveServerUrl(url: String) {
        serverUrl = url.trimEnd('/')
    }

    override fun saveRoomId(roomId: String) {
        this.roomId = roomId
    }

    override fun saveCookie(cookie: String) {
        this.cookie = cookie
    }

    override fun clearSession() {
        prefs.edit {
            remove(KEY_SERVER_URL)
            remove(KEY_ROOM_ID)
            remove(KEY_COOKIE)
        }
    }

    private companion object {
        const val KEY_SERVER_URL = "server_url"
        const val KEY_ROOM_ID = "room_id"
        const val KEY_COOKIE = "auth_cookie"
    }
}
