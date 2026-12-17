package com.ytmusic.remote.data.ws.messages

import com.squareup.moshi.JsonWriter
import com.ytmusic.remote.data.model.PlaybackCommand
import okio.Buffer

/**
 * Turns a domain [PlaybackCommand] into the contract's mobile command frame.
 *
 * Written with [JsonWriter] rather than string concatenation so video ids and
 * playlist ids are JSON-escaped, and with fields in the contract's order so
 * frames are byte-for-byte predictable in tests and logs.
 *
 * Shapes the server's `MobileHandler` enforces and this encoder mirrors:
 * - every frame is `{"type":...,"payload":{...}}`; a bare command sends `{}`
 *   because a non-object payload is rejected as `INVALID_REQUEST`;
 * - a mobile frame never carries the top-level `command` key (that is the
 *   server→extension vocabulary);
 * - `PLAY_PLAYLIST` always sends `shuffle`; `PLAY_TRACK` omits null optionals.
 */
class WsCommandEncoder {

    fun encode(command: PlaybackCommand): String {
        val buffer = Buffer()
        val writer = JsonWriter.of(buffer)
        writer.beginObject()
        writer.name("type").value(typeOf(command))
        writer.name("payload")
        writer.beginObject()
        writePayload(writer, command)
        writer.endObject()
        writer.endObject()
        writer.close()
        return buffer.readUtf8()
    }

    private fun typeOf(command: PlaybackCommand): String = when (command) {
        PlaybackCommand.Play -> "PLAY"
        PlaybackCommand.Pause -> "PAUSE"
        PlaybackCommand.TogglePlay -> "TOGGLE_PLAY"
        PlaybackCommand.Next -> "NEXT"
        PlaybackCommand.Previous -> "PREVIOUS"
        is PlaybackCommand.Seek -> "SEEK"
        is PlaybackCommand.SetVolume -> "SET_VOLUME"
        is PlaybackCommand.SetMuted -> "SET_MUTED"
        is PlaybackCommand.SetShuffle -> "SET_SHUFFLE"
        is PlaybackCommand.SetRepeat -> "SET_REPEAT"
        is PlaybackCommand.PlayTrack -> "PLAY_TRACK"
        is PlaybackCommand.PlayPlaylist -> "PLAY_PLAYLIST"
        is PlaybackCommand.PlayRadio -> "PLAY_RADIO"
        is PlaybackCommand.Like -> "LIKE"
        is PlaybackCommand.Dislike -> "DISLIKE"
        PlaybackCommand.RequestState -> "REQUEST_STATE"
        PlaybackCommand.Ping -> "PING"
    }

    private fun writePayload(writer: JsonWriter, command: PlaybackCommand) {
        when (command) {
            is PlaybackCommand.Seek -> writer.name("positionMs").value(command.positionMs)
            is PlaybackCommand.SetVolume -> writer.name("volume").value(command.volume.toDouble())
            is PlaybackCommand.SetMuted -> writer.name("muted").value(command.muted)
            is PlaybackCommand.SetShuffle -> writer.name("enabled").value(command.enabled)
            is PlaybackCommand.SetRepeat -> writer.name("mode").value(command.mode.name)
            is PlaybackCommand.PlayTrack -> {
                writer.name("videoId").value(command.videoId)
                if (command.playlistId != null) writer.name("playlistId").value(command.playlistId)
                if (command.index != null) writer.name("index").value(command.index.toLong())
            }
            is PlaybackCommand.PlayPlaylist -> {
                writer.name("playlistId").value(command.playlistId)
                writer.name("shuffle").value(command.shuffle)
                if (command.index != null) writer.name("index").value(command.index.toLong())
            }
            is PlaybackCommand.PlayRadio -> writer.name("videoId").value(command.videoId)
            is PlaybackCommand.Like -> writer.name("videoId").value(command.videoId)
            is PlaybackCommand.Dislike -> writer.name("videoId").value(command.videoId)
            PlaybackCommand.Play,
            PlaybackCommand.Pause,
            PlaybackCommand.TogglePlay,
            PlaybackCommand.Next,
            PlaybackCommand.Previous,
            PlaybackCommand.RequestState,
            PlaybackCommand.Ping,
            -> Unit
        }
    }
}
