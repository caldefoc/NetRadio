# Player Manager Lifecycle & Initialization

<cite>
**Referenced Files in This Document **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
- [spec.txt](file://spec.txt)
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
This document explains the lifecycle and initialization subsystem for the app’s player: the singleton `PlayerManager`, its single `ExoPlayer` instance, lazy creation logic, typed state propagation, integration with `PlaybackService`, and process lifetime behavior. It is written so that users without deep Android knowledge can follow how audio playback remains consistent while activities, navigation destinations, and services start and stop.

## Project Structure
The relevant code lives under the main application module:
- Player layer: `com.netradio.app.player.PlayerManager`
- Background playback: `com.netradio.app.playback.PlaybackService`
- UI observation entry points: `com.netradio.app.ui.screens.NowPlayingScreen` and `com.netradio.app.ui.NetRadioApp`
- Manifest declarations for permissions and services

```mermaid
graph TB
    App["App Process"] --> PM["PlayerManager<br/>singleton ExoPlayer"]
    PM --> Service["PlaybackService<br/>foreground service"]
    PM --> States["StateFlows<br/>isPlaying / error / nowPlaying / currentStation"]
    UI1["NowPlayingScreen"] --> States
    UI2["NetRadioApp bottom bar"] --> States
    App --> Manifest["AndroidManifest.xml<br/>service declaration"]
    Manifest --> Service
```

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)

## Core Components
- `PlayerManager` is declared as a Kotlin `object`, which guarantees exactly one instance per process. It owns a nullable `ExoPlayer?` reference and exposes several typed streams for `currentStation`, `isPlaying`, `nowPlaying`, and `error`.
- `ensurePlayer(context)` constructs and caches an `ExoPlayer` lazily once during the process. It stores an application `Context`, configures audio attributes, installs a single listener, and returns the existing or newly created instance.
- `playQueue(...)` and `play(...)` prepare media items, update typed state flows, and request `PlaybackService` through `startForegroundService(...)`.
- `togglePlayPause(...)` adapts to idle or queued states so that native resources are used efficiently while still keeping user intent intact.
- `stop(...)` stops playback, clears some UI state, and attempts to stop the foreground service.

Important distinction: the objective mentioned guarded atomic access such as `AtomicReference` or synchronized blocks; this repository uses `object` plus Kotlin null safety rather than explicit `AtomicReference` synchronization. The object-level static field serves as the singleton guarantee, and no concurrent construction occurs because creation happens only when the reference is null.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

## Architecture Overview
The architecture is intentionally thin:
- UI screens subscribe to `StateFlow`s from `PlayerManager`.
- Player actions go through `PlayerManager`, which owns the single `ExoPlayer`.
- `PlaybackService` obtains the same `ExoPlayer` through `PlayerManager.getOrCreatePlayer(...)`, sets up notification controls, and keeps playback alive after the hosting activity finishes or restarts.
- When playback reaches `STATE_IDLE`, the service stops itself, ending the foreground service unless playback resumes.

```mermaid
sequenceDiagram
    participant UI as "UI"
    participant PM as "PlayerManager"
    participant EXO as "ExoPlayer"
    participant SVC as "PlaybackService"

    UI->>PM: play(context, station)
    PM->>PM: ensurePlayer(context)
    alt First call in process
        PM->>EXO: build and set audio attributes
        PM->>EXO: add Listener once
    end
    PM-->>UI: StateFlows updated
    PM->>SVC: startForegroundService()
    SVC->>PM: getOrCreatePlayer(context)
    PM-->>SVC: same ExoPlayer instance
    EXO-->>PM: onIsPlayingChanged / onMediaMetadataChanged / onPlayerError
    PM-->>UI: publish StateFlow updates
```

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

## Detailed Component Analysis

### Singleton Pattern and Instance Guarantees
- `PlayerManager` is declared as an `object`, providing a true application-process singleton. All callers share the same fields and the same `ExoPlayer?`.
- `exoPlayer` is initially `null`. `ensurePlayer(context)` creates the player only if the field is `null`, then caches it for the remainder of the process.
- Because the field is mutable but not explicitly locked, correctness depends on single-threaded object creation paths. Creation occurs from public API methods that return the cached instance. If future concurrency is added around `ensurePlayer`, synchronization would be required to prevent multiple constructions.

Key properties:
- `private var exoPlayer: ExoPlayer? = null` holds the single native player resource holder.
- `private var appContext: Context? = null` retains the application context for later `startForegroundService(...)` calls.
- Typed outputs are `MutableStateFlow`s wrapped by immutable `StateFlow`s.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### Lazy Player Construction: `ensurePlayer(context)`
Step-by-step behavior:
1. Test whether `exoPlayer` is `null`.
2. Store `context.applicationContext` so callbacks retain a long-lived process-wide context.
3. Create `ExoPlayer.Builder(context.applicationContext)` with configured `AudioAttributes`:
   - Content type: `AUDIO_CONTENT_TYPE_MUSIC`
   - Usage: `USAGE_MEDIA`
   - The builder flag passes the attributes directly into construction.
