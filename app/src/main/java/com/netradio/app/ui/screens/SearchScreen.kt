package com.netradio.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netradio.app.data.Station
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.netradio.app.store.SettingsStore
import kotlinx.coroutines.launch
import com.netradio.app.player.PlayerManager

import com.netradio.app.ui.components.StationListItem

import com.netradio.app.store.CacheStore
import androidx.compose.material.icons.filled.History
import androidx.compose.foundation.lazy.items

@Composable
fun SearchScreen(onPlay: (Station) -> Unit = {}, onOpenDetail: (Station) -> Unit = {}) {
    val vm: SearchViewModel = viewModel()
    val state = vm.uiState.collectAsState()
    val ctx = LocalContext.current
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val history = CacheStore.recentSearches(ctx).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    
    fun doSearch() {
        val q = state.value.query.trim()
        if (q.isNotBlank()) {
            vm.onQueryChange(q)
            vm.submitSearch()
            scope.launch { CacheStore.addRecentSearch(ctx, q) }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = state.value.query,
            onValueChange = { vm.onQueryChange(it) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Search stations") },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.clickable { doSearch() }
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { doSearch() })
        )
        if (state.value.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (state.value.error != null) {
            Text(text = state.value.error ?: "")
        }
        val results = state.value.results
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (state.value.query.isBlank() && history.value.isNotEmpty()) {
                 item { Text("Recent Searches", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp)) }
                 items(history.value) { term ->
                     ListItem(
                         headlineContent = { Text(term) },
                         leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
                         modifier = Modifier.clickable { 
                             vm.onQueryChange(term)
                             scope.launch { CacheStore.addRecentSearch(ctx, term) }
                         }
                     )
                 }
            } else {
                itemsIndexed(results, key = { idx, item -> item.id ?: item.name ?: "$idx" }) { index, station ->
                val favId = station.id ?: station.name ?: station.urlResolved ?: station.url
                val isFav = favId != null && favs.contains(favId)
                StationListItem(
                    station = station,
                    isFavourite = isFav,
                    onPlay = {
                        PlayerManager.playQueue(ctx, results, index)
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
}
