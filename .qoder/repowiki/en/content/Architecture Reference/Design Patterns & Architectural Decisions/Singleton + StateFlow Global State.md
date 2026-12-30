# Singleton + StateFlow Global State

<cite>
**Referenced Files in This Document **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [TESTING.md](file://docs/TESTING.md)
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

NetRadio is a single-activity, Compose-based Android radio player. Instead of using Jetpack ViewModels to hold state per screen, the app centralises global application state in four Kotlin `object` singletons: `PlayerManager`, `SettingsStore`, `CacheStore`, and `StationStore`. Each singleton exposes immutable `StateFlow` values that screens read through `collectAsState`. When a value changes, every screen currently observing the flow is automatically recomposed with the new value — no manual observers or callbacks are required.

This document explains how these four singletons work, why this pattern was chosen over ViewModel for NetRadio's specific constraints, the lifecycle coupling introduced by holding an `ExoPlayer` inside an `object`, and the trade-offs (testing difficulty, process-wide leaks, concurrent playback handling). It also contrasts the persistent stores with `StationStore`, a lightweight in-process helper that does not persist to disk.

## Project Structure

The relevant source files sit under three packages:

| Package | Purpose | Key Files |
|---|---|---|
| `com.netradio.app.player` | Shared media playback controller holding the single `ExoPlayer` instance | `PlayerManager.kt` |
| `com.netradio.app.store` | Persistent and in-process global state via DataStore and `StateFlow` | `SettingsStore.kt`, `CacheStore.kt`, `StationStore.kt` |
| `com.netradio.app.playback` | Foreground service that binds to the shared player and shows the notification | `PlaybackService.kt` |
| `com.netradio.app.ui` | Compose UI; screens consume all singletons | `NetRadioApp.kt`, `NowPlayingScreen.kt`, `FavouritesScreen.kt` |

```mermaid
graph TB
    subgraph "UI Layer"
        NP["NowPlayingScreen"]
        NS["NetRadioApp<br/>Bottom bar mini-player"]
        FS["FavouritesScreen"]
    end

    subgraph "Global State Singletons"
        PM["PlayerManager"]
        SS["SettingsStore"]
        CS["CacheStore"]
        STS["StationStore"]
    end

    subgraph "Platform / Persistence"
        EP["ExoPlayer (managed)"]
        PS["PlaybackService"]
        DS["DataStore preferences"]
    end

    NP --> PM
    NP --> SS
    NP --> STS
    NS --> PM
    NS --> SS
    FS --> SS
    PM --> EP
    PM --> PS
    PM --> SS
    PS --> PM
    SS --> DS
    CS --> DS
```

**Diagram sources **
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Core Components

All four components are declared as Kotlin `object` singletons. They follow the same structural contract:

- A private `MutableStateFlow` holds the current value.
- A public `StateFlow` property exposes it via `asStateFlow()` so external code cannot overwrite it directly.
- Methods mutate the private flow, triggering automatic recomposition on all collectors.

### PlayerManager

Holds the application-wide playback state and the platform `ExoPlayer` resource.

| Public exposure | Type | Meaning |
|---|---|---|
| `currentStation` | `StateFlow<Station?>` | The station currently set on the player |
| `isPlaying` | `StateFlow<Boolean>` | Whether the stream is actually playing |
| `nowPlaying` | `StateFlow<String?>` | Stream metadata title (may differ from station name) |
| `error` | `StateFlow<String?>` | Last displayed error string, cleared on successful play |

Internally it tracks `_currentStation`, `_isPlaying`, `_nowPlaying`, `_error`, plus two mutable platform fields: `exoPlayer` and `appContext`. The listener wired into the `ExoPlayer` pushes back into those flows on `onIsPlayingChanged`, `onMediaMetadataChanged`, and `onPlayerError`.

Key methods:

- `ensurePlayer(context)` — lazily builds the `ExoPlayer` with music audio attributes and registers the listener; caches the resulting object in the singleton.
- `play(context, station)` — sets one media item, prepares, plays, updates flows, starts the foreground service, and asynchronously records a recent entry.
- `playQueue(context, stations, startIndex)` — builds a full queue, seeks to `startIndex`, and mirrors the same flow updates.
- `togglePlayPause()` — pauses if playing, or re-prepares when idle (reloading the queued item if the queue was cleared), then resumes.
- `stop(context)` — stops the player, clears flows, and stops the service.

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)

