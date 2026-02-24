package com.netradio.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netradio.app.data.RadioRepository
import com.netradio.app.data.Station
import com.netradio.app.store.SettingsStore
import com.netradio.app.ui.components.StationListItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column

data class FavouritesUiState(
    val results: List<Station> = emptyList()
)

class FavouritesViewModel(
    private val repository: RadioRepository = RadioRepository()
): ViewModel() {
    private val _ui = MutableStateFlow(FavouritesUiState())
    val ui: StateFlow<FavouritesUiState> = _ui.asStateFlow()
    fun load(ids: Set<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            val uuids = ids.filter { it.count { ch -> ch == '-' } == 4 }
            val items = runCatching { repository.stationsByUuids(uuids) }.getOrElse { emptyList() }
            val others = ids.filterNot { it in uuids }.map { id ->
                Station(id = id, name = id)
            }
            _ui.value = FavouritesUiState(results = items + others)
        }
    }
}

@Composable
fun FavouritesScreen(onPlay: (Station) -> Unit = {}, onOpenDetail: (Station) -> Unit = {}) {
    val ctx = LocalContext.current
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    val vm: FavouritesViewModel = viewModel()
    val state = vm.ui.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    
    LaunchedEffect(favs) { vm.load(favs) }
    
    val filtered = if (searchQuery.isBlank()) state.value.results else state.value.results.filter { it.name?.contains(searchQuery, ignoreCase = true) == true }

    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Search Favourites") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (state.value.results.isEmpty()) {
                item { Text("No favourites yet", modifier = Modifier.padding(16.dp)) }
            }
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
