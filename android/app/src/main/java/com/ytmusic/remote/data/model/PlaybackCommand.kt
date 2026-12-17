package com.ytmusic.remote.data.model

/**
 * A command the phone sends to the desktop app.
 *
 * Domain-level on purpose: the socket's wire frames (`{type, payload}`) are a
 * transport detail, and the ViewModels, the media service and the socket itself
 * all need to talk about "pause" without importing a serialization model. Task 7
 * owns the mapping onto the contract's `type` strings.
 *
 * The names follow the app's own vocabulary (`Play`, `Next`) rather than the
 * contract's screaming case (`PLAY`, `NEXT`) so call sites read as code. The
 * spec's full command list is covered; every member is one frame on the wire.
 *
 * Every member spells out `: PlaybackCommand()`: nesting inside a sealed class
 * does not make the class a subtype, and without the explicit supertype the
 * members are unrelated types that no transport signature accepts.
 */
sealed class PlaybackCommand {

    // -- Playback control ---------------------------------------------------

    data object Play : PlaybackCommand()
    data object Pause : PlaybackCommand()

    /** One button, two meanings: the server already knows whether it is playing. */
    data object TogglePlay : PlaybackCommand()
    data object Next : PlaybackCommand()
    data object Previous : PlaybackCommand()

    data class Seek(val positionMs: Long) : PlaybackCommand()

    /** 0f..1f, matching the contract's `volume`. */
    data class SetVolume(val volume: Float) : PlaybackCommand()

    data class SetMuted(val muted: Boolean) : PlaybackCommand()
    data class SetShuffle(val enabled: Boolean) : PlaybackCommand()
    data class SetRepeat(val mode: RepeatMode) : PlaybackCommand()

    // -- Playback requests --------------------------------------------------

    /** [playlistId]/[index] are optional: a bare video plays on its own. */
    data class PlayTrack(
        val videoId: String,
        val playlistId: String? = null,
        val index: Int? = null,
    ) : PlaybackCommand()

    data class PlayPlaylist(
        val playlistId: String,
        val shuffle: Boolean = false,
        val index: Int? = null,
    ) : PlaybackCommand()

    data class PlayRadio(val videoId: String) : PlaybackCommand()

    // -- Feedback -----------------------------------------------------------

    data class Like(val videoId: String) : PlaybackCommand()
    data class Dislike(val videoId: String) : PlaybackCommand()

    // -- Housekeeping -------------------------------------------------------

    /** Sent after every reconnect so the UI is not blank until the next event. */
    data object RequestState : PlaybackCommand()

    data object Ping : PlaybackCommand()
}
