package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.repository.PlaylistRepository
import javax.inject.Inject

/**
 * Creates a playlist on the desktop side and returns its id.
 *
 * The id (not `Unit`) is the point: the editor dialog navigates straight into the
 * new playlist, and the repository has already written the cache row so the
 * library list contains it without a refresh.
 */
class CreatePlaylistUseCase @Inject constructor(
    private val repository: PlaylistRepository,
) {

    suspend operator fun invoke(title: String, desc: String? = null): Result<String> =
        repository.createPlaylist(title = title, description = desc)
}
