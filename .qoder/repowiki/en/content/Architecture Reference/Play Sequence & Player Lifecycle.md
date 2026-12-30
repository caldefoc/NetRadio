# Play Sequence & Player Lifecycle

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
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
This document explains how NetRadio starts playback, owns its ExoPlayer instance, keeps the foreground service alive during streaming, exposes play state to Compose UI, and cleans up resources on stop. It focuses on:

- The single-process `ExoPlayer` ownership model held by `PlayerManager`.
- The ordered start sequence for `play` and `playQueue`.
- The role of `PlaybackService` and `PlayerNotificationManager`.
- State transitions between Idle, Preparing, Playing, Paused, Error, and back to Idle.
- The special recovery behavior of `togglePlayPause`.
- The cleanup responsibilities in `onDestroy`.

The goal is to make the complete lifecycle visible without requiring deep knowledge of Media3 internals.

## Project Structure
Playback-related code lives under three small packages:

- `com.netradio.app.player`: singleton `PlayerManager` that constructs and owns `ExoPlayer`, builds `MediaItem`s from `Station`, and exposes `StateFlow`s.
- `com.netradio.app.playback`: `PlaybackService` running in the foreground with a notification and an idle listener.
- `com.netradio.app.store`: `SettingsStore.addRecent(...)` used off the main thread after starting playback.
- UI screens call into `PlayerManager` to play, queue, toggle, and stop.

```mermaid
graph TB
    Screen["UI Screens<br/>NetRadioApp, NowPlayingScreen,<br/>SearchScreen, CountryStationsScreen, FavouritesScreen,<br/>ListDetailScreen"]
    Manager["PlayerManager<br/>single ExoPlayer + StateFlows"]
    Service["PlaybackService<br/>foreground service + notification"]
    Settings["SettingsStore.addRecent"]
    Data["Station<br/>id, name, url, urlResolved, favicon"]

    Screen --> Manager
    Manager --> Data
    Manager --> Service
    Manager --> Settings
    Service --> Manager
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)

## Core Components

### PlayerManager
`PlayerManager` is the only component that creates and holds the application-wide `ExoPlayer`:

- `ensurePlayer(context)` lazily creates one `ExoPlayer`, sets `AudioAttributes.MUSIC` plus `USAGE_MEDIA`, attaches a `Player.Listener`, and returns it. A second call reuses the same instance.
- `setStationItem(player, station)` builds one `MediaItem` from `urlResolved` or `url`, attaches `MediaMetadata.title` and optional artwork from `favicon`, and calls `setMediaItem(...)`.
- `play(context, station)` calls `setStationItem`, then `prepare()`, sets `playWhenReady = true`, calls `play()`, updates current state flows, starts the foreground service, and records the recent station on `Dispatchers.IO`.
- `playQueue(context, stations, startIndex)` filters out entries without resolvable URLs, finds the matching start item by id/name/url chain, builds all `MediaItem`s, calls `setMediaItems(...)`, `prepare()`, `seekTo(...)`, sets `playWhenReady = true`, calls `play()`, then starts the service and writes the recent entry off the main thread. Errors are written to `_error` instead of crashing.
- `togglePlayPause()` resumes when the player is `STATE_IDLE` with zero items by reloading the current station through `setStationItem`, preparing, restarting the service, and finally calling `play()`. Otherwise it toggles `isPlaying`.
- `stop(context)` calls `stop()` and disables `playWhenReady`, clears `_nowPlaying` and `_isPlaying`, and stops the foreground service.

**Section sources**
- [PlayerManager.kt:22-36](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L22-L36)
- [PlayerManager.kt:38-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L70)
- [PlayerManager.kt:72-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L122)
- [PlayerManager.kt:124-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L124-L145)
- [PlayerManager.kt:147-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L147-L160)
- [PlayerManager.kt:162-180](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L162-L180)

### PlaybackService
`PlaybackService` runs as a foreground Android service and connects to the same `ExoPlayer` owned by `PlayerManager`:

- On `onCreate`, it creates a low-importance notification channel, obtains the `ExoPlayer` via `PlayerManager.getOrCreatePlayer(this)`, adds `idleListener`, builds a `PlayerNotificationManager`, binds it to the player, and calls `startForeground`.
- `idleListener` watches `onPlaybackStateChanged`. When the state becomes `Player.STATE_IDLE`, it removes the foreground status with `STOP_FOREGROUND_REMOVE` and stops itself through `stopSelf()`.
- `onStartCommand` handles process restarts: if the incoming intent is `null` and no items remain, it stops itself; otherwise it ensures the service stays foreground.
- `onDestroy` removes `idleListener`, nulls the local `player` reference, detaches the `ExoPlayer` from `PlayerNotificationManager`, and calls `super.onDestroy()`.

**Section sources**
- [PlaybackService.kt:18-34](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L34)
- [PlaybackService.kt:36-90](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L36-L90)
- [PlaybackService.kt:92-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L92-L97)

### SettingsStore
`addRecent(context, station)` serializes and stores a recent-entry record limited to 20 entries. Playback uses this on `Dispatchers.IO` so network/Disk I/O does not block the animation or event loop.

**Section sources**
- [SettingsStore.kt:139-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L139-L158)

### Station
The `Station` data class contains the fields required to resolve the playable URL and display metadata. `favouriteKey()` provides the stable identifier used for recents and favorites.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview

The system follows a strict ownership contract: only one `ExoPlayer` exists per process, and `PlayerManager` is responsible for constructing, using, and observing it. `PlaybackService` shares that same instance rather than creating another one.

```mermaid
graph LR
    Call["UI action<br/>onClick / Compose"]
    PM["PlayerManager<br/>ensurePlayer → build MediaItem<br/>prepare → play"]
    ES["ExoPlayer<br/>AudioAttributes MUSIC<br/>usage USAGE_MEDIA"]
    PS["PlaybackService<br/>onCreate / onStartCommand / onDestroy"]
    NPM["PlayerNotificationManager<br/>bind setPlayer"]
    SS["SettingsStore.addRecent<br/>Dispatchers.IO"]

    Call --> PM
    PM --> ES
    PM --> PS
    PM --> SS
    PS --> ES
    PS --> NPM
    PM --> Call
