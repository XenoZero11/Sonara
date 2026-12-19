package com.ytmusic.remote.data.model

/**
 * A single playback-history row: a [Track] plus the instant it was played.
 * `playedAt` is an ISO-8601 string so it survives JSON round-trips to the
 * Supabase `playback_history` table without custom serialization.
 */
data class HistoryEntry(
    val track: Track,
    val playedAt: String,
)
