package com.ytmusic.remote.data.supabase

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SupabaseClientProvider].
 *
 * - Empty config -> `client()` failure naming both missing fields, without throwing.
 * - Configured config -> only checks `isConfigured` (no real client creation in unit tests, no network).
 * - Provider creation from BuildConfig never crashes, even when config is unconfigured.
 */
class SupabaseClientProviderTest {

    @Test
    fun `empty config client returns failure naming both fields`() {
        // given: config with empty url and anonKey
        val provider = SupabaseClientProvider(SupabaseConfig("", ""))

        // when: client() is called
        val result = provider.client()

        // then: failure without throwing, message names the missing fields
        assertTrue("Expected Result.failure when config is not configured", result.isFailure)
        assertFalse("Expected isConfigured to be false for empty config", provider.isConfigured)
        val exception = result.exceptionOrNull()
        assertNotNull("Expected an exception in the failure result", exception)
        val message = exception?.message.orEmpty()
        assertTrue(
            "Expected failure message to mention SUPABASE_URL, got: $message",
            message.contains("SUPABASE_URL")
        )
        assertTrue(
            "Expected failure message to mention SUPABASE_ANON_KEY, got: $message",
            message.contains("SUPABASE_ANON_KEY")
        )
    }

    @Test
    fun `configured config isConfigured true`() {
        // given: config with valid url and anonKey
        val provider = SupabaseClientProvider(SupabaseConfig("https://x.supabase.co", "anon-key"))

        // then: only check isConfigured; the real client is never created in
        // a network-less unit test.
        assertTrue("Expected isConfigured to be true when both fields are present", provider.isConfigured)
    }

    @Test
    fun `provider from unconfigured BuildConfig does not crash`() {
        // given: local.properties absent → fromBuildConfig() returns unconfigured
        val config = SupabaseConfig.fromBuildConfig()

        // when: provider is created
        val provider = SupabaseClientProvider(config)

        // then: creation must not throw; client() mirrors isConfigured (failure when unconfigured)
        assertFalse("Expected unconfigured BuildConfig (local.properties absent)", config.isConfigured)
        val result = provider.client()
        assertFalse(
            "client() must fail when BuildConfig is unconfigured",
            result.isSuccess
        )
        assertTrue(
            "failure message must name SUPABASE_URL",
            (result.exceptionOrNull()?.message ?: "").contains("SUPABASE_URL")
        )
    }
}