```

**Diagram sources**
- [PlayerManager.kt:38-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L70)
- [PlayerManager.kt:124-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L124-L160)
- [PlaybackService.kt:42-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L88)

## Detailed Component Analysis

### Complete Play Sequence for `play(context, station)`
This is the canonical single-station play path.

```mermaid
sequenceDiagram
    participant Screen as "Calling UI Screen"
    participant PM as "PlayerManager"
    participant ES as "ExoPlayer"
    participant SVC as "PlaybackService"
    participant NM as "PlayerNotificationManager"
    participant Store as "SettingsStore"

    Screen->>PM: "play(context, station)"
    PM->>PM: "ensurePlayer(context)"
    PM->>ES: "Build once with MUSIC + USAGE_MEDIA"
    PM->>ES: "attach Listener"
    PM->>PM: "setStationItem(player, station)"
    PM->>ES: "setMediaItem(MediaItem)"
    PM->>ES: "prepare()"
    PM->>ES: "playWhenReady = true"
    PM->>ES: "play()"
    PM->>PM: "update _currentStation, _nowPlaying, _error"
    PM->>SVC: "startForegroundService(Intent)"
    SVC->>NM: "create channel, bind player"
    SVC->>ES: "addListener(idleListener)"
    Note over ES: "Stream begins, STATE_PREPARING → STATE_READY → STATE_BUFFERING → STATE_ENFORCING"
    ES-->>PM: "onIsPlayingChanged"
    ES-->>PM: "onMediaMetadataChanged"
    PM-->>Screen: "StateFlow emits recomposition"
    PM->>Store: "addRecent(...) on Dispatchers.IO"