### SettingsStore

Persists user settings and collections through Android DataStore (Protocol Buffers backing file `settings`). It uses a swapable `storeFactory` field (`internal var storeFactory`) so tests can point each test at its own temporary file.

| Flow | Persistence key(s) | Content |
|---|---|---|
| `isDark` | `dark` | Boolean defaulting to `true` |
| `favouriteStations` | `fav_json` → fallback `fav_set` | Full `Station` list, migrated from legacy id-only set |
| `favourites` | derived | Set of `Station.favouriteKey()` strings |
| `customLists` | `custom_lists_json` | List of `CustomList(id, name, stations)` |
| `recent` | `recent_json` | List of `RecentEntry`, newest first, capped at 20 |

Mutating methods: `setDark`, `setFavourites`, `toggleFavourite`, `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList`, `setRecents`, `addRecent`.

`StationStore.selected` differs fundamentally: it has **no persistence keys**, no DataStore access, and no JSON serialization. It only mutates a `MutableStateFlow` in memory, making it a cheap, ephemeral in-process pointer used to carry a `Station` across nested destinations without re-reading storage.

**Section sources**
- [SettingsStore.kt:20-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L158)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

### CacheStore

A second DataStore file named `cache` that caches network-derived data (popular stations, tag lists, search history). Unlike `SettingsStore`, it never exposes a `Flow`-to-Disk write bridge for UI-driven mutations of cached network results — `setPopular`/`setTags`/`addRecentSearch` are invoked after a successful network round trip.

**Section sources**
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

### StationStore

An in-process helper with exactly two members: a private `_selected` and a public `selected: StateFlow<Station?>`. The sole writer is `select(station)`. There is no migration, no backup, and no restart recovery — if the process dies, `selected` is lost and readers resume as `null`.

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Architecture Overview

The singleton layer sits between the UI and the platform. Screens observe `StateFlow` values; services and managers push new values. Because the flows live in process-global `object`s, every screen that collected them observes the same channel — which is precisely what makes cross-tab state (mini-player on non-Now Playing tabs, favourites everywhere, dark theme everywhere) trivial to implement.

```mermaid
sequenceDiagram
    participant Screen as "Composable Screen"
    participant PM as "PlayerManager"
    participant PS as "PlaybackService"
    participant Exo as "ExoPlayer"

    Screen->>PM: collectAsState(currentStation)
    Screen->>PM: play(context, station)
    PM->>PM: ensurePlayer(context)
    PM->>Exo: setMediaItem(...), prepare(), play()
    Exo-->>PM: onIsPlayingChanged(true)
    PM-->>Screen: _isPlaying emits true
    PM-->>Screen: _currentStation emits station
    PM->>PS: startForegroundService(Intent)
    PS->>PS: onCreate -> getOrCreatePlayer(this)
    PS->>Exo: addListener(idleListener)
    Note over Screen,PS: Notification appears and stays alive while streaming
    Exo-->>PS: onPlaybackStateChanged(IDLE)
    PS->>PS: stopForeground + stopSelf()
```

**Diagram sources **
- [PlayerManager.kt:44-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L44-L182)
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)

**Section sources**
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Detailed Component Analysis

### Why This Pattern Over ViewModel

Jetpack `ViewModel` ties state ownership to a lifecycle owner (an Activity or a Navigation graph destination). NetRadio has neither a fragment hierarchy nor per-screen lifecycle owners: the app runs inside one activity with one navigation host, and the bottom bar keeps a **single screen instance per tab**. Crucially, six bottom-tabs share one screen instance at a time, but playback state must remain identical regardless of which tab is active — if you press Home while browsing Stations and resume on Now Playing, the player and its `currentStation` must still be correct.

ViewModels would either:
- Be scoped to a destination and destroyed on navigation away, losing playback state; or
- Live in a parent scope that spans all tabs, making them effectively equivalent to process-global singletons but with extra overhead.

Because the app needs **exactly one source of truth with no navigation-based lifecycle management**, a plain `object` singleton is the most direct fit: one instance per process lifetime, visible from any composable without injection plumbing.

**Section sources**
- [NetRadioApp.kt:88-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L88-L200)

### How Screens Consume State

Screens call `collectAsState` on any `StateFlow` they need. The canonical example is reading playback state in the Now Playing screen, and the bottom bar reads the same flows to render the mini-player on tabs other than Now Playing:

