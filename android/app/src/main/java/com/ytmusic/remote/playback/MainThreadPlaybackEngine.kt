package com.ytmusic.remote.playback

import android.os.Handler
import android.os.Looper
import com.ytmusic.remote.data.model.StreamSource
import java.util.concurrent.CountDownLatch

/**
 * Thread hop used by [MainThreadPlaybackEngine] to reach the Android main
 * thread. Abstracted so the marshalling logic is testable on the JVM without an
 * Android looper.
 */
interface MainThread {
    fun isMainThread(): Boolean

    /** Runs [block] on the main thread, inline when already there. */
    fun post(block: () -> Unit)

    /** Runs [block] on the main thread and waits for its result. */
    fun <T> call(block: () -> T): T
}

/** Real [MainThread] backed by the process main [Looper]. */
class AndroidMainThread : MainThread {

    private val handler = Handler(Looper.getMainLooper())

    override fun isMainThread(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    override fun post(block: () -> Unit) {
        if (isMainThread()) {
            block()
        } else {
            handler.post(block)
        }
    }

    override fun <T> call(block: () -> T): T {
        if (isMainThread()) return block()
        val latch = CountDownLatch(1)
        var outcome: Result<T>? = null
        val posted = handler.post {
            outcome = runCatching(block)
            latch.countDown()
        }
        check(posted) { "Main looper is not available" }
        try {
            latch.await()
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrupted while waiting for main thread", interrupted)
        }
        return checkNotNull(outcome) { "Main thread call produced no result" }.getOrThrow()
    }
}

/**
 * Ensures every [PlaybackEngine] call reaches the delegate on the main thread.
 *
 * Media3's `ExoPlayer` throws `IllegalStateException: Player is accessed on
 * the wrong thread` when touched from a worker thread, yet [PlayerController]
 * observes flows and ticks position on its application (IO) scope and media
 * session callbacks may also arrive off-main. Mutating calls are posted in
 * order; position/duration getters wait for the short main-thread read.
 */
class MainThreadPlaybackEngine(
    private val delegate: PlaybackEngine,
    private val mainThread: MainThread,
) : PlaybackEngine {

    override fun setListener(listener: (PlaybackState) -> Unit) {
        mainThread.call { delegate.setListener(listener) }
    }

    override fun prepareAndPlay(source: StreamSource) {
        mainThread.post { delegate.prepareAndPlay(source) }
    }

    override fun pause() {
        mainThread.post { delegate.pause() }
    }

    override fun resume() {
        mainThread.post { delegate.resume() }
    }

    override fun seekTo(positionMs: Long) {
        mainThread.post { delegate.seekTo(positionMs) }
    }

    override fun setVolume(volume: Float) {
        mainThread.post { delegate.setVolume(volume) }
    }

    override fun release() {
        mainThread.post { delegate.release() }
    }

    override fun currentPositionMs(): Long = mainThread.call { delegate.currentPositionMs() }

    override fun durationMs(): Long = mainThread.call { delegate.durationMs() }

    override fun stop() {
        mainThread.post { delegate.stop() }
    }
}
