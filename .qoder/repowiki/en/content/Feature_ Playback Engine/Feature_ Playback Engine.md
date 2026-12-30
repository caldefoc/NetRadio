# Feature: Playback Engine

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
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
The Playback Engine is the central component responsible for single-stream radio playback in NetRadio. It is implemented as a process-wide singleton (`PlayerManager`) that owns exactly one `ExoPlayer` instance, manages playback state through Kotlin `StateFlow`s, coordinates background persistence via a foreground service, and exposes a small public API consumed by screens such as `NowPlayingScreen` and `StationDetailScreen`.

This document explains how the engine is initialized, how its state machine works, how it bridges ExoPlayer events into typed application state, how errors are surfaced and recovered from, and how metadata flows down to both the UI and the OS media notification. It also cross-references Background Playback & Notifications, Library Recents (persisting the last station), and Troubleshooting.

## Project Structure
The playback-related code lives under `app/src/main/java/com/netradio/app/`:

- `player/PlayerManager.kt` — the singleton playback engine.
- `playback/PlaybackService.kt` — a foreground service that hosts the OS-level media notification and keeps playback alive when the app is not on screen.
- `ui/screens/NowPlayingScreen.kt`, `StationDetailScreen.kt`, `RecentsScreen.kt` — UI entry points that invoke the engine.
- `data/Station.kt` — the serializable domain model carried into `MediaItem` / `MediaMetadata`.
- `store/SettingsStore.kt` — persist recents and favourites.
- `store/StationStore.kt` — holds the currently selected station between screens.

