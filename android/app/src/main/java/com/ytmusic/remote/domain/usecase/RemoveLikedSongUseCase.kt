package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.LibraryRepository
import javax.inject.Inject

/**
 * Swipe-to-remove on the liked-songs list.
 *
 * The contract has no "unlike" endpoint and the control protocol's only
 * negative-feedback command is `DISLIKE`, so that is what removes a like on the
 * desktop. The cache is only updated after the desktop accepted the command:
 * an offline swipe keeps the row and surfaces an error instead of pretending
 * the song was removed. On success the cached row is marked unliked so the
 * offline library does not resurrect it.
 */
class RemoveLikedSongUseCase @Inject constructor(
    private val repository: LibraryRepository,
    private val sendCommand: SendPlaybackCommandUseCase,
) {

    suspend operator fun invoke(track: Track): Result<Unit> {
        val sent = sendCommand(PlaybackCommand.Dislike(track.videoId))
        if (sent.isFailure) return sent
        repository.markUnliked(track.videoId)
        return Result.success(Unit)
    }
}
