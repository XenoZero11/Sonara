package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.SearchRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Search, as the screen sees it.
 *
 * The signature changed from the plan's `Flow<List<Track>>` to
 * `Flow<Result<List<Track>>>` for the same reason every other read did (Task 5
 * ruling): the repository distinguishes "no results" from "the desktop app is
 * closed", and a use case that unwrapped the `Result` would throw that away one
 * layer too early for the UI to recover it.
 *
 * [filter] is the contract's `filter` query parameter, defaulted to `songs` so
 * the plain `useCase("query")` call in the plan still compiles; the search
 * screen passes the chip the user picked.
 */
class SearchTracksUseCase @Inject constructor(
    private val repository: SearchRepository,
) {

    operator fun invoke(
        query: String,
        filter: String = "songs",
        page: Int = 1,
    ): Flow<Result<List<Track>>> = flow { emit(repository.search(query, filter, page = page)) }
}
