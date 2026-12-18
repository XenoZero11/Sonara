package com.ytmusic.remote.data.supabase

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Provides a lazily-created, cached [SupabaseClient].
 *
 * Design goals:
 *   • The client (and its HTTP resources) is only created on first use, so a
 *     missing credential never blocks app startup.
 *   • When [SupabaseConfig.isConfigured] is false, [client] returns
 *     [Result.failure] with a displayable message instead of throwing — the
 *     auth UI surfaces it (Task 4/13).
 *   • The anon key is never part of the failure message and is never logged.
 */
@Singleton
class SupabaseClientProvider @Inject constructor(
    private val config: SupabaseConfig,
) {

    val isConfigured: Boolean get() = config.isConfigured

    @Volatile
    private var cachedClient: SupabaseClient? = null

    /**
     * Returns the cached [SupabaseClient], creating it on first call.
     *
     * @return [Result.success] with the client when configured; otherwise
     *   [Result.failure] naming the missing fields or creation failure.
     *
     * The creation block is wrapped in runCatching so client() never throws:
     * malformed SUPABASE_URL etc. are surfaced as Result.failure instead of
     * crashing the app at startup (especially important for currentSession()
     * which calls client() outside a try/catch).
     */
    fun client(): Result<SupabaseClient> {
        if (!isConfigured) {
            return Result.failure(
                IllegalStateException(
                    "Supabase is not configured. Add SUPABASE_URL and SUPABASE_ANON_KEY " +
                        "to android/local.properties."
                )
            )
        }

        cachedClient?.let { return Result.success(it) }

        synchronized(this) {
            cachedClient?.let { return@synchronized Result.success(it) }
            return@synchronized runCatching {
                val client = createSupabaseClient(config.url, config.anonKey) {
                    // The HTTP engine is Ktor OkHttp: supabase-kt for Android picks
                    // the available engine, and `ktor-client-okhttp` is on the
                    // classpath.
                    install(Auth)
                    install(Postgrest)
                    install(Storage)
                }
                cachedClient = client
                client
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = {
                    Result.failure(
                        IllegalStateException(
                            "Supabase client creation failed. Check SUPABASE_URL and " +
                                "SUPABASE_ANON_KEY in android/local.properties.",
                            it,
                        )
                    )
                },
            )
        }

        // Unreachable: when isConfigured, the synchronized block above always
        // returns (either the cached client, a success, or a creation failure).
        return Result.failure(IllegalStateException("Supabase client creation failed"))
    }
}