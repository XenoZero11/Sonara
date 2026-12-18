package com.ytmusic.remote.data.model

/**
 * A track as the rest of the app thinks of it.
 *
 * Deliberately flat: the cache, the search rows and the now-playing bar only
 * ever need one artist name and one album name, and the contract sends exactly
 * that (`artists: [{name}]`, `album: {name}`). Rich artist/album entities would
 * be dead weight until something actually browses by artist.
 *
 * [setVideoId] identifies the row *within a playlist*, so it is only set for
 * tracks that came from a playlist and is what the reorder/remove calls need.
 *
 * [audioPath] and [coverPath] point at files in the app's private storage
 * (Supabase Storage object paths for user-uploaded tracks). They default to
 * `null` so every legacy call site that builds a [Track] keeps compiling.
 */
data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val thumbnailUrl: String? = null,
    val isLiked: Boolean = false,
    val setVideoId: String? = null,
    val audioPath: String? = null,
    val coverPath: String? = null,
) {
    /** `3:32` — what the list rows show. */
    val durationLabel: String
        get() {
            val totalSeconds = durationMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return "%d:%02d".format(minutes, seconds)
        }
}