```mermaid
graph TB
    subgraph "UI Layer"
        NowPlaying["NowPlayingScreen"]
        StationDetail["StationDetailScreen"]
        Recents["RecentsScreen"]
    end

    subgraph "Playback Layer"
        PlayerManager["PlayerManager (singleton)"]
        PlaybackService["PlaybackService"]
    end

    subgraph "Data Layer"
        Station["Station"]
        SettingsStore["SettingsStore"]
        StationStore["StationStore"]
    end

    subgraph "Platform"
        ExoPlayer["ExoPlayer"]
        MediaNotification["OS Media Notification"]
    end

    StationDetail --> PlayerManager
    Recents --> PlayerManager
    NowPlaying --> PlayerManager

    PlayerManager --> ExoPlayer
    PlayerManager --> PlaybackService
    PlaybackService --> ExoPlayer
    PlaybackService --> MediaNotification

    PlayerManager --> SettingsStore
    StationDetail --> StationStore
    Recents --> SettingsStore
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Core Components

### PlayerManager (the singleton engine)
`PlayerManager` is declared as a Kotlin `object`, which gives it process-wide singleton semantics. It holds:

- A nullable `exoPlayer` field holding the single `ExoPlayer` instance.
- An `appContext` reference captured once so the same context can be used later when reloading after stop/error or when starting the foreground service.
- Four state properties exposed as `StateFlow`:
  - `currentStation: StateFlow<Station?>` — the station currently being played (or last played).
  - `isPlaying: StateFlow<Boolean>` — whether the underlying player reports playing.
  - `nowPlaying: StateFlow<String?>` — title emitted by ExoPlayer metadata changes.
  - `error: StateFlow<String?>` — human-readable error message for the caller to show a retry affordance.

Its key behaviors are:

- `ensurePlayer(context)` — lazily constructs an `ExoPlayer` using `ExoPlayer.Builder` configured with `AudioAttributes` tuned for music content and `USAGE_MEDIA`. The builder installs a `Player.Listener` that maps low-level ExoPlayer callbacks onto the internal `MutableStateFlow` values:
  - `onIsPlayingChanged` → updates `isPlaying`.
  - `onMediaMetadataChanged` → writes the metadata title into `nowPlaying`.
  - `onPlayerError` → writes `"Stream unavailable"` into `error`.
- `getOrCreatePlayer(context)` — a convenience wrapper returning the `ExoPlayer`.
- `playQueue(context, stations, startIndex)` — filters out entries without a usable URL, resolves the intended start index within the filtered list, builds `MediaItem`s carrying `MediaMetadata` (title, artwork URI), replaces the queue with `setMediaItems`, calls `prepare()`, seeks to the start position, sets `playWhenReady = true`, calls `play()`, persists the station as recent, and starts the foreground service. On any failure it surfaces an error message instead of throwing.
- `play(context, station)` — loads a single item via `setMediaItem`, prepares, enables auto-play, updates `currentStation`, clears previous `nowPlaying` and `error`, starts the service, and persists the recent entry. Internally it uses `setStationItem(player, station)` which derives the effective URL as `urlResolved ?: url` and returns `false` if neither is present.
- `togglePlayPause()` — flips between pause and play. Critically, it handles the post-stop / post-error state: if the player is `STATE_IDLE` and the queue is empty, it reloads the previously remembered station through `setStationItem`, calls `prepare()`, starts the service again, then calls `play()`.
- `stop(context)` — stops the player, clears `nowPlaying` and `isPlaying`, and attempts to stop the foreground service.
- `startService(context)` — starts `PlaybackService` as a foreground service inside a try/catch so a service-start failure does not surface to the caller.

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

### PlaybackService (background playback & notifications)
`PlaybackService` is a foreground `Service` created by `PlayerManager.startService(context)`. Its responsibilities:

- Creates a `NotificationChannel("netradio_playback")` at importance `LOW`.
- Builds a `MediaDescriptionAdapter` whose `getCurrentContentTitle` reads `player.mediaMetadata.title`, and whose `getCurrentContentText` reads `artist`; this is what populates the lock screen / notification text.
- Obtains the existing `ExoPlayer` via `PlayerManager.getOrCreatePlayer(this)`, binds it to a `PlayerNotificationManager` with play/pause/next/previous actions enabled, and starts the foreground.
- Tracks lifecycle with an `idleListener`: when playback reaches `STATE_IDLE`, it removes the foreground service and calls `stopSelf()`, ensuring the notification and service do not outlive the stream.
- In `onStartCommand`, defensively handles a sticky restart where the process was killed: if `intent == null` and `mediaItemCount == 0`, it tears itself down rather than restarting forever; otherwise it re-establishes the foreground.
- On `onDestroy`, unregisters the idle listener, clears the notification manager's player reference, and lets the superclass finish teardown.

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

### UI Entry Points
- `NowPlayingScreen` subscribes to all four `StateFlow`s via `collectAsState` and drives UI accordingly. Taps map to `PlayerManager.togglePlayPause()` and `PlayerManager.stop(ctx)`.
- `StationDetailScreen` shows station details and offers a "Play" action that delegates to a caller-provided lambda, typically bound to the owning navigation graph.
- `RecentsScreen` reads persisted recent entries and invokes `PlayerManager.playQueue(ctx, filteredStations, index)` to resume playback from the requested slot.

**Section sources**
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)

### Data Model
`Station` is a `@Serializable` data class carrying identifiers, display name, URL(s), artwork, and metadata fields. Because remote feeds may omit `stationuuid`, identity is resolved through the helper `favouriteKey()`, which prefers `id`, falls back to `name`, then `urlResolved`, then `url`. Both favourites and recents use this stable identity key.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview
At runtime, `PlayerManager` owns the only `ExoPlayer`. UI composable screens observe `StateFlow`s produced by the manager; they call its public methods to request playback changes. The manager in turn mutates the player and publishes new state. When playback is requested, `PlaybackService` is started as a foreground service so the OS keeps the stream alive and renders a media notification.

```mermaid
sequenceDiagram
    participant UI as "NowPlayingScreen / StationDetailScreen"
    participant PM as "PlayerManager"
    participant PS as "PlaybackService"
    participant EP as "ExoPlayer"
    participant METADATA as "MediaMetadata"
    participant NOTIF as "OS Notification"

    UI->>PM: "play(context, station)" or "playQueue(context, stations, start)"
    PM->>PM: "ensurePlayer(context)"
    PM->>EP: "setMediaItems(items) or setMediaItem(item)"
    PM->>EP: "prepare()"
    PM->>EP: "seekTo(index, offset) then playWhenReady=true"
    PM->>EP: "play()"
    PM->>PS: "startForegroundService(PlaybackService)"
    PS->>EP: "addListener(idleListener)"
    PS->>NOTIF: "setPlayer + MediaDescriptionAdapter"
    EP-->>METADATA: "onMediaMetadataChanged"
    METADATA-->>PM: "update nowPlaying StateFlow"
    EP-->>UI: "onIsPlayingChanged -> isPlaying StateFlow"
    EP-->>UI: "onPlayerError -> error StateFlow"
