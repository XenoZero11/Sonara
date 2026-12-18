package com.ytmusic.remote.data.supabase

import kotlinx.coroutines.CancellationException

/**
 * Safe wrapper around a suspending Supabase call.
 *
 * - [CancellationException] is rethrown so structured concurrency keeps
 *   working (a cancelled coroutine must not become a [Result.failure]).
 * - Any other exception is captured and returned as [Result.failure] whose
 *   [Throwable] carries a displayable message: the original exception's
 *   [Exception.message] when available, otherwise "Authentication failed".
 */
suspend fun <T> safeSupabaseCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    val displayMessage = e.message ?: "Authentication failed"
    Result.failure(IllegalStateException(displayMessage, e))
}
