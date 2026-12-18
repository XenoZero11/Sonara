package com.ytmusic.remote.supabase

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract test for supabase/migrations/0001_init.sql. It runs against the SQL
 * file on disk (never against a live Supabase project) so schema, RLS, buckets
 * and the user-creation trigger cannot silently drift from the app's needs.
 */
class MigrationContractTest {

    // Gradle runs unit tests with the android/app module as the working directory.
    private val migrationFile = File("../../supabase/migrations/0001_init.sql")
    private val sql: String by lazy { migrationFile.readText().lowercase() }

    private val userTables = listOf(
        "profiles",
        "tracks",
        "playlists",
        "playlist_tracks",
        "liked_songs",
        "play_history",
    )

    @Test
    fun `migration file exists`() {
        assertTrue("Expected $migrationFile to exist", migrationFile.isFile)
    }

    @Test
    fun `every user table has row level security enabled`() {
        userTables.forEach { table ->
            val statement = "alter table public.$table enable row level security"
            assertTrue("Missing: $statement", sql.contains(statement))
        }
    }

    @Test
    fun `storage objects policies scope folders by auth uid`() {
        assertTrue(
            "Expected at least one policy on storage.objects that checks storage.foldername(name) against auth.uid()",
            Regex("""create\s+policy\s+\S+\s+on\s+storage\.objects[\s\S]*?storage\.foldername\(name\)[\s\S]*?auth\.uid\(\)""")
                .containsMatchIn(sql),
        )
    }

    @Test
    fun `audio bucket enforces 50 MB limit and mp3 mime type`() {
        val bucketPattern = Regex("""\('audio',\s*'audio',\s*false,\s*52428800,\s*array\[[^\]]*'audio/mpeg'[^\]]*\]\)""")
        assertTrue(
            "Expected audio bucket with 52428800 byte limit and audio/mpeg MIME type",
            bucketPattern.containsMatchIn(sql),
        )
    }

    @Test
    fun `user creation trigger exists`() {
        assertTrue(
            "Expected trigger on_auth_user_created",
            Regex("""create\s+trigger\s+on_auth_user_created\b""").containsMatchIn(sql),
        )
    }

    @Test
    fun `migration never references service_role`() {
        assertFalse("Migration must not contain service_role", sql.contains("service_role"))
    }
}