```

**Diagram sources**
- [PlayerManager.kt:72-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L122)
- [PlayerManager.kt:38-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L70)
- [PlaybackService.kt:42-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L88)
- [SettingsStore.kt:139-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L139-L158)

Key points observed in the implementation:

1. `ensurePlayer(context)` constructs exactly one `ExoPlayer` using `AudioContentTypes.MUSIC` and `USAGE_MEDIA`. Subsequent calls reuse the cached instance.
2. `setStationItem(player, station)` rejects blank/resolved-unavailable stations and returns `false`; `play()` then sets `_error = "Stream unavailable"` and aborts.
3. After building `MediaItem` with title and favicon artwork, `play()` calls `prepare()`, sets `playWhenReady = true`, and invokes `play()`.
4. `startService` launches `PlaybackService`, which calls `startForeground` and binds `PlayerNotificationManager`.
5. `SettingsStore.addRecent(context, station)` runs inside `CoroutineScope(Dispatchers.IO).launch { ... }`.
6. `Player.Listener` callbacks update `_isPlaying` and `_nowPlaying`. Composition observes those `StateFlow`s, so changes automatically trigger recomposition in consuming screens.

**Section sources**
- [PlayerManager.kt:38-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L70)
- [PlayerManager.kt:124-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L124-L145)
- [PlayerManager.kt:147-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L147-L160)
- [SettingsStore.kt:139-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L139-L158)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)

### Queue Play Sequence for `playQueue(context, stations, startIndex)`
Queue mode supports list navigation while enforcing URL availability:

```mermaid
flowchart TD
    Start(["playQueue(stations, startIndex)"]) --> Filter["Filter stations with resolvable urlResolved or url"]
    Filter --> EmptyCheck{"Empty list or invalid start index?"}
    EmptyCheck -->|Yes| EmitError["Set error to 'Stream unavailable'"]
    EmptyCheck -->|No| ResolveTarget["Resolve target by id → urlResolved → url → name"]
    ResolveTarget --> FindIndex["Find match among filtered stations"]
    FindIndex --> MatchFound{"Match found?"}
    MatchFound -->|No| EmitError
    MatchFound -->|Yes| BuildItems["Map filtered stations to MediaItem<br/>title from name, artwork from favicon"]
    BuildItems --> SetMedia["player.setMediaItems(items)"]
    SetMedia --> Prepare["player.prepare()"]
    Prepare --> Seek["player.seekTo(startFiltered, 0L)"]
    Seek --> Ready["player.playWhenReady = true"]
    Ready --> Play["player.play()"]
    Play --> UpdateState["Update _currentStation, clear _nowPlaying, clear _error"]
    UpdateState --> StartSvc["startForegroundService"]
    StartSvc --> AddRecent["Add recent on Dispatchers.IO"]
    AddRecent --> End(["Queued playback started"])
```

Behavioral notes derived from the source:

- Stations without both `urlResolved` and `url` are excluded before queuing.
- The start index is resolved across the original list first, then remapped onto the filtered list using the id/name/url chain. If the remap fails, `_error` is set and playback does not start.
- `setMediaItems` replaces the playlist; `seekTo` positions the initially selected station.
- Unlike `play`, queue handling wraps construction and setup logic in `try/catch` and assigns `_error = "Playback error: ..."`, so UI can report failure without throwing through the caller.

**Diagram sources**
- [PlayerManager.kt:72-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L122)

**Section sources**
- [PlayerManager.kt:72-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L122)

### Special Case: `togglePlayPause` Recovery Path
The play button must handle several non-obvious cases at once:

```mermaid
flowchart TD
    Toggle(["togglePlayPause"]) --> HasPlayer{"exoPlayer present?"}
    HasPlayer -->|No| ReturnEarly["Return without change"]
    HasPlayer -->|Yes| CheckPlaying{"player.isPlaying?"}
    CheckPlaying -->|Yes| PauseCall["player.pause()"]
    CheckPlaying -->|No| CheckIdle{"playbackState == STATE_IDLE?"}
    CheckIdle -->|No| DirectPlay["player.play()"]
    CheckIdle -->|Yes| HasItems{"mediaItemCount > 0?"}
    HasItems -->|Yes| DirectPlay
    HasItems -->|No| Reload["Reload station from _currentStation<br/>setStationItem(player, station)"]
    Reload --> ItemOk{"setStationItem succeeded?"}
    ItemOk -->|No| ReturnEarly
    ItemOk -->|Yes| Recreate["player.prepare()<br/>startService(appContext)"]
    Recreate --> DirectPlay
    DirectPlay --> End(["Toggle complete"])
    PauseCall --> End
    ReturnEarly --> End
