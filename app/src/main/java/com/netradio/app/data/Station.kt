package com.netradio.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Station(
    @SerialName("stationuuid") val id: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("url") val url: String? = null,
    @SerialName("url_resolved") val urlResolved: String? = null,
    @SerialName("favicon") val favicon: String? = null,
    @SerialName("tags") val tags: String? = null,
    @SerialName("country") val country: String? = null,
    @SerialName("bitrate") val bitrate: Int? = null,
    @SerialName("codec") val codec: String? = null,
    @SerialName("geo_lat") val geoLat: Double? = null,
    @SerialName("geo_long") val geoLong: Double? = null
)

// Stable identity used for favourites and recents; custom URL stations use their URL as id.
fun Station.favouriteKey(): String? = id ?: name ?: urlResolved ?: url
