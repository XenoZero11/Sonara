package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.model.UploadTrackInput
import com.ytmusic.remote.data.supabase.SupabaseBuckets
import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.dto.TrackRow
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.fake.FakeSessionManager
import com.ytmusic.remote.fake.FakeStorageGateway
import com.ytmusic.remote.fake.FakeTrackRemoteDataSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseTrackRepositoryTest {

    private val events = mutableListOf<String>()
    private val session = FakeSessionManager(AuthState.SignedIn("u1", "u1@example.com"))
    private val remote = FakeTrackRemoteDataSource(events)
    private val storage = FakeStorageGateway(events)
    private var nextId = "track-1"
    private var idCalls = 0
    private val idGenerator = IdGenerator {
        idCalls++
        nextId
    }
    private val repository: TrackRepository = SupabaseTrackRepository(remote, storage, session, idGenerator)

    // --- signed out ---

    @Test
    fun `signed out calls fail without touching remote or storage`() = runTest {
        val remote = FakeTrackRemoteDataSource()
        val storage = FakeStorageGateway()
        var idCalls = 0
        val repository = SupabaseTrackRepository(
            remote = remote,
            storage = storage,
            sessionManager = FakeSessionManager(AuthState.SignedOut),
            idGenerator = IdGenerator {
                idCalls++
                "id"
            },
        )

        val results = listOf(
            repository.getTracks(),
            repository.searchTracks("song"),
            repository.searchTracks("   "),
            repository.uploadTrack(validInput()),
            repository.deleteTrack(track()),
            repository.getSignedAudioUrl(track()),
            repository.getLikedTracks(),
            repository.setLiked("t1", true),
        )

        results.forEach { result ->
            assertTrue(result.isFailure)
            val error = result.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals("Not signed in", error?.message)
        }
        assertTrue(remote.listTracksCalls.isEmpty())
        assertTrue(remote.searchTracksCalls.isEmpty())
        assertTrue(remote.insertTrackCalls.isEmpty())
        assertTrue(remote.deleteTrackCalls.isEmpty())
        assertTrue(remote.listLikedSongIdsCalls.isEmpty())
        assertTrue(remote.insertLikedSongCalls.isEmpty())
        assertTrue(remote.deleteLikedSongCalls.isEmpty())
        assertTrue(storage.calls.isEmpty())
        assertEquals(0, idCalls)
    }

    // --- getTracks ---

    @Test
    fun `getTracks maps liked state and signed cover url`() = runTest {
        remote.tracks += row(id = "t1", coverPath = "u1/t1.jpg", durationMs = 180_000)
        remote.tracks += row(id = "t2", artist = null, durationMs = -5, coverPath = null)
        remote.likedSongIds += "t2"

        val tracks = repository.getTracks().getOrThrow()

        assertEquals(2, tracks.size)
        val first = tracks[0]
        assertEquals("t1", first.videoId)
        assertEquals("Artist", first.artist)
        assertEquals(180_000L, first.durationMs)
        assertEquals("https://storage.test/covers/u1/t1.jpg?expires=3600", first.thumbnailUrl)
        assertFalse(first.isLiked)
        assertEquals("u1/t1.mp3", first.audioPath)
        assertEquals("u1/t1.jpg", first.coverPath)
        val second = tracks[1]
        assertEquals("", second.artist)
        assertEquals(0L, second.durationMs)
        assertNull(second.thumbnailUrl)
        assertTrue(second.isLiked)
        assertEquals(listOf("u1"), remote.listTracksCalls)
        assertEquals(listOf("u1"), remote.listLikedSongIdsCalls)
        assertEquals(
            listOf(FakeStorageGateway.Call.SignedUrl("covers", "u1/t1.jpg", 3600L)),
            storage.calls,
        )
    }

    @Test
    fun `cover signing failure becomes null thumbnail without failing list`() = runTest {
        remote.tracks += row(id = "t1", coverPath = "u1/t1.jpg")
        remote.tracks += row(id = "t2", coverPath = null)
        remote.likedSongIds += "t1"
        storage.shouldFailSignedUrl = { bucket, _ -> bucket == SupabaseBuckets.COVERS }

        val tracks = repository.getTracks().getOrThrow()

        assertEquals(listOf("t1", "t2"), tracks.map { it.videoId })
        assertNull(tracks[0].thumbnailUrl)
        assertTrue(tracks[0].isLiked)
        assertNull(tracks[1].thumbnailUrl)
        assertEquals(1, storage.signedUrlCalls.size)
    }

    @Test
    fun `getTracks propagates remote failure`() = runTest {
        remote.listTracksFailure = IllegalStateException("list boom")

        val result = repository.getTracks()

        assertTrue(result.isFailure)
        assertEquals("list boom", result.exceptionOrNull()?.message)
        assertTrue(storage.calls.isEmpty())
    }

    // --- searchTracks ---

    @Test
    fun `searchTracks blank query returns empty without remote calls`() = runTest {
        val result = repository.searchTracks("   \n\t ")

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
        assertTrue(remote.searchTracksCalls.isEmpty())
        assertTrue(remote.listLikedSongIdsCalls.isEmpty())
        assertTrue(storage.calls.isEmpty())
    }

    @Test
    fun `searchTracks trims and escapes the like pattern and maps results`() = runTest {
        remote.tracks += row(id = "t1", coverPath = "u1/t1.jpg")
        remote.likedSongIds += "t1"

        val result = repository.searchTracks("  50%_a\\b  ").getOrThrow()

        assertEquals(1, result.size)
        assertEquals("t1", result[0].videoId)
        assertTrue(result[0].isLiked)
        assertEquals("https://storage.test/covers/u1/t1.jpg?expires=3600", result[0].thumbnailUrl)
        assertEquals(listOf("u1" to "%50\\%\\_a\\\\b%"), remote.searchTracksCalls)
        assertEquals(listOf("u1"), remote.listLikedSongIdsCalls)
    }

    // --- uploadTrack validation ---

    @Test
    fun `upload rejects blank title without uploading`() = runTest {
        val result = repository.uploadTrack(validInput(title = "   "))

        assertTrue(result.isFailure)
        assertTrue(storage.calls.isEmpty())
        assertTrue(remote.insertTrackCalls.isEmpty())
        assertEquals(0, idCalls)
    }

    @Test
    fun `upload rejects empty audio without uploading`() = runTest {
        val result = repository.uploadTrack(validInput(audioBytes = ByteArray(0)))

        assertTrue(result.isFailure)
        assertTrue(storage.calls.isEmpty())
        assertTrue(remote.insertTrackCalls.isEmpty())
        assertEquals(0, idCalls)
    }

    @Test
    fun `upload rejects audio larger than 50 MB without uploading`() = runTest {
        val tooLarge = ByteArray((MAX_AUDIO_BYTES + 1L).toInt())

        val result = repository.uploadTrack(validInput(audioBytes = tooLarge))

        assertTrue(result.isFailure)
        assertTrue(storage.calls.isEmpty())
        assertTrue(remote.insertTrackCalls.isEmpty())
        assertEquals(0, idCalls)
    }

    @Test
    fun `upload accepts audio at exactly 50 MB`() = runTest {
        val audio = ByteArray(MAX_AUDIO_BYTES.toInt())

        val result = repository.uploadTrack(validInput(audioBytes = audio))

        assertTrue(result.isSuccess)
        assertEquals(1, storage.uploadCalls.size)
        assertEquals("audio", storage.uploadCalls.single().bucket)
    }

    // --- uploadTrack success ---

    @Test
    fun `upload stores audio and cover then inserts row and returns track`() = runTest {
        val audio = byteArrayOf(1, 2, 3)
        val cover = byteArrayOf(4, 5)

        val result = repository.uploadTrack(
            validInput(
                title = "  My Song  ",
                artist = "Artist",
                album = "Album",
                durationMs = 123_456L,
                audioBytes = audio,
                coverBytes = cover,
                coverExtension = "JPEG",
            ),
        )

        val track = result.getOrThrow()
        assertEquals("track-1", track.videoId)
        assertEquals("My Song", track.title)
        assertEquals("Artist", track.artist)
        assertEquals("Album", track.album)
        assertEquals(123_456L, track.durationMs)
        assertNull(track.thumbnailUrl)
        assertFalse(track.isLiked)
        assertEquals("u1/track-1.mp3", track.audioPath)
        assertEquals("u1/track-1.jpg", track.coverPath)

        val uploads = storage.uploadCalls
        assertEquals(2, uploads.size)
        assertEquals("audio", uploads[0].bucket)
        assertEquals("u1/track-1.mp3", uploads[0].path)
        assertEquals("audio/mpeg", uploads[0].contentType)
        assertArrayEquals(audio, uploads[0].bytes)
        assertEquals("covers", uploads[1].bucket)
        assertEquals("u1/track-1.jpg", uploads[1].path)
        assertEquals("image/jpeg", uploads[1].contentType)
        assertArrayEquals(cover, uploads[1].bytes)

        assertEquals(
            listOf(
                NewTrackRow(
                    id = "track-1",
                    userId = "u1",
                    title = "My Song",
                    artist = "Artist",
                    album = "Album",
                    durationMs = 123_456,
                    audioPath = "u1/track-1.mp3",
                    coverPath = "u1/track-1.jpg",
                ),
            ),
            remote.insertTrackCalls,
        )
        assertEquals(1, idCalls)
        assertEquals(
            setOf("audio" to "u1/track-1.mp3", "covers" to "u1/track-1.jpg"),
            storage.objects.keys,
        )
    }

    @Test
    fun `upload without cover skips cover upload and normalizes metadata`() = runTest {
        val result = repository.uploadTrack(
            validInput(
                title = "  Song  ",
                artist = null,
                album = null,
                durationMs = -10L,
                audioBytes = byteArrayOf(9),
            ),
        ).getOrThrow()

        assertEquals("Song", result.title)
        assertEquals("", result.artist)
        assertNull(result.album)
        assertEquals(0L, result.durationMs)
        assertNull(result.coverPath)
        assertEquals(1, storage.uploadCalls.size)
        assertEquals("audio", storage.uploadCalls.single().bucket)
        assertEquals("audio/mpeg", storage.uploadCalls.single().contentType)
        val row = remote.insertTrackCalls.single()
        assertEquals("Song", row.title)
        assertNull(row.artist)
        assertNull(row.album)
        assertEquals(0, row.durationMs)
        assertNull(row.coverPath)
        assertEquals("u1/track-1.mp3", row.audioPath)
    }

    @Test
    fun `cover extension is normalized and mapped to a content type`() = runTest {
        val cases: List<Pair<String?, Pair<String, String>>> = listOf(
            null to ("jpg" to "image/jpeg"),
            "jpg" to ("jpg" to "image/jpeg"),
            "jpeg" to ("jpg" to "image/jpeg"),
            ".JPEG" to ("jpg" to "image/jpeg"),
            "png" to ("png" to "image/png"),
            ".PNG" to ("png" to "image/png"),
            "webp" to ("webp" to "image/webp"),
            " WEBP " to ("webp" to "image/webp"),
            "gif" to ("jpg" to "image/jpeg"),
        )

        cases.forEachIndexed { index, (inputExtension, expected) ->
            val id = "id-$index"
            nextId = id
            val result = repository.uploadTrack(
                validInput(coverBytes = byteArrayOf(1), coverExtension = inputExtension),
            ).getOrThrow()

            val (expectedExtension, expectedContentType) = expected
            assertEquals("u1/$id.$expectedExtension", result.coverPath)
            val coverUpload = storage.uploadCalls.last { it.bucket == SupabaseBuckets.COVERS }
            assertEquals("u1/$id.$expectedExtension", coverUpload.path)
            assertEquals(expectedContentType, coverUpload.contentType)
        }
    }

    // --- uploadTrack failures + compensating cleanup ---

    @Test
    fun `audio upload failure returns failure without cover upload or insert`() = runTest {
        storage.shouldFailUpload = { bucket, _ -> bucket == SupabaseBuckets.AUDIO }

        val result = repository.uploadTrack(
            validInput(coverBytes = byteArrayOf(1), coverExtension = "png"),
        )

        assertTrue(result.isFailure)
        assertEquals("Upload failed", result.exceptionOrNull()?.message)
        assertEquals(1, storage.uploadCalls.size)
        assertEquals("audio", storage.uploadCalls.single().bucket)
        assertTrue(remote.insertTrackCalls.isEmpty())
        assertTrue(storage.deleteCalls.isEmpty())
        assertTrue(storage.objects.isEmpty())
    }

    @Test
    fun `cover upload failure deletes the uploaded audio and returns failure`() = runTest {
        storage.shouldFailUpload = { bucket, _ -> bucket == SupabaseBuckets.COVERS }

        val result = repository.uploadTrack(
            validInput(coverBytes = byteArrayOf(1), coverExtension = "png"),
        )

        assertTrue(result.isFailure)
        assertEquals("Upload failed", result.exceptionOrNull()?.message)
        assertEquals(
            listOf(FakeStorageGateway.Call.Delete("audio", "u1/track-1.mp3")),
            storage.deleteCalls,
        )
        assertEquals(
            listOf(
                "storage.upload:audio:u1/track-1.mp3",
                "storage.upload:covers:u1/track-1.png",
                "storage.delete:audio:u1/track-1.mp3",
            ),
            events,
        )
        assertTrue(remote.insertTrackCalls.isEmpty())
        assertTrue(storage.objects.isEmpty())
    }

    @Test
    fun `insert failure deletes cover then audio and returns failure`() = runTest {
        remote.insertTrackFailure = IllegalStateException("insert boom")

        val result = repository.uploadTrack(
            validInput(coverBytes = byteArrayOf(1), coverExtension = "png"),
        )

        assertTrue(result.isFailure)
        assertEquals("insert boom", result.exceptionOrNull()?.message)
        assertEquals(
            listOf(
                FakeStorageGateway.Call.Delete("covers", "u1/track-1.png"),
                FakeStorageGateway.Call.Delete("audio", "u1/track-1.mp3"),
            ),
            storage.deleteCalls,
        )
        assertEquals(
            listOf(
                "storage.upload:audio:u1/track-1.mp3",
                "storage.upload:covers:u1/track-1.png",
                "remote.insertTrack:track-1",
                "storage.delete:covers:u1/track-1.png",
                "storage.delete:audio:u1/track-1.mp3",
            ),
            events,
        )
        assertTrue(storage.objects.isEmpty())
        assertEquals(1, remote.insertTrackCalls.size)
    }

    @Test
    fun `insert failure without cover deletes only audio`() = runTest {
        remote.insertTrackFailure = IllegalStateException("insert boom")

        val result = repository.uploadTrack(validInput())

        assertTrue(result.isFailure)
        assertEquals(
            listOf(FakeStorageGateway.Call.Delete("audio", "u1/track-1.mp3")),
            storage.deleteCalls,
        )
        assertTrue(storage.objects.isEmpty())
    }

    // --- deleteTrack ---

    @Test
    fun `delete track removes storage objects before deleting the row`() = runTest {
        val result = repository.deleteTrack(
            track(id = "t1", audioPath = "u1/t1.mp3", coverPath = "u1/t1.jpg"),
        )

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(
                FakeStorageGateway.Call.Delete("audio", "u1/t1.mp3"),
                FakeStorageGateway.Call.Delete("covers", "u1/t1.jpg"),
            ),
            storage.deleteCalls,
        )
        assertEquals(listOf("u1" to "t1"), remote.deleteTrackCalls)
        assertEquals(
            listOf(
                "storage.delete:audio:u1/t1.mp3",
                "storage.delete:covers:u1/t1.jpg",
                "remote.deleteTrack:u1:t1",
            ),
            events,
        )
    }

    @Test
    fun `audio delete failure leaves row untouched`() = runTest {
        storage.shouldFailDelete = { bucket, _ -> bucket == SupabaseBuckets.AUDIO }

        val result = repository.deleteTrack(
            track(id = "t1", audioPath = "u1/t1.mp3", coverPath = "u1/t1.jpg"),
        )

        assertTrue(result.isFailure)
        assertEquals("Delete failed", result.exceptionOrNull()?.message)
        assertEquals(
            listOf(FakeStorageGateway.Call.Delete("audio", "u1/t1.mp3")),
            storage.deleteCalls,
        )
        assertTrue(remote.deleteTrackCalls.isEmpty())
    }

    @Test
    fun `cover delete failure leaves row untouched`() = runTest {
        storage.shouldFailDelete = { bucket, _ -> bucket == SupabaseBuckets.COVERS }

        val result = repository.deleteTrack(
            track(id = "t1", audioPath = "u1/t1.mp3", coverPath = "u1/t1.jpg"),
        )

        assertTrue(result.isFailure)
        assertEquals(
            listOf(
                FakeStorageGateway.Call.Delete("audio", "u1/t1.mp3"),
                FakeStorageGateway.Call.Delete("covers", "u1/t1.jpg"),
            ),
            storage.deleteCalls,
        )
        assertTrue(remote.deleteTrackCalls.isEmpty())
    }

    @Test
    fun `delete track without cover does not delete a cover object`() = runTest {
        val result = repository.deleteTrack(
            track(id = "t1", audioPath = "u1/t1.mp3", coverPath = null),
        )

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(FakeStorageGateway.Call.Delete("audio", "u1/t1.mp3")),
            storage.deleteCalls,
        )
        assertEquals(listOf("u1" to "t1"), remote.deleteTrackCalls)
        assertTrue(events.none { it.startsWith("storage.delete:covers") })
    }

    @Test
    fun `remote delete failure after storage cleanup is returned`() = runTest {
        remote.deleteTrackFailure = IllegalStateException("row delete failed")

        val result = repository.deleteTrack(
            track(id = "t1", audioPath = "u1/t1.mp3", coverPath = "u1/t1.jpg"),
        )

        assertTrue(result.isFailure)
        assertEquals("row delete failed", result.exceptionOrNull()?.message)
        assertEquals(2, storage.deleteCalls.size)
        assertEquals(listOf("u1" to "t1"), remote.deleteTrackCalls)
    }

    // --- getSignedAudioUrl ---

    @Test
    fun `signed audio url rejects null or blank path`() = runTest {
        val nullResult = repository.getSignedAudioUrl(track(audioPath = null))
        val blankResult = repository.getSignedAudioUrl(track(audioPath = "   "))

        assertTrue(nullResult.isFailure)
        assertTrue(blankResult.isFailure)
        assertTrue(storage.calls.isEmpty())
        assertTrue(remote.listTracksCalls.isEmpty())
    }

    @Test
    fun `signed audio url uses audio bucket and one hour TTL`() = runTest {
        val result = repository.getSignedAudioUrl(track(audioPath = "u1/t1.mp3"))

        assertEquals("https://storage.test/audio/u1/t1.mp3?expires=3600", result.getOrThrow())
        assertEquals(
            listOf(FakeStorageGateway.Call.SignedUrl("audio", "u1/t1.mp3", 3600L)),
            storage.signedUrlCalls,
        )
    }

    @Test
    fun `signed audio url failure is returned`() = runTest {
        storage.shouldFailSignedUrl = { _, _ -> true }

        val result = repository.getSignedAudioUrl(track(audioPath = "u1/t1.mp3"))

        assertTrue(result.isFailure)
        assertEquals("Signed URL failed", result.exceptionOrNull()?.message)
    }

    // --- getLikedTracks ---

    @Test
    fun `liked tracks keep liked order skip missing tracks and sign covers`() = runTest {
        remote.tracks += row(id = "t1", coverPath = "u1/t1.jpg")
        remote.tracks += row(id = "t2", coverPath = null)
        remote.tracks += row(id = "t3", coverPath = "u1/t3.jpg")
        remote.likedSongIds += listOf("t2", "ghost", "t1")

        val tracks = repository.getLikedTracks().getOrThrow()

        assertEquals(listOf("t2", "t1"), tracks.map { it.videoId })
        assertTrue(tracks.all { it.isLiked })
        assertNull(tracks[0].thumbnailUrl)
        assertEquals("https://storage.test/covers/u1/t1.jpg?expires=3600", tracks[1].thumbnailUrl)
        assertEquals(listOf("u1"), remote.listLikedSongIdsCalls)
        assertEquals(listOf("u1"), remote.listTracksCalls)
        assertTrue(
            events.indexOf("remote.listLikedSongIds:u1") <
                events.indexOf("remote.listTracks:u1"),
        )
        assertEquals(1, storage.signedUrlCalls.size)
        assertEquals("covers", storage.signedUrlCalls.single().bucket)
        assertEquals("u1/t1.jpg", storage.signedUrlCalls.single().path)
        assertEquals(3600L, storage.signedUrlCalls.single().expiresInSeconds)
    }

    @Test
    fun `liked tracks propagates list failure`() = runTest {
        remote.listLikedSongIdsFailure = IllegalStateException("liked boom")

        val result = repository.getLikedTracks()

        assertTrue(result.isFailure)
        assertEquals("liked boom", result.exceptionOrNull()?.message)
        assertTrue(remote.listTracksCalls.isEmpty())
    }

    // --- setLiked ---

    @Test
    fun `setLiked true inserts liked song`() = runTest {
        val result = repository.setLiked("t1", true)

        assertTrue(result.isSuccess)
        assertEquals(listOf("u1" to "t1"), remote.insertLikedSongCalls)
        assertTrue(remote.deleteLikedSongCalls.isEmpty())
    }

    @Test
    fun `setLiked false deletes liked song`() = runTest {
        val result = repository.setLiked("t1", false)

        assertTrue(result.isSuccess)
        assertEquals(listOf("u1" to "t1"), remote.deleteLikedSongCalls)
        assertTrue(remote.insertLikedSongCalls.isEmpty())
    }

    @Test
    fun `setLiked propagates failure`() = runTest {
        remote.insertLikedSongFailure = IllegalStateException("like boom")

        val result = repository.setLiked("t1", true)

        assertTrue(result.isFailure)
        assertEquals("like boom", result.exceptionOrNull()?.message)
    }

    // --- helpers ---

    private fun validInput(
        title: String = "  My Song  ",
        artist: String? = "Artist",
        album: String? = "Album",
        durationMs: Long = 123_000L,
        audioBytes: ByteArray = byteArrayOf(1, 2, 3),
        coverBytes: ByteArray? = null,
        coverExtension: String? = null,
    ) = UploadTrackInput(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        audioBytes = audioBytes,
        coverBytes = coverBytes,
        coverExtension = coverExtension,
    )

    private fun row(
        id: String,
        title: String = "Song $id",
        userId: String = "u1",
        artist: String? = "Artist",
        album: String? = "Album",
        durationMs: Int? = 120_000,
        audioPath: String = "u1/$id.mp3",
        coverPath: String? = null,
    ) = TrackRow(
        id = id,
        userId = userId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        audioPath = audioPath,
        coverPath = coverPath,
    )

    private fun track(
        id: String = "t1",
        audioPath: String? = "u1/t1.mp3",
        coverPath: String? = null,
    ) = Track(
        videoId = id,
        title = "Song",
        artist = "Artist",
        album = "Album",
        durationMs = 120_000L,
        audioPath = audioPath,
        coverPath = coverPath,
    )

    private companion object {
        const val MAX_AUDIO_BYTES = 50L * 1024L * 1024L
    }
}