```

The rule implemented here is:

- Stop and media errors leave the player in `STATE_IDLE`.
- Because `stop()` clears the media queue, `mediaItemCount == 0`.
- `togglePlayPause` therefore reloads the remembered station before `prepare()` and `play()`.
- If there is no remembered station, the method returns early without changing state.

**Diagram sources**
- [PlayerManager.kt:147-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L147-L160)
- [PlayerManager.kt:162-180](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L162-L180)

**Section sources**
- [PlayerManager.kt:147-180](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L147-L180)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)

### Foreground Lifecycle and Idle Teardown
`PlaybackService` bridges the long-running Android background lifecycle with Media3 playback:

```mermaid
stateDiagram-v2
    [*] --> Created : "onCreate"
    Created --> ForegroundActive : "startForeground + bind notification"
    ForegroundActive --> ForegroundActive : "streaming"
    ForegroundActive --> Stopping : "STATE_IDLE on idleListener"
    Stopping --> Destroyed : "stopForeground(STOP_FOREGROUND_REMOVE)<br/>stopSelf()"
    Created --> Destroyed : "onDestroy"
    ForegroundActive --> Destroyed : "onDestroy"
```

Important lifecycle rules from the implementation:

- The service obtains the existing `ExoPlayer` through `PlayerManager.getOrCreatePlayer(this)`; it never creates a second instance.
- `idleListener` removes the foreground task when playback ends or the stream reaches `STATE_IDLE`, ensuring the notification and service do not persist after streaming ends.
- `onStartCommand` rejects empty sticky restarts by stopping the service when no items remain.
- `onDestroy` performs three cleanup steps: remove the idle listener, clear the local `player` reference, and detach the `ExoPlayer` from `PlayerNotificationManager`.

```mermaid
sequenceDiagram
    participant PM as "PlayerManager"
    participant SVC as "PlaybackService"
    participant ES as "ExoPlayer"
    participant NPM as "PlayerNotificationManager"
    participant OS as "Android Framework"

    PM->>SVC: "startForegroundService"
    SVC->>PM: "getOrCreatePlayer()"
    PM-->>SVC: "shared ExoPlayer"
    SVC->>ES: "addListener(idleListener)"
    SVC->>NPM: "setPlayer(exoPlayer)"
    SVC->>OS: "startForeground(1001, notification)"
    ES-->>SVC: "onPlaybackStateChanged"
    alt "STATE_IDLE"
        SVC->>OS: "stopForeground(STOP_FOREGROUND_REMOVE)"
        SVC->>SVC: "stopSelf()"
    end
    SVC->>SVC: "onDestroy"
    SVC->>ES: "removeListener(idleListener)"
    SVC->>SVC: "player = null"
    SVC->>NPM: "setPlayer(null)"
```

**Diagram sources**
- [PlaybackService.kt:18-34](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L34)
- [PlaybackService.kt:42-90](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L90)
- [PlaybackService.kt:92-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L92-L97)

**Section sources**
- [PlaybackService.kt:18-34](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L34)
- [PlaybackService.kt:42-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L97)

### State Model and Player Ownership Model

#### ExoPlayer State Transition Diagram
These states reflect Media3 playback lifecycle combined with NetRadio’s ownership behavior:

```mermaid
stateDiagram-v2
    [*] --> Idle : "ExoPlayer constructed but unprepared"
    Idle --> Preparing : "prepare()"
    Preparing --> Ready : "item ready"
    Ready --> Buffering : "play()"
    Buffering --> Playing : "buffer available"
    Playing --> Paused : "pause()"
    Paused --> Playing : "play()"
    Playing --> Idle : "stop() or stream reaches IDLE"
    Buffering --> Idle : "stop() or stream reaches IDLE"
    Preparing --> Idle : "stop() or stream reaches IDLE"
    Note over Idle: "After stop(), mediaItemCount is zero.<br/>togglePlayPause reloads current station."
    Note over Preparing,Buffering,Playing: "Only one shared ExoPlayer exists.<br/>Concurrent plays share one internal timeline."
```

#### Single `ExoPlayer` Constraint
Because `ensurePlayer(context)` caches `exoPlayer`, every UI screen ultimately controls the same Media3 instance:

- Calls to `playQueue` on different screens replace the playlist via `setMediaItems` rather than creating parallel players.
- Calling `play` for a new station replaces the single active media item via `setMediaItem`.
- Therefore, true concurrent independent streams cannot be created through the public API; later calls operate on the shared instance.
- UI screens pass `startIndex` for queue navigation but the underlying player remains unique.

**Section sources**
- [PlayerManager.kt:22-36](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L22-L36)
- [PlayerManager.kt:72-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L122)
- [PlayerManager.kt:147-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L147-L160)

### UI Entry Points
Several screens initiate playback directly against `PlayerManager`. Typical patterns include:

- Starting a single station from search results or detail views.
- Starting a queued list with a clicked index.
- Toggling between pause and resume from the global app bar or Now Playing screen.
- Calling `stop` to end playback and release the foreground service.

Examples of these entry points exist in:

- Global playback controls.
- Search result selection.
- Country, genre, favorite, custom list, and recent screens.

**Section sources**
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)

## Dependency Analysis

```mermaid
graph TB
    SubA["UI Screens"]
    SubB["PlayerManager"]
    SubC["PlaybackService"]
    SubD["SettingsStore"]
    SubE["Station"]
    SubF["ExoPlayer"]
    SubG["PlayerNotificationManager"]

    SubA --> SubB
    SubA --> SubC
    SubB --> SubE
    SubB --> SubF
    SubB --> SubC
    SubB --> SubD
    SubC --> SubF
    SubC --> SubG
