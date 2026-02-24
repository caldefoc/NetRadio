package com.netradio.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Country(
    @SerialName("name") val name: String,
    @SerialName("iso_3166_1") val code: String? = null,
    @SerialName("stationcount") val stationCount: Int = 0
)
