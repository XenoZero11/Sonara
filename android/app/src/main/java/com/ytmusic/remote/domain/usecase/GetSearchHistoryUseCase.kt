package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.repository.SearchRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/** Recent queries, newest first, for the suggestions under an empty search field. */
class GetSearchHistoryUseCase @Inject constructor(
    private val repository: SearchRepository,
) {

    operator fun invoke(): Flow<List<String>> = repository.getSearchHistory()
}
