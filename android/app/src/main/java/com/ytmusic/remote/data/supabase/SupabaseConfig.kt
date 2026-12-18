package com.ytmusic.remote.data.supabase

import com.ytmusic.remote.BuildConfig

/**
 * Supabase configuration holder.
 *
 * - `url` and `anonKey` are stored trimmed; the class validates they are non-blank.
 * - `isConfigured` returns true only when both url and anonKey are present and non-blank.
 * - `missingFields()` lists which of the two required fields are absent/blank.
 * - `fromBuildConfig()` reads values from [BuildConfig.SUPABASE_URL] / [BuildConfig.SUPABASE_ANON_KEY]
 *   and produces a [SupabaseConfig] that may be unconfigured when no kredensial are available.
 *
 * Design goals:
 *   • Safe from source-level key leaks — only the public anon/publishable key is ever bundled.
 *   • Works without local.properties existing; empty values result in an unconfigured state
 *     and the error message is shown in the auth UI (Task 4/13).
 *   • Whitespace is trimmed on construction.
 */
class SupabaseConfig(url: String, anonKey: String) {

    val url: String = url.trim()
    val anonKey: String = anonKey.trim()

    val isConfigured: Boolean
        get() = !url.isBlank() && !anonKey.isBlank()

    /**
     * Return a list of field names that are missing (blank or empty).
     * The list contains "SUPABASE_URL" and/or "SUPABASE_ANON_KEY" as appropriate.
     */
    fun missingFields(): List<String> {
        val missing = mutableListOf<String>()
        if (url.isBlank()) missing.add("SUPABASE_URL")
        if (anonKey.isBlank()) missing.add("SUPABASE_ANON_KEY")
        return missing
    }

    /** Companion object with a factory that reads from [BuildConfig]. */
    companion object {
        /**
         * Build a [SupabaseConfig] from [BuildConfig] fields.
         *
         * This never throws even when [BuildConfig] values are empty/default.
         * The machine may have no kredensial; the error is shown in the auth UI
         * (Task 4/13).
         */
        fun fromBuildConfig(): SupabaseConfig {
            val url = BuildConfig.SUPABASE_URL.trim()
            val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
            return SupabaseConfig(url, anonKey)
        }
    }
}
