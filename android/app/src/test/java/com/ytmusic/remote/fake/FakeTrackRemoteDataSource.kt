package com.ytmusic.remote.fake

import com.ytmusic.remote.data.supabase.TrackRemoteDataSource
import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.dto.TrackRow

/**
 * In-memory [TrackRemoteDataSource] double with per-operation failure
 * injection and recorded calls. Never touches the network.
 *
 * An optional [eventLog] records operations in call order so tests can assert
 * ordering across fakes (e.g. Storage delete before row delete).
 */
class FakeTrackRemoteDataSource(
    private val eventLog: MutableList<String>? = null,
) : TrackRemoteDataSource {

    val tracks: MutableList<TrackRow> = mutableListOf()
    val likedSongIds: MutableList<String> = mutableListOf()

    var searchResult: List<TrackRow>? = null

    var listTracksFailure: Throwable? = null
    var searchTracksFailure: Throwable? = null
    var insertTrackFailure: Throwable? = null
    var deleteTrackFailure: Throwable? = null
    var listLikedSongIdsFailure: Throwable? = null
    var insertLikedSongFailure: Throwable? = null
    var deleteLikedSongFailure: Throwable? = null

    val listTracksCalls: MutableList<String> = mutableListOf()
    val searchTracksCalls: MutableList<Pair<String, String>> = mutableListOf()
    val insertTrackCalls: MutableList<NewTrackRow> = mutableListOf()
    val deleteTrackCalls: MutableList<Pair<String, String>> = mutableListOf()
    val listLikedSongIdsCalls: MutableList<String> = mutableListOf()
    val insertLikedSongCalls: MutableList<Pair<String, String>> = mutableListOf()
    val deleteLikedSongCalls: MutableList<Pair<String, String>> = mutableListOf()

    override suspend fun listTracks(userId: String): List<TrackRow> {
        listTracksCalls += userId
        eventLog?.add("remote.listTracks:$userId")
        listTracksFailure?.let { throw it }
        return tracks.toList()
    }

    override suspend fun searchTracks(userId: String, likePattern: String): List<TrackRow> {
        searchTracksCalls += userId to likePattern
        eventLog?.add("remote.searchTracks:$userId:$likePattern")
        searchTracksFailure?.let { throw it }
        return searchResult ?: tracks.toList()
    }

    override suspend fun insertTrack(row: NewTrackRow) {
        insertTrackCalls += row
        eventLog?.add("remote.insertTrack:${row.id}")
        insertTrackFailure?.let { throw it }
        tracks += TrackRow(
            id = row.id,
            userId = row.userId,
            title = row.title,
            artist = row.artist,
            album = row.album,
            durationMs = row.durationMs,
            audioPath = row.audioPath,
            coverPath = row.coverPath,
        )
    }

    override suspend fun deleteTrack(userId: String, trackId: String) {
        deleteTrackCalls += userId to trackId
        eventLog?.add("remote.deleteTrack:$userId:$trackId")
        deleteTrackFailure?.let { throw it }
        tracks.removeAll { it.userId == userId && it.id == trackId }
    }

    override suspend fun listLikedSongIds(userId: String): List<String> {
        listLikedSongIdsCalls += userId
        eventLog?.add("remote.listLikedSongIds:$userId")
        listLikedSongIdsFailure?.let { throw it }
        return likedSongIds.toList()
    }

    override suspend fun insertLikedSong(userId: String, trackId: String) {
        insertLikedSongCalls += userId to trackId
        eventLog?.add("remote.insertLikedSong:$userId:$trackId")
        insertLikedSongFailure?.let { throw it }
        if (trackId !in likedSongIds) likedSongIds.add(0, trackId)
    }

    override suspend fun deleteLikedSong(userId: String, trackId: String) {
        deleteLikedSongCalls += userId to trackId
        eventLog?.add("remote.deleteLikedSong:$userId:$trackId")
        deleteLikedSongFailure?.let { throw it }
        likedSongIds.remove(trackId)
    }
}
