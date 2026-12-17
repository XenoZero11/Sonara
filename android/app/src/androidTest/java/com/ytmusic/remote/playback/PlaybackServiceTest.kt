package com.ytmusic.remote.playback

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented smoke test for the playback foreground service.
 *
 * Written for Task 8's plan step, but it needs an Android device/emulator to
 * run; the JVM suite (`android/tests/playback.test.sh`) is the gate that runs
 * without one.
 */
@RunWith(AndroidJUnit4::class)
class PlaybackServiceTest {

    @Test
    fun serviceStartsForegroundAndShowsNotification() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(context, PlaybackService::class.java).setAction(PlaybackService.ACTION_PLAY)
        context.startForegroundService(intent)

        val nm = context.getSystemService(NotificationManager::class.java)
        val deadline = System.currentTimeMillis() + 5_000L
        var posted = false
        while (System.currentTimeMillis() < deadline) {
            if (nm.activeNotifications.any { it.id == PlaybackService.NOTIFICATION_ID }) {
                posted = true
                break
            }
            Thread.sleep(100)
        }
        assertTrue("PlaybackService must post its foreground notification", posted)
    }
}
