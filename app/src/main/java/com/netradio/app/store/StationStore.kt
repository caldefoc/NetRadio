package com.netradio.app.store

import com.netradio.app.data.Station
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object StationStore {
    private val _selected = MutableStateFlow<Station?>(null)
    val selected: StateFlow<Station?> = _selected.asStateFlow()
    fun select(station: Station) { _selected.value = station }
}
