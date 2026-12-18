package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.model.UploadTrackInput
import com.ytmusic.remote.data.repository.TrackRepository
import kotlinx.coroutines.CompletableDeferred

/**
 * In-memory [TrackRepository] double with failure injection and recorded calls.
 * Never touches the network or storage.
 */
class FakeTrackRepository(
    initialTracks: List<Track> = emptyList(),
) : TrackRepository {

    val tracks: MutableList<Track> = initialTracks.toMutableList()
    val likedTrackIds: MutableList<String> = mutableListOf()

    var searchResults: List<Track>? = null
    var signedAudioUrl: String = "https://storage.test/audio/fake.mp3"

    /**
     * Per-track signed URL results; when a track has an entry here it wins
     * over [getSignedAudioUrlFailure] and [signedAudioUrl].
     */
    val signedUrlResults: MutableMap<String, Result<String>> = mutableMapOf()

    /**
     * Per-track suspension gates: when a track has an entry here,
     * [getSignedAudioUrl] suspends on it and returns its awaited result.
     */
    val signedUrlGates: MutableMap<String, CompletableDeferred<Result<String>>> = mutableMapOf()

    var getTracksFailure: Throwable? = null
    var searchTracksFailure: Throwable? = null
    var uploadTrackFailure: Throwable? = null
    var deleteTrackFailure: Throwable? = null
    var getSignedAudioUrlFailure: Throwable? = null
    var getLikedTracksFailure: Throwable? = null
    var setLikedFailure: Throwable? = null

    /** When set, [uploadTrack] suspends on this gate before returning a result. */
    var uploadTrackGate: CompletableDeferred<Unit>? = null

    /** When set, [searchTracks] suspends on this gate before returning a result. */
    var searchTracksGate: CompletableDeferred<Unit>? = null

    var getTracksCallCount: Int = 0
        private set
    val searchTracksCalls: MutableList<String> = mutableListOf()
    val uploadTrackCalls: MutableList<UploadTrackInput> = mutableListOf()
    val deleteTrackCalls: MutableList<Track> = mutableListOf()
    val getSignedAudioUrlCalls: MutableList<Track> = mutableListOf()
    var getLikedTracksCallCount: Int = 0
        private set
    val setLikedCalls: MutableList<Pair<String, Boolean>> = mutableListOf()

    override suspend fun getTracks(): Result<List<Track>> {
        getTracksCallCount++
        getTracksFailure?.let { return Result.failure(it) }
        return Result.success(tracks.toList())
    }

    override suspend fun searchTracks(query: String): Result<List<Track>> {
        searchTracksCalls += query
        searchTracksGate?.await()
        searchTracksFailure?.let { return Result.failure(it) }
        val explicit = searchResults
        if (explicit != null) return Result.success(explicit)
        val needle = query.trim()
        return Result.success(
            tracks.filter {
                it.title.contains(needle, ignoreCase = true) ||
                    it.artist.contains(needle, ignoreCase = true)
            },
        )
    }

    override suspend fun uploadTrack(input: UploadTrackInput): Result<Track> {
        uploadTrackCalls += input
        uploadTrackGate?.await()
        uploadTrackFailure?.let { return Result.failure(it) }
        val id = "fake-track-${tracks.size + 1}"
        val track = Track(
            videoId = id,
            title = input.title.trim(),
            artist = input.artist.orEmpty(),
            album = input.album,
            durationMs = input.durationMs.coerceAtLeast(0L),
            audioPath = "fake/$id.mp3",
            coverPath = null,
        )
        tracks += track
        return Result.success(track)
    }

    override suspend fun deleteTrack(track: Track): Result<Unit> {
        deleteTrackCalls += track
        deleteTrackFailure?.let { return Result.failure(it) }
        tracks.removeAll { it.videoId == track.videoId }
        likedTrackIds.remove(track.videoId)
        return Result.success(Unit)
    }

    override suspend fun getSignedAudioUrl(track: Track): Result<String> {
        getSignedAudioUrlCalls += track
        signedUrlGates[track.videoId]?.let { return it.await() }
        signedUrlResults[track.videoId]?.let { return it }
        getSignedAudioUrlFailure?.let { return Result.failure(it) }
        return Result.success(signedAudioUrl)
    }

    override suspend fun getLikedTracks(): Result<List<Track>> {
        getLikedTracksCallCount++
        getLikedTracksFailure?.let { return Result.failure(it) }
        val liked = tracks
            .filter { it.videoId in likedTrackIds || it.isLiked }
            .map { it.copy(isLiked = true) }
        return Result.success(liked)
    }

    override suspend fun setLiked(trackId: String, liked: Boolean): Result<Unit> {
        setLikedCalls += trackId to liked
        setLikedFailure?.let { return Result.failure(it) }
        if (liked) {
            if (trackId !in likedTrackIds) likedTrackIds.add(0, trackId)
        } else {
            likedTrackIds.remove(trackId)
        }
        return Result.success(Unit)
    }
}
