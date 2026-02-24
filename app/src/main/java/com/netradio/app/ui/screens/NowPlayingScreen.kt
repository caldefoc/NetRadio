package com.netradio.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.netradio.app.player.PlayerManager
import coil.compose.AsyncImage
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import com.netradio.app.store.SettingsStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import com.netradio.app.R

import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import android.content.Intent
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextField
import com.netradio.app.data.Station

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(onOpenDetail: (Station) -> Unit = {}) {
    val ctx = LocalContext.current
    val station = PlayerManager.currentStation.collectAsState()
    val isPlaying = PlayerManager.isPlaying.collectAsState()
    val meta = PlayerManager.nowPlaying.collectAsState()
    val error = PlayerManager.error.collectAsState()
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val customLists by SettingsStore.customLists(ctx).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    
    var showAddList by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    if (showAddList && station.value != null) {
        var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        var selectedList by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<SettingsStore.CustomList?>(null) }
        
        AlertDialog(
            onDismissRequest = { showAddList = false },
            confirmButton = { 
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { 
                            selectedList?.let { list ->
                                 station.value?.let { s ->
                                     scope.launch { SettingsStore.addStationToList(ctx, list.id, s) }
                                 }
                            }
                            showAddList = false 
                        },
                        enabled = selectedList != null
                    ) { Text("Add") }

                    TextButton(onClick = { showAddList = false }) { Text("Cancel") }
                }
            },
            dismissButton = null,
            title = { Text("Add to List") },
            text = {
                if (customLists.isEmpty()) {
                    Text("No custom lists created. Go to Settings to create one.")
                } else {
                     ExposedDropdownMenuBox(
                         expanded = expanded,
                         onExpandedChange = { expanded = !expanded }
                     ) {
                         TextField(
                             value = selectedList?.name ?: "Select a list",
                             onValueChange = {},
                             readOnly = true,
                             trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                             colors = ExposedDropdownMenuDefaults.textFieldColors(),
                             modifier = Modifier.menuAnchor().fillMaxWidth()
                         )
                         ExposedDropdownMenu(
                             expanded = expanded,
                             onDismissRequest = { expanded = false }
                         ) {
                             customLists.forEach { list ->
                                 DropdownMenuItem(
                                     text = { Text(list.name) },
                                     onClick = { 
                                         selectedList = list
                                         expanded = false
                                     }
                                 )
                             }
                         }
                     }
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .border(
                width = 4.dp,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFB0BEC5), Color(0xFFECEFF1), Color(0xFFB0BEC5))
                ),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = "Now Playing", style = MaterialTheme.typography.headlineSmall)
        AsyncImage(
            model = station.value?.favicon,
            contentDescription = null,
            modifier = Modifier.size(128.dp),
            error = painterResource(R.mipmap.ic_launcher),
            placeholder = painterResource(R.mipmap.ic_launcher)
        )
        Text(
            text = station.value?.name ?: "No station",
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (!meta.value.isNullOrBlank() && meta.value != station.value?.name) {
            Text(
                text = meta.value ?: "",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
        if (!error.value.isNullOrBlank()) {
            Text(text = error.value ?: "", color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconButton(onClick = { PlayerManager.togglePlayPause() }) {
                Icon(
                    imageVector = if (isPlaying.value) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null
                )
            }
            val favId = station.value?.id ?: station.value?.name ?: station.value?.urlResolved ?: station.value?.url
            val isFav = favId != null && favs.contains(favId)
            IconButton(onClick = {
                station.value?.let { s ->
                    scope.launch { SettingsStore.toggleFavourite(ctx, s) }
                }
            }) {
                Icon(
                    imageVector = if (isFav) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = null
                )
            }
            IconButton(onClick = { PlayerManager.stop(ctx) }) {
                Icon(imageVector = Icons.Default.Stop, contentDescription = null)
            }
        }
        if (station.value != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), modifier = Modifier.padding(top = 16.dp)) {
                IconButton(onClick = { station.value?.let { onOpenDetail(it) } }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Info, contentDescription = "Info")
                        Text("Info", style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = { showAddList = true }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to List")
                        Text("Add", style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = {
                    val s = station.value!!
                    val sendIntent: Intent = Intent().apply {
                        action = Intent.ACTION_SEND
                        putExtra(Intent.EXTRA_TEXT, "Listening to ${s.name} on NetRadio! ${s.urlResolved ?: s.url}")
                        type = "text/plain"
                    }
                    val shareIntent = Intent.createChooser(sendIntent, null)
                    ctx.startActivity(shareIntent)
                }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Share, contentDescription = "Share")
                        Text("Share", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
