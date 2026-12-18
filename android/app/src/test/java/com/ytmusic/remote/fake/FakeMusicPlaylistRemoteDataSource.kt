package com.ytmusic.remote.fake

import com.ytmusic.remote.data.supabase.MusicPlaylistRemoteDataSource
import com.ytmusic.remote.data.supabase.dto.NewPlaylistRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistTrackRow
import com.ytmusic.remote.data.supabase.dto.PlaylistRow
import com.ytmusic.remote.data.supabase.dto.PlaylistTrackRow

/**
 * In-memory [MusicPlaylistRemoteDataSource] double with per-operation failure
 * injection and recorded calls. Never touches the network.
 *
 * `listPlaylistTracks` deliberately returns rows in insertion order so tests
 * can verify the repository sorts them by `position` itself.
 */
class FakeMusicPlaylistRemoteDataSource(
    private val eventLog: MutableList<String>? = null,
) : MusicPlaylistRemoteDataSource {

    val playlists: MutableList<PlaylistRow> = mutableListOf()
    val playlistTracks: MutableList<PlaylistTrackRow> = mutableListOf()

    var listPlaylistsFailure: Throwable? = null
    var listAllPlaylistTracksFailure: Throwable? = null
    var listPlaylistTracksFailure: Throwable? = null
    var insertPlaylistFailure: Throwable? = null
    var deletePlaylistFailure: Throwable? = null
    var insertPlaylistTrackFailure: Throwable? = null
    var deletePlaylistTrackFailure: Throwable? = null

    var shouldFailUpdatePosition: (playlistId: String, trackId: String, position: Int) -> Boolean =
        { _, _, _ -> false }
    var updatePositionFailure: Throwable = IllegalStateException("Update position failed")

    val listPlaylistsCalls: MutableList<String> = mutableListOf()
    var listAllPlaylistTracksCallCount: Int = 0
        private set
    val listPlaylistTracksCalls: MutableList<String> = mutableListOf()
    val insertPlaylistCalls: MutableList<NewPlaylistRow> = mutableListOf()
    val deletePlaylistCalls: MutableList<Pair<String, String>> = mutableListOf()
    val insertPlaylistTrackCalls: MutableList<NewPlaylistTrackRow> = mutableListOf()
    val deletePlaylistTrackCalls: MutableList<Pair<String, String>> = mutableListOf()
    val updatePlaylistTrackPositionCalls: MutableList<Triple<String, String, Int>> = mutableListOf()

    override suspend fun listPlaylists(userId: String): List<PlaylistRow> {
        listPlaylistsCalls += userId
        eventLog?.add("remote.listPlaylists:$userId")
        listPlaylistsFailure?.let { throw it }
        return playlists.toList()
    }

    override suspend fun listAllPlaylistTracks(): List<PlaylistTrackRow> {
        listAllPlaylistTracksCallCount++
        eventLog?.add("remote.listAllPlaylistTracks")
        listAllPlaylistTracksFailure?.let { throw it }
        return playlistTracks.toList()
    }

    override suspend fun listPlaylistTracks(playlistId: String): List<PlaylistTrackRow> {
        listPlaylistTracksCalls += playlistId
        eventLog?.add("remote.listPlaylistTracks:$playlistId")
        listPlaylistTracksFailure?.let { throw it }
        return playlistTracks.filter { it.playlistId == playlistId }.toList()
    }

    override suspend fun insertPlaylist(row: NewPlaylistRow) {
        insertPlaylistCalls += row
        eventLog?.add("remote.insertPlaylist:${row.id}")
        insertPlaylistFailure?.let { throw it }
        playlists += PlaylistRow(
            id = row.id,
            userId = row.userId,
            name = row.name,
            description = row.description,
        )
    }

    override suspend fun deletePlaylist(userId: String, playlistId: String) {
        deletePlaylistCalls += userId to playlistId
        eventLog?.add("remote.deletePlaylist:$userId:$playlistId")
        deletePlaylistFailure?.let { throw it }
        playlists.removeAll { it.userId == userId && it.id == playlistId }
        playlistTracks.removeAll { it.playlistId == playlistId }
    }

    override suspend fun insertPlaylistTrack(row: NewPlaylistTrackRow) {
        insertPlaylistTrackCalls += row
        eventLog?.add("remote.insertPlaylistTrack:${row.playlistId}:${row.trackId}:${row.position}")
        insertPlaylistTrackFailure?.let { throw it }
        playlistTracks += PlaylistTrackRow(
            playlistId = row.playlistId,
            trackId = row.trackId,
            position = row.position,
        )
    }

    override suspend fun deletePlaylistTrack(playlistId: String, trackId: String) {
        deletePlaylistTrackCalls += playlistId to trackId
        eventLog?.add("remote.deletePlaylistTrack:$playlistId:$trackId")
        deletePlaylistTrackFailure?.let { throw it }
        playlistTracks.removeAll { it.playlistId == playlistId && it.trackId == trackId }
    }

    override suspend fun updatePlaylistTrackPosition(
        playlistId: String,
        trackId: String,
        position: Int,
    ) {
        updatePlaylistTrackPositionCalls += Triple(playlistId, trackId, position)
        eventLog?.add("remote.updatePlaylistTrackPosition:$playlistId:$trackId:$position")
        if (shouldFailUpdatePosition(playlistId, trackId, position)) throw updatePositionFailure
        val index = playlistTracks.indexOfFirst {
            it.playlistId == playlistId && it.trackId == trackId
        }
        if (index >= 0) {
            playlistTracks[index] = playlistTracks[index].copy(position = position)
        }
    }
}
