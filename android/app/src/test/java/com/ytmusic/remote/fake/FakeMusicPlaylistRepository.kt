package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.MusicPlaylistRepository
import kotlinx.coroutines.CompletableDeferred

/**
 * In-memory [MusicPlaylistRepository] double for ViewModel tests.
 *
 * State lives in mutable [playlists] and [playlistTracks] collections so tests
 * can seed data directly; every call is recorded, every method supports failure
 * injection and an optional [CompletableDeferred] gate for suspension tests.
 * Never touches the network, storage or auth.
 */
class FakeMusicPlaylistRepository(
    initialPlaylists: List<Playlist> = emptyList(),
    initialPlaylistTracks: Map<String, List<Track>> = emptyMap(),
) : MusicPlaylistRepository {

    val playlists: MutableList<Playlist> = initialPlaylists.toMutableList()
    val playlistTracks: MutableMap<String, MutableList<Track>> =
        initialPlaylistTracks.mapValues { (_, tracks) -> tracks.toMutableList() }.toMutableMap()

    /** Prefix/counter used to mint ids for successful [createPlaylist] calls. */
    var playlistIdPrefix: String = "PL"
    var playlistIdCounter: Int = 0

    /**
     * Optional override for the [Playlist] returned by a successful
     * [createPlaylist] call; when null a playlist is built from the arguments
     * and [playlistIdPrefix]/[playlistIdCounter].
     */
    var createPlaylistResult: ((name: String, description: String?) -> Playlist)? = null

    var getPlaylistsFailure: Throwable? = null
    var getPlaylistTracksFailure: Throwable? = null
    var createPlaylistFailure: Throwable? = null
    var deletePlaylistFailure: Throwable? = null
    var addTrackFailure: Throwable? = null
    var removeTrackFailure: Throwable? = null
    var reorderTracksFailure: Throwable? = null

    /** Optional suspension gates: when set, the matching call awaits it first. */
    var getPlaylistsGate: CompletableDeferred<Unit>? = null
    var getPlaylistTracksGate: CompletableDeferred<Unit>? = null
    var createPlaylistGate: CompletableDeferred<Unit>? = null
    var deletePlaylistGate: CompletableDeferred<Unit>? = null
    var addTrackGate: CompletableDeferred<Unit>? = null
    var removeTrackGate: CompletableDeferred<Unit>? = null
    var reorderTracksGate: CompletableDeferred<Unit>? = null

    var getPlaylistsCallCount: Int = 0
        private set
    val getPlaylistTracksCalls: MutableList<String> = mutableListOf()
    val createPlaylistCalls: MutableList<Pair<String, String?>> = mutableListOf()
    val deletePlaylistCalls: MutableList<String> = mutableListOf()
    val addTrackCalls: MutableList<Pair<String, String>> = mutableListOf()
    val removeTrackCalls: MutableList<Pair<String, String>> = mutableListOf()
    val reorderTracksCalls: MutableList<Pair<String, List<String>>> = mutableListOf()

    override suspend fun getPlaylists(): Result<List<Playlist>> {
        getPlaylistsCallCount++
        getPlaylistsGate?.await()
        getPlaylistsFailure?.let { return Result.failure(it) }
        return Result.success(playlists.toList())
    }

    override suspend fun getPlaylistTracks(playlistId: String): Result<List<Track>> {
        getPlaylistTracksCalls += playlistId
        getPlaylistTracksGate?.await()
        getPlaylistTracksFailure?.let { return Result.failure(it) }
        return Result.success(playlistTracks[playlistId].orEmpty().toList())
    }

    override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> {
        createPlaylistCalls += name to description
        createPlaylistGate?.await()
        createPlaylistFailure?.let { return Result.failure(it) }
        val normalizedDescription = description?.trim()?.takeIf { it.isNotEmpty() }
        val created = createPlaylistResult?.invoke(name, description) ?: Playlist(
            playlistId = "$playlistIdPrefix${++playlistIdCounter}",
            title = name.trim(),
            description = normalizedDescription,
            thumbnailUrl = null,
            trackCount = 0,
            isOwner = true,
        )
        playlists.removeAll { it.playlistId == created.playlistId }
        playlists += created
        return Result.success(created)
    }

    override suspend fun deletePlaylist(playlistId: String): Result<Unit> {
        deletePlaylistCalls += playlistId
        deletePlaylistGate?.await()
        deletePlaylistFailure?.let { return Result.failure(it) }
        playlists.removeAll { it.playlistId == playlistId }
        playlistTracks.remove(playlistId)
        return Result.success(Unit)
    }

    override suspend fun addTrack(playlistId: String, trackId: String): Result<Unit> {
        addTrackCalls += playlistId to trackId
        addTrackGate?.await()
        addTrackFailure?.let { return Result.failure(it) }
        // Track metadata lives in TrackRepository; callers verify the join row
        // through addTrackCalls rather than playlistTracks (which holds Tracks).
        return Result.success(Unit)
    }

    override suspend fun removeTrack(playlistId: String, trackId: String): Result<Unit> {
        removeTrackCalls += playlistId to trackId
        removeTrackGate?.await()
        removeTrackFailure?.let { return Result.failure(it) }
        playlistTracks[playlistId]?.removeAll { it.videoId == trackId }
        return Result.success(Unit)
    }

    override suspend fun reorderTracks(
        playlistId: String,
        orderedTrackIds: List<String>,
    ): Result<Unit> {
        reorderTracksCalls += playlistId to orderedTrackIds
        reorderTracksGate?.await()
        reorderTracksFailure?.let { return Result.failure(it) }
        playlistTracks[playlistId]?.let { tracks ->
            val byId = tracks.associateBy { it.videoId }
            val reordered = orderedTrackIds.mapNotNull { byId[it] }
            if (reordered.isNotEmpty()) {
                tracks.clear()
                tracks.addAll(reordered)
            }
        }
        return Result.success(Unit)
    }
}
