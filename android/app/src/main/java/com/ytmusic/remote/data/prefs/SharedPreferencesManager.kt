package com.ytmusic.remote.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SharedPreferences-backed implementation, now wrapped in EncryptedSharedPreferences
 * so the auth cookie and server URL are stored encrypted at rest.
 *
 * The PrefsManager API (PrefsManager interface) is unchanged — only the
 * underlying storage changes from plain text to encrypted.
 *
 * A new file name ("ytmusic_remote_secure_prefs") is used so that any
 * existing plaintext file is not fed to the decryptor.
 */
@Singleton
class SharedPreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : PreferencesManager {

    private val masterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    private val encryptedPrefs: SharedPreferences =
        EncryptedSharedPreferences.create(
            context,
            "ytmusic_remote_secure_prefs", // new file name; old plaintext not fed to decryptor
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

    override var serverUrl: String?
        get() = encryptedPrefs.getString(KEY_SERVER_URL, null)
        set(value) = encryptedPrefs.edit { putString(KEY_SERVER_URL, value) }

    override var roomId: String?
        get() = encryptedPrefs.getString(KEY_ROOM_ID, null)
        set(value) = encryptedPrefs.edit { putString(KEY_ROOM_ID, value) }

    override var cookie: String?
        get() = encryptedPrefs.getString(KEY_COOKIE, null)
        set(value) = encryptedPrefs.edit { putString(KEY_COOKIE, value) }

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
        // Clear all encrypted keys.
        encryptedPrefs.edit {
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
