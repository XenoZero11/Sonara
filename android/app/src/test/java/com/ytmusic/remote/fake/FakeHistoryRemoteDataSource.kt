package com.ytmusic.remote.fake

import com.ytmusic.remote.data.supabase.HistoryRemoteDataSource
import com.ytmusic.remote.data.supabase.dto.NewPlayHistoryRow
import com.ytmusic.remote.data.supabase.dto.PlayHistoryRow

/**
 * In-memory [HistoryRemoteDataSource] double with per-operation failure
 * injection and recorded calls. Never touches the network.
 */
class FakeHistoryRemoteDataSource(
    private val eventLog: MutableList<String>? = null,
) : HistoryRemoteDataSource {

    val history: MutableList<PlayHistoryRow> = mutableListOf()

    var insertPlayHistoryFailure: Throwable? = null
    var listPlayHistoryFailure: Throwable? = null

    val insertPlayHistoryCalls: MutableList<NewPlayHistoryRow> = mutableListOf()
    val listPlayHistoryCalls: MutableList<Pair<String, Int>> = mutableListOf()

    override suspend fun insertPlayHistory(row: NewPlayHistoryRow) {
        insertPlayHistoryCalls += row
        eventLog?.add("remote.insertPlayHistory:${row.userId}:${row.trackId}")
        insertPlayHistoryFailure?.let { throw it }
        history += PlayHistoryRow(
            id = (history.maxOfOrNull { it.id } ?: 0L) + 1L,
            userId = row.userId,
            trackId = row.trackId,
            playedAt = "2026-01-01T00:00:00Z",
        )
    }

    override suspend fun listPlayHistory(userId: String, limit: Int): List<PlayHistoryRow> {
        listPlayHistoryCalls += userId to limit
        eventLog?.add("remote.listPlayHistory:$userId:$limit")
        listPlayHistoryFailure?.let { throw it }
        return history.filter { it.userId == userId }.take(limit)
    }
}
