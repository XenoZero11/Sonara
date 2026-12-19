package com.ytmusic.remote.data.supabase

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SupabaseClientProvider].
 *
 * - Empty config -> `client()` failure naming both missing fields, without throwing.
 * - Configured config -> only checks `isConfigured` (no client() call in unit
 *   test, because supabase-kt Auth plugin needs Android SharedPreferences for
 *   session management; `client()` construction only works on Android runtime).
 * - Provider construction from unconfigured config never crashes; isConfigured
 *   mirrors the given config.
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

        // then: only check isConfigured; client() construction requires Android
        // runtime (SharedPreferences for session saving) and is not invoked in
        // this unit test to avoid needing a real Supabase backend.
        assertTrue("Expected isConfigured to be true when both fields are present", provider.isConfigured)
    }

    @Test
    fun `provider from unconfigured config does not crash and matches`() {
        // given: construct provider directly with unconfigured config
        val config = SupabaseConfig("", "")
        val provider = SupabaseClientProvider(config)

        // then: provider creation must not throw; isConfigured mirrors config
        assertFalse("Provider with empty config must have isConfigured=false", provider.isConfigured)
    }

    /**
     * Regression test for the critical fall-through bug: `client()` previously
     * returned a trailing `Result.failure("Supabase client creation failed")`
     * after the `synchronized` block, discarding the block's actual result
     * even when the client was successfully created and cached.
     *
     * In a JVM unit test `createSupabaseClient` (with the Auth plugin) cannot
     * succeed because the default `SettingsSessionManager` requires Android
     * `SharedPreferences`, so it throws and the creation path folds to
     * `Result.failure` carrying the creation message "...Check SUPABASE_URL
     * and SUPABASE_ANON_KEY in android/local.properties." A successful
     * `client()` returns `Result.success` and this assertion cannot run in
     * the JVM; on a real Android runtime the same block returns the cached
     * client instead.
     *
     * Asserting the creation-failure message (not the trailing fallback)
     * proves the `synchronized` block's result — success or creation-failure
     * — is returned directly, with no fall-through override.
     */
    @Test
    fun `configured client result is the creation result, not the trailing fallback`() {
        // given: a configured provider; createSupabaseClient throws in the JVM
        val provider = SupabaseClientProvider(SupabaseConfig("https://x.supabase.co", "anon-key"))

        // when: client() is called
        val result = provider.client()

        // then: either success (Android runtime) or the creation-failure message
        //       from the synchronized block — never the trailing fallback
        if (result.isSuccess) {
            return // real Android runtime: cached client returned as success
        }
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(
            "client() must return the creation result, not the trailing fallback; got: $message",
            message.startsWith("Supabase client creation failed")
        )
        assertTrue(
            "client() failure must carry the creation message (check local.properties), got: $message",
            message.contains("Check SUPABASE_URL")
        )
    }
}