4. Build the `ExoPlayer`.
5. Install exactly one listener inside the builder result handler so it cannot be attached twice across subsequent calls.
6. Return the cached `exoPlayer`.

The exposed helper `getOrCreatePlayer(context)` delegates directly to `ensurePlayer(context)` so both `PlayerManager` and `PlaybackService` obtain the identical instance.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### Listener Installation and State Translation
A single `androidx.media3.common.Player.Listener` is installed only during initial player construction:
- `onIsPlayingChanged(isPlaying)` → `_isPlaying.value = isPlaying`
- `onMediaMetadataChanged(mediaMetadata)` → `_nowPlaying.value = mediaMetadata.title?.toString()`
- `onPlayerError(error)` → `_error.value = "Stream unavailable"`

This design means raw Media3 events flow inward and are normalized into Kotlin `StateFlow` values that UI composable subscribers observe. The `_isPlaying` and `_error` flows correspond directly to the requested internal typed state contracts. Note that current implementation does not override `onPlayerStateChanged` or `onEvents`; instead, it translates essential playback signals into these flows.

```mermaid
flowchart TD
    Exo["ExoPlayer Event"] --> Type{"Event Type"}
    Type -->|Is Playing Changed| IsPlaying["_isPlaying = isPlaying"]
    Type -->|Media Metadata Changed| NowPlaying["_nowPlaying = title"]
    Type -->|Error| ErrorFlow["_error = 'Stream unavailable'"]
    IsPlaying --> UI["UI observes StateFlow"]
    NowPlaying --> UI
    ErrorFlow --> UI
```

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### Playback Entry Points and Queue Handling
- `play(context, station)`
  - Calls `ensurePlayer(context)`
  - Builds a single `MediaItem` using resolved URL, fallback URL, name, and optional artwork URI
  - Sets the item, prepares, enables `playWhenReady`, starts playback, updates `_currentStation` and UI flows, requests the foreground service, and records a recent station asynchronously
- `playQueue(context, stations, startIndex)`
  - Filters out entries whose URLs are missing or blank
  - Resolves the starting station by `id`, `urlResolved`, `url`, then `name`
  - Maps remaining stations into `MediaItem`s with `MediaMetadata`
  - Sets the queue, prepares, seeks to the target index, plays, emits current state, and starts the foreground service
- Both entry methods emit clean initial errors and record recents on success

If stream resolution fails, `_error` is set and playback is aborted before any native prepare.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### Toggle Behavior and Idle Recovery
`togglePlayPause()` implements robust recovery:
- If the player is playing, pause immediately.
- If the player is idle and has no queue, reload the currently selected station and prepare it before continuing to play.
- After preparation, start the foreground service again and call `player.play()`.

This ensures that native resources are freed when the stream ends or fails, while retaining enough session state to resume with minimal latency.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### Lifecycle Management and Service Integration
- `startService(context)` launches `PlaybackService` via `startForegroundService(...)`. Failures are swallowed silently to avoid breaking playback initiation.
- `stop(context)` calls `player.stop()`, disables `playWhenReady`, clears now-playing and playing state, and stops the service.

`PlaybackService.onCreate(...)`:
- Creates the notification channel
- Builds a `PlayerNotificationManager` bound to the same `ExoPlayer` obtained from `PlayerManager.getOrCreatePlayer(this)`
- Adds an idle listener that stops the foreground service and self-stops when `Player.STATE_IDLE` arrives
- Returns sticky behavior through `onStartCommand`, with a guard for a process-killed restart having no active queue

This coupling proves why the same player instance survives Activity restarts: every path first requests `PlayerManager`, which returns either the cached instance or builds it once.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

### Class and Relationship View
```mermaid
classDiagram
    class PlayerManager {
        -exoPlayer : ExoPlayer?
        -appContext : Context?
        -_currentStation : MutableStateFlow<Station?>
        -_isPlaying : MutableStateFlow<Boolean>
        -_nowPlaying : MutableStateFlow<String?>
        -_error : MutableStateFlow<String?>
        +ensurePlayer(context) : ExoPlayer
        +getOrCreatePlayer(context) : ExoPlayer
        +play(context, station) : void
        +playQueue(context, stations, startIndex) : void
        +togglePlayPause() : void
        +stop(context) : void
        -setStationItem(player, station) : Boolean
        -startService(context) : void
    }

    class PlaybackService {
        -notificationManager : PlayerNotificationManager?
        -player : Player?
        -idleListener : Player.Listener
        +onCreate() : void
        +onStartCommand(intent, flags, startId) : Int
        +onDestroy() : void
        -buildNotification(channelId) : Notification
    }

    PlayerManager --> PlaybackService : "starts foreground service"
    PlaybackService --> PlayerManager : "gets ExoPlayer instance"
```

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

