package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.model.UploadTrackInput
import com.ytmusic.remote.data.supabase.SupabaseBuckets
import com.ytmusic.remote.data.supabase.StorageGateway
import com.ytmusic.remote.data.supabase.TrackRemoteDataSource
import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.escapeLikePattern
import com.ytmusic.remote.data.supabase.safeSupabaseCall
import com.ytmusic.remote.data.supabase.toDomain
import com.ytmusic.remote.domain.auth.SessionManager
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase-backed [TrackRepository].
 *
 * Uploads and deletes must never leave orphaned Storage objects or track rows:
 * - a failed cover upload deletes the already-uploaded audio;
 * - a failed row insert deletes the cover (if any) then the audio;
 * - a track delete removes Storage objects before deleting the row.
 */
@Singleton
class SupabaseTrackRepository @Inject constructor(
    private val remote: TrackRemoteDataSource,
    private val storage: StorageGateway,
    private val sessionManager: SessionManager,
    private val idGenerator: IdGenerator,
) : TrackRepository {

    override suspend fun getTracks(): Result<List<Track>> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val rows = remote.listTracks(userId)
            val likedIds = remote.listLikedSongIds(userId).toSet()
            rows.map { row ->
                row.toDomain(
                    isLiked = row.id in likedIds,
                    coverUrl = signedCoverUrl(row.coverPath),
                )
            }
        }
    }

    override suspend fun searchTracks(query: String): Result<List<Track>> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())
        return safeSupabaseCall {
            val likePattern = "%${escapeLikePattern(trimmed)}%"
            val rows = remote.searchTracks(userId, likePattern)
            val likedIds = remote.listLikedSongIds(userId).toSet()
            rows.map { row ->
                row.toDomain(
                    isLiked = row.id in likedIds,
                    coverUrl = signedCoverUrl(row.coverPath),
                )
            }
        }
    }

    override suspend fun uploadTrack(input: UploadTrackInput): Result<Track> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        val title = input.title.trim()
        if (title.isBlank()) {
            return Result.failure(IllegalArgumentException("Title is required"))
        }
        if (input.audioBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Audio file is empty"))
        }
        if (input.audioBytes.size.toLong() > MAX_AUDIO_BYTES) {
            return Result.failure(IllegalArgumentException("Audio file exceeds the 50 MB limit"))
        }

        return safeSupabaseCall {
            val trackId = idGenerator.newId()
            val audioPath = "$userId/$trackId.mp3"
            val cover = input.coverBytes?.let { coverBytes ->
                val format = coverFormat(input.coverExtension)
                CoverUpload(
                    path = "$userId/$trackId.${format.extension}",
                    bytes = coverBytes,
                    contentType = format.contentType,
                )
            }

            try {
                storage.upload(
                    SupabaseBuckets.AUDIO,
                    audioPath,
                    input.audioBytes,
                    AUDIO_CONTENT_TYPE,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Audio upload failed, so nothing was stored and no row is inserted.
                throw e
            }

            if (cover != null) {
                try {
                    storage.upload(
                        SupabaseBuckets.COVERS,
                        cover.path,
                        cover.bytes,
                        cover.contentType,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Compensate: remove the audio that was already uploaded.
                    deleteQuietly(SupabaseBuckets.AUDIO, audioPath)
                    throw e
                }
            }

            val row = NewTrackRow(
                id = trackId,
                userId = userId,
                title = title,
                artist = input.artist,
                album = input.album,
                durationMs = input.durationMs
                    .coerceAtLeast(0L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt(),
                audioPath = audioPath,
                coverPath = cover?.path,
            )

            try {
                remote.insertTrack(row)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Compensate: remove cover (if any) first, then audio.
                cover?.let { deleteQuietly(SupabaseBuckets.COVERS, it.path) }
                deleteQuietly(SupabaseBuckets.AUDIO, audioPath)
                throw e
            }

            row.toDomain()
        }
    }

    override suspend fun deleteTrack(track: Track): Result<Unit> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val audioPath = track.audioPath
            if (!audioPath.isNullOrBlank()) {
                storage.delete(SupabaseBuckets.AUDIO, audioPath)
            }
            val coverPath = track.coverPath
            if (!coverPath.isNullOrBlank()) {
                storage.delete(SupabaseBuckets.COVERS, coverPath)
            }
            // Only delete the row after Storage succeeded. If this fails, the
            // objects are already gone; the UI refetches and the failure is shown.
            remote.deleteTrack(userId, track.videoId)
            Unit
        }
    }

    override suspend fun getSignedAudioUrl(track: Track): Result<String> {
        sessionManager.currentUserId() ?: return notSignedIn()
        val audioPath = track.audioPath
        if (audioPath.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Track has no audio"))
        }
        return safeSupabaseCall {
            storage.signedUrl(SupabaseBuckets.AUDIO, audioPath, SIGNED_URL_TTL_SECONDS)
        }
    }

    override suspend fun getLikedTracks(): Result<List<Track>> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val likedIds = remote.listLikedSongIds(userId)
            val rowsById = remote.listTracks(userId).associateBy { it.id }
            likedIds.mapNotNull { trackId ->
                rowsById[trackId]?.let { row ->
                    row.toDomain(
                        isLiked = true,
                        coverUrl = signedCoverUrl(row.coverPath),
                    )
                }
            }
        }
    }

    override suspend fun setLiked(trackId: String, liked: Boolean): Result<Unit> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            if (liked) {
                remote.insertLikedSong(userId, trackId)
            } else {
                remote.deleteLikedSong(userId, trackId)
            }
        }
    }

    private suspend fun signedCoverUrl(coverPath: String?): String? {
        if (coverPath.isNullOrBlank()) return null
        return try {
            storage.signedUrl(SupabaseBuckets.COVERS, coverPath, SIGNED_URL_TTL_SECONDS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A missing/broken cover must not fail the whole track list.
            null
        }
    }

    private suspend fun deleteQuietly(bucket: String, path: String) {
        try {
            storage.delete(bucket, path)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort compensating cleanup; the original failure is rethrown.
        }
    }

    private fun <T> notSignedIn(): Result<T> =
        Result.failure(IllegalStateException("Not signed in"))

    private data class CoverUpload(
        val path: String,
        val bytes: ByteArray,
        val contentType: String,
    )

    private data class CoverFormat(
        val extension: String,
        val contentType: String,
    )

    private fun coverFormat(coverExtension: String?): CoverFormat {
        val normalized = coverExtension
            ?.trim()
            ?.trimStart('.')
            ?.lowercase()
            .orEmpty()
        return when (normalized) {
            "jpg", "jpeg" -> JPG_COVER_FORMAT
            "png" -> PNG_COVER_FORMAT
            "webp" -> WEBP_COVER_FORMAT
            else -> JPG_COVER_FORMAT
        }
    }

    private companion object {
        const val SIGNED_URL_TTL_SECONDS = 3600L
        const val AUDIO_CONTENT_TYPE = "audio/mpeg"
        const val MAX_AUDIO_BYTES = 50L * 1024L * 1024L
        val JPG_COVER_FORMAT = CoverFormat("jpg", "image/jpeg")
        val PNG_COVER_FORMAT = CoverFormat("png", "image/png")
        val WEBP_COVER_FORMAT = CoverFormat("webp", "image/webp")
    }
}
