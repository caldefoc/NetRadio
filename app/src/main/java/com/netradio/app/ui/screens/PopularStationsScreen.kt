package com.netradio.app.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import com.netradio.app.data.RadioRepository
import com.netradio.app.data.Station
import com.netradio.app.store.SettingsStore
import com.netradio.app.store.CacheStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.netradio.app.ui.components.StationListItem
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding

data class PopularUiState(
    val results: List<Station> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

class PopularStationsViewModel(
    private val repository: RadioRepository = RadioRepository()
): ViewModel() {
    private val _ui = MutableStateFlow(PopularUiState())
    val ui: StateFlow<PopularUiState> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            _ui.value = _ui.value.copy(loading = true, error = null)
            runCatching { repository.topStations() }
                .onSuccess { _ui.value = PopularUiState(results = it) }
                .onFailure { _ui.value = PopularUiState(error = it.message) }
        }
    }
}

@Composable
fun PopularStationsScreen(onPlay: (Station) -> Unit = {}, onOpenDetail: (Station) -> Unit = {}) {
    val vm: PopularStationsViewModel = viewModel()
    val state = vm.ui.collectAsState()
    val ctx = LocalContext.current
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    val cached = CacheStore.popular(ctx).collectAsState(initial = emptyList())
    var searchQuery by remember { mutableStateOf("") }
    
    LaunchedEffect(Unit) {
        vm.load()
    }
    LaunchedEffect(state.value.results) {
        if (state.value.results.isNotEmpty()) {
            CacheStore.setPopular(ctx, state.value.results)
        }
    }
    
    val display = if (state.value.results.isNotEmpty()) state.value.results else cached.value
    val filtered = if (searchQuery.isBlank()) display else display.filter { it.name?.contains(searchQuery, ignoreCase = true) == true }

    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Search Popular") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            itemsIndexed(filtered, key = { idx, item -> item.id ?: item.name ?: "$idx" }) { index, station ->
                val favId = station.id ?: station.name ?: station.urlResolved ?: station.url
                val isFav = favId != null && favs.contains(favId)
                StationListItem(
                    station = station,
                    isFavourite = isFav,
                    onPlay = {
                        com.netradio.app.player.PlayerManager.playQueue(ctx, filtered, index)
                        onPlay(station)
                    },
                    onToggleFavourite = {
                        scope.launch { SettingsStore.toggleFavourite(ctx, station) }
                    },
                    onOpenDetail = { onOpenDetail(station) }
                )
            }
        }
    }
}
