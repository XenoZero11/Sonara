package com.ytmusic.remote.presentation.nowplaying

import com.ytmusic.remote.playback.PlaybackServiceLauncher

/** Counts service starts/stops; the real launcher drives the foreground service. */
class FakePlaybackServiceLauncher : PlaybackServiceLauncher {
    var starts = 0
        private set
    var stops = 0
        private set

    override fun start() {
        starts++
    }

    override fun stop() {
        stops++
    }
}
