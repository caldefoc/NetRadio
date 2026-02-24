package com.netradio.app.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun StationsScreen(
    onOpenPopular: () -> Unit = {},
    onOpenNearby: () -> Unit = {},
    onOpenGenres: () -> Unit = {},
    onOpenFavourites: () -> Unit = {},
    onOpenRecents: () -> Unit = {},
    onOpenAddByUrl: () -> Unit = {}
) {
    val itemsState = remember { listOf("Popular", "Country", "Genres", "Favourites", "Recents", "Add by URL") }
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        items(itemsState) { item ->
            val (click, icon) = when (item) {
                "Popular" -> onOpenPopular to Icons.Filled.Star
                "Country" -> onOpenNearby to Icons.Filled.Public
                "Genres" -> onOpenGenres to Icons.Filled.Category
                "Favourites" -> onOpenFavourites to Icons.Filled.Favorite
                "Recents" -> onOpenRecents to Icons.Filled.History
                else -> onOpenAddByUrl to Icons.Filled.AddLink
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable { click() },
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                ListItem(
                    headlineContent = { Text(item, style = MaterialTheme.typography.titleMedium) },
                    leadingContent = { Icon(imageVector = icon, contentDescription = null) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent
                    )
                )
            }
        }
    }
}
