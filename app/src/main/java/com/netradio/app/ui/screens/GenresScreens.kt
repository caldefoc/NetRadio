package com.netradio.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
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
import com.netradio.app.data.Tag
import com.netradio.app.data.Station
import com.netradio.app.store.SettingsStore
import com.netradio.app.store.CacheStore
import com.netradio.app.ui.components.StationListItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column

data class GenresUiState(
    val tags: List<Tag> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

class GenresViewModel(
    private val repository: RadioRepository = RadioRepository()
): ViewModel() {
    private val _ui = MutableStateFlow(GenresUiState())
    val ui: StateFlow<GenresUiState> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            _ui.value = _ui.value.copy(loading = true, error = null)
            runCatching { repository.tags() }
                .onSuccess { _ui.value = GenresUiState(tags = it) }
                .onFailure { _ui.value = GenresUiState(error = it.message) }
        }
    }
}

@Composable
fun GenresScreen(onSelect: (String) -> Unit) {
    val vm: GenresViewModel = viewModel()
    val state = vm.ui.collectAsState()
    val ctx = LocalContext.current
    val cached = CacheStore.tags(ctx).collectAsState(initial = emptyList())
    var searchQuery by remember { mutableStateOf("") }
    
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(state.value.tags) {
        if (state.value.tags.isNotEmpty()) {
            CacheStore.setTags(ctx, state.value.tags)
        }
    }
    
    val display = if (state.value.tags.isNotEmpty()) state.value.tags else cached.value
    val filtered = if (searchQuery.isBlank()) display else display.filter { it.name?.contains(searchQuery, ignoreCase = true) == true }

    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Search Genres") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(filtered, key = { it.name ?: "" }) { tag ->
                val name = tag.name ?: return@items
                Card(
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clickable { onSelect(name) },
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    )
                ) {
                    ListItem(
                        headlineContent = { Text(name, style = MaterialTheme.typography.titleMedium) },
                        supportingContent = { Text("${tag.stationCount ?: 0} stations", style = MaterialTheme.typography.bodySmall) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Filled.Category,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )
                }
            }
        }
    }
}

data class TagStationsUiState(
    val results: List<Station> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val offset: Int = 0,
    val hasMore: Boolean = true
)

class TagStationsViewModel(
    private val repository: RadioRepository = RadioRepository()
): ViewModel() {
    private val _ui = MutableStateFlow(TagStationsUiState())
    val ui: StateFlow<TagStationsUiState> = _ui.asStateFlow()
    private var currentTag: String? = null

    fun load(tag: String) {
        if (currentTag == tag && _ui.value.results.isNotEmpty()) return
        currentTag = tag
        viewModelScope.launch(Dispatchers.IO) {
            _ui.value = _ui.value.copy(loading = true, error = null, results = emptyList(), offset = 0, hasMore = true)
            val decoded = try { java.net.URLDecoder.decode(tag, "UTF-8") } catch(e: Exception) { tag }
            runCatching { repository.stationsByTag(decoded, limit = 100, offset = 0) }
                .onSuccess { 
                    _ui.value = TagStationsUiState(
                        results = it, 
                        offset = it.size, 
                        hasMore = it.size >= 100
                    ) 
                }
                .onFailure { _ui.value = TagStationsUiState(error = it.message) }
        }
    }

    fun loadMore() {
        val tag = currentTag ?: return
        if (_ui.value.loading || !_ui.value.hasMore) return
        viewModelScope.launch(Dispatchers.IO) {
            _ui.value = _ui.value.copy(loading = true, error = null)
            val decoded = try { java.net.URLDecoder.decode(tag, "UTF-8") } catch(e: Exception) { tag }
            val currentOffset = _ui.value.offset
            runCatching { repository.stationsByTag(decoded, limit = 100, offset = currentOffset) }
                .onSuccess { newStations ->
                    _ui.value = _ui.value.copy(
                        results = _ui.value.results + newStations,
                        offset = currentOffset + newStations.size,
                        hasMore = newStations.size >= 100,
                        loading = false
                    )
                }
                .onFailure { 
                    _ui.value = _ui.value.copy(loading = false, error = it.message) 
                }
        }
    }
}

@Composable
fun TagStationsScreen(tag: String, onPlay: (Station) -> Unit, onOpenDetail: (Station) -> Unit = {}) {
    val vm: TagStationsViewModel = viewModel()
    val state = vm.ui.collectAsState()
    val ctx = LocalContext.current
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    
    LaunchedEffect(tag) { vm.load(tag) }
    
    val displayTag = remember(tag) {
        try { java.net.URLDecoder.decode(tag, "UTF-8") } catch (e: Exception) { tag }
    }
    val filtered = if (searchQuery.isBlank()) state.value.results else state.value.results.filter { it.name?.contains(searchQuery, ignoreCase = true) == true }

    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Search in $displayTag") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (state.value.loading && state.value.results.isEmpty()) {
                item { androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }
            if (state.value.error != null) {
                item { Text(text = state.value.error ?: "Error") }
            }
            itemsIndexed(filtered) { index, station ->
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
            if (state.value.hasMore && searchQuery.isBlank()) {
                item {
                    androidx.compose.material3.Button(
                        onClick = { vm.loadMore() },
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        enabled = !state.value.loading
                    ) {
                        if (state.value.loading) {
                            androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(24.dp), color = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Text("Load More")
                        }
                    }
                }
            }
        }
    }
}
