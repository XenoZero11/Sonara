package com.ytmusic.remote.data.supabase

import com.ytmusic.remote.data.supabase.dto.LikedSongRow
import com.ytmusic.remote.data.supabase.dto.NewLikedSongRow
import com.ytmusic.remote.data.supabase.dto.NewPlayHistoryRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistTrackRow
import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.dto.PlayHistoryRow
import com.ytmusic.remote.data.supabase.dto.PlaylistRow
import com.ytmusic.remote.data.supabase.dto.PlaylistTrackRow
import com.ytmusic.remote.data.supabase.dto.TrackRow
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs a Supabase call through [safeSupabaseCall] and unwraps the result.
 *
 * Failures are rethrown as the helper's displayable [IllegalStateException]
 * (CancellationException still propagates), matching the throwing contract of
 * the remote data source interfaces so repositories can surface failures.
 */
private suspend fun <T> runSupabaseCall(block: suspend () -> T): T =
    safeSupabaseCall(block).getOrThrow()

/**
 * PostgREST implementation of [TrackRemoteDataSource].
 *
 * Every call resolves the lazy client and runs through [runSupabaseCall], so a
 * missing configuration or network/PostgREST error surfaces as an exception.
 * Deletes include `user_id` as defense in depth alongside RLS.
 */
@Singleton
class SupabaseTrackRemoteDataSource @Inject constructor(
    private val clientProvider: SupabaseClientProvider,
) : TrackRemoteDataSource {

    override suspend fun listTracks(userId: String): List<TrackRow> = runSupabaseCall {
        val client = clientProvider.client().getOrThrow()
        client.from("tracks")
            .select {
                filter { eq("user_id", userId) }
                order("created_at", Order.DESCENDING)
            }
            .decodeList<TrackRow>()
    }

    override suspend fun searchTracks(userId: String, likePattern: String): List<TrackRow> =
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("tracks")
                .select {
                    filter {
                        eq("user_id", userId)
                        or {
                            ilike("title", likePattern)
                            ilike("artist", likePattern)
                            ilike("album", likePattern)
                        }
                    }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<TrackRow>()
        }

    override suspend fun insertTrack(row: NewTrackRow) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("tracks").insert(row)
        }
    }

    override suspend fun deleteTrack(userId: String, trackId: String) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("tracks").delete {
                filter {
                    eq("user_id", userId)
                    eq("id", trackId)
                }
            }
        }
    }

    override suspend fun listLikedSongIds(userId: String): List<String> = runSupabaseCall {
        val client = clientProvider.client().getOrThrow()
        client.from("liked_songs")
            .select {
                filter { eq("user_id", userId) }
                order("liked_at", Order.DESCENDING)
            }
            .decodeList<LikedSongRow>()
            .map { it.trackId }
    }

    override suspend fun insertLikedSong(userId: String, trackId: String) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("liked_songs").insert(NewLikedSongRow(userId = userId, trackId = trackId))
        }
    }

    override suspend fun deleteLikedSong(userId: String, trackId: String) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("liked_songs").delete {
                filter {
                    eq("user_id", userId)
                    eq("track_id", trackId)
                }
            }
        }
    }
}

/**
 * PostgREST implementation of [MusicPlaylistRemoteDataSource].
 *
 * `listAllPlaylistTracks` intentionally has no filter: RLS restricts visible
 * rows to the signed-in user's playlists/tracks.
 */
@Singleton
class SupabasePlaylistRemoteDataSource @Inject constructor(
    private val clientProvider: SupabaseClientProvider,
) : MusicPlaylistRemoteDataSource {

    override suspend fun listPlaylists(userId: String): List<PlaylistRow> = runSupabaseCall {
        val client = clientProvider.client().getOrThrow()
        client.from("playlists")
            .select {
                filter { eq("user_id", userId) }
                order("created_at", Order.DESCENDING)
            }
            .decodeList<PlaylistRow>()
    }

    override suspend fun listAllPlaylistTracks(): List<PlaylistTrackRow> = runSupabaseCall {
        val client = clientProvider.client().getOrThrow()
        client.from("playlist_tracks")
            .select()
            .decodeList<PlaylistTrackRow>()
    }

    override suspend fun listPlaylistTracks(playlistId: String): List<PlaylistTrackRow> =
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("playlist_tracks")
                .select {
                    filter { eq("playlist_id", playlistId) }
                    order("position", Order.ASCENDING)
                }
                .decodeList<PlaylistTrackRow>()
        }

    override suspend fun insertPlaylist(row: NewPlaylistRow) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("playlists").insert(row)
        }
    }

    override suspend fun deletePlaylist(userId: String, playlistId: String) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("playlists").delete {
                filter {
                    eq("user_id", userId)
                    eq("id", playlistId)
                }
            }
        }
    }

    override suspend fun insertPlaylistTrack(row: NewPlaylistTrackRow) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("playlist_tracks").insert(row)
        }
    }

    override suspend fun deletePlaylistTrack(playlistId: String, trackId: String) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("playlist_tracks").delete {
                filter {
                    eq("playlist_id", playlistId)
                    eq("track_id", trackId)
                }
            }
        }
    }

    override suspend fun updatePlaylistTrackPosition(
        playlistId: String,
        trackId: String,
        position: Int,
    ) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("playlist_tracks").update(
                {
                    set("position", position)
                }
            ) {
                filter {
                    eq("playlist_id", playlistId)
                    eq("track_id", trackId)
                }
            }
        }
    }
}

/**
 * PostgREST implementation of [HistoryRemoteDataSource].
 */
@Singleton
class SupabaseHistoryRemoteDataSource @Inject constructor(
    private val clientProvider: SupabaseClientProvider,
) : HistoryRemoteDataSource {

    override suspend fun insertPlayHistory(row: NewPlayHistoryRow) {
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("play_history").insert(row)
        }
    }

    override suspend fun listPlayHistory(userId: String, limit: Int): List<PlayHistoryRow> =
        runSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.from("play_history")
                .select {
                    filter { eq("user_id", userId) }
                    order("played_at", Order.DESCENDING)
                    limit(limit.toLong())
                }
                .decodeList<PlayHistoryRow>()
        }
}
