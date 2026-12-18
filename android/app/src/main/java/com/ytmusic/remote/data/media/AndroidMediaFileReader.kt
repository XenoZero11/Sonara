package com.ytmusic.remote.data.media

import android.content.Context
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android implementation of [MediaFileReader] backed by the content resolver.
 *
 * Safety rules:
 *  - files larger than 50 MB are rejected before (and while) reading, so an
 *    oversized pick never reaches memory;
 *  - every [MediaMetadataRetriever] and every [java.io.InputStream] is closed,
 *    even when reading throws;
 *  - all failures are returned as [Result.failure].
 */
@Singleton
class AndroidMediaFileReader @Inject constructor(
    @ApplicationContext private val context: Context,
) : MediaFileReader {

    override fun readAudio(uriString: String): Result<PickedAudio> = runCatching {
        val uri = Uri.parse(uriString)
        val metadata = queryMetadata(uri)
        val size = metadata.size
        if (size != null && size > MAX_FILE_BYTES) {
            throw IllegalArgumentException(TOO_LARGE_MESSAGE)
        }

        val bytes = readBytes(uri) ?: throw IllegalStateException("Unable to open file")
        if (bytes.size > MAX_FILE_BYTES) {
            throw IllegalArgumentException(TOO_LARGE_MESSAGE)
        }

        val durationMs = readDuration(uri)
        PickedAudio(
            fileName = metadata.displayName ?: DEFAULT_AUDIO_FILE_NAME,
            durationMs = durationMs,
            bytes = bytes,
        )
    }

    override fun readImage(uriString: String): Result<PickedImage> = runCatching {
        val uri = Uri.parse(uriString)
        val size = queryMetadata(uri).size
        if (size != null && size > MAX_FILE_BYTES) {
            throw IllegalArgumentException(TOO_LARGE_MESSAGE)
        }

        val bytes = readBytes(uri) ?: throw IllegalStateException("Unable to open file")
        if (bytes.size > MAX_FILE_BYTES) {
            throw IllegalArgumentException(TOO_LARGE_MESSAGE)
        }

        PickedImage(
            bytes = bytes,
            extension = extensionForMime(context.contentResolver.getType(uri)),
        )
    }

    /** Metadata of the content URI: display name and size (size may be null). */
    private fun queryMetadata(uri: Uri): FileMetadata {
        val resolver = context.contentResolver
        var displayName: String? = null
        var size: Long? = null
        val cursor: Cursor? = resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )
        try {
            if (cursor != null && cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    displayName = cursor.getString(nameIndex)
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        } finally {
            cursor?.close()
        }
        return FileMetadata(displayName = displayName, size = size)
    }

    /**
     * Reads the whole stream, aborting as soon as more than 50 MB have been
     * read. Returns null when the stream cannot be opened.
     */
    private fun readBytes(uri: Uri): ByteArray? {
        val resolver = context.contentResolver
        val stream = resolver.openInputStream(uri) ?: return null
        return stream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val output = ByteArrayOutputStream()
            var totalRead = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                totalRead += read
                if (totalRead > MAX_FILE_BYTES) {
                    throw IllegalArgumentException(TOO_LARGE_MESSAGE)
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    /** Duration in milliseconds, or 0 when the metadata cannot be read. */
    private fun readDuration(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Maps a MIME type to the extension stored alongside the upload. */
    private fun extensionForMime(mimeType: String?): String = when (mimeType?.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }

    private data class FileMetadata(
        val displayName: String?,
        val size: Long?,
    )

    private companion object {
        const val MAX_FILE_BYTES = 50L * 1024L * 1024L
        const val TOO_LARGE_MESSAGE = "File is larger than 50 MB"
        const val DEFAULT_AUDIO_FILE_NAME = "track.mp3"
    }
}
