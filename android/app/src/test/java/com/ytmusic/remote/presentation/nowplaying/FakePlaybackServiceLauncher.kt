package com.ytmusic.remote.presentation.nowplaying

import com.ytmusic.remote.playback.PlaybackServiceLauncher

/** Counts service starts; the real launcher starts the foreground service. */
class FakePlaybackServiceLauncher : PlaybackServiceLauncher {
    var starts = 0
        private set

    override fun start() {
        starts++
    }
}
