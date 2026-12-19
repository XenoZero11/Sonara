package com.ytmusic.remote.presentation.upload

import com.ytmusic.remote.data.media.PickedAudio
import com.ytmusic.remote.data.media.PickedImage
import com.ytmusic.remote.fake.FakeMediaFileReader
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.util.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UploadViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val audio = PickedAudio(
        fileName = "My Song.mp3",
        durationMs = 185_000L,
        bytes = byteArrayOf(1, 2, 3),
    )
    private val cover = PickedImage(
        bytes = byteArrayOf(4, 5),
        extension = "png",
    )

    private val reader = FakeMediaFileReader(audio = audio, image = cover)
    private val repository = FakeTrackRepository()

    private fun buildVm() = UploadViewModel(reader = reader, trackRepository = repository)

    @Test
    fun `picking valid audio fills title from file name and duration`() = runTest {
        val vm = buildVm()

        vm.onAudioPicked("content://audio/1")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.hasAudio)
        assertEquals("My Song.mp3", state.fileName)
        assertEquals(185_000L, state.durationMs)
        assertEquals("My Song", state.title)
        assertNull(state.error)
        assertEquals(listOf("content://audio/1"), reader.readAudioCalls)
    }

    @Test
    fun `a title already typed by the user is not overwritten`() = runTest {
        val vm = buildVm()
        vm.onTitleChange("Custom Title")

        vm.onAudioPicked("content://audio/1")
        advanceUntilIdle()

        assertEquals("Custom Title", vm.uiState.value.title)
        assertTrue(vm.uiState.value.hasAudio)
    }

    @Test
    fun `picking a cover stores the cover name and cover is optional on submit`() = runTest {
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")
        vm.onCoverPicked("content://image/1")
        advanceUntilIdle()

        val withCover = vm.uiState.value
        assertTrue(withCover.hasCover)
        assertEquals("cover.png", withCover.coverName)
        assertEquals(listOf("content://image/1"), reader.readImageCalls)

        vm.onSubmit()
        advanceUntilIdle()
        val inputWithCover = repository.uploadTrackCalls.single()
        assertArrayEquals(byteArrayOf(4, 5), inputWithCover.coverBytes)
        assertEquals("png", inputWithCover.coverExtension)

        val secondVm = buildVm()
        secondVm.onAudioPicked("content://audio/1")
        secondVm.onSubmit()
        advanceUntilIdle()
        val inputWithoutCover = repository.uploadTrackCalls.last()
        assertNull(inputWithoutCover.coverBytes)
        assertNull(inputWithoutCover.coverExtension)
    }

    @Test
    fun `submit without audio does not call the repository`() = runTest {
        val vm = buildVm()

        vm.onSubmit()
        advanceUntilIdle()

        assertTrue(repository.uploadTrackCalls.isEmpty())
        assertFalse(vm.uiState.value.isUploading)
        assertFalse(vm.uiState.value.isUploaded)
    }

    @Test
    fun `submit with blank title does not call the repository`() = runTest {
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")
        vm.onTitleChange("   ")

        vm.onSubmit()
        advanceUntilIdle()

        assertTrue(repository.uploadTrackCalls.isEmpty())
        assertFalse(vm.uiState.value.isUploading)
        assertFalse(vm.uiState.value.isUploaded)
    }

    @Test
    fun `successful submit passes trimmed input and sets uploaded`() = runTest {
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")
        vm.onCoverPicked("content://image/1")
        vm.onTitleChange("  New Title  ")
        vm.onArtistChange("  The Artist  ")
        vm.onAlbumChange("  The Album  ")

        vm.onSubmit()
        advanceUntilIdle()

        val input = repository.uploadTrackCalls.single()
        assertEquals("New Title", input.title)
        assertEquals("The Artist", input.artist)
        assertEquals("The Album", input.album)
        assertEquals(185_000L, input.durationMs)
        assertArrayEquals(byteArrayOf(1, 2, 3), input.audioBytes)
        assertArrayEquals(byteArrayOf(4, 5), input.coverBytes)
        assertEquals("png", input.coverExtension)

        val state = vm.uiState.value
        assertTrue(state.isUploaded)
        assertFalse(state.isUploading)
        assertNull(state.error)
    }

    @Test
    fun `blank artist and album are sent as null`() = runTest {
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")
        vm.onArtistChange("   ")
        vm.onAlbumChange("")

        vm.onSubmit()
        advanceUntilIdle()

        val input = repository.uploadTrackCalls.single()
        assertNull(input.artist)
        assertNull(input.album)
    }

    @Test
    fun `repository failure shows error and clears uploading`() = runTest {
        repository.uploadTrackFailure = IOException("Network down")
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")

        vm.onSubmit()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Network down", state.error)
        assertFalse(state.isUploading)
        assertFalse(state.isUploaded)
    }

    @Test
    fun `repository failure without message falls back to generic error`() = runTest {
        repository.uploadTrackFailure = RuntimeException()
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals("Upload failed.", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isUploading)
    }

    @Test
    fun `second submit while upload is in flight is ignored`() = runTest {
        val gate = CompletableDeferred<Unit>()
        repository.uploadTrackGate = gate
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")

        vm.onSubmit()
        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(1, repository.uploadTrackCalls.size)
        assertTrue(vm.uiState.value.isUploading)
        assertFalse(vm.uiState.value.isUploaded)

        gate.complete(Unit)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, repository.uploadTrackCalls.size)
        assertFalse(state.isUploading)
        assertTrue(state.isUploaded)
    }

    @Test
    fun `audio read failure shows error and keeps prior state`() = runTest {
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")
        reader.audioFailure = IOException("Unreadable")

        vm.onAudioPicked("content://audio/2")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Could not read that audio file.", state.error)
        assertTrue(state.hasAudio)
        assertEquals("My Song.mp3", state.fileName)
        assertEquals("My Song", state.title)
    }

    @Test
    fun `cover read failure shows error`() = runTest {
        reader.imageFailure = IOException("Unreadable")
        val vm = buildVm()

        vm.onCoverPicked("content://image/1")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Could not read that cover image.", state.error)
        assertFalse(state.hasCover)
        assertNull(state.coverName)
    }

    @Test
    fun `dismissing an error clears only the error`() = runTest {
        reader.audioFailure = IOException("Unreadable")
        val vm = buildVm()
        vm.onAudioPicked("content://audio/1")
        assertEquals("Could not read that audio file.", vm.uiState.value.error)

        vm.onErrorDismissed()

        assertNull(vm.uiState.value.error)
        assertFalse(vm.uiState.value.hasAudio)
    }
}
