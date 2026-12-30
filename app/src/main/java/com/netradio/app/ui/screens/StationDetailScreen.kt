package com.netradio.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.painterResource
import com.netradio.app.R
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.netradio.app.data.Station
import com.netradio.app.data.favouriteKey
import com.netradio.app.store.SettingsStore
import com.netradio.app.store.StationStore
import kotlinx.coroutines.launch

import android.content.Intent
@Composable
fun StationDetailScreen(onPlay: (Station) -> Unit = {}) {
    val station by StationStore.selected.collectAsState()
    val ctx = LocalContext.current
    val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    val s = station ?: return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AsyncImage(
            model = s.favicon,
            contentDescription = null,
            modifier = Modifier.size(128.dp),
            error = painterResource(R.mipmap.ic_launcher),
            placeholder = painterResource(R.mipmap.ic_launcher)
        )
        Text(text = s.name ?: "", style = MaterialTheme.typography.headlineMedium)
        if (!s.country.isNullOrBlank()) Text(text = "Country: ${s.country}", style = MaterialTheme.typography.bodyLarge)
        if (!s.tags.isNullOrBlank()) Text(text = "Tags: ${s.tags}", style = MaterialTheme.typography.bodyMedium)
        if (s.bitrate != null) Text(text = "Bitrate: ${s.bitrate} kbps", style = MaterialTheme.typography.bodyMedium)
        if (!s.codec.isNullOrBlank()) Text(text = "Codec: ${s.codec}", style = MaterialTheme.typography.bodyMedium)
        if (!s.urlResolved.isNullOrBlank()) Text(text = "Stream URL: ${s.urlResolved}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onPlay(s) }) { Text("Play") }
            val isFav = s.favouriteKey()?.let { favs.contains(it) } == true
            Button(onClick = { scope.launch { SettingsStore.toggleFavourite(ctx, s) } }) {
                Text(if (isFav) "Unfavourite" else "Favourite")
            }
            Button(onClick = {
                val shareText = buildString {
                    append(s.name ?: "Station")
                    val url = s.urlResolved ?: s.url
                    if (!url.isNullOrBlank()) append(" - ").append(url)
                }
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                ctx.startActivity(Intent.createChooser(i, "Share station"))
            }) { Text("Share") }
        }
    }
}
