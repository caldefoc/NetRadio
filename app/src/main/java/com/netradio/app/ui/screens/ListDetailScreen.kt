package com.netradio.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.netradio.app.data.Station
import com.netradio.app.player.PlayerManager
import com.netradio.app.store.SettingsStore
import com.netradio.app.ui.components.StationListItem
import kotlinx.coroutines.launch

@Composable
fun ListDetailScreen(
    listId: String, 
    onPlay: (Station) -> Unit = {}, 
    onOpenDetail: (Station) -> Unit = {}
) {
    val ctx = LocalContext.current
    val lists = SettingsStore.customLists(ctx).collectAsState(initial = emptyList())
    val list = lists.value.find { it.id == listId }
    val scope = rememberCoroutineScope()
    val favs = SettingsStore.favourites(ctx).collectAsState(initial = emptySet())

    if (list == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("List not found", style = MaterialTheme.typography.headlineMedium)
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = list.name, 
            style = MaterialTheme.typography.headlineMedium, 
            modifier = Modifier.padding(16.dp)
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            itemsIndexed(list.stations) { index, station ->
                val favId = station.id ?: station.name ?: station.urlResolved ?: station.url
                val isFav = favId != null && favs.value.contains(favId)
                StationListItem(
                    station = station,
                    isFavourite = isFav,
                    onPlay = {
                        PlayerManager.playQueue(ctx, list.stations, index)
                        onPlay(station)
                    },
                    onToggleFavourite = {
                        scope.launch { SettingsStore.toggleFavourite(ctx, station) }
                    },
                    onOpenDetail = { onOpenDetail(station) },
                    extraAction = {
                        IconButton(onClick = {
                            scope.launch { SettingsStore.removeStationFromList(ctx, listId, station) }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                )
            }
        }
    }
}
