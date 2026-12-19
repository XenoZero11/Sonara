package com.ytmusic.remote.data.supabase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [safeSupabaseCall].
 *
 * - Success -> wrapped in [Result.success].
 * - Exception with a message -> [Result.failure] with that message.
 * - Exception without a message -> fallback "Authentication failed".
 * - [CancellationException] is rethrown, not swallowed.
 */
class SupabaseResultTest {

    @Test
    fun `success block returns success`() = runTest {
        val result = safeSupabaseCall { 42 }
        assertEquals(42, result.getOrNull())
    }

    @Test
    fun `exception with message is captured in failure`() = runTest {
        val result = safeSupabaseCall {
            throw IllegalArgumentException("boom")
        }
        assertTrue(result.isFailure)
        assertEquals(
            "Expected the original exception message to be preserved",
            "boom",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun `exception without message falls back to default`() = runTest {
        val result = safeSupabaseCall {
            throw RuntimeException()
        }
        assertTrue(result.isFailure)
        assertEquals(
            "Expected fallback message when the exception has none",
            "Authentication failed",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun `cancellation exception is rethrown`() = runTest {
        var threw = false
        try {
            safeSupabaseCall {
                throw CancellationException("cancelled")
            }
        } catch (e: CancellationException) {
            threw = true
        }
        assertTrue(
            "Expected CancellationException to propagate out of safeSupabaseCall",
            threw
        )
    }
}
