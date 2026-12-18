package com.ytmusic.remote.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure JVM tests for the filename-to-title helper.
 *
 * No Android framework calls happen here: only the pure function is exercised.
 */
class MediaFileReaderTest {

    @Test
    fun `default title removes the extension`() {
        assertEquals("My Song", defaultTitleFromFileName("My Song.mp3"))
    }

    @Test
    fun `default title keeps a name without extension`() {
        assertEquals("song", defaultTitleFromFileName("song"))
    }

    @Test
    fun `default title trims surrounding whitespace`() {
        assertEquals("My Song", defaultTitleFromFileName("  My Song.mp3  "))
        assertEquals("My Song", defaultTitleFromFileName("  My Song  "))
    }

    @Test
    fun `default title falls back to Untitled for an empty name`() {
        assertEquals("Untitled", defaultTitleFromFileName(""))
        assertEquals("Untitled", defaultTitleFromFileName("   "))
    }

    @Test
    fun `default title falls back to Untitled for a dot-only name`() {
        assertEquals("Untitled", defaultTitleFromFileName(".mp3"))
    }
}