- `val station = PlayerManager.currentStation.collectAsState()`
- `val isPlaying = PlayerManager.isPlaying.collectAsState()`
- `val meta = PlayerManager.nowPlaying.collectAsState()`
- `val error = PlayerManager.error.collectAsState()`
- `val favs by SettingsStore.favourites(ctx).collectAsState(initial = emptySet())`
- `val customLists by SettingsStore.customLists(ctx).collectAsState(initial = emptyList())`

Each recomposition re-reads the latest value because `collectAsState` derives a `State<T>` whose `value` is driven by the flow's emitted items. No `Observer`, `LiveData`, or event bus is involved.

The same technique is reused for the bottom bar's mini-player: it collects `currentStation` and `isPlaying` once, and conditionally renders a surface containing play/pause/stop buttons bound to `PlayerManager.togglePlayPause()` and `PlayerManager.stop(ctx)`.

**Section sources**
- [NowPlayingScreen.kt:63-90](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L63-L90)
- [NetRadioApp.kt:200-250](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L200-L250)

### Lifecycle Coupling: `ensurePlayer` and `stop`

`PlayerManager.ensurePlayer(context)` is called on first `play()`, `playQueue()`, `getOrCreatePlayer()`, or `togglePlayPause()`. Only there does it create the `ExoPlayer` with:

- `AudioAttributes` configured as music content with `USAGE_MEDIA`;
- a `Player.Listener` that pushes `isPlaying`, `nowPlaying`, and `error` back into their flows.

The player is stored in a mutable field on the singleton and never released inside the class. `stop(context)` calls `player.stop()`, resets `playWhenReady`, clears `_nowPlaying` and `_isPlaying`, and calls `context.stopService(...)`. However, if the caller forgets to invoke `stop()`, the `ExoPlayer` and the attached service remain alive until the process terminates. This is the core lifecycle coupling: the singleton owns platform resources unbounded by any UI lifecycle.

`PlaybackService` mitigates this partially: it adds an `idleListener` that removes itself from the foreground when `onPlaybackStateChanged` reaches `STATE_IDLE`, and its `onStartCommand` short-circuits when restarted with a null intent and an empty queue (the case where the process was killed and the service re-created).

```mermaid
flowchart TD
    Start(["play(context, station)"]) --> Ensure["ensurePlayer(context)"]
    Ensure --> HasPlayer{"Player already created?"}
    HasPlayer -->|No| Build["Build ExoPlayer<br/>+ register Listener"]
    HasPlayer -->|Yes| UseExisting["Reuse existing instance"]
    Build --> UseExisting
    UseExisting --> Validate["validate url via setStationItem"]
    Validate --> Valid{"Url valid?"}
    Valid -->|No| SetError["_error = 'Stream unavailable'"]
    Valid -->|Yes| Prepare["prepare() + play()"]
    Prepare --> UpdateFlows["update currentStation / nowPlaying / error"]
    UpdateFlows --> StartService["startForegroundService(PlaybackService)"]
    StartService --> AddRecent["IO coroutine: addRecent(context, station)"]
    AddRecent --> End(["Return"])
    SetError --> End
```

**Diagram sources **
- [PlayerManager.kt:44-130](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L44-L130)
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)

**Section sources**
- [PlayerManager.kt:44-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L44-L182)
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)

### Trade-Offs and Costs

#### Testing Difficulty

Because the singletons are process-wide objects with hidden mutable state, unit tests cannot simply construct a fresh instance. Tests must reach `internal` members — specifically `SettingsStore.storeFactory`, which the test replaces with a `PreferenceDataStoreFactory` producing a temporary file per test. The same principle applies to `PlayerManager`, which holds an actual `ExoPlayer`; therefore it has **no automated tests** and is covered only by the manual playback pass described in the project's testing documentation.

| Aspect | Implication |
|---|---|
| Isolation | Not guaranteed — a previous test's mutation may leak unless explicitly reset |
| Construction model | Tests call setup methods (`setUp` / `@Before`) that wire a temporary `DataStore` and cancel the scope in `@After` |
| Coverage gap | `PlayerManager` / `PlaybackService` are not exercised by automation — see `docs/TESTING.md` |

**Section sources**
- [SettingsStoreTest.kt:29-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L29-L97)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