```

**Diagram sources**
- [PlayerManager.kt:27-150](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L150)
- [PlaybackService.kt:52-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L52-L97)
- [NowPlayingScreen.kt:56-70](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L56-L70)

## Detailed Component Analysis

### Initialization Flow through `ensurePlayer(context)`
Initialization is intentionally lazy. The first call creates the `ExoPlayer`, captures the application context, configures audio attributes (`AUDIO_CONTENT_TYPE_MUSIC`, `USAGE_MEDIA`), attaches a `Player.Listener`, and caches the instance for reuse across the lifetime of the process. Re-invocation simply returns the cached instance. The listener is the single wiring point that turns raw ExoPlayer events into typed, observable state:

| ExoPlayer callback | Internal mutation | Observable property updated |
| --- | --- | --- |
| `onIsPlayingChanged(isPlaying)` | `_isPlaying.value = isPlaying` | `isPlaying` |
| `onMediaMetadataChanged(mediaMetadata)` | `_nowPlaying.value = mediaMetadata.title?.toString()` | `nowPlaying` |
| `onPlayerError(error)` | `_error.value = "Stream unavailable"` | `error` |

Because the listener is installed at construction time, every subsequent `play`/`pause`/`stop` automatically propagates its effects to these `StateFlow`s.

```mermaid
flowchart TD
    Start(["ensurePlayer(context)"]) --> NullCheck{"exoPlayer == null?"}
    NullCheck -->|No| ReturnCached["Return cached ExoPlayer"]
    NullCheck -->|Yes| CaptureCtx["Capture application context"]
    CaptureCtx --> Build["Build ExoPlayer with AudioAttributes"]
    Build --> AttachListener["Attach Player.Listener"]
    AttachListener --> Cache["Cache instance"]
    Cache --> ReturnNew["Return new ExoPlayer"]
```

**Diagram sources**
- [PlayerManager.kt:27-56](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L56)

**Section sources**
- [PlayerManager.kt:27-56](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L56)

### Public API Surface

| Method | Parameters | Effect |
| --- | --- | --- |
| `play(context, station)` | `context`, `station` | Validates URL, builds a single `MediaItem` from `Station`, calls `setMediaItem`, `prepare`, `playWhenReady = true`, `play`, updates `currentStation`/`nowPlaying`/`error`, starts the service, persists recent. |
| `playQueue(context, stations, startIndex)` | `context`, `stations: List<Station>`, `startIndex: Int` | Filters entries missing URLs, finds target index in filtered list, builds full queue, replaces queue via `setMediaItems`, calls `prepare`, seeks to start index, plays, updates state, starts service, persists recent. |
| `togglePlayPause()` | none | Pauses if playing; otherwise, if `STATE_IDLE` with an empty queue, reloads the remembered station before calling `prepare` and `play`. |
| `stop(context)` | `context` | Calls `stop()`, resets `nowPlaying` and `isPlaying`, stops the background service. |
| `seekTo(index)` | *(not exported)* | Queue seeking is performed internally by `playQueue` via `seekTo(startFiltered, 0L)`. Callers wishing to seek should rebuild the queue through `playQueue` with the desired `startIndex`. |

Notes on single-track versus queue playback:
- `setMediaItem` (used by `setStationItem`, driven from `play`) loads exactly one track and does not replace the whole queue. This is appropriate for a single-station play request.
- `setMediaItems` (used by `playQueue`) replaces the entire queue atomically and is used when the user selects a station from a list or resuming from recents, enabling next/previous navigation.

For queue seeking, the filter-to-index mapping (`startFiltered`) is computed up front and passed to `seekTo(index, offset)` after `prepare()` but before setting `playWhenReady = true`. Seeking while idle/after prepare is required because some players will ignore `seekTo` before the queue is prepared.

**Section sources**
- [PlayerManager.kt:58-150](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L58-L150)

### Play State Machine

The effective playback state machine is derived from three observed signals: whether a station is loaded, whether ExoPlayer reports `isPlaying`, and whether `error` is non-null. The canonical flow is:

Idle → Preparing → Playing → {Paused, Error, Idle}

A more precise terminal-diagram style description follows.

```mermaid
stateDiagram-v2
    [*] --> Idle : "application start / player released"
    Idle --> Preparing : "play() or playQueue(): setMediaItem/setMediaItems + prepare()"
    Preparing --> Playing : "onIsPlayingChanged(true)"
    Preparing --> Error : "onPlayerError()"
    Playing --> Paused : "togglePlayPause() when isPlaying == true"
    Paused --> Playing : "togglePlayPause() when isPlaying == false"
    Playing --> Idle : "stop() or remote stream ends"
    Paused --> Idle : "stop() or remote stream ends"
    Error --> Playing : "reload currentStation via setStationItem + prepare + play"
    Error --> Idle : "stop()"
    Idle --> Preparing : "restart via togglePlayPause() when mediaItemCount == 0"