```

Coupling observations:

- `PlayerManager` depends on `Station`, `SettingsStore`, Android context-based services, and Media3 classes.
- `PlaybackService` depends on `PlayerManager` for the shared `ExoPlayer` reference, making the two components tightly coupled around one player instance.
- `SettingsStore` is called off the main thread so that JSON serialization and DataStore edits do not block the UI thread.
- There are no circular Kotlin imports among these three files; coupling happens at runtime through `PlayerManager` static access and `PlaybackService`.

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## Performance Considerations

- Creating `ExoPlayer` is relatively expensive; lazy caching in `ensurePlayer` avoids repeated construction across screens.
- Audio attributes are explicitly configured as `MUSIC` and `USAGE_MEDIA`, allowing the OS to treat playback correctly with audio focus and lockscreen routing.
- Queue filtering and mapping run on the calling coroutine stack. Very large station lists can perform many allocations; consider pre-filtering when list sizes grow large.
- Recent list writes use `Dispatchers.IO`, avoiding blocking the UI thread during JSON encoding and DataStore writes.
- The single-player design reduces memory overhead but also means rapid queue switching may cancel earlier pending preparation. List consistency should be preserved where concurrent taps are possible.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely cause in NetRadio | Recommended check |
|---|---|---|
| Tapping Play shows no sound after previous Stop | Player is in `STATE_IDLE` with zero items | Verify `togglePlayPause` reloads `_currentStation` through `setStationItem` before preparing again |
| Queue button silently fails | Filter removed all stations or start index could not be mapped | Inspect `_error.value`; ensure at least one station has `urlResolved` or `url` |
| Stream error message appears | `onPlayerError` callback fired | Observe `StateFlow<error>`; confirm the server URL is reachable |
| Notification persists after stream finishes | Idle state did not transition | Confirm `STATE_IDLE` arrives at `idleListener` and calls `stopForeground(STOP_FOREGROUND_REMOVE)` followed by `stopSelf()` |
| Service survives process restart with nothing to play | Sticky restart without pending intent | Confirm `onStartCommand` returns `START_NOT_STICKY` when `mediaItemCount == 0` |
| Restarting from stopped state crashes after Stop | Missing station reference or blank URL | Confirm `_currentStation.value` exists and `setStationItem` returns `true` |
| Multiple fast clicks queue unexpected tracks | Later calls overwrite single playlist | Treat queue input as debounced if concurrent user input is common |

**Section sources**
- [PlayerManager.kt:38-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L70)
- [PlayerManager.kt:72-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L122)
- [PlayerManager.kt:147-180](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L147-L180)
- [PlaybackService.kt:42-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L97)

## Conclusion
NetRadio’s playback architecture is intentionally simple: one `ExoPlayer` managed by `PlayerManager`, one long-lived foreground service, and one notification bound to that same instance. The play pipeline builds a `MediaItem` from `urlResolved` or `url`, prepares and plays, starts the foreground service, and records the recent station on an IO dispatcher. The queue variant filters unavailable sources, resolves the target entry by id/name/url, seeks to it, and reports failures through `_error` rather than throwing. Recovery from Stop and stream errors relies on reloading the last station through `setStationItem` when the player returns to `STATE_IDLE` with an empty queue. Resource teardown removes the idle listener, clears the service-side player reference, and detaches the notification manager. Together, these behaviors keep the UI responsive, the platform lifecycle correct, and the ownership constraint explicit: exactly one `ExoPlayer` belongs to the process, and all playback control routes through it.

[No sources needed since this section summarizes without analyzing specific files]