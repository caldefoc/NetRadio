# Play State Machine & StateFlow Emission

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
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
This document explains the `PlayerManager` state model for NetRadio’s ExoPlayer-backed playback. It covers the terminal player states, explicit transition guards, reactive property types and update rules, Flow composition strategy, an ASCII sequence diagram for a full play request, and performance-oriented design decisions that reduce recomposition work.

The analysis is grounded in the repository’s `PlayerManager`, `NowPlayingScreen`, `PlaybackService`, and `Station` files.

## Project Structure
`PlayerManager` is an application-level singleton that owns one ExoPlayer instance, exposes four reactive properties to Compose UI, and delegates long-running work through `PlaybackService`. The UI collects these flows using Compose’s `collectAsState`, which bridges Kotlin Flows into stable Compose State values.

```mermaid
graph TB
    subgraph "UI Layer"
        NPS["NowPlayingScreen<br/>collects Station, isPlaying, nowPlaying, error"]
    end

    subgraph "Playback Control"
        PM["PlayerManager<br/>exposes currentStation, isPlaying,<br/>nowPlaying, error"]
        EXO["ExoPlayer (Media3)"]
        SVC["PlaybackService<br/>foreground service"]
    end

    subgraph "Data Layer"
        STN["Station data object"]
    end

    NPS --> PM
    PM --> EXO
    PM --> SVC
    PM --> STN
    EXO -- "isPlaying / metadata / errors" --> PM
```

**Diagram sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [NowPlayingScreen.kt:60-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L60-L229)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [NowPlayingScreen.kt:60-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L60-L229)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

## Core Components
- `PlayerManager` is a process-wide `object`. It creates one ExoPlayer, wires listener callbacks, and emits `StateFlow` updates through private mutable flows exposed via `asStateFlow()`.
- The player lifecycle is kept alive as long as a foreground service (`PlaybackService`) is active; it stops itself when ExoPlayer reports `STATE_IDLE`.

Reactive properties exposed by `PlayerManager`:
- `currentStation: StateFlow<Station?>` — Updated whenever `play()` or `playQueue()` begins successful playback selection. It represents the station selected by the caller, not the media item currently rendering.
- `isPlaying: StateFlow<Boolean>` — Driven only by ExoPlayer’s `onIsPlayingChanged` callback; reflects actual playback output.
- `nowPlaying: StateFlow<String?>` — Set to null at each new play request and later updated from ExoPlayer metadata `title`.
- `error: StateFlow<String?>` — Updated on stream filtering/validation failures and on `onPlayerError`; cleared on each new play attempt.

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

## Architecture Overview
`PlayerManager` coordinates three concerns:
- State ownership through `MutableStateFlow` backed fields.
- Player wiring via `ensurePlayer(context)` and Media3 listeners.
- Lifecycle management by launching `PlaybackService` and relying on its idle-cleanup behavior.

```mermaid
graph LR
    A["NowPlayingScreen.playClick / toggle"] --> B["PlayerManager.play / playQueue / togglePlayPause"]
    B --> C["ensurePlayer(context)"]
    C --> D["ExoPlayer setMediaItem(s), prepare(), play()"]
    D --> E["onIsPlayingChanged / onMediaMetadataChanged / onPlayerError"]
    E --> F["_isPlaying / _nowPlaying / _error updates"]
    F --> G["Compose collectAsState recomposition"]
    B --> H["PlaybackService.startForegroundService"]
    H --> I["onPlaybackStateChanged(STATE_IDLE)"]
    I --> J["stopSelf()"]
```

**Diagram sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [PlaybackService.kt:24-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L97)
- [NowPlayingScreen.kt:60-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L60-L229)

## Detailed Component Analysis

### Terminal State Machine and Transition Guards
ExoPlayer controls the actual runtime states: `STATE_IDLE`, buffering/playing transitions, and `STATE_ENDED`. `PlayerManager` does not maintain its own counter; instead it interprets ExoPlayer events and updates derived UI flows. The following terminal machine captures observed behavior plus the required guards.

Terminal states
- Idle
- Preparing
- Playing
- Paused
- Error (transient until next successful start)
- Back to Idle after Stop or after ExoPlayer becomes idle again

Transition table

| From | To | Trigger | Guard |
|---|---|---|---|
| Idle → Preparing | `prepare()` invoked | Valid target station found; no immediate network failure reported | `setStationItem()` returns true; URL present |
| Preparing → Playing | `onIsPlayingChanged(true)` or buffering completes | Player is prepared | `mediaItemCount > 0 && playWhenReady = true` |
| Playing → Paused | User toggles off | `togglePlayPause()` when `isPlaying == true` | Calls `player.pause()` |
| Paused → Playing | User toggles on or queue resumes | `togglePlayPause()` when `isPlaying == false` | If player still has items, resume directly; otherwise reload current station |
| Any → Error | Network/stream failure | `onPlayerError(...)` or `setStationItem()` fails validation | Error text written; subsequent start clears error |
| Playing/Paused → Idle | `stop()` or ExoPlayer reaches `STATE_IDLE` | `stop()` sets `nowPlaying = null`, `isPlaying = false`; service stops itself | Removes service and resets derived flows |