```

Key operational rules enforced by the implementation:

- `prepare()` must be called before `playWhenReady = true` and before `play()`. This is satisfied by `playQueue` and `play`, and by the idle-handling branch in `togglePlayPause`.
- After a stop or stream error, the player becomes `STATE_IDLE` and the queue may be empty (the notification stop action clears the queue). `togglePlayPause` detects this combination, reloads the remembered station, prepares, and retries playback.
- No infinite retry loop is introduced here: each call to `togglePlayPause` performs exactly one reload-and-try. Repeated failures manifest as the persistent `error` StateFlow rather than re-entry loops.

**Diagram sources**
- [PlayerManager.kt:27-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L182)

**Section sources**
- [PlayerManager.kt:27-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L182)

### Metadata Flow

Metadata originates in two places:

1. **Application-derived**: `setStationItem` (and the inline build path inside `playQueue`) constructs `MediaMetadata` using:
   - title ← `station.name ?: "Radio"`
   - artwork URI ← parsed `station.favicon`, wrapped in `runCatching` and dropped on parse failure
2. **Remote-derived**: The stream server may push dynamic metadata; ExoPlayer delivers this via `onMediaMetadataChanged`, which writes the received title directly into `nowPlaying`.

The resulting state propagation:

- `MediaMetadata.title` set at enqueue time appears immediately in the notification label via `PlaybackService.descriptionAdapter.getCurrentContentTitle`, which reads `player.mediaMetadata.title`.
- If the server pushes a live title, `onMediaMetadataChanged` overwrites `nowPlaying`, and the UI observes the change through `PlayerManager.nowPlaying.collectAsState()`.
- The UI shows `nowPlaying` separately from the station name when it differs, and additionally prints the `error` string in red when non-blank.

```mermaid
flowchart LR
    Station["Station"] --> Title["MediaMetadata.title"]
    Station --> Artwork["MediaMetadata.artworkUri"]
    Stream["Remote stream"] --> LiveTitle["Live MediaMetadata.title"]
    Title --> Notification["OS Media Notification"]
    LiveTitle --> Notification
    LiveTitle --> NowPlaying["nowPlaying StateFlow"]
    NowPlaying --> UI["NowPlayingScreen"]
    Title --> Current["currentStation StateFlow"]
    Current --> UI
