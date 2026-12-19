package com.ytmusic.remote.data.supabase

import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/**
 * Supabase Storage implementation of [StorageGateway].
 *
 * Uploads never upsert (`upsert = false`) so an existing object is not silently
 * overwritten. The signed URL expires after the requested duration.
 *
 * 3.5.0 API note: `createSignedUrl(path, duration)` returns the signed URL
 * `String` directly (the `SignedUrl` data class is used by the plural
 * `createSignedUrls` call), and `UploadOptionBuilder.contentType` takes a Ktor
 * [ContentType]. Both are adapted here only.
 */
@Singleton
class SupabaseStorageGateway @Inject constructor(
    private val clientProvider: SupabaseClientProvider,
) : StorageGateway {

    override suspend fun upload(bucket: String, path: String, bytes: ByteArray, contentType: String) {
        safeSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.storage.from(bucket).upload(path, bytes) {
                this.contentType = ContentType.parse(contentType)
                upsert = false
            }
        }.getOrThrow()
    }

    override suspend fun signedUrl(
        bucket: String,
        path: String,
        expiresInSeconds: Long,
    ): String = safeSupabaseCall {
        val client = clientProvider.client().getOrThrow()
        client.storage.from(bucket).createSignedUrl(path, expiresInSeconds.seconds)
    }.getOrThrow()

    override suspend fun delete(bucket: String, path: String) {
        safeSupabaseCall {
            val client = clientProvider.client().getOrThrow()
            client.storage.from(bucket).delete(path)
        }.getOrThrow()
    }
}