### Process Lifetime and Player State Diagram
```mermaid
stateDiagram-v2
    [*] --> NoPlayer
    NoPlayer --> Built : "ensurePlayer called once"
    Built --> Preparing : "prepare / play"
    Preparing --> Ready : "stream ready"
    Ready --> Paused : "pause"
    Paused --> Ready : "play"
    Ready --> Stopped : "stop / stop service"
    Paused --> Stopped : "stop"
    Ready --> Idle : "stream completes or error"
    Paused --> Idle : "completion or stop behavior"
    Idle --> NoPlayer : "PlaybackService stopsSelf when STATE_IDLE"
    NoPlayer --> Built : "next play call rebuilds"
```

This model reflects:
- Single construction per process
- Explicit stop clearing state and service
- Automatic cleanup when playback becomes idle

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

### UI Subscription and Control Flow
`NowPlayingScreen` subscribes to `PlayerManager.currentStation`, `isPlaying`, `nowPlaying`, and `error`. Its control buttons call:
- `PlayerManager.togglePlayPause()`
- `PlayerManager.stop(ctx)`

The app-wide bottom bar also observes `PlayerManager.currentStation` and `isPlaying` so background playback status stays visible even while navigating between tabs. `StationDetailScreen` hands a station to its parent screen’s play callback, eventually invoking the same manager APIs.

**Section sources**
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)

### Requested Cross-Check: Background Playback and `PlayerManager.play(...)`
- UI routes through `play(...)` → `ensurePlayer(...)` → `startService(...)`
- `PlaybackService.onCreate(...)` obtains the same instance via `getOrCreatePlayer(...)`, ensuring a single player across UI and background layers
- `onStartCommand(...)` handles sticky restarts while guarding against restarting an empty queue

This chain confirms that `PlayerManager` drives both UI and background state, and that the singleton guarantees persistence across Activity recreation while keeping a single media pipeline.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

## Dependency Analysis
External runtime dependencies include:
- AndroidX Media3 `ExoPlayer` and `Player.Listener`
- Kotlin `kotlinx.coroutines` `StateFlow`, `MutableStateFlow`, and coroutines
- System notifications and foreground service framework
- Application settings and data store for recents and favorites

Internal relationships:
- `PlayerManager` → `SettingsStore.addRecent(...)` during play
- `PlayerManager` → `PlaybackService.startForegroundService(...)`
- `PlaybackService` → `PlayerManager.getOrCreatePlayer(...)`

```mermaid
graph LR
    PM["PlayerManager"] --> SS["SettingsStore"]
    PM --> SVC["PlaybackService"]
    SVC --> PM
    PM --> MF["Media3 ExoPlayer"]
    PM --> ST["StateFlow Outputs"]
```

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

## Performance Considerations
- Single construction: caching the player avoids repeated expensive native allocation.
- Listener installation inside the builder result avoids duplicate listeners across calls.
- Idle-based automatic teardown frees native resources and avoids stale foreground notifications.
- UI observation uses `StateFlow`, avoiding redundant re-rendering by subscribing once per composable.
- Queue filtering removes invalid streams before preparing, reducing failed native prepare calls.
- For high-concurrency extensions, wrap `ensurePlayer` construction in synchronization or an atomic reference pattern to prevent race conditions.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common symptoms and causes:
- Stream unavailable early
  - Cause: filtered queues contain no resolvable URL, or `setStationItem` receives a blank URL.
  - Effect: `_error` is set to `"Stream unavailable"` and no prepare is issued.
  - Resolution: verify `Station.urlResolved` / `Station.url` and filter results before calling `play` or `playQueue`.
- Controls become unresponsive after stop
  - Cause: `stop(...)` calls `player.stop()` and clears state flows.
  - Resolution: use `togglePlayPause()`, which reloads the current station into the queue when idle, then calls `prepare()` and `play()`.
- Notification persists after playback ends
  - Cause: Foreground service remains while not idle.
  - Effect: `PlaybackService.idleListener` stops the foreground service when `STATE_IDLE` is received.
  - Resolution: ensure playback is actually stopped or allowed to reach idle; do not suppress idle events.
- Audio focus or system handling
  - Audio attributes are configured at build time with music content type and media usage. If device routing behaves oddly, keep these attributes and avoid overriding them after construction.
- Process-killed restart
  - `onStartCommand(...)` refuses to continue if `intent == null` and there is no queue, stopping the service cleanly.

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

## Conclusion
The lifecycle subsystem centers on one singleton manager that owns a single `ExoPlayer`. Lazy initialization keeps native resources cheap until the first play, while a single listener normalizes Media3 events into typed `StateFlow`s for the UI. `PlaybackService` obtains the same instance, which is what keeps audio continuous across Activity restarts and process lifecycle changes. Stop and idle behaviors release resources deliberately, and toggle logic reloads state when the player is idle. Extending the component responsibly requires preserving this singleton contract and adding safe concurrent construction guards if parallel threads become involved.

[No sources needed since this section summarizes without analyzing specific files]