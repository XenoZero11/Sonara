package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.HistoryEntry

/**
 * Playback-history operations backed by Supabase Auth and Postgres.
 *
 * All operations require a signed-in user; without one they fail with
 * `IllegalStateException("Not signed in")` and touch neither remote nor
 * track repository.
 */
interface HistoryRepository {
    suspend fun recordPlay(trackId: String): Result<Unit>
    suspend fun getRecent(limit: Int = 100): Result<List<HistoryEntry>>
}
