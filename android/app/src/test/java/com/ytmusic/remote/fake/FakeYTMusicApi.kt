package com.ytmusic.remote.fake

import com.ytmusic.remote.data.api.YTMusicApi
import com.ytmusic.remote.data.api.dto.AddTracksRequest
import com.ytmusic.remote.data.api.dto.CreatePlaylistRequest
import com.ytmusic.remote.data.api.dto.CreatePlaylistResponse
import com.ytmusic.remote.data.api.dto.LibraryTracksResponse
import com.ytmusic.remote.data.api.dto.PlaybackStateResponse
import com.ytmusic.remote.data.api.dto.PlaylistDetailResponse
import com.ytmusic.remote.data.api.dto.PlaylistsResponse
import com.ytmusic.remote.data.api.dto.RemoveTracksRequest
import com.ytmusic.remote.data.api.dto.ReorderRequest
import com.ytmusic.remote.data.api.dto.SearchResponse
import com.ytmusic.remote.data.api.dto.StreamUrlResponse
import com.ytmusic.remote.data.api.dto.UnitResponse
import com.ytmusic.remote.data.api.dto.WatchPlaylistResponse

/**
 * Hand-rolled double for the REST contract.
 *
 * The version catalog has no mocking framework, and the repositories are thin
 * enough that canned responses plus recorded calls prove everything worth
 * proving: which endpoint was called, with which arguments, and what the
 * repository does with the answer (or with the failure).
 */
class FakeYTMusicApi : YTMusicApi {

    /** Canned answers. A `null` means the test never expected that endpoint. */
    var searchResponse: SearchResponse? = null
    /** Page-specific answers; fall back to [searchResponse] when a page is absent. */
    var searchResponsesByPage: Map<Int, SearchResponse> = emptyMap()
    var likedSongsResponse: LibraryTracksResponse? = null
    var playlistsResponse: PlaylistsResponse? = null
    var playlistDetailResponse: PlaylistDetailResponse? = null
    var streamUrlResponse: StreamUrlResponse? = null
    var watchPlaylistResponse: WatchPlaylistResponse? = null
    var playbackStateResponse: PlaybackStateResponse? = null
    var createPlaylistResponse: CreatePlaylistResponse? = null
    var unitResponse: UnitResponse = UnitResponse(success = true)

    /** When set, every endpoint throws it — the server-down / cookie-expired case. */
    var failure: Throwable? = null

    data class SearchCall(val query: String, val filter: String, val limit: Int, val page: Int)

    data class DetailCall(val playlistId: String, val limit: Int, val page: Int)

    data class WatchCall(val videoId: String?, val radio: Boolean, val limit: Int)

    val searchCalls = mutableListOf<SearchCall>()
    val likedSongsCalls = mutableListOf<Pair<Int, Int>>()
    val playlistCalls = mutableListOf<Unit>()
    val detailCalls = mutableListOf<DetailCall>()
    val streamCalls = mutableListOf<String>()
    val watchCalls = mutableListOf<WatchCall>()
    val createCalls = mutableListOf<CreatePlaylistRequest>()
    val addCalls = mutableListOf<Pair<String, AddTracksRequest>>()
    val removeCalls = mutableListOf<Pair<String, RemoveTracksRequest>>()
    val reorderCalls = mutableListOf<Pair<String, ReorderRequest>>()

    override suspend fun search(query: String, filter: String, limit: Int, page: Int): SearchResponse {
        failure?.let { throw it }
        searchCalls += SearchCall(query, filter, limit, page)
        return searchResponsesByPage[page] ?: searchResponse ?: error("no canned SearchResponse")
    }

    override suspend fun getLikedSongs(limit: Int, page: Int): LibraryTracksResponse {
        failure?.let { throw it }
        likedSongsCalls += limit to page
        return likedSongsResponse ?: error("no canned LibraryTracksResponse")
    }

    override suspend fun getPlaylists(): PlaylistsResponse {
        failure?.let { throw it }
        playlistCalls += Unit
        return playlistsResponse ?: error("no canned PlaylistsResponse")
    }

    override suspend fun getPlaylistTracks(
        playlistId: String,
        limit: Int,
        page: Int,
    ): PlaylistDetailResponse {
        failure?.let { throw it }
        detailCalls += DetailCall(playlistId, limit, page)
        return playlistDetailResponse ?: error("no canned PlaylistDetailResponse")
    }

    override suspend fun getStreamUrl(videoId: String): StreamUrlResponse {
        failure?.let { throw it }
        streamCalls += videoId
        return streamUrlResponse ?: error("no canned StreamUrlResponse")
    }

    override suspend fun getWatchPlaylist(
        videoId: String?,
        radio: Boolean,
        limit: Int,
    ): WatchPlaylistResponse {
        failure?.let { throw it }
        watchCalls += WatchCall(videoId, radio, limit)
        return watchPlaylistResponse ?: error("no canned WatchPlaylistResponse")
    }

    override suspend fun getPlaybackState(): PlaybackStateResponse {
        failure?.let { throw it }
        return playbackStateResponse ?: error("no canned PlaybackStateResponse")
    }

    override suspend fun createPlaylist(request: CreatePlaylistRequest): CreatePlaylistResponse {
        failure?.let { throw it }
        createCalls += request
        return createPlaylistResponse ?: error("no canned CreatePlaylistResponse")
    }

    override suspend fun addPlaylistTracks(
        playlistId: String,
        request: AddTracksRequest,
    ): UnitResponse {
        failure?.let { throw it }
        addCalls += playlistId to request
        return unitResponse
    }

    override suspend fun removePlaylistTracks(
        playlistId: String,
        request: RemoveTracksRequest,
    ): UnitResponse {
        failure?.let { throw it }
        removeCalls += playlistId to request
        return unitResponse
    }

    override suspend fun reorderPlaylist(playlistId: String, request: ReorderRequest): UnitResponse {
        failure?.let { throw it }
        reorderCalls += playlistId to request
        return unitResponse
    }
}
