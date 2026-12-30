package com.netradio.app.ui.screens

import android.Manifest
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.Geocoder
import java.util.Locale
import android.widget.Toast
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.netradio.app.data.RadioRepository
import com.netradio.app.data.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.netradio.app.store.SettingsStore
import com.netradio.app.ui.components.StationListItem

data class CountryUiState(
    val results: List<Station> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val currentSearchTerm: String? = null,
    val detectedCountry: String? = null
)

class CountryViewModel(
    private val repository: RadioRepository = RadioRepository()
): ViewModel() {
    private val _ui = MutableStateFlow(CountryUiState())
    val ui: StateFlow<CountryUiState> = _ui.asStateFlow()

    fun loadByCountryCode(code: String, countryName: String? = null) {
        if (_ui.value.currentSearchTerm == code && _ui.value.results.isNotEmpty()) return
        
        viewModelScope.launch(Dispatchers.IO) {
            _ui.value = _ui.value.copy(loading = true, currentSearchTerm = code, detectedCountry = countryName)
            runCatching { repository.stationsByCountry(code) }
                .onSuccess { _ui.value = _ui.value.copy(loading = false, results = it) }
                .onFailure { _ui.value = _ui.value.copy(loading = false, error = it.message) }
        }
    }

    fun loadByCountryName(name: String) {
        if (_ui.value.currentSearchTerm == name && _ui.value.results.isNotEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            _ui.value = _ui.value.copy(loading = true, currentSearchTerm = name, detectedCountry = null)
            runCatching { repository.stationsByCountryName(name) }
                .onSuccess { _ui.value = _ui.value.copy(loading = false, results = it) }
                .onFailure { _ui.value = _ui.value.copy(loading = false, error = it.message) }
        }
    }
}

@Composable
fun CountryStationsScreen(onPlay: (Station) -> Unit = {}, onOpenDetail: (Station) -> Unit = {}) {
    val vm: CountryViewModel = viewModel()
    val state = vm.ui.collectAsState()
    val ctx = LocalContext.current
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    
    var hasPermission by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") } // Used for filtering results
    var countryInput by remember { mutableStateOf("") } // Used for searching new country
    
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        hasPermission = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

    LaunchedEffect(Unit) {
        launcher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission && state.value.currentSearchTerm == null && state.value.results.isEmpty()) {
            val loc = getLastKnownLocation(ctx)
            if (loc != null) {
                runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        Geocoder(ctx, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1) { addresses ->
                            if (addresses.isNotEmpty()) {
                                val a = addresses[0]
                                a.countryCode?.let { code ->
                                    vm.loadByCountryCode(code, a.countryName)
                                }
                            }
                        }
                    } else {
                        val addresses = withContext(Dispatchers.IO) {
                            try {
                                @Suppress("DEPRECATION")
                                Geocoder(ctx, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)
                            } catch (e: Exception) { null }
                        }
                        if (!addresses.isNullOrEmpty()) {
                            val a = addresses[0]
                            a.countryCode?.let { code ->
                                vm.loadByCountryCode(code, a.countryName)
                            }
                        }
                    }
                }
            }
        }
    }

    val prioritized = state.value.results
    val filtered = if (searchQuery.isBlank()) prioritized else prioritized.filter { 
        it.name?.contains(searchQuery, ignoreCase = true) == true || 
        it.tags?.contains(searchQuery, ignoreCase = true) == true
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (state.value.loading) {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        
        // Search Bar for Country
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = countryInput,
                onValueChange = { countryInput = it },
                modifier = Modifier.weight(1f),
                label = { Text("Search Country (e.g. France, US)") },
                singleLine = true
            )
            Button(onClick = {
                val input = countryInput.trim()
                if (input.isNotBlank()) {
                    vm.loadByCountryName(input)
                } else {
                    Toast.makeText(ctx, "Please enter a country name", Toast.LENGTH_SHORT).show()
                }
            }) {
                Text("Go")
            }
        }

        if (state.value.currentSearchTerm != null) {
            Text(
                text = "Showing stations for: ${state.value.currentSearchTerm}" + (if (state.value.detectedCountry != null) " (${state.value.detectedCountry})" else ""),
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Filter within results
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            placeholder = { Text("Filter stations...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        
        if (state.value.error != null) {
            Text(text = "Error: ${state.value.error}", modifier = Modifier.padding(16.dp), color = androidx.compose.material3.MaterialTheme.colorScheme.error)
        }

        if (!state.value.loading && filtered.isEmpty() && state.value.error == null) {
            if (state.value.currentSearchTerm == null) {
                Text("Detecting location or enter a country above.", modifier = Modifier.padding(16.dp))
            } else {
                Text("No stations found for this country.", modifier = Modifier.padding(16.dp))
            }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            itemsIndexed(filtered, key = { idx, _ -> idx }) { index, station ->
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

private fun getLastKnownLocation(context: Context): Location? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
    var best: Location? = null
    for (p in providers) {
        try {
            val l = lm.getLastKnownLocation(p) ?: continue
            if (best == null || l.accuracy < best.accuracy) best = l
        } catch (_: Exception) {
        }
    }
    return best
}