```

**Diagram sources**
- [PlayerManager.kt:70-150](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L150)
- [PlaybackService.kt:56-70](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L56-L70)
- [NowPlayingScreen.kt:120-170](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L120-L170)

**Section sources**
- [PlayerManager.kt:70-150](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L150)
- [PlaybackService.kt:56-70](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L56-L70)

### Error Recovery Strategies

Three complementary strategies are wired together:

1. **One-at-a-time prepare retry**: `onPlayerError` simply records a `"Stream unavailable"` message into `error`. There is no automatic re-try-loop. Manual recovery is initiated through `togglePlayPause()`, which checks `STATE_IDLE` and replays the last station exactly once per invocation.
2. **Reload on `STATE_IDLE` after stop or error**: After `stop()` or a failed prepare/stream, the player transitions to `STATE_IDLE`. When the user taps play again, `togglePlayPause()` detects that `playbackState == STATE_IDLE` and `mediaItemCount == 0`, reloads the remembered station via `setStationItem`, calls `prepare()`, ensures the foreground service is started, then calls `play()`.
3. **Persistent `error` for the caller**: UI elements (for example a retry affordance) can read `PlayerManager.error` continuously. While the message is non-blank, it is displayed in the UI in the error color channel.

Important guard against infinite retries:
- The reload in `togglePlayPause` only runs when `mediaItemCount == 0`. Once a successful `playQueue` or `play` call has populated the queue, replaying the remembered station is not re-triggered, preventing a runaway loop during prolonged network outages.
- `PlaybackService.onDestroy()` unregisters its `idleListener` and clears the player binding, so stale listeners cannot drive repeated restarts.

Additional safety nets:
- `startService(context)` wraps `startForegroundService` in a try/catch so a service-start problem does not propagate to the caller.
- `play`/`playQueue` wrap their logic in try/catch and translate exceptions into an `error` message string instead of crashing the UI thread.
- `playQueue` bails out early and emits `"Stream unavailable"` if filtering leaves an empty list or the resolved start index is not found in the filtered list.

**Section sources**
- [PlayerManager.kt:27-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L182)
- [PlaybackService.kt:14-26](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L26)
- [PlaybackService.kt:90-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L90-L97)

### Full Play Request Sequence: From NowPlayingScreen Down to ExoPlayer Events Back to the UI

```mermaid
sequenceDiagram
    participant User as "User"
    participant NS as "NowPlayingScreen"
    participant PM as "PlayerManager"
    participant SVC as "PlaybackService"
    participant EXO as "ExoPlayer"
    participant STORE as "SettingsStore"

    User->>NS: "Tap Play/Pause"
    NS->>PM: "togglePlayPause()"
    alt isPlaying == true
        PM->>EXO: "pause()"
    else isPlaying == false
        PM->>EXO: "if STATE_IDLE && mediaItemCount == 0: reload currentStation"
        PM->>EXO: "prepare()"
        PM->>SVC: "startForegroundService(PlaybackService)"
        PMC->>STORE: "addRecent(station) [IO]"
        PM->>EXO: "play()"
    end
    EXO-->>PM: "onIsPlayingChanged / onMediaMetadataChanged / onPlayerError"
    PM-->>NS: "isPlaying / nowPlaying / error StateFlow update"
    SVC-->>User: "OS media notification updates"
```

**Diagram sources**
- [NowPlayingScreen.kt:56-70](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L56-L70)
- [PlayerManager.kt:104-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L104-L182)
- [PlaybackService.kt:52-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L52-L97)
- [SettingsStore.kt:140-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L158)

## Dependency Analysis

External dependencies and integration points relevant to the Playback Engine:

- `androidx.media3.exoplayer.ExoPlayer` — the actual playback backend. All codec handling, networking, and rendering are delegated to this library.
- `androidx.media3.common.Player.Listener` — the event bridge wired inside `ensurePlayer(context)`.
- `androidx.media3.ui.PlayerNotificationManager` — used by `PlaybackService` to render the notification and route playback actions.
- `androidx.datastore.*` accessed through `SettingsStore` for recents/favourites persistence.
- `coil.compose.AsyncImage` and `android.net.Uri` — used to display artwork URIs derived from `Station.favicon`.
- `RadioBrowserClient` supplies the upstream station lists; although not imported directly by `PlayerManager`, it provides the `Station` objects ultimately passed into `play` / `playQueue`. It identifies clients with a `User-Agent` header and supports multiple upstream servers.

```mermaid
graph LR
    PlayerManager --> ExoPlayer["androidx.media3.exoplayer.ExoPlayer"]
    PlayerManager --> Listener["Player.Listener"]
    PlayerManager --> SettingsStore
    PlayerManager --> PlaybackService
    PlaybackService --> NotificationMgr["PlayerNotificationManager"]
    PlayerManager --> Uri["android.net.Uri"]
    RadioBrowserClient --> Stations["Station data"]
    Stations --> PlayerManager
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

