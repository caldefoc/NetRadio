package com.netradio.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.netradio.app.data.Station
import com.netradio.app.store.SettingsStore
import androidx.compose.foundation.layout.size

import androidx.compose.runtime.rememberCoroutineScope
import com.netradio.app.ui.components.StationListItem
import kotlinx.coroutines.launch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.TextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
fun RecentsScreen(onPlay: (Station) -> Unit = {}, onOpenDetail: (Station) -> Unit = {}) {
    val ctx = LocalContext.current
    val recents = SettingsStore.recent(ctx).collectAsState(initial = emptyList())
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }

    val stations = remember(recents.value) {
        recents.value.map { Station(id = it.id, name = it.name, favicon = it.favicon, urlResolved = it.url) }
    }
    
    val filteredStations = if (searchQuery.isBlank()) stations else stations.filter { it.name?.contains(searchQuery, ignoreCase = true) == true }

    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Search Recents") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            itemsIndexed(filteredStations, key = { _, item -> item.id ?: "" }) { index, station ->
                val favId = station.id ?: station.name ?: station.urlResolved ?: station.url
                val isFav = favId != null && favs.contains(favId)
                StationListItem(
                    station = station,
                    isFavourite = isFav,
                    onPlay = {
                        com.netradio.app.player.PlayerManager.playQueue(ctx, filteredStations, index)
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