#### Leak Risk

An uncleaned `object` can leak services. `PlayerManager.startService` wraps the service start in a try/catch that swallows exceptions, so a failed start does not propagate — the caller sees no error even though no service is running. Worse, repeated unhandled `play()` calls accumulate internal state (`_currentStation`, `_nowPlaying`, `_error`) without cleanup. If the application exits without calling `stop()`, the `ExoPlayer` reference is abandoned and the OS must reclaim it, potentially leaving the notification visible.

#### Concurrent Play Reconciliation

Two simultaneous `play()` calls both proceed through `ensurePlayer()` and call `setStationItem`, `prepare`, `play`, and update flows. Since `ExoPlayer.setMediaItem` replaces the previous item and `play()` starts playback immediately, the second call wins and the first request's target station may never play. There is no explicit lock around the critical section; the reconciliation relies entirely on the order of calls on the main path plus the synchronous `prepare()`/`play()` sequence. In practice this means the last caller wins rather than queuing requests deterministically.

**Section sources**
- [PlayerManager.kt:131-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L131-L182)
- [SettingsStore.kt:77-86](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L77-L86)

## Dependency Analysis

```mermaid
classDiagram
    class PlayerManager {
        -ExoPlayer? exoPlayer
        -Context? appContext
        -MutableStateFlow~Station?~ _currentStation
        -MutableStateFlow~Boolean~ _isPlaying
        -MutableStateFlow~String?~ _nowPlaying
        -MutableStateFlow~String?~ _error
        +StateFlow~Station?~ currentStation
        +StateFlow~Boolean~ isPlaying
        +StateFlow~String?~ nowPlaying
        +StateFlow~String?~ error
        +ensurePlayer(context) ExoPlayer
        +play(context, station) void
        +playQueue(context, stations, startIndex) void
        +togglePlayPause() void
        +stop(context) void
    }

    class SettingsStore {
        +storeFactory(Context) DataStore~Preferences~
        +isDark(context) Flow~Boolean~
        +setDark(context, value) void
        +favouriteStations(context) Flow~List~
        +favourites(context) Flow~Set~
        +setFavourites(context, stations) void
        +toggleFavourite(context, station) void
        +customLists(context) Flow~List~
        +addCustomList(context, name, stations) void
        +deleteCustomList(context, listId) void
        +addStationToList(context, listId, station) void
        +removeStationFromList(context, listId, station) void
        +recent(context) Flow~List~
        +setRecents(context, entries) void
        +addRecent(context, station) void
    }

    class CacheStore {
        +popular(context) Flow~List~
        +setPopular(context, stations) void
        +tags(context) Flow~List~
        +setTags(context, tags) void
        +recentSearches(context) Flow~List~
        +addRecentSearch(context, query) void
    }

    class StationStore {
        -MutableStateFlow~Station?~ _selected
        +StateFlow~Station?~ selected
        +select(station) void
    }

    class PlaybackService {
        -PlayerNotificationManager? notificationManager
        -Player? player
        +onCreate() void
        +onStartCommand(intent, flags, startId) int
        +onDestroy() void
    }

    PlayerManager --> SettingsStore : "adds recents"
    PlayerManager --> PlaybackService : "starts / stops"
    PlaybackService --> PlayerManager : "getOrCreatePlayer()"
    SettingsStore --> StationStore : "(independent)"
```