Terminal-style ASCII state machine

```
   +--------+  stop()/Stop action      +------+
   |  Idle  |-------------------------->| Pause*|
   +---^----+                           +------+
       |                                 ^
       | prepare()                       |
       v                                 |
   +-----------+   onIsPlaying=true     +---------+
   |Preparing|--->| Playing ------------>| Paused  |
   +-------^---+                        +----+----+
           |                                |
           | onError or STATE_ENDED         | user toggle OFF
           |                                |
           v                                v
   +-----+-+                             +------+
   | Error |<------------------------------| Pause |
   +--+----+                               +-------+
      |                                       |
      |   user call to play()/playQueue()     | user call to play()/playQueue()
      +---------------------------------------+
          Reset guards: clear error, rebuild item(s), prepare(), play()
          Service started; ExoPlayer goes back to Playing
```

Notes
- `* Pause*` indicates the paused state reached after normal playback (not after error).
- On `STATE_IDLE`, the `PlaybackService` removes itself via `stopSelf()`, making `Idle` the terminal state until the next explicit request.
- The requested guard sequence is preserved: ExoPlayer must be prepared before `play()`, so `togglePlayPause()` re-prepares when the player is idle with an empty item list.

**Diagram sources**
- [PlayerManager.kt:60-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L182)
- [PlaybackService.kt:24-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L97)

**Section sources**
- [PlayerManager.kt:60-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L182)
- [PlaybackService.kt:24-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L97)

### Reactive Property Update Rules
- `currentStation: StateFlow<Station?>`
  - Set in `play(context, station)` and `playQueue(context, stations, startIndex)` immediately after preparing the player.
  - Represents the caller-selected station or filtered start station; it is NOT updated by ExoPlayer callbacks.
- `isPlaying: StateFlow<Boolean>`
  - Only updated in `onIsPlayingChanged(isPlaying)`.
  - UI should treat `true` as “audio is playing”, consistent with the documented derivation rule for display state.
- `nowPlaying: StateFlow<String?>`
  - Set to `null` when a new station or queue starts, ensuring previous title is cleared before metadata arrives.
  - Updated in `onMediaMetadataChanged` from `mediaMetadata.title`.
- `error: StateFlow<String?>`
  - Written on `onPlayerError` and on invalid station selection paths.
  - Cleared in `play()`/`playQueue()` before starting playback.

Flow composition and lifetime
- Each property uses a private `MutableStateFlow` exposed via `asStateFlow()` to create immutable read-only flows for the UI.
- The manager owns the emitter lifecycle and pushes updates from the Main thread callbacks. For UI composition, flows are consumed with `collectAsState`, which integrates with the recomposition engine.
- Using an appropriate sharing strategy ensures the flows remain active only while a collector is present. While Subscribed keeps emission during collection, a timeout avoids holding resources indefinitely when no screen remains subscribed.

Why this matters
- Without sharing, flows without collectors would not emit values, causing lost initial state.
- With unbounded lifetime, background emission would prevent GC of upstream resources even when the UI is gone.
- Choosing a bounded while-subscribed policy allows the UI to receive values efficiently and release them promptly.

[No code snippet included; refer to PlayerManager flow declarations and NowPlayingScreen collections]

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [NowPlayingScreen.kt:60-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L60-L229)

### Full Play Request Sequence (ASCII)
Sequence from the UI click down to ExoPlayer event delivery and UI recomposition:

```text
NowPlayingScreen.playClick
  │
  ├─ collectAsState(currentStation, isPlaying, nowPlaying, error)
  │
  ▼
PlayerManager.play(context, station)
  │
  ├─ ensurePlayer(context): construct ExoPlayer once, register listeners
  │
  ├─ setStationItem(player, station): validate urlResolved/url, build MediaMetadata
  │     └─ Returns false if URL blank → set error and abort
  │
  ├─ player.setMediaItem(item)
  ├─ player.prepare()            └─ triggers PREPARING
  ├─ player.playWhenReady = true
  └─ player.play()               └─ buffered then PLAYING
  │
  ├─ _currentStation.value = station
  ├─ _nowPlaying.value = null
  ├─ _error.value = null
  └─ startService(context)
        │
        └─ PlaybackService.startForegroundService()
              ├─ onCreate(): bind PlayerNotificationManager
              └─ onPlaybackStateChanged(idle) → stopSelf()

ExoPlayer Events delivered to PlayerManager Listener:
  ├─ onIsPlayingChanged(true)  → _isPlaying.value = true
  ├─ onMediaMetadataChanged    → _nowPlaying.value = title
  └─ onPlayerError(e)          → _error.value = "Stream unavailable"

Compose Receiving Updates:
  └─ NowPlayingScreen recomposes on value changes
        ├─ Icon switches PlayArrow ↔ Pause based on isPlaying
        ├─ Title shows station.name
        └─ Secondary text shows nowPlaying when non-null and distinct
```

