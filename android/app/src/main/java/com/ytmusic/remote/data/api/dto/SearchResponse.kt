package com.ytmusic.remote.data.api.dto

import com.squareup.moshi.JsonClass

/** `GET /api/search` — see spec §REST Endpoints/Search. */
@JsonClass(generateAdapter = true)
data class SearchResponse(
    val results: List<TrackDto>? = null,
    val totalResults: Int? = null,
    val nextPageToken: String? = null,
)
