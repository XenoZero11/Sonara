package com.ytmusic.remote.data.supabase

/**
 * Object storage contract for track audio and cover images.
 *
 * Methods return/throw directly (no [Result]) so repositories can decide how
 * an upload, signed URL or delete failure affects their own transaction.
 */
interface StorageGateway {
    suspend fun upload(bucket: String, path: String, bytes: ByteArray, contentType: String)
    suspend fun signedUrl(bucket: String, path: String, expiresInSeconds: Long): String
    suspend fun delete(bucket: String, path: String)
}
