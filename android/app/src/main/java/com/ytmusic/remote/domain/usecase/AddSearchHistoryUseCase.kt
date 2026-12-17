package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.repository.SearchRepository
import javax.inject.Inject

/** Records a completed search so it shows up as a suggestion next time. */
class AddSearchHistoryUseCase @Inject constructor(
    private val repository: SearchRepository,
) {

    suspend operator fun invoke(query: String) {
        repository.addToHistory(query)
    }
}
