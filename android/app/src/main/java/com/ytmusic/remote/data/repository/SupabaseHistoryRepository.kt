package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.HistoryEntry
import com.ytmusic.remote.data.supabase.HistoryRemoteDataSource
import com.ytmusic.remote.data.supabase.dto.NewPlayHistoryRow
import com.ytmusic.remote.data.supabase.safeSupabaseCall
import com.ytmusic.remote.domain.auth.SessionManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase-backed [HistoryRepository].
 *
 * Every play is inserted as its own row (no deduplication); recent history
 * preserves the remote order and skips rows whose track no longer exists.
 */
@Singleton
class SupabaseHistoryRepository @Inject constructor(
    private val remote: HistoryRemoteDataSource,
    private val trackRepository: TrackRepository,
    private val sessionManager: SessionManager,
) : HistoryRepository {

    override suspend fun recordPlay(trackId: String): Result<Unit> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            remote.insertPlayHistory(
                NewPlayHistoryRow(
                    userId = userId,
                    trackId = trackId,
                ),
            )
        }
    }

    override suspend fun getRecent(limit: Int): Result<List<HistoryEntry>> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        val effectiveLimit = limit.coerceIn(1, 100)
        return safeSupabaseCall {
            val rows = remote.listPlayHistory(userId, effectiveLimit)
            val tracksById = trackRepository.getTracks().getOrThrow().associateBy { it.videoId }
            rows.mapNotNull { row ->
                tracksById[row.trackId]?.let { track ->
                    HistoryEntry(track = track, playedAt = row.playedAt)
                }
            }
        }
    }

    private fun <T> notSignedIn(): Result<T> =
        Result.failure(IllegalStateException("Not signed in"))
}
