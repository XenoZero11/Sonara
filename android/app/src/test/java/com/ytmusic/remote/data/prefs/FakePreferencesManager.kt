package com.ytmusic.remote.data.prefs

/**
 * Hand-rolled double: the version catalog has no mocking framework, and these
 * tests want real state changes rather than recorded interactions.
 */
class FakePreferencesManager(
    override var serverUrl: String? = null,
    override var roomId: String? = null,
    override var cookie: String? = null,
) : PreferencesManager {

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
        serverUrl = null
        roomId = null
        cookie = null
    }
}
