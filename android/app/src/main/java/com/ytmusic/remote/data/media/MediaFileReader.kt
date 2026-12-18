package com.ytmusic.remote.data.media

/** A picked audio file ready for upload. */
data class PickedAudio(
    val fileName: String,
    val durationMs: Long,
    val bytes: ByteArray,
)

/** A picked image file ready for upload. */
data class PickedImage(
    val bytes: ByteArray,
    val extension: String,
)

/**
 * Reads audio/image files picked from the device via content URIs.
 *
 * Failures (unreadable URI, file > 50 MB, resolver errors) are returned as
 * [Result.failure] — never thrown.
 */
interface MediaFileReader {
    fun readAudio(uriString: String): Result<PickedAudio>
    fun readImage(uriString: String): Result<PickedImage>
}

/**
 * Pure helper: derive a human-readable title from a picked file name.
 *
 * Strips only the last extension, trims, and falls back to "Untitled" when the
 * result is blank (empty name, or a dot-only name like ".mp3").
 */
fun defaultTitleFromFileName(fileName: String): String {
    val trimmed = fileName.trim()
    if (trimmed.isEmpty()) return "Untitled"
    val lastDotIdx = trimmed.lastIndexOf('.')
    // Strip only the last extension. A leading dot (e.g. ".mp3") has an empty
    // basename, which falls back to "Untitled".
    val base = when {
        lastDotIdx < 0 -> trimmed
        else -> trimmed.substring(0, lastDotIdx)
    }
    return base.trim().ifEmpty { "Untitled" }
}
