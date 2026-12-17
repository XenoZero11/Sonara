package com.ytmusic.remote.playback

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audio focus policy, on the JVM.
 *
 * The Android `AudioManager` call is behind [AudioFocusHandle] so the decisions
 * that matter can be tested without a device: what happens on each focus change,
 * and that focus is only ever released through the handle.
 */
class AudioFocusManagerTest {

    private class FakeAudioFocusHandle : AudioFocusHandle {
        var grant = true
        var abandonCount = 0
        var lastEvents: ((AudioFocusEvent) -> Unit)? = null

        override fun requestFocus(onEvent: (AudioFocusEvent) -> Unit): Boolean {
            lastEvents = onEvent
            return grant
        }

        override fun abandonFocus() {
            abandonCount++
        }

        fun emit(event: AudioFocusEvent) {
            lastEvents?.invoke(event)
        }
    }

    private val handle = FakeAudioFocusHandle()
    private val manager = AudioFocusManager(handle)

    @Test
    fun `requestFocus asks the handle for gain and reports the grant`() {
        val granted = manager.requestFocus()

        assertTrue(granted)
        assertTrue(manager.hasFocus)
        assertEquals(0, handle.abandonCount)
    }

    @Test
    fun `a refused request leaves the manager out of focus`() {
        handle.grant = false

        val granted = manager.requestFocus()

        assertFalse(granted)
        assertFalse(manager.hasFocus)
    }

    @Test
    fun `permanent loss emits a pause request`() = runTest {
        manager.requestFocus()
        val paused = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.pauseRequests.collect { paused += it }
        }

        handle.emit(AudioFocusEvent.LOSS)

        assertEquals(1, paused.size)
        job.cancel()
    }

    @Test
    fun `transient loss emits a pause request`() = runTest {
        manager.requestFocus()
        val paused = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.pauseRequests.collect { paused += it }
        }

        handle.emit(AudioFocusEvent.LOSS_TRANSIENT)

        assertEquals(1, paused.size)
        job.cancel()
    }

    @Test
    fun `can duck raises the ducked flag and gain restores full volume`() = runTest {
        manager.requestFocus()

        handle.emit(AudioFocusEvent.CAN_DUCK)

        assertTrue(manager.isDucked.value)
        assertTrue(manager.isDucked.first())

        handle.emit(AudioFocusEvent.GAIN)

        assertFalse(manager.isDucked.value)
        assertTrue(manager.hasFocus)
    }

    @Test
    fun `gain clears ducking left over from a transient loss`() = runTest {
        manager.requestFocus()
        val paused = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.pauseRequests.collect { paused += it }
        }
        handle.emit(AudioFocusEvent.CAN_DUCK)
        handle.emit(AudioFocusEvent.LOSS_TRANSIENT)

        assertFalse(manager.isDucked.value)
        handle.emit(AudioFocusEvent.GAIN)

        assertFalse(manager.isDucked.value)
        assertEquals(1, paused.size)
        job.cancel()
    }

    @Test
    fun `abandon releases focus and clears ducking`() = runTest {
        manager.requestFocus()
        handle.emit(AudioFocusEvent.CAN_DUCK)

        manager.abandonFocus()

        assertEquals(1, handle.abandonCount)
        assertFalse(manager.hasFocus)
        assertFalse(manager.isDucked.value)
    }
}