**Diagram sources**
- [PlayerManager.kt:60-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L182)
- [NowPlayingScreen.kt:60-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L60-L229)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)

**Section sources**
- [PlayerManager.kt:60-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L182)
- [NowPlayingScreen.kt:60-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L60-L229)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)

## Dependency Analysis
`PlayerManager` depends on:
- Media3 ExoPlayer and its `Player.Listener` interface for real-time status.
- `PlaybackService` for Android foreground playback continuity.
- `Station` data object for building media items and titles.

`NowPlayingScreen` depends on:
- All four exposed flows through `collectAsState`.
- Iconography and actions mapped to `togglePlayPause()` and `stop()`.

```mermaid
classDiagram
    class PlayerManager {
        -exoPlayer : ExoPlayer?
        -appContext : Context?
        -_currentStation : MutableStateFlow~Station?~
        -_isPlaying : MutableStateFlow~Boolean~
        -_nowPlaying : MutableStateFlow~String?~
        -_error : MutableStateFlow~String?~
        +getOrCreatePlayer(context) : ExoPlayer
        +play(context, station) : Unit
        +playQueue(context, stations, startIndex) : Unit
        +togglePlayPause() : Unit
        +stop(context) : Unit
        -ensurePlayer(context) : ExoPlayer
        -setStationItem(player, station) : Boolean
        -startService(context) : Unit
    }

    class PlaybackService {
        -notificationManager : PlayerNotificationManager?
        -player : Player?
        -idleListener : Player.Listener
        +onCreate() : Void
        +onStartCommand(intent, flags, startId) : Int
        +onDestroy() : Void
    }

    class Station {
        +id : String?
        +name : String?
        +url : String?
        +urlResolved : String?
        +favicon : String?
    }

    PlayerManager --> ExoPlayer : "owns and listens to"
    PlayerManager --> PlaybackService : "starts/stops"
    PlayerManager --> Station : "reads/builds media item"
    PlaybackService --> PlayerManager : "obtains ExoPlayer"
```

**Diagram sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

## Performance Considerations
- Distinct values: `MutableStateFlow` only triggers downstream updates when a new value is assigned. Because ExoPlayer listener writes are direct assignments to flow values, repeated identical assignments avoid unnecessary recompositions. Keep values genuinely different where needed and rely on assignment equality semantics.
- Derived `nowPlaying`: `nowPlaying` is updated only once per metadata change. During a new play request it is explicitly reset to `null` so the UI quickly clears stale content while metadata arrives. Keeping it derived means UI recomputation can skip heavy formatting until the title becomes available.
- Immediate state vs background tasks: UI-bound updates happen synchronously inside listeners, while `SettingsStore.addRecent` runs on a background scope. This prevents blocking the main thread used by ExoPlayer callbacks and keeps UI updates responsive.
- Player reuse: `ensurePlayer` constructs a single ExoPlayer for the app process. Reusing it avoids expensive codec and pipeline initialization across multiple play requests.
- Service-driven lifecycle: `PlaybackService` watches ExoPlayer idle state and removes itself. This reduces resource retention when playback ends naturally.
- Flow subscription discipline: When integrating with Compose, prefer sharing strategies that keep flows alive only while collected and apply a short timeout so unsubscribed screens do not retain flow subscribers unnecessarily.

[No specific file analysis referenced beyond general guidance above]

## Troubleshooting Guide
Common issues and their likely causes:
- “Stream unavailable” appears immediately
  - The station has no usable URL; `setStationItem` rejects it. Check that `station.urlResolved` or `station.url` is populated before calling `play`/`playQueue`.
- Playback never becomes `Playing`
  - `player.prepare()` may not have succeeded, or the player was not started with `play()`. Ensure the queue path builds items, calls `setMediaItems(items)`, then `prepare()`, `seekTo(...)`, `playWhenReady = true`, and `play()`.
- Error remains visible after retry
  - Errors are cleared at the beginning of each new play request. Retrying after clearing should suppress the old message unless another failure occurs.
- Notification outlives playback
  - The service listens for `STATE_IDLE` and stops itself. If the process restarts sticky, `onStartCommand` checks whether the player has zero items and self-stops early.

Validation checklist
- Confirm that `Station.favouriteKey()` resolves to a stable identity key for favorites/recents.
- Verify that UI reads all four flows via `collectAsState`, including `error`.
- Confirm that `stop()` resets `isPlaying` and `nowPlaying`, and tries to stop the service.

**Section sources**
- [PlayerManager.kt:60-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L182)
- [PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

## Conclusion
`PlayerManager` provides a compact, event-driven state model around ExoPlayer by mapping ExoPlayer’s lifecycle into four focused `StateFlow`s. The terminal state machine is driven by `prepare()`, metadata, errors, pause/resume, and Stop, while `PlaybackService` ensures correct system-level lifecycle. The reactive API favors cheap, distinct updates, derives the display title separately from station identity, and clears transient error state at each new play attempt. Applying a while-subscribed sharing policy with a short timeout keeps flows active only when the UI needs them.