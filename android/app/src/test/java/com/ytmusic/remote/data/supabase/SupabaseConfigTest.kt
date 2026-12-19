package com.ytmusic.remote.data.supabase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SupabaseConfig].
 *
 * TDD: test dibuat terlebih dahulu untuk memastikan implementasi
 * memenuhi kontrak (validate URL/anon key, reject blank/placeholder,
 * trim whitespace, safe fromBuildConfig).
 */
class SupabaseConfigTest {

    @Test
    fun `empty url and anon key should not be configured`() {
        val config = SupabaseConfig("", "")
        assertFalse("Expected isConfigured to be false when both fields are empty", config.isConfigured)
        assertTrue("Expected missingFields to contain SUPABASE_URL", config.missingFields().contains("SUPABASE_URL"))
        assertTrue("Expected missingFields to contain SUPABASE_ANON_KEY", config.missingFields().contains("SUPABASE_ANON_KEY"))
        assertEquals("Expected missingFields to be listOf(SUPABASE_URL, SUPABASE_ANON_KEY)",
            listOf("SUPABASE_URL", "SUPABASE_ANON_KEY"), config.missingFields())
    }

    @Test
    fun `configured when both url and anon key are provided`() {
        val config = SupabaseConfig("https://x.supabase.co", "key")
        assertTrue("Expected isConfigured to be true when both fields are present", config.isConfigured)
        assertEquals("Expected url to be https://x.supabase.co", "https://x.supabase.co", config.url)
        assertEquals("Expected anonKey to be key", "key", config.anonKey)
    }

    @Test
    fun `whitespace should be trimmed in url and anon key`() {
        val config = SupabaseConfig("  https://x.supabase.co  ", "  key  ")
        assertTrue("Expected isConfigured to be true after trimming whitespace", config.isConfigured)
        assertEquals("Expected exact trimmed URL", "https://x.supabase.co", config.url)
        assertEquals("Expected exact trimmed anonKey", "key", config.anonKey)
    }

    @Test
    fun `fromBuildConfig returns trimmed BuildConfig values without throwing`() {
        // fromBuildConfig() must not throw even when BuildConfig values are empty/default.
        // The machine may have no kredensial; error shown in Task 4/13 UI.
        val config = SupabaseConfig.fromBuildConfig()
        // Verify the config mirrors the actual BuildConfig values (both configured and
        // unconfigured environments pass, since we compare against the same source).
        assertEquals("Expected config.url to equal trimmed BuildConfig.SUPABASE_URL",
            com.ytmusic.remote.BuildConfig.SUPABASE_URL.trim(), config.url)
        assertEquals("Expected config.anonKey to equal trimmed BuildConfig.SUPABASE_ANON_KEY",
            com.ytmusic.remote.BuildConfig.SUPABASE_ANON_KEY.trim(), config.anonKey)
    }

    @Test
    fun `missingFields returns SUPABASE_URL when only anonKey provided`() {
        val config = SupabaseConfig("", "some-key")
        assertTrue("Expected isConfigured to be false when url is missing", !config.isConfigured)
        assertEquals("Expected missingFields to contain only SUPABASE_URL",
            listOf("SUPABASE_URL"), config.missingFields())
    }

    @Test
    fun `missingFields returns SUPABASE_ANON_KEY when only url provided`() {
        val config = SupabaseConfig("https://x.supabase.co", "")
        assertTrue("Expected isConfigured to be false when anonKey is missing", !config.isConfigured)
        assertEquals("Expected missingFields to contain only SUPABASE_ANON_KEY",
            listOf("SUPABASE_ANON_KEY"), config.missingFields())
    }
}
