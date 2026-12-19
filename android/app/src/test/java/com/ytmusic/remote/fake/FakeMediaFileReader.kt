package com.ytmusic.remote.fake

import com.ytmusic.remote.data.media.MediaFileReader
import com.ytmusic.remote.data.media.PickedAudio
import com.ytmusic.remote.data.media.PickedImage

/**
 * In-memory [MediaFileReader] double with configurable results, failure
 * injection and recorded calls. Never touches the content resolver.
 */
class FakeMediaFileReader(
    var audio: PickedAudio? = null,
    var image: PickedImage? = null,
) : MediaFileReader {

    var audioFailure: Throwable? = null
    var imageFailure: Throwable? = null

    val readAudioCalls: MutableList<String> = mutableListOf()
    val readImageCalls: MutableList<String> = mutableListOf()

    override fun readAudio(uriString: String): Result<PickedAudio> {
        readAudioCalls += uriString
        audioFailure?.let { return Result.failure(it) }
        val picked = audio ?: return Result.failure(IllegalStateException("No audio configured"))
        return Result.success(picked)
    }

    override fun readImage(uriString: String): Result<PickedImage> {
        readImageCalls += uriString
        imageFailure?.let { return Result.failure(it) }
        val picked = image ?: return Result.failure(IllegalStateException("No cover configured"))
        return Result.success(picked)
    }
}
