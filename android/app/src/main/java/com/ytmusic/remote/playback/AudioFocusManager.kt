package com.ytmusic.remote.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Focus changes, normalised away from the platform's int constants. */
enum class AudioFocusEvent {
    GAIN,
    LOSS,
    LOSS_TRANSIENT,
    CAN_DUCK,
}

/**
 * The platform audio-focus request behind a seam so the policy below can be
 * unit-tested on the JVM.
 */
interface AudioFocusHandle {
    fun requestFocus(onEvent: (AudioFocusEvent) -> Unit): Boolean
    fun abandonFocus()
}

/**
 * Owns audio focus for local playback.
 *
 * Requests `AUDIOFOCUS_GAIN`. Permanent and transient loss raise
 * [pauseRequests] (the local playback owner, `PlayerController`, pauses the
 * player and tells the desktop to pause); `CAN_DUCK` raises [isDucked] so
 * `PlayerController` can lower the volume without stopping playback, and
 * `GAIN` restores it. Owned by the playback controller, not the service.
 */
@Singleton
class AudioFocusManager @Inject constructor(
    private val handle: AudioFocusHandle,
) {

    private val _isDucked = MutableStateFlow(false)
    val isDucked: StateFlow<Boolean> = _isDucked.asStateFlow()

    private val _pauseRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pauseRequests: SharedFlow<Unit> = _pauseRequests.asSharedFlow()

    var hasFocus: Boolean = false
        private set

    fun requestFocus(): Boolean {
        val granted = handle.requestFocus(::onFocusChange)
        hasFocus = granted
        return granted
    }

    fun abandonFocus() {
        hasFocus = false
        _isDucked.value = false
        handle.abandonFocus()
    }

    internal fun onFocusChange(event: AudioFocusEvent) {
        when (event) {
            AudioFocusEvent.GAIN -> {
                hasFocus = true
                _isDucked.value = false
            }
            AudioFocusEvent.LOSS, AudioFocusEvent.LOSS_TRANSIENT -> {
                _isDucked.value = false
                _pauseRequests.tryEmit(Unit)
            }
            AudioFocusEvent.CAN_DUCK -> _isDucked.value = true
        }
    }
}

/** Real `AudioManager` request; API 26+ uses `AudioFocusRequest`, older uses the legacy call. */
class AndroidAudioFocusHandle(
    @ApplicationContext private val context: Context,
) : AudioFocusHandle {

    private var listener: AudioManager.OnAudioFocusChangeListener? = null
    private var focusRequest: AudioFocusRequest? = null

    override fun requestFocus(onEvent: (AudioFocusEvent) -> Unit): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        // Abandon any previous request first so repeated requestFocus() calls
        // (each tap/track change) do not leak the earlier listener/request.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            listener?.let { audioManager.abandonAudioFocus(it) }
        }
        val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> onEvent(AudioFocusEvent.GAIN)
                AudioManager.AUDIOFOCUS_LOSS -> onEvent(AudioFocusEvent.LOSS)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onEvent(AudioFocusEvent.LOSS_TRANSIENT)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onEvent(AudioFocusEvent.CAN_DUCK)
            }
        }
        listener = focusListener
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = request
            audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    override fun abandonFocus() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            listener?.let { audioManager.abandonAudioFocus(it) }
        }
        focusRequest = null
        listener = null
    }
}
