package com.ytmusic.remote.data.api.dto

import com.squareup.moshi.JsonClass

/**
 * One shape for every track payload in the contract.
 *
 * The spec sends tracks in four flavours (search result, liked song, playlist
 * track, watch-playlist item) that differ only by which optional fields are
 * present, so a single DTO with optional extras keeps one mapper instead of
 * four near-identical ones. Field names are the spec's, verbatim.
 *
 * Everything but [videoId]/[title] is nullable because Moshi's generated
 * adapters ignore Kotlin default values: a non-null field that a partial
 * payload omits would throw instead of degrading.
 */
@JsonClass(generateAdapter = true)
data class TrackDto(
    val videoId: String,
    val title: String,
    val type: String? = null,
    val artists: List<ArtistDto>? = null,
    val album: AlbumDto? = null,
    val duration: String? = null,
    val durationSeconds: Int? = null,
    val thumbnails: List<ThumbnailDto>? = null,
    val isExplicit: Boolean? = null,
    val likeStatus: String? = null,
    val feedbackTokens: FeedbackTokensDto? = null,
    val setVideoId: String? = null,
    /**
     * Milliseconds, as the extension's STATE snapshot and the spec's STATE
     * example send it. The server's normalized search/playlist rows omit it
     * (they send `duration` / `durationSeconds`), so all three are read.
     */
    val durationMs: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ArtistDto(
    val name: String,
    val id: String? = null,
)

@JsonClass(generateAdapter = true)
data class AlbumDto(
    val name: String,
    val id: String? = null,
)

@JsonClass(generateAdapter = true)
data class ThumbnailDto(
    val url: String,
    val width: Int? = null,
    val height: Int? = null,
)

/**
 * Both the `{add, remove}` (library) and `{play, add}` (watch playlist) shapes.
 * Every key is optional because no response carries all of them.
 */
@JsonClass(generateAdapter = true)
data class FeedbackTokensDto(
    val add: String? = null,
    val remove: String? = null,
    val play: String? = null,
)
