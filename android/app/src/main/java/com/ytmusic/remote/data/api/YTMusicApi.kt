package com.ytmusic.remote.data.api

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
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The REST half of the contract in
 * `docs/superpowers/specs/2026-12-17-ytmusic-native-api-contract.md`.
 *
 * Paths are relative (no leading slash) so they resolve against the base URL
 * Retrofit was built with, whatever the user's pair URL turns out to be.
 */
interface YTMusicApi {

    @GET("api/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("filter") filter: String = "songs",
        @Query("limit") limit: Int = 20,
        @Query("page") page: Int = 1,
    ): SearchResponse

    @GET("api/library/liked-songs")
    suspend fun getLikedSongs(
        @Query("limit") limit: Int = 50,
        @Query("page") page: Int = 1,
    ): LibraryTracksResponse

    @GET("api/library/playlists")
    suspend fun getPlaylists(): PlaylistsResponse

    @GET("api/library/playlists/{playlistId}")
    suspend fun getPlaylistTracks(
        @Path("playlistId") playlistId: String,
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1,
    ): PlaylistDetailResponse

    @GET("api/playback/stream/{videoId}")
    suspend fun getStreamUrl(
        @Path("videoId") videoId: String,
    ): StreamUrlResponse

    @GET("api/playback/watch-playlist")
    suspend fun getWatchPlaylist(
        @Query("videoId") videoId: String? = null,
        @Query("radio") radio: Boolean = false,
        @Query("limit") limit: Int = 25,
    ): WatchPlaylistResponse

    /** Polling fallback while the control socket is disconnected. */
    @GET("api/playback/state")
    suspend fun getPlaybackState(): PlaybackStateResponse

    @POST("api/playlists")
    suspend fun createPlaylist(
        @Body request: CreatePlaylistRequest,
    ): CreatePlaylistResponse

    @POST("api/playlists/{playlistId}/tracks")
    suspend fun addPlaylistTracks(
        @Path("playlistId") playlistId: String,
        @Body request: AddTracksRequest,
    ): UnitResponse

    /**
     * Retrofit refuses a `@Body` on `@DELETE`, but the contract defines one, so
     * `hasBody = true` asks for the real verb instead of degrading to a query
     * parameter the server would ignore.
     */
    @HTTP(method = "DELETE", path = "api/playlists/{playlistId}/tracks", hasBody = true)
    suspend fun removePlaylistTracks(
        @Path("playlistId") playlistId: String,
        @Body request: RemoveTracksRequest,
    ): UnitResponse

    @PATCH("api/playlists/{playlistId}/reorder")
    suspend fun reorderPlaylist(
        @Path("playlistId") playlistId: String,
        @Body request: ReorderRequest,
    ): UnitResponse
}
