package com.ytmusic.remote.fake

import com.ytmusic.remote.data.supabase.StorageGateway

/**
 * In-memory [StorageGateway] double with failure injection and a unified call
 * log (so tests can assert operation ordering).
 */
class FakeStorageGateway(
    private val eventLog: MutableList<String>? = null,
) : StorageGateway {

    sealed interface Call {
        data class Upload(
            val bucket: String,
            val path: String,
            val bytes: ByteArray,
            val contentType: String,
        ) : Call
        data class SignedUrl(
            val bucket: String,
            val path: String,
            val expiresInSeconds: Long,
        ) : Call
        data class Delete(val bucket: String, val path: String) : Call
    }

    data class StoredObject(
        val bucket: String,
        val path: String,
        val bytes: ByteArray,
        val contentType: String,
    )

    val objects: MutableMap<Pair<String, String>, StoredObject> = mutableMapOf()
    val calls: MutableList<Call> = mutableListOf()

    val uploadCalls: List<Call.Upload> get() = calls.filterIsInstance<Call.Upload>()
    val signedUrlCalls: List<Call.SignedUrl> get() = calls.filterIsInstance<Call.SignedUrl>()
    val deleteCalls: List<Call.Delete> get() = calls.filterIsInstance<Call.Delete>()

    var signedUrlBase: String = "https://storage.test"

    var shouldFailUpload: (bucket: String, path: String) -> Boolean = { _, _ -> false }
    var uploadFailure: Throwable = IllegalStateException("Upload failed")

    var shouldFailSignedUrl: (bucket: String, path: String) -> Boolean = { _, _ -> false }
    var signedUrlFailure: Throwable = IllegalStateException("Signed URL failed")

    var shouldFailDelete: (bucket: String, path: String) -> Boolean = { _, _ -> false }
    var deleteFailure: Throwable = IllegalStateException("Delete failed")

    override suspend fun upload(
        bucket: String,
        path: String,
        bytes: ByteArray,
        contentType: String,
    ) {
        calls += Call.Upload(bucket, path, bytes, contentType)
        eventLog?.add("storage.upload:$bucket:$path")
        if (shouldFailUpload(bucket, path)) throw uploadFailure
        objects[bucket to path] = StoredObject(bucket, path, bytes, contentType)
    }

    override suspend fun signedUrl(
        bucket: String,
        path: String,
        expiresInSeconds: Long,
    ): String {
        calls += Call.SignedUrl(bucket, path, expiresInSeconds)
        eventLog?.add("storage.signedUrl:$bucket:$path:$expiresInSeconds")
        if (shouldFailSignedUrl(bucket, path)) throw signedUrlFailure
        return "$signedUrlBase/$bucket/$path?expires=$expiresInSeconds"
    }

    override suspend fun delete(bucket: String, path: String) {
        calls += Call.Delete(bucket, path)
        eventLog?.add("storage.delete:$bucket:$path")
        if (shouldFailDelete(bucket, path)) throw deleteFailure
        objects.remove(bucket to path)
    }
}
