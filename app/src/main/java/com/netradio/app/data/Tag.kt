package com.netradio.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Tag(
    @SerialName("name") val name: String? = null,
    @SerialName("stationcount") val stationCount: Int? = null
)
