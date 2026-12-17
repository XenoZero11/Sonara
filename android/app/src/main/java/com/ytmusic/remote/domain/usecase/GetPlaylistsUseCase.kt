package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Playlists for the library tab; the cache answers when the desktop is closed. */
class GetPlaylistsUseCase @Inject constructor(
    private val repository: LibraryRepository,
) {

    operator fun invoke(): Flow<Result<List<Playlist>>> = flow { emit(repository.getPlaylists()) }
}
