package com.netradio.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.netradio.app.data.Station
import com.netradio.app.store.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun AddByUrlScreen(onPlay: (Station) -> Unit = {}) {
    val name = remember { mutableStateOf("") }
    val url = remember { mutableStateOf("") }
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = name.value,
            onValueChange = { name.value = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Name (optional)") }
        )
        OutlinedTextField(
            value = url.value,
            onValueChange = { url.value = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Stream URL") }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (url.value.isNotBlank()) {
                        val s = Station(
                            id = url.value,
                            name = name.value.ifBlank { url.value },
                            urlResolved = url.value,
                            url = url.value
                        )
                        onPlay(s)
                    } else {
                        Toast.makeText(ctx, "Please enter station details", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Play") }
            Button(
                onClick = {
                    if (url.value.isNotBlank()) {
                        val s = Station(
                            id = url.value,
                            name = name.value.ifBlank { url.value },
                            urlResolved = url.value,
                            url = url.value
                        )
                        scope.launch {
                            SettingsStore.toggleFavourite(ctx, s)
                        }
                    } else {
                        Toast.makeText(ctx, "Please enter station details", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Fav") }
            Button(
                onClick = {
                    if (url.value.isNotBlank()) {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.value))
                        ctx.startActivity(intent)
                    } else {
                        Toast.makeText(ctx, "Please enter station details", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Link") }
        }
    }
}
