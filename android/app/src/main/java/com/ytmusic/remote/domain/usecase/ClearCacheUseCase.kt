package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.db.dao.PlaylistDao
import com.ytmusic.remote.data.db.dao.SearchHistoryDao
import com.ytmusic.remote.data.db.dao.TrackDao
import javax.inject.Inject

/**
 * Settings > Clear cache: wipes the offline cache (tracks, playlists, search
 * history) without touching the pairing session or the server.
 *
 * The cache is rebuilt on the next successful sync, so this is safe to run at
 * any time; the repositories' flows simply emit empty lists until then.
 */
class ClearCacheUseCase @Inject constructor(
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val searchHistoryDao: SearchHistoryDao,
) {
    suspend operator fun invoke() {
        trackDao.clear()
        playlistDao.clear()
        searchHistoryDao.clear()
    }
}
