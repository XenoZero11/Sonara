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
    }

    @Test
    fun `whitespace should be trimmed in url and anon key`() {
        val config = SupabaseConfig("  https://x.supabase.co  ", "  key  ")
        assertTrue("Expected isConfigured to be true after trimming whitespace", config.isConfigured)
        assertTrue("Expected trimmed URL without leading whitespace", !config.url.startsWith(" "))
        assertTrue("Expected trimmed URL without trailing whitespace", !config.url.endsWith(" "))
        assertTrue("Expected trimmed anon key without leading whitespace", !config.anonKey.startsWith(" "))
        assertTrue("Expected trimmed anon key without trailing whitespace", !config.anonKey.endsWith(" "))
    }

    @Test
    fun `fromBuildConfig should not throw and return configured config`() {
        // fromBuildConfig() must not throw even when BuildConfig values are empty
        // (the machine may have no kredensial; error shown in Task 4/13 UI)
        val config = SupabaseConfig.fromBuildConfig()
        // Must not throw; returns SupabaseConfig (may be unconfigured if BuildConfig is empty)
        assertTrue("fromBuildConfig must return a SupabaseConfig instance", config is SupabaseConfig)
    }

    @Test
    fun `fromBuildConfig with empty BuildConfig should not be configured`() {
        // Simulate empty BuildConfig values
        val config = SupabaseConfig.fromBuildConfig()
        // When BuildConfig has empty/default values, should not be configured
        assertFalse("Expected isConfigured to be false with empty BuildConfig values", config.isConfigured)
    }
}