package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Liked songs, network-first with the cache as a success-shaped fallback.
 *
 * A `flow { }` rather than `flowOf(...)` on purpose: each collection re-queries
 * the repository, so a pull-to-refresh or a second screen entry picks up new
 * rows instead of replaying the first answer.
 */
class GetLikedSongsUseCase @Inject constructor(
    private val repository: LibraryRepository,
) {

    operator fun invoke(): Flow<Result<List<Track>>> = flow { emit(repository.getLikedSongs()) }
}
