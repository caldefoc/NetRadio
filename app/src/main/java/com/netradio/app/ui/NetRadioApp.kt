package com.netradio.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.netradio.app.R
import com.netradio.app.data.Station
import com.netradio.app.player.PlayerManager
import com.netradio.app.ui.screens.NowPlayingScreen
import com.netradio.app.ui.screens.SearchScreen
import com.netradio.app.ui.screens.SettingsScreen
import com.netradio.app.ui.screens.StationsScreen
import com.netradio.app.ui.screens.PopularStationsScreen
import com.netradio.app.ui.screens.GenresScreen
import com.netradio.app.ui.screens.TagStationsScreen
import com.netradio.app.ui.screens.StationDetailScreen
import com.netradio.app.store.StationStore
import com.netradio.app.ui.screens.FavouritesScreen
import com.netradio.app.ui.screens.RecentsScreen
import com.netradio.app.ui.screens.AddByUrlScreen
import com.netradio.app.ui.screens.ListDetailScreen
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import android.app.Activity
import androidx.core.view.WindowCompat
import androidx.compose.runtime.SideEffect
import com.netradio.app.ui.SplashScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.colorResource

enum class RootDestination(val route: String, val labelRes: Int) {
    NowPlaying("now_playing", R.string.nav_now_playing),
    Stations("stations", R.string.nav_stations),
    Search("search", R.string.nav_search),
    Favourites("favourites_root", R.string.nav_favourites),
    Recents("recents_root", R.string.nav_recents),
    Settings("settings", R.string.nav_settings)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun NetRadioApp() {
    var showSplash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2000)
        showSplash = false
    }

    if (showSplash) {
        SplashScreen()
        return
    }

    val navController = rememberNavController()
    val ctx = LocalContext.current
    val view = LocalView.current
    val statusBarColor = MaterialTheme.colorScheme.primaryContainer
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = statusBarColor.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDark
        }
    }
    // Request notification permission for Android 13+
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { }
        LaunchedEffect(Unit) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val destinations = listOf(
        RootDestination.NowPlaying,
        RootDestination.Stations,
        RootDestination.Search,
        RootDestination.Favourites,
        RootDestination.Recents,
        RootDestination.Settings
    )
    Scaffold(
        topBar = {
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = backStackEntry?.destination
            val currentLabelRes = destinations.firstOrNull { dest ->
                currentDestination.isTopDestinationInHierarchy(dest)
            }?.labelRes ?: R.string.nav_now_playing
            
            val titleText = when (currentDestination?.route) {
                RootDestination.NowPlaying.route -> stringResource(R.string.title_now_playing)
                "popular" -> "Popular"
                "country" -> "Country"
                "genres" -> "Genres"
                "favourites" -> "Favourites"
                "recents" -> "Recents"
                "add_by_url" -> "Add URL"
                "station_detail" -> "Station Detail"
                "list_detail/{listId}" -> "Custom List"
                "tag/{tag}" -> {
                     val tag = backStackEntry?.arguments?.getString("tag") ?: ""
                     try {
                         java.net.URLDecoder.decode(tag, "UTF-8")
                     } catch (e: Exception) {
                         tag
                     }
                }
                else -> stringResource(id = currentLabelRes)
            }

            TopAppBar(
                title = {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.mipmap.ic_launcher),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp).clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(text = titleText)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        bottomBar = {
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = backStackEntry?.destination
            Column {
                val st = PlayerManager.currentStation.collectAsState()
                val isPlaying = PlayerManager.isPlaying.collectAsState()
                val isNowPlaying = currentDestination?.route == RootDestination.NowPlaying.route
                if (st.value != null && !isNowPlaying) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp)
                            ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .clickable { navController.navigate(RootDestination.NowPlaying.route) },
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                text = st.value?.name ?: "",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { PlayerManager.togglePlayPause() }) {
                                Icon(
                                    imageVector = if (isPlaying.value) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null
                                )
                            }
                            IconButton(onClick = { PlayerManager.stop(ctx) }) {
                                Icon(imageVector = Icons.Filled.Stop, contentDescription = null)
                            }
                        }
                    }
                }
                NavigationBar(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer) {
                destinations.forEach { dest ->
                    val selected = currentDestination.isTopDestinationInHierarchy(dest)
                    val icon = when (dest) {
                        RootDestination.NowPlaying -> Icons.Filled.Star
                        RootDestination.Stations -> Icons.Filled.Tune
                        RootDestination.Search -> Icons.Filled.Search
                        RootDestination.Favourites -> Icons.Filled.Favorite
                        RootDestination.Recents -> Icons.Filled.History
                        RootDestination.Settings -> Icons.Filled.Settings
                    }
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (dest == RootDestination.Stations) {
                                // For Stations, clear back stack up to root and do not save state
                                // This ensures clicking "Stations" always goes to the main list
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { 
                                        saveState = false 
                                    }
                                    launchSingleTop = true
                                    restoreState = false
                                }
                            } else {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { 
                                        saveState = true 
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        // Six destinations leave ~50dp per label after item padding; let the
                        // label overflow centred instead of wrapping or clipping mid-word.
                        label = {
                            Text(
                                text = stringResource(id = dest.labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.wrapContentWidth(unbounded = true, align = androidx.compose.ui.Alignment.CenterHorizontally)
                            )
                        }
                    )
                }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = RootDestination.NowPlaying.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(RootDestination.NowPlaying.route) { 
                NowPlayingScreen(
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable(RootDestination.Stations.route) {
                StationsScreen(
                    onOpenPopular = { navController.navigate("popular") },
                    onOpenNearby = { navController.navigate("country") },
                    onOpenGenres = { navController.navigate("genres") },
                    onOpenFavourites = { navController.navigate("favourites") },
                    onOpenRecents = { navController.navigate("recents") },
                    onOpenAddByUrl = { navController.navigate("add_by_url") }
                )
            }
            composable(RootDestination.Search.route) {
                SearchScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable(RootDestination.Settings.route) { 
                SettingsScreen(
                    onOpenList = { listId -> navController.navigate("list_detail/$listId") }
                )
            }
            composable("list_detail/{listId}") { backStackEntry ->
                val listId = backStackEntry.arguments?.getString("listId") ?: ""
                ListDetailScreen(
                    listId = listId,
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable(RootDestination.Favourites.route) {
                FavouritesScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable(RootDestination.Recents.route) {
                RecentsScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable("popular") {
                PopularStationsScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable("country") {
                com.netradio.app.ui.screens.CountryStationsScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable("genres") {
                GenresScreen(
                    onSelect = { tag ->
                        val encoded = java.net.URLEncoder.encode(tag, java.nio.charset.StandardCharsets.UTF_8.toString())
                        navController.navigate("tag/$encoded")
                    }
                )
            }
            composable("tag/{tag}") { backStackEntry ->
                val tag = backStackEntry.arguments?.getString("tag") ?: ""
                TagStationsScreen(
                    tag = tag,
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable("favourites") {
                FavouritesScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable("recents") {
                RecentsScreen(
                    onPlay = { _ ->
                        navController.navigate(RootDestination.NowPlaying.route)
                    },
                    onOpenDetail = { station ->
                        StationStore.select(station)
                        navController.navigate("station_detail")
                    }
                )
            }
            composable("add_by_url") {
                AddByUrlScreen(
                    onPlay = { station ->
                        PlayerManager.play(ctx, station)
                        navController.navigate(RootDestination.NowPlaying.route)
                    }
                )
            }
            composable("station_detail") {
                StationDetailScreen(
                    onPlay = { station ->
                        PlayerManager.play(ctx, station)
                        navController.navigate(RootDestination.NowPlaying.route)
                    }
                )
            }
        }
    }
}

private fun NavDestination?.isTopDestinationInHierarchy(destination: RootDestination)
    = this?.hierarchy?.any { it.route == destination.route } == true
