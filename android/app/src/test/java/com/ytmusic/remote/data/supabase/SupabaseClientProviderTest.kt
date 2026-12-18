package com.ytmusic.remote.data.supabase

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SupabaseClientProvider].
 *
 * TDD: test dibuat terlebih dahulu agar implementasi memenuhi kontrak:
 * - Konfigurasi kosong → `client()` failure dengan pesan menyebut
 *   `SUPABASE_URL`/`SUPABASE_ANON_KEY`, tidak melempar.
 * - Config terisi → hanya cek `isConfigured` (client tidak dibuat di test,
 *   karena tidak ada jaringan).
 * - `buildConfigField` kosong tidak membuat provider crash saat dibuat.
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
    fun `fromBuildConfig does not crash provider creation`() {
        // given: BuildConfig values may be empty (local.properties absent)
        val config = SupabaseConfig.fromBuildConfig()

        // when: provider is created
        val provider = SupabaseClientProvider(config)

        // then: creation must not throw; only call client() when unconfigured
        assertNotNull("Provider must be creatable with any BuildConfig content", provider)
        if (!config.isConfigured) {
            val result = provider.client()
            assertTrue(
                "Expected failure when config is not configured",
                result.isFailure
            )
        }
    }
}
