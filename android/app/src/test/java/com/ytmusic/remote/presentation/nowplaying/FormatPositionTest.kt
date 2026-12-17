package com.ytmusic.remote.presentation.nowplaying

import com.ytmusic.remote.presentation.nowplaying.components.formatPosition
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatPositionTest {

    @Test
    fun `formats minutes and zero-padded seconds`() {
        assertEquals("0:00", formatPosition(0L))
        assertEquals("0:05", formatPosition(5_000L))
        assertEquals("0:59", formatPosition(59_999L))
        assertEquals("1:00", formatPosition(60_000L))
        assertEquals("3:32", formatPosition(212_000L))
        assertEquals("61:01", formatPosition(3_661_000L))
    }

    @Test
    fun `negative positions clamp to zero`() {
        assertEquals("0:00", formatPosition(-4_000L))
    }
}
