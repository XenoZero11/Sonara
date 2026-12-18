package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.HistoryEntry
import com.ytmusic.remote.data.repository.HistoryRepository

/**
 * In-memory [HistoryRepository] double: records every `recordPlay` call,
 * serves recent history from [entries], and supports failure injection.
 */
class FakeHistoryRepository(
    initialEntries: List<HistoryEntry> = emptyList(),
) : HistoryRepository {

    val entries: MutableList<HistoryEntry> = initialEntries.toMutableList()
    val recordPlayCalls: MutableList<String> = mutableListOf()
    val getRecentCalls: MutableList<Int> = mutableListOf()

    var recordPlayFailure: Throwable? = null
    var getRecentFailure: Throwable? = null

    override suspend fun recordPlay(trackId: String): Result<Unit> {
        recordPlayCalls += trackId
        recordPlayFailure?.let { return Result.failure(it) }
        return Result.success(Unit)
    }

    override suspend fun getRecent(limit: Int): Result<List<HistoryEntry>> {
        getRecentCalls += limit
        getRecentFailure?.let { return Result.failure(it) }
        return Result.success(entries.take(limit))
    }
}