**Diagram sources **
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [SettingsStore.kt:20-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [SettingsStore.kt:20-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L158)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Performance Considerations

- **Single `ExoPlayer` instance**: Creating an `ExoPlayer` is relatively expensive (decoders, audio session, binder IPC). Caching it in the singleton avoids repeated allocation and preserves decoder state across navigation.
- **Flow fan-out**: Every composable collecting a `StateFlow` receives every emission. The bottom bar and multiple screens collecting `currentStation` and `isPlaying` means each change triggers independent recompositions — acceptable here because the payload is small, but a high-frequency flow (like `nowPlaying` on rapid metadata events) should be throttled or collapsed if needed.
- **Background IO writes**: `addRecent` is launched on `Dispatchers.IO` from the UI thread, keeping the main path fast and decoupled from DataStore I/O. All `edit {}` blocks run synchronously within the DataStore background context, so callers must use `suspend`.
- **Capped collections**: `recent` entries are truncated to 20 on write, and `customLists` avoid duplicate stations using an O(n) scan before insert — bounded by collection size and thus safe for typical usage.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Duplicate Play Requests

**Symptom:** Tapping a station twice quickly results in the second tap's station playing while the first request appears to be ignored.

**Cause:** Two concurrent invocations of `play(context, station)` both call `setStationItem`, `prepare`, and `play`. There is no lock around the transition, so the second call replaces the media item and starts playback for the newer station.

**Mitigation:**
- Guard the call site so rapid taps are coalesced (debounce at the screen level).
- Internally, consider serialising `play` and `playQueue` through a single coroutine and treating concurrent calls as redundant if a station is already set.
- Inspect `_currentStation` before starting a new request to detect whether the requested station is already being played.

**Relevant code path:** `PlayerManager.play` / `PlayerManager.playQueue` / `PlayerManager.setStationItem`.

**Section sources**
- [PlayerManager.kt:131-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L131-L182)

### Stale UI After Service Restart

**Symptom:** After the process is killed and the system recreates `PlaybackService`, the UI shows no station or an outdated `nowPlaying` title.

**Cause:** `PlaybackService.onCreate` calls `PlayerManager.getOrCreatePlayer(this)` to reuse the singleton's `ExoPlayer`, but the `PlayerManager` flows (`_currentStation`, `_nowPlaying`, `_error`) were **not** restored from any persisted record. On a cold restart, the player may already have a queue, yet the flows still hold `null`/`false` because the listener is rebound without resetting the flow values. Additionally, `onStartCommand` returns early when `intent == null && player.mediaItemCount == 0`, so a restart with no queue silently stops the service.

**Mitigation:**
- On `PlaybackService.onCreate`, sync flow values from `player.mediaItems` (title, artwork, mediaId) into `_currentStation`/`_nowPlaying` so the UI catches up.
- Persist `currentStation` alongside `isPlaying` in `SettingsStore` (or restore from `CacheStore`'s popular list) so a post-restart `togglePlayPause` can find the right item.
- Watch `player.onMediaMetadataChanged` after rebinding and force a flow update.

**Relevant code paths:** `PlaybackService.onCreate`, `PlaybackService.onStartCommand`, `PlayerManager.ensurePlayer` listener wiring.

**Section sources**
- [PlaybackService.kt:36-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L36-L97)
- [PlayerManager.kt:44-72](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L44-L72)

### Station ID Ambiguity Across Identifiers

**Symptom:** Adding a station to favourites/recents sometimes matches an unexpected item, or a toggle fails to remove it.

**Cause:** `Station.favouriteKey()` prefers `id`, falls back to `name`, then to `urlResolved`/`url`. Two stations with the same `id` collide; stations lacking both `id` and `url` collide on `null`. `SettingsStore.sameAs` deliberately requires both sides non-null, so `(null == null)` is not treated as equal — matching only happens when identities exist.

**Mitigation:** Ensure incoming stations carry a stable UUID `id` wherever possible (the API does for favourites refresh, which is why `FavouritesViewModel.load` maps uuid-only ids through the repository).

**Section sources**
- [SettingsStore.kt:145-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L155)
- [SettingsStore.kt:77-86](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L77-L86)
- [FavouritesScreen.kt:48-66](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L48-L66)

## Conclusion

NetRadio's global-state strategy is a deliberate simplification. Four Kotlin `object` singletons provide one source of truth for playback and user data, and every screen consumes values through `collectAsState` so recomposition is automatic and side-effect free. This works cleanly for NetRadio's constraint — one activity, one navigation host, six tabs sharing one screen instance — where a navigation-bound ViewModel would either destroy useful state or become indistinguishable from a process-global singleton.

The costs are real and documented in the codebase: process-wide mutable state complicates isolated unit tests (hence the `internal storeFactory` injection and the explicit coverage gap for `PlayerManager`); platform resources held in the singleton outlive the UI unless explicitly stopped; and concurrent `play()` calls win-by-order rather than being reconciled deterministically. For future iterations, a modest shift toward a long-lived ViewModel (e.g., retained via a navigation-graph-level factory) or a dedicated process-scoped manager class with an explicit lifecycle hook would retain the simplicity while removing the leak risk and improving test isolation — without changing the UI consumption contract, since `collectAsState` continues to work on any `StateFlow`.

[No sources needed since this section summarizes without analyzing specific files]