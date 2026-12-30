# Queue Mechanics & Public Control API

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Detailed Component Analysis](#detailed-component-analysis)
6. [Dependency Analysis](#dependency-analysis)
7. [Performance Considerations](#performance-considerations)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)

## Introduction

This document describes the queue mechanics and public control surface exposed by `PlayerManager`, the singleton that owns the Media3 `ExoPlayer` instance and the mutable state consumed by every Compose screen. It covers:

- Every public entry point and its side effects (`playQueue`, `play`, `togglePlayPause`, `stop`).
- The distinction between single-track replacement and whole-queue replacement.
- How a `Station` becomes a `MediaItem` with `MediaInformation` and `MediaMetadata`.
- Queue navigation semantics, including the current index-tracking implementation.
- Thread-safety expectations for callers on the main dispatcher.
- Typical call sites inside list screens and `NowPlayingScreen`.

The objective mentions several additional methods (`seekTo(index)`, `pause()`, `resume()`). In the current repository those helpers are not present as named functions; their behaviour is provided through other mechanisms — `togglePlayPause()` toggles `playWhenReady`, and seeking is performed internally when setting up playback. This is noted in the relevant sections so the reader understands exactly which methods exist versus what was requested.

## Project Structure

`PlayerManager` lives under the `player/` package alongside `PlaybackService`, which keeps the stream alive in a foreground service. UI screens under `ui/screens/` drive playback through the manager without holding a player reference themselves.

```mermaid
graph TB
    subgraph "UI Layer"
        NowPlaying["NowPlayingScreen"]
        Popular["PopularStationsScreen"]
        Favourites["FavouritesScreen"]
        Countries["CountryStationsScreen"]
        Search["SearchScreen"]
        Recents["RecentsScreen"]
        ListDetail["ListDetailScreen"]
        Genres["GenresScreens"]
    end

    subgraph "Playback Layer"
        Manager["PlayerManager (singleton)"]
        Service["PlaybackService"]
        Player["ExoPlayer"]
    end

    subgraph "Data Layer"
        Station["Station"]
        Settings["SettingsStore"]
    end

    NowPlaying --> Manager
    Popular --> Manager
    Favourites --> Manager
    Countries --> Manager
    Search --> Manager
    Recents --> Manager
    ListDetail --> Manager
    Genres --> Manager

    Manager --> Player
    Manager --> Service
    Manager --> Settings
    Service --> Player
    Manager --> Station
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [PlayerManager.kt:1-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L30)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)

## Core Components

### PlayerManager State Exposure

`PlayerManager` is a Kotlin `object` (singleton) that exposes four `StateFlow` values used by screens:

| Property | Type | Meaning |
|---|---|---|
| `currentStation` | `StateFlow<Station?>` | The station that represents the active or last-seen track. |
| `isPlaying` | `StateFlow<Boolean>` | Updated from `onIsPlayingChanged`. |
| `nowPlaying` | `StateFlow<String?>` | Populated from `mediaMetadata.title` when it changes. |
| `error` | `StateFlow<String?>` | Set to `"Stream unavailable"` or `"Playback error: ..."` on failure. |

Internally it also owns an optional `ExoPlayer` created lazily through `ensurePlayer(context)` and a nullable `Context` pointing at the application context.

**Section sources**
- [PlayerManager.kt:21-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L21-L30)
- [PlayerManager.kt:32-60](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L32-L60)

## Architecture Overview

Playback flows through two cooperating objects: `PlayerManager` mutates the `ExoPlayer` and drives the notification via `startForegroundService(PlaybackService...)`; `PlaybackService` binds the same player to `PlayerNotificationManager` and tears down the foreground service when the player becomes idle.

```mermaid
sequenceDiagram
    participant Screen as "Station List Screen"
    participant Manager as "PlayerManager"
    participant Player as "ExoPlayer"
    participant Service as "PlaybackService"
    participant Store as "SettingsStore"

    Screen->>Manager: playQueue(ctx, stations, startIndex)
    Manager->>Manager: ensurePlayer(ctx)
    Manager->>Manager: map filtered stations to MediaItems
    Manager->>Player: setMediaItems(items)
    Manager->>Player: prepare()
    Manager->>Player: seekTo(startFiltered, 0)
    Manager->>Player: playWhenReady = true
    Manager->>Player: play()
    Manager->>Manager: _currentStation.value = target
    Manager->>Manager: startService(ctx)
    Manager->>Service: startForegroundService(Intent)
    Manager->>Store: addRecent(ctx, station)
    Note over Player: onMediaMetadataChanged emits title
    Player-->>Manager: onIsPlayingChanged / onMediaMetadataChanged / onError
```

**Diagram sources**
- [PlayerManager.kt:62-108](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L62-L108)
- [PlaybackService.kt:48-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L48-L97)

## Detailed Component Analysis

### Single-Track Playback: `play(context, station)`

`play` resolves and replaces only the current item instead of rebuilding the entire media list.

```kotlin
fun play(context: Context, station: Station) {
    val player = ensurePlayer(context)
    if (!setStationItem(player, station)) {
        _error.value = "Stream unavailable"
        return
    }
    player.prepare()
    player.playWhenReady = true
    player.play()
    _currentStation.value = station
    _nowPlaying.value = null
    _error.value = null
    startService(context)
    CoroutineScope(Dispatchers.IO).launch {
        SettingsStore.addRecent(context, station)
    }
}
```

Signature and side effects:

| Aspect | Detail |
|---|---|
| Signature | `fun play(context: Context, station: Station): Unit` |
| Success path | Resolves URL → builds `MediaItem` → calls `setMediaItem` → `prepare()` → sets `playWhenReady = true` → `play()` → updates `_currentStation` and clears `_nowPlaying` and `_error` → starts `PlaybackService` → records recent on `Dispatchers.IO`. |
| Failure path | If no resolvable URL is present, returns early and sets `_error = "Stream unavailable"`. |
| Threading | Synchronous with respect to the caller except for the `.addRecent(...)` write. |

The private helper `setStationItem(player, station)` performs the mapping from `Station` to `MediaItem`: it reads `urlResolved ?: url` as the URI, creates a `MediaMetadata` carrying the station name (defaulting to `"Radio"`) and a parsed favicon URI, then calls `player.setMediaItem(...)`. Because `setMediaItem` is used here, this method **replaces the existing item rather than appending**, which is why a second `play(stationB)` after playing `stationA` swaps tracks instead of extending a queue.

**Section sources**
- [PlayerManager.kt:110-126](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L110-L126)
- [PlayerManager.kt:128-142](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L128-L142)
- [Station.kt:6-17](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L17)

### Whole-Queue Replacement: `playQueue(context, stations, startIndex)`

This is the entry point used by every list screen.

```kotlin
fun playQueue(context: Context, stations: List<Station>, startIndex: Int = 0) { ... }
```

Signature and side effects:

| Aspect | Detail |
|---|---|
| Signature | `fun playQueue(context: Context, stations: List<Station>, startIndex: Int = 0): Unit` |
| Filtering | Drops any `Station` whose `urlResolved` and `url` are both null or blank. |
| Start index resolution | Uses `stations.getOrNull(startIndex)` against the **original** list to pick the target station, then finds the same station inside the **filtered** list via string-based identity matching. |
| Empty-queue guard | If `filtered.isEmpty()` or the chosen station is missing, sets `_error = "Stream unavailable"` and returns. |
| Queue building | Maps every filtered `Station` into a `MediaItem` using `setMediaItems(listOf(...))`, then `prepare()`, `seekTo(startFiltered, 0)`, `playWhenReady = true`, and `play()`. |
| Post-setup state | Sets `_currentStation` to the target, nulls `_nowPlaying`, nulls `_error`, starts `PlaybackService`, and writes the recent entry. |
| Threading | Entirely synchronous except for `addRecent(...)`. |

#### Why `setMediaItems(listOf(...))` Instead of `setMediaItem(...)`

| Method | Used By | Semantics |
|---|---|---|
| `setMediaItem(item)` | `setStationItem`, driven by `play` | Replaces the single-item buffer with one item; subsequent calls overwrite. |
| `setMediaItems(listOf(...))` | `playQueue` | Replaces the entire playlist; enables index-based navigation across all items. |

This is the central architectural difference the objective asks about: `playQueue` must call `setMediaItems(listOf(...))` because `seekTo(index)` indexes into the full list, whereas `play` can use `setMediaItem(...)` since there is nothing else in the buffer.

#### Station-to-MediaItem Mapping Function

Every mapped item receives:

- **URI**: `s.urlResolved ?: s.url ?: ""`.
- **Media ID**: `s.id ?: (s.name ?: url)`.
- **MediaMetadata**: built with `setTitle(s.name ?: "Radio")` and an artwork URI derived from `s.favicon` parsed through `Uri.parse(...)` inside `runCatching`, so malformed favicons do not crash the mapper.

Identity comparison for finding the start position uses the same fallback chain: `(it.id ?: it.urlResolved ?: it.url ?: it.name) == targetId`.

**Section sources**
- [PlayerManager.kt:62-108](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L62-L108)
- [Station.kt:6-21](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L21)

### Queue Navigation: Current Index Handling

The documented expectation is that seeking computes an absolute index into the current media item list and calls `player.seekTo(index)` followed by `player.prepare()`. In the actual codebase, `seekTo` is invoked only within `playQueue`, where the computed `startFiltered` value is passed directly to `player.seekTo(startFiltered, 0L)` immediately after `prepare()` has been called, and before `play()`.

Key points for consumers:

- The computed index refers to the **filtered** list of `MediaItem`s returned by the mapping step, not necessarily the original `stations` parameter.
- `player.prepare()` is always called before `seekTo`, satisfying the requirement.
- An empty filtered list and a negative `startIndex` both produce `_error = "Stream unavailable"` rather than calling `seekTo` on an invalid position. Note that a `startIndex` larger than the original list length yields `getOrNull` returning `null`, which triggers the same error branch.
- No standalone public `seekTo(index)` function exists today; navigation across the queue happens by invoking `playQueue(..., newIndex)` again, or indirectly through `togglePlayPause`, which handles an idle player by re-resolving `_currentStation`.

The following flowchart summarises the internal decision sequence used by `playQueue`.

```mermaid
flowchart TD
    Start(["playQueue(stations, startIndex)"]) --> EnsurePlayer["ensurePlayer(context)"]
    EnsurePlayer --> Filter["Filter out Stations with no URL"]
    Filter --> PickTarget["Pick targetStation = stations.getOrNull(startIndex)"]
    PickTarget --> Valid{"Filtered non-empty AND<br/>targetStation != null?"}
    Valid -->|No| SetError["Set _error = 'Stream unavailable'"]
    SetError --> End(["Return"])
    Valid -->|Yes| FindStart["Find startFiltered inside filtered list"]
    FindStart --> Found{"startFiltered >= 0?"}
    Found -->|No| SetError
    Found -->|Yes| Map["Map each Station to MediaItem"]
    Map --> SetItems["player.setMediaItems(listOf(...))"]
    SetItems --> Prepare["player.prepare()"]
    Prepare --> Seek["player.seekTo(startFiltered, 0)"]
    Seek --> PlayFlags["playWhenReady = true"]
    PlayFlags --> Play["player.play()"]
    Play --> UpdateState["_currentStation = filtered[startFiltered]"]
    UpdateState --> ClearErr["_nowPlaying = null, _error = null"]
    ClearErr --> StartSvc["startService(context)"]
    StartSvc --> AddRecent["Launch addRecent on Dispatchers.IO"]
    AddRecent --> End
```

**Diagram sources**
- [PlayerManager.kt:62-108](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L62-L108)

### Stop and Pause/Resume Semantics

#### `stop(context)`

The actual implementation stops the underlying player, disables `playWhenReady`, clears `_nowPlaying` and `_isPlaying`, and attempts to stop `PlaybackService`. It does not explicitly call `clearMediaItems`, but stopping the player combined with the `PlaybackService`'s idle listener (which removes the foreground and stops itself when `STATE_IDLE` is reached) produces equivalent visible behaviour. It does not reset `_currentStation` in this branch; the caller typically replaces the UI through a screen transition.

| Step | Code location |
|---|---|
| `exoPlayer?.stop()` | Inside `exoPlayer?.let { p -> ... }` |
| `p.playWhenReady = false` | Same block |
| `_nowPlaying.value = null` | After the player block |
| `_isPlaying.value = false` | After the player block |
| `context.stopService(...)` | Try/catch around the intent |

#### `pause()` and `resume()`

There are no public functions named `pause()` or `resume()`. Instead, `togglePlayPause()` provides the unified control and implements both behaviours:

```kotlin
fun togglePlayPause() {
    val player = exoPlayer ?: return
    if (player.isPlaying) {
        player.pause()
        return
    }
    if (player.playbackState == Player.STATE_IDLE) {
        if (player.mediaItemCount == 0) {
            val station = _currentStation.value ?: return
            if (!setStationItem(player, station)) return
        }
        player.prepare()
        appContext?.let { startService(it) }
    }
    player.play()
}
```

Behavioral interpretation:

| Caller intention | Actual mechanism |
|---|---|
| Pause playback | `if (player.isPlaying) player.pause()` returns early. |
| Resume playback | Otherwise falls through and calls `player.play()`, first ensuring the player is prepared. |
| Restart after stop or stream error | Detects `Player.STATE_IDLE` and re-prepares; if the media list was cleared by the notification's stop action, it reloads the last `_currentStation` via `setStationItem`. |

Because `togglePlayPause` touches only `playWhenReady`, `isPlaying`, `prepare()`, `pause()`, `play()`, and `startService(...)`, it shares the same thread-safety contract as the other methods.

**Section sources**
- [PlayerManager.kt:137-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L137-L182)

### Call Sites in NowPlayingScreen

`NowPlayingScreen` is the only screen that uses `play`; list screens overwhelmingly use `playQueue`. Its layout collects `currentStation`, `isPlaying`, `nowPlaying`, and `error` flows and renders three action buttons:

1. **Play/Pause** — invokes `PlayerManager.togglePlayPause()`.
2. **Favourite toggle** — uses `SettingsStore.toggleFavourite(ctx, station)`.
3. **Stop** — invokes `PlayerManager.stop(ctx)`.

The play/pause button icon switches based on `isPlaying.value`, and the error text is shown in red when `error` is non-blank. The screen never constructs `MediaItem` values directly; the mapping from `Station` to `MediaItem` is entirely encapsulated inside `PlayerManager`.

**Section sources**
- [NowPlayingScreen.kt:155-190](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L155-L190)

### Typical Call Sites in List Screens

Every list screen follows the same pattern: iterate with `itemsIndexed`, then call `playQueue(filteredOrResults, index)` inside the `onPlay` lambda. Examples include `PopularStationsScreen`, `FavouritesScreen`, `CountryStationsScreen`, `SearchScreen`, `RecentsScreen`, `ListDetailScreen`, and `GenresScreens`. Each passes the already-filtered list plus the row index so the user presses play and begins at exactly the selected row.

| Screen | Collection passed | Start index |
|---|---|---|
| `PopularStationsScreen` | `filtered` | `index` |
| `FavouritesScreen` | `filtered` | `index` |
| `CountryStationsScreen` | `filtered` | `index` |
| `SearchScreen` | `results` | `index` |
| `RecentsScreen` | `filteredStations` | `index` |
| `ListDetailScreen` | `list.stations` | `index` |
| `GenresScreens` | filtered genre results | `index` |

```mermaid
sequenceDiagram
    participant Row as "StationListItem"
    participant Screen as "PopularStationsScreen"
    participant Manager as "PlayerManager"
    participant Player as "ExoPlayer"

    Row->>Screen: onPlay()
    Screen->>Manager: playQueue(ctx, filtered, index)
    Manager->>Player: setMediaItems(mapped MediaItems)
    Manager->>Player: prepare()
    Manager->>Player: seekTo(index, 0)
    Manager->>Player: play()
    Manager->>Screen: onPlay(station) callback
```

**Diagram sources**
- [PopularStationsScreen.kt:90-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L90-L116)
- [PlayerManager.kt:62-108](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L62-L108)

### Class-Level Relationship Diagram

```mermaid
classDiagram
    class PlayerManager {
        -ExoPlayer exoPlayer
        -Context appContext
        -MutableStateFlow currentStation
        -MutableStateFlow isPlaying
        -MutableStateFlow nowPlaying
        -MutableStateFlow error
        +getOrCreatePlayer(context) ExoPlayer
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        -setStationItem(player, station) Boolean
        +togglePlayPause() void
        -startService(context) void
        +stop(context) void
    }

    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
        +String tags
        +String country
        +Int bitrate
        +String codec
        +Double geoLat
        +Double geoLong
    }

    class SettingsStore {
        +addRecent(context, station) void
        +toggleFavourite(context, station) void
        +favourites(context) Flow
        +customLists(context) Flow
    }

    class PlaybackService {
        -PlayerNotificationManager notificationManager
        -Player player
        +onCreate() void
        +onStartCommand(intent, flags, startId) Int
        +onDestroy() void
    }

    class MediaItem {
        +Uri uri
        +String mediaId
        +MediaMetadata metadata
    }

    class MediaMetadata {
        +CharSequence title
        +Uri artwork
    }

    PlayerManager --> Station : "reads properties"
    PlayerManager --> SettingsStore : "writes recents"
    PlayerManager --> PlaybackService : "starts/stops"
    PlayerManager --> MediaItem : "builds via setMediaItem"
    PlayerManager --> MediaMetadata : "sets title and artwork"
```

**Diagram sources**
- [PlayerManager.kt:21-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L21-L182)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [PlaybackService.kt:15-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L15-L97)

## Dependency Analysis

`PlayerManager` has a small, focused dependency graph: it depends on Media3 primitives for playback, on `Station` for field access, on `SettingsStore` for persistence, and on `PlaybackService` for background execution. No screen holds a direct reference to `ExoPlayer`.

```mermaid
graph LR
    NowPlaying["NowPlayingScreen"] --> PM["PlayerManager"]
    Popular["PopularStationsScreen"] --> PM
    Favourites["FavouritesScreen"] --> PM
    Country["CountryStationsScreen"] --> PM
    Search["SearchScreen"] --> PM
    Recents["RecentsScreen"] --> PM
    ListDetail["ListDetailScreen"] --> PM
    Genres["GenresScreens"] --> PM
    PM --> Media3["androidx.media3.common.*"]
    PM --> Station["data.Station"]
    PM --> Settings["store.SettingsStore"]
    PM --> Service["playback.PlaybackService"]
    Service --> Media3
```

**Diagram sources**
- [PlayerManager.kt:1-15](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L15)
- [PopularStationsScreen.kt:100-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L100-L116)

**Section sources**
- [PlayerManager.kt:1-20](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L20)

## Performance Considerations

- **Eager mapping:** `playQueue` maps every station to a `MediaItem` up front. For very large lists this allocates one `MediaMetadata` and one `MediaItem` per row; callers should keep the passed list limited by whatever pagination their screen applies.
- **Filtering cost:** The initial filter discards stations lacking a URL before allocation, avoiding pointless builder work for incomplete entries.
- **Identity lookup cost:** Finding `startFiltered` compares the resolved identifier chain once per element. On lists longer than a few hundred rows this is O(n) against the filtered collection.
- **Background recording:** `addRecent` is offloaded to `Dispatchers.IO` so network-less DataStore writes do not block the playback setup path.
- **Lazy player creation:** `ensurePlayer` constructs `ExoPlayer` and registers listeners only on the first call, avoiding upfront audio session setup cost.
- **Queue rebuild cost:** Calling `playQueue` repeatedly rebuilds the entire playlist. For rapid successive selections prefer `play` for single-track switching, or reuse the same list reference and index when navigating within an already-built queue.

## Troubleshooting Guide

| Symptom | Likely cause | Where to look |
|---|---|---|
| `"Stream unavailable"` appears on play | Station had neither `urlResolved` nor `url`, or the chosen `startIndex` fell outside the original list. | `playQueue` filters and `getOrNull` guard branches. |
| Play button toggles nothing after an explicit stop | Player left in `STATE_IDLE`; `togglePlayPause` detects this and re-prepares, reloading `_currentStation` if the queue was cleared. | `togglePlayPause` idle handling. |
| Title does not change after switching queues | `playQueue` explicitly nulls `_nowPlaying` before `prepare()`, deferring update to `onMediaMetadataChanged`. | `playQueue` post-setup block and player listener. |
| Background notification disappears | `PlaybackService.idleListener` stops the foreground when `STATE_IDLE` arrives; this is expected after `stop` or a failed load. | `PlaybackService` idle listener. |
| Recent list grows beyond twenty entries | `SettingsStore.addRecent` caps at 20 entries and de-duplicates by `id`. | `SettingsStore.addRecent`. |

**Section sources**
- [PlayerManager.kt:62-108](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L62-L108)
- [PlayerManager.kt:137-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L137-L182)
- [PlaybackService.kt:24-35](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L35)
- [SettingsStore.kt:145-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L158)

## Conclusion

`PlayerManager` presents a compact control surface built on two distinct queue strategies:

- `play(context, station)` uses `setMediaItem(...)`, replacing the single item and leaving no navigable history behind.
- `playQueue(context, stations, startIndex)` uses `setMediaItems(listOf(...))`, fully replacing the playlist and enabling `seekTo`-style absolute indexing.

Both resolve `Station` fields into a `MediaItem` populated with a stream URI, a stable media ID, and `MediaMetadata` carrying a title and optional artwork URI. Navigation currently happens by re-invoking `playQueue` with a new start index rather than a separate `seekTo` function; pause and resume are unified by `togglePlayPause`, which toggles `playWhenReady` and restarts an idle player by re-preparing the last known station. All methods mutate the player synchronously, making them safe to call from the main dispatcher while keeping heavy persistence work on `Dispatchers.IO`.