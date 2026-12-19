package com.ytmusic.remote.fake

import com.ytmusic.remote.playback.AudioFocusEvent
import com.ytmusic.remote.playback.AudioFocusHandle

/**
 * In-memory [AudioFocusHandle] double: records requests/abandons, exposes the
 * captured focus listener so tests can emit focus changes, and can refuse the
 * grant through [grant].
 */
class FakeAudioFocusHandle(
    var grant: Boolean = true,
) : AudioFocusHandle {

    var requestCount = 0
        private set
    var abandonCount = 0
        private set
    var lastListener: ((AudioFocusEvent) -> Unit)? = null
        private set

    override fun requestFocus(onEvent: (AudioFocusEvent) -> Unit): Boolean {
        requestCount++
        lastListener = onEvent
        return grant
    }

    override fun abandonFocus() {
        abandonCount++
    }

    fun emit(event: AudioFocusEvent) {
        lastListener?.invoke(event)
    }
}
