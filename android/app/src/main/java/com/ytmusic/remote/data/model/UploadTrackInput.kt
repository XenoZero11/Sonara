package com.ytmusic.remote.data.model

/**
 * Payload for uploading a user-owned track (audio + optional cover) to Supabase
 * Storage and recording it in the user's library.
 *
 * The raw [audioBytes] / [coverBytes] stay `ByteArray` here; the data layer is
 * responsible for writing them to storage and mapping the resulting object
 * paths back into [Track.audioPath] / [Track.coverPath].
 */
data class UploadTrackInput(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val audioBytes: ByteArray,
    val coverBytes: ByteArray? = null,
    val coverExtension: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UploadTrackInput) return false

        if (title != other.title) return false
        if (artist != other.artist) return false
        if (album != other.album) return false
        if (durationMs != other.durationMs) return false
        if (!audioBytes.contentEquals(other.audioBytes)) return false
        if (coverBytes != null) {
            if (other.coverBytes == null || !coverBytes.contentEquals(other.coverBytes)) return false
        } else if (other.coverBytes != null) {
            return false
        }
        if (coverExtension != other.coverExtension) return false

        return true
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + (artist?.hashCode() ?: 0)
        result = 31 * result + (album?.hashCode() ?: 0)
        result = 31 * result + durationMs.toInt()
        result = 31 * result + audioBytes.contentHashCode()
        result = 31 * result + (coverBytes?.contentHashCode() ?: 0)
        result = 31 * result + (coverExtension?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "UploadTrackInput(title=$title, artist=$artist, album=$album, durationMs=$durationMs, coverExtension=$coverExtension)"
}