## Performance Considerations

- **Single player instance**: Constructing an `ExoPlayer` is relatively expensive and consumes system resources (codec slots, audio focus). Caching it behind a null-check guarantees one player per process lifetime.
- **Queue replacement vs. incremental add**: `setMediaItems` rebuilds the whole playlist; avoid unnecessary calls to keep queue rebuild overhead bounded. Prefer it only when the list genuinely changes.
- **Metadata parsing is guarded**: `favicon` URIs are parsed inside `runCatching`, so malformed artwork strings cannot block playback setup.
- **Background persistence runs off the main thread**: `SettingsStore.addRecent` is launched on `Dispatchers.IO`, avoiding jank on the Compose/UI thread.
- **Notification lifecycle**: `PlaybackService` removes itself when playback reaches `STATE_IDLE`, which prevents long-lived services from draining battery after a stream ends.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common stream-unavailable symptoms and how the engine responds:

| Symptom | Where it manifests | Likely cause | Recommended action |
| --- | --- | --- | --- |
| Toast-like error reading "Stream unavailable" | `nowPlaying.error` StateFlow | Missing URL (`url` and `urlResolved` both blank), or `setStationItem` returned `false` | Inspect `Station.url` and `Station.urlResolved`; confirm the station object is not a placeholder. |
| `playQueue` exits early and emits the same error | `playQueue` early return paths | Filtered stations empty, or resolved start index not found in filtered list | Verify `startIndex` falls within the filtered list length and that each station has at least one usable URL field. |
| Error shown while stream buffers | `onPlayerError` handler | Remote endpoint unreachable, DRM failure, or unsupported codec reported by ExoPlayer | Show a retry button bound to `togglePlayPause()`. The method will reload and attempt once. |
| Play does nothing after Stop | `togglePlayPause` idle branch | Queue was cleared by the notification Stop action; player is `STATE_IDLE` with no items | Ensure `_currentStation` still holds a valid station; `togglePlayPause` will reload and prepare it automatically. |
| Notification remains after stream ends | `PlaybackService.idleListener` | ExoPlayer did not reach `STATE_IDLE` (e.g., stopped by app) | This is expected only when `stop()` was not reached; calling `stop()` releases the service. |

Operational notes:
- There is **no automatic retry loop**. A permanently failing remote stream will repeatedly report `error` until the caller explicitly retries. This protects users from spinning network requests.
- The `error` StateFlow is only reset when a new successful preparation path begins (inside `playQueue` and `play`), so callers should check `error` alongside `isPlaying`.

**Section sources**
- [PlayerManager.kt:27-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L27-L182)
- [PlaybackService.kt:14-26](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L26)

## Conclusion

The Playback Engine is a focused, well-scoped subsystem: a singleton that owns one `ExoPlayer`, converts low-level player callbacks into four typed `StateFlow`s, bridges into a foreground notification service, and surfaces actionable state to the UI. Its design choices — lazy initialization, explicit `prepare()` sequencing, explicit single-at-a-time reload on idle, and guarded metadata parsing — make it resilient to common edge cases like stopping the player, losing the remote stream, or restarting after a process kill. For extensions, the clearest extension points are the public `play` / `playQueue` / `togglePlayPause` / `stop` methods and the four `StateFlow` properties already surfaced to the UI layer.

[No sources needed since this section summarizes without analyzing specific files]