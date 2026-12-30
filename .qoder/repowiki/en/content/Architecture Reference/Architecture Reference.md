# Architecture Reference

<cite>
**Referenced Files in This Document**   
- [README.md](file://README.md)
- [spec.txt](file://spec.txt)
- [build.gradle.kts](file://build.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [app/src/main/java/com/netradio/app/data/Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [app/src/main/java/com/netradio/app/data/Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [app/src/main/java/com/netradio/app/data/Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [app/src/main/java/com/netradio/app/store/StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
</cite>

## Table of Contents

1. Introduction
2. Project Structure
3. Core Components
4. Architecture Overview
5. Detailed Component Analysis
6. Dependency Analysis
7. Performance Considerations
8. Troubleshooting Guide
9. Conclusion

## Introduction

NetRadio is a single-module Android application that browses the community-maintained radio-browser.info directory and plays internet radio streams through ExoPlayer. Its design deliberately separates concerns into functional layers rather than following a strict MVC split:

- `ui/` renders Compose screens, collects state flows, and initiates play actions.
- `data/` abstracts the remote directory behind `RadioRepository`, while `RadioBrowserClient` and `RadioBrowserService` implement Retrofit-backed HTTP infrastructure.
- `store/` owns two DataStore Preference files and exposes reactive collections for favourites, recents, custom lists, theme preference, cached API responses, and backup import/export.
- `player/` holds exactly one process-wide `ExoPlayer`, builds `MediaItem` values, and exposes current station, playback state, and error state as `StateFlow` values.
- `playback/` binds that player to a foreground `Service`, updates the media notification, and tears itself down when playback reaches `STATE_IDLE`.

The specification calls for minimal resource use, broad device compatibility, strict error checking with fallbacks, local caching, and background playback; the README confirms the app keeps cache and user data on device only and offers no account or tracking. The repository contains a small number of Kotlin classes plus UI tests, Robolectric unit tests, mock-server client tests, and a manual playback verification checklist.

This document describes each layer, how components interact, why key architectural decisions were made, and which changes affect other modules so contributors understand dependency ripple effects.

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [spec.txt:1-62](file://spec.txt#L1-L62)
- [app/build.gradle.kts:80-116](file://app/build.gradle.kts#L80-L116)

## Project Structure

All runtime code lives under `app/src/main/java/com/netradio/app/`:

| Directory | Responsibility | Primary collaborators |
|---|---|---|
| `ui/` | Compose navigation, screen composition, material styling | `PlayerManager`, `Store` objects, `SearchViewModel` |
| `data/` | Station domain model and directory abstraction | `RadioBrowserClient`, `RadioBrowserService`, `Station`, `Country`, `Tag` |
| `player/` | Singleton ExoPlayer lifecycle, media items, StateFlow publishing | `PlaybackService`, `SettingsStore` |
| `playback/` | Foreground Service, media notification, idle teardown | `PlayerManager` |
| `store/` | DataStore persistence, flow-backed read APIs, JSON backup | `SettingsStore`, `CacheStore`, `StationStore`, `UserDataBackup` |
| test sources | Client retry, repository mirror failover, store persistence, main navigation, settings | JUnit, Coroutines Test, Robolectric, MockWebServer |

```mermaid
graph TB
    subgraph Presentation
        NetRadioApp["NetRadioApp<br/>Navigation, Scaffold, Bottom Bar"]
        NowPlayingScreen["NowPlayingScreen"]
        ListDetailScreen["ListDetailScreen"]
        SearchViewModel["SearchViewModel"]
    end

    subgraph Domain
        RadioRepository["RadioRepository<br/>Mirror Failover"]
    end

    subgraph Infrastructure
        RadioBrowserClient["RadioBrowserClient<br/>OkHttp + Retrofit factory"]
        RadioBrowserService["RadioBrowserService<br/>Retrofit interface"]
    end

    subgraph Persistence
        SettingsStore["SettingsStore<br/>settings file"]
        CacheStore["CacheStore<br/>cache file"]
        StationStore["StationStore<br/>process-selected station"]
        UserDataBackup["UserDataBackup<br/>Import/Export"]
    end

    subgraph PlayerEngine
        PlayerManager["PlayerManager<br/>Singleton ExoPlayer"]
        PlaybackService["PlaybackService<br/>Foreground notification"]
    end

    NowPlayingScreen --> PlayerManager
    ListDetailScreen --> PlayerManager
    NetRadioApp --> PlayerManager
    NetRadioApp --> StationStore
    SearchViewModel --> RadioRepository
    PlayerManager --> SettingsStore
    PlayerManager --> PlaybackService
    RadioRepository --> RadioBrowserClient
    RadioBrowserClient --> RadioBrowserService
    UserDataBackup --> SettingsStore
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:70-110](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L110)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:15-40](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L40)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-25](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L25)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:15-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L15-L40)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:14-30](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L30)

The project declares an application Gradle plugin, the Kotlin Android plugin, and the Kotlin serialization plugin at the root level, then configures namespace, SDK levels, Compose, signing, compilation options, and dependencies in `app/build.gradle.kts`. This flat structure supports the documentation’s module view without introducing multiple Gradle modules; the layers are separated by package convention instead.

**Section sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

## Core Components

### RadioRepository

`RadioRepository` is the domain abstraction over the network layer. It accepts the mirror URL list and a `serviceFor` factory through its constructor. By default, it uses `RadioBrowserClient.serverList()` and `RadioBrowserClient::serviceFor`, but a call site can supply an alternate list or a test factory that returns a fake or mock service. This makes injectable testing possible without reflection or global mutation.

The repository implements mirror failover in a private generic helper. On `IOException`, every configured mirror is tried; on `HttpException` with a status code 500 or higher, the next mirror is attempted. A `CancellationException` propagates immediately so coroutine cancellation from UI recomposition, job scope cleanup, or upstream cancellation is not masked. Client-side parameter validation failures and decoding errors break out of the loop because they will not succeed on another mirror.

After successful network calls, station results are cleaned before reaching UI code: non-alphanumeric prefix characters are trimmed, names longer than 75 characters are truncated, tag fields are truncated to 100 characters, duplicate names are reduced to one entry per normalized name, and alphabetical sorting is disabled for top stations so the server-side vote ranking remains visible.

Repository operations include search by name, top stations by vote count, tags, stations by tag, stations by country code, fuzzy country lookup, and bulk station retrieval by UUIDs. Country name matching provides exact alias mappings such as UK aliases mapped to `GB`, case-insensitive list matching, approximate name matching sorted by station count, optional ISO code matching, and a final fuzzy endpoint as last resort.

Because mirror switching belongs here, the repository also knows which request endpoints should be retried against another path — for example, `stationsByTag` tries the query-parameter endpoint first and falls back to the path-based endpoint when that specific call fails.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L30)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:32-46](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L32-L46)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:48-78](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L48-L78)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:80-135](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L80-L135)

### RadioBrowserClient and RadioBrowserService

`RadioBrowserClient` is an `object` factory. It stores four mirror base URLs, creates one shared OkHttp instance with a required `User-Agent` header, conditionally adds debug logging, serializes unknown keys safely, and lazily constructs a separate Retrofit instance for each requested base URL. Resulting services are cached in a concurrent map keyed by base URL.

`RadioBrowserService` is the Retrofit interface mapping directory endpoints for station search, votes, tags, tag listings, country codes, country names, geographic search, UUID groups, countries, and fuzzy country searches. These methods return plain domain models; there is no wrapper class containing success, failure, or retry state. That decision moves error handling entirely into `RadioRepository`, where mirror policy can make informed decisions.

Both pieces are infrastructure: they do not depend on UI, player state, or preference files except through the shared OkHttp client and `BuildConfig.DEBUG`.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)

### PlayerManager

`PlayerManager` is a singleton object holding the single process-wide `ExoPlayer`. Lazily initialized through `ensurePlayer`, the player configures music audio attributes, publishes three state flows for current station, playing flag, and now-playing metadata, plus an error flow for stream problems.

`play(context, station)` validates that the station has a usable URL, builds a `MediaItem` with title and optional artwork URI, prepares the player, starts playback, updates the current station, clears previous metadata and error state, starts `PlaybackService`, and persists the recent station asynchronously on an IO dispatcher.

`playQueue(context, stations, startIndex)` filters out stations without resolvable URLs, locates the intended start index, maps remaining stations into `MediaItem` entries, seeks to the requested item, begins playback, and records the selected station. If filtering removes all playable items, it sets an unavailable-stream error instead of starting silence.

`togglePlayPause` resumes or pauses according to current state. When the player is in `STATE_IDLE` after a stop action or stream failure, the notification’s Stop button clears the queue; the method therefore reloads the current station into a fresh media item, re-prepares the player, restarts the service if needed, and then calls play. This prevents a UI-state inconsistency between the notification control and the underlying media queue.

`stop` stops playback, resets playback-when-ready, clears the now-playing flow value, sets the playing flag to false, and attempts to stop the foreground service. Errors from these context operations are swallowed at that boundary so a stopped-screen transition does not crash the caller.

A subtle consequence of holding exactly one `ExoPlayer` instance is that replacing the currently displayed screen cannot suspend or recreate playback resources; lifecycle-safe recreation must happen elsewhere. The code chooses reuse and idempotent preparation instead.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:15-45](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L45)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:47-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L47-L125)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:127-181](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L181)

### PlaybackService

`PlaybackService` is a `Service` that owns a `PlayerNotificationManager`, forwards events to the shared player instance through `PlayerManager.getOrCreatePlayer`, and displays a low-importance ongoing notification. Its internal `Player.Listener` watches playback state and calls `stopForeground(STOP_FOREGROUND_REMOVE)` followed by `stopSelf()` once the player reaches `STATE_IDLE`.

On creation, the service registers a notification channel, builds a description adapter that returns the media title, artist, and pending open intent, installs previous/next/stop controls, and enters the foreground with notification ID 1001.

`onStartCommand` rejects a sticky restart when there is no process-intent and no media items, stopping the foreground service cleanly. Otherwise it continues returning `START_STICKY`, letting the system attempt recovery while preserving the existing player reference. `onDestroy` detaches the listener, releases the `PlayerNotificationManager` reference, and delegates to the superclass.

The important behavioral contract is ownership inversion: `PlaybackService` does not own the `ExoPlayer`; `PlayerManager` does. The service only observes it and exits when the engine reports idle.

**Section sources**
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)

### Store Layer

Three DataStore preferences files exist:

| File | Owner | Primary contents |
|---|---|---|
| `settings` | `SettingsStore` | Dark theme flag, favourite stations, recent entries, custom lists |
| `cache` | `CacheStore` | Popular stations, tag list, recent search history |
| Process memory | `StationStore` | Screen-scoped selected station |

`SettingsStore` is a mutable-object store exposing `Flow` readers backed by DataStore `Preferences.data`. Favourites support both legacy string-set storage and the current JSON list; writes migrate to JSON and remove the legacy key. Recents store up to 20 entries by insertion order and uniqueness by `favouriteKey()`, using `(id != null && id == other.id) || (url != null && url == other.url && name == other.name)` as identity. Custom lists are persisted as a single JSON array and allow add, delete, insert, and remove operations.

`CacheStore` isolates transient cache entries: popular lists, tags, and search history. Each write replaces or prepends the corresponding JSON blob, trimming duplicates to 20 recent searches.

`UserDataBackup` exports favourites, recents, custom lists, and dark-theme choice into a versioned JSON document and imports by merging new items while ignoring already-present identities. Import never deletes existing device content.

```mermaid
classDiagram
    class Station {
        +String? id
        +String? name
        +String? url
        +String? urlResolved
        +String? favicon
        +String? tags
        +String? country
        +Int? bitrate
        +String? codec
        +Double? geoLat
        +Double? geoLong
    }

    class Country {
        +String name
        +String? code
        +Int stationCount
    }

    class Tag {
        +String? name
        +Int? stationCount
    }

    class SettingsStore {
        +isDark(context) Flow
        +setFavourites(context, stations)
        +toggleFavourite(context, station)
        +customLists(context) Flow
        +recent(context) Flow
        +addRecent(context, station)
    }

    class CacheStore {
        +popular(context) Flow
        +tags(context) Flow
        +recentSearches(context) Flow
    }

    class StationStore {
        +selected : StateFlow~Station?~
        +select(station)
    }

    class UserDataBackup {
        +export(context) String
        +import(context, content) ImportResult
    }

    Station "1" o-- "*" Tag : "tags text deserialized"
    UserDataBackup --> SettingsStore : "reads and writes"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/Station.kt:5-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L5-L22)
- [app/src/main/java/com/netradio/app/data/Country.kt:5-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L5-L11)
- [app/src/main/java/com/netradio/app/data/Tag.kt:5-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L5-L10)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:15-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L15-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:9-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L9-L61)
- [app/src/main/java/com/netradio/app/store/StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:9-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L9-L73)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### UI Layer

`NetRadioApp` composes the Navigation Compose graph, tab destinations, top bar label logic, splash screen, window insets and status-bar color, notification permission request, and a persistent mini-player strip shown below the bottom bar when a station is loaded outside the full-screen Now Playing screen.

`SearchViewModel` is the only component using Jetpack ViewModel in this codebase. It wraps `RadioRepository` directly with a constructor-default instance and exposes `SearchUiState` as a `StateFlow`. Query observation debounces input, filters shorter strings, toggles loading state, and maps exceptions into `SearchUiState.error`.

`NowPlayingScreen` subscribes to `PlayerManager.currentStation`, `isPlaying`, `nowPlaying`, and `error`, displays artwork and track information, and triggers `togglePlayPause`, `stop`, favourites toggling, and list addition.

`ListDetailScreen` fetches custom lists, finds the target list, marks favourites correctly using the station key, starts a queue from the surrounding list, and invokes `PlayerManager.playQueue` with the correct initial index.

Every screen collects flows reactively, so UI recomposition cancels old collection scopes automatically. There is no explicit `Job.cancel` call inside standard screen compositions; cancellation is inherited from Compose’s own recomposition semantics.

**Section sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-110](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L110)
- [app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)

## Architecture Overview

The application uses a layered functional split with one-directional dependencies across most boundaries. `ui` depends on `player`, `store`, and `data`; `player` depends on `playback` and `store`; `data` stays isolated from UI, playback, and store packages; `store` depends only on domain models and DataStore.

### Module Layer View

```mermaid
graph LR
    UI["ui/*"]
    PLAYER["player/PlayerManager"]
    PLAYBACK["playback/PlaybackService"]
    STORE["store/*"]
    DATA["data/*"]
    REMOTE["remote.radio-browser.info mirrors"]

    UI --> DATA
    UI --> STORE
    UI --> PLAYER
    PLAYER --> STORE
    PLAYER --> PLAYBACK
    PLAYBACK --> PLAYER
    DATA --> REMOTE
```

In this diagram, the feedback edge from `PlaybackService` to `PlayerManager` represents notification access to the shared player. There is no structural back-edge from `player` to `ui`, and `data` does not observe store state. Mirror failover remains within `data`, giving the domain layer complete authority over retry policy.

The absence of a third SQL database is deliberate. All user data lives in the `settings` DataStore, while cache entries live in `cache`. No migration script, room schema, or SQLiteOpenHelper exists. Large lists are encoded as JSON blobs, so query performance is limited to in-memory Kotlin collections returned through flow mappers rather than indexed database queries.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L136)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:15-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L182)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:15-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L15-L40)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:9-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L9-L61)

### Request Flow: UI → Repository → Network → Remote Mirrors

```mermaid
flowchart TD
    Start(["Composable or ViewModel"]) --> Query["Search or category request"]
    Query --> Repo{"RadioRepository"}
    Repo --> Validate["Blank name or empty UUIDs handled locally"]
    Validate --> WithFallback["withFallback block iterates configured mirrors"]
    WithFallback --> TryFirst["Call current RadioBrowserService"]
    TryFirst --> Result{"Success?"}
    Result -->|Yes| Clean["Sanitize, deduplicate, optionally sort"]
    Result -->|No| Kind{"Network failure or HTTP 500?"}
    Kind -->|Yes| NextMirror["Try next configured mirror"]
    NextMirror --> TryFirst
    Kind -->|No| ThrowError["Fail with last network or decode exception"]
    Clean --> Return(["List of Station values"])
    ThrowError --> Return
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L30)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:48-78](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L48-L78)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:34-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L34-L58)

Mirror selection is controlled by `RadioRepository.servers` and `serviceFor`. Because `RadioRepository` constructs its default parameters from `RadioBrowserClient`, production behaviour is deterministic: the same four mirrors and the same `User-Agent` behavior apply everywhere unless injected differently. Cancellation escapes through the loop before any retry happens, which protects coroutine lifecycle semantics even while iterating several endpoints.

### Play Sequence: Screen → Player → Service → Notification

```mermaid
sequenceDiagram
    participant Screen as "NowPlayingScreen or ListDetailScreen"
    participant Manager as "PlayerManager"
    participant Store as "SettingsStore"
    participant Service as "PlaybackService"
    participant Player as "Shared ExoPlayer"

    Screen->>Manager: play(context, station)
    Manager->>Manager: validate station URL and build MediaItem
    Manager->>Player: setMediaItem(prepare, playWhenReady = true)
    Manager->>Store: addRecent(context, station)
    Manager->>Service: startForegroundService(Intent)
    Service->>Manager: getOrCreatePlayer(context)
    Service->>Player: attach PlayerNotificationManager
    Service->>Service: create notification channel and startForeground
    Player-->>Manager: isPlaying changed
    Manager-->>Screen: isPlaying StateFlow update
    Player-->>Manager: mediaMetadataChanged
    Manager-->>Screen: nowPlaying StateFlow update
    Player-->>Service: playbackState = STATE_IDLE
    Service->>Service: stopForeground and stopSelf
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt:100-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L100-L200)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:43-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L43-L97)

The play flow deliberately mixes synchronous-looking calls with asynchronous side effects:

1. The caller invokes `play(context, station)`.
2. `PlayerManager.ensurePlayer` creates or returns the singleton `ExoPlayer`.
3. `setStationItem` builds a `MediaItem` and calls `setMediaItem`, `prepare`, and `play`.
4. Current station state, cleared metadata, and cleared error state are emitted through `StateFlow` fields.
5. `startService` launches `PlaybackService` and returns immediately.
6. A coroutine started on `Dispatchers.IO` persistently appends the station to recents.
7. `PlaybackService.onCreate` obtains the same `ExoPlayer` and attaches `PlayerNotificationManager`.
8. Media listeners update `currentStation`, `isPlaying`, and `nowPlaying`.
9. When playback ends or fails, `STATE_IDLE` terminates the foreground service.

`playQueue` follows the same overall path but validates that at least one resolvable URL exists and that the chosen start index maps into the filtered list. Both paths record a recent entry even though the persistence launch is detached from the caller’s coroutine scope; a long-running activity recomposition cannot cancel the write.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:43-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L43-L97)

## Detailed Component Analysis

### Why Singleton Plus StateFlow Instead of Jetpack ViewModel

`PlayerManager` is intentionally a Kotlin `object` holding a single `ExoPlayer`, not an Activity- or screen-scoped `ViewModel`. Two reasons explain the trade-off:

1. **One global media session.** An internet radio app maintains exactly one logical stream regardless of which screen initiated playback. Creating a fresh player per `ViewModel` would interrupt playback on navigation and complicate background-service synchronization.
2. **Minimal boilerplate for a small app.** Adding a `PlayerViewModel` would require passing it to every screen, wiring navigation to retain it, and synchronizing its lifecycle with the foreground service. A singleton plus `StateFlow` provides shared reactive state without those contracts.

The cost is process-wide ownership that does not match Android lifecycle guarantees. `PlayerManager.ensurePlayer` caches an `ExoPlayer` whose destruction path is implicit: callers call `stop(context)`, the service self-stops on idle, and the field is reset when the service dereferences the player. Any future feature requiring a truly per-session player must override `getOrCreatePlayer`, because normal construction is not exposed.

StateFlow was preferred over LiveData or `Channel` because the UI is Compose. `collectAsState` converts these flows into recomposable state with built-in lifecycle-aware subscription, avoiding stale callbacks when screens leave the back stack.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:15-45](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L45)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:110-190](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L110-L190)
- [app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt:30-60](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L30-L60)

### Why Constructor-Based Injection Is Used

`RadioRepository` takes two constructor arguments: a mirror list and a `serviceFor` factory. The defaults route through `RadioBrowserClient`, which preserves production behavior. Tests can pass an alternative list and a factory that returns mock `RadioBrowserService` implementations, keeping repository-level retry logic off the network.

This avoids:

- Global setters that leak configuration into unrelated test runs.
- Reflection factories that hide types from contributors.
- Passing Retrofit instances through deep navigation graphs.

Trade-offs are similar: constructor injection requires care whenever a new collaborator is added, because the default factory is part of the public contract. However, it keeps domain tests fast and deterministic.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-12](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L12)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:34-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L34-L58)
- [app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt:20-27](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L20-L27)

### Why Mirror Failover Belongs in RadioRepository

Placing mirror switching in `RadioRepository` means `RadioBrowserService` stays a thin, framework-only interface. The network layer does not need to know how many mirrors exist, their priority, or whether failures are retryable.

Benefits include:

- Retry policy is visible in one function.
- New mirrors or priorities can be changed by editing `RadioBrowserClient.serverList()`.
- Cancellation semantics can be enforced once for all requests.
- Domain operations like `stationsByTag` can express endpoint-specific fallback rules without duplicating iteration logic.

The trade-off is coupling between repository methods and network error types: `IOException` and `HttpException.code >= 500` are treated as retryable, while decoding and parameter-validation failures are not. Adding a different network library would change this branch; moving retries to a dedicated interceptor would reduce that risk but also move business-like retry policy away from the domain abstraction.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L30)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)

### No Authentication Token Model

The application consumes the community directory without an account or API key. Every request carries a static `User-Agent` header supplied by OkHttp, and `RadioBrowserService` omits authorization headers completely.

Consequences:

- No token refresh, expiry, or invalidation state.
- No login screen or credentials storage.
- Rate limiting and throttling, if any, are opaque to the application and must tolerate retries conservatively.
- Mirror selection cannot be personalized per user.

This reduces surface area dramatically, but it also means the client is subject to the provider’s fairness rules. The repository treats server-side 5xx failures as recoverable, while transient transport failures trigger exhaustive mirror rotation.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:26-37](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L26-L37)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)

### Offline Queue vs Only Recent History

NetRadio does not implement an offline queue. Streams are downloaded lazily by the ExoPlayer media pipeline, and the application tracks playback intent only through two mechanisms:

- `SettingsStore.recent`, which stores up to 20 entries by stable `favouriteKey()`.
- `SettingsStore.customLists`, which stores arbitrary user-curated lists.

There is no download manager, queue position table, retry-after-cache strategy, or partially written media storage surfaced to the app. This limits the app to “play online or report unavailable,” at the expense of much simpler persistence and fewer background jobs.

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:96-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L96-L158)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)

### Synchronous-Looking Calls That Wrap Coroutines

Several store methods have suspension points only where necessary, while some read paths expose `Flow` and others return eager collections or booleans. For example, `SettingsStore.isDark` returns `Flow<Boolean>` directly, while convenience writers perform edits through `edit { }`. Repository calls such as `searchByName` are declared `suspend` and propagate errors normally, making them safe to launch from `viewModelScope`.

A caller-facing consequence is that not every operation needs explicit error handling: callers may wrap calls in `runCatching`, as `SearchViewModel` does. Future synchronous-style wrappers around coroutines must remain consistent with this pattern so callers continue assuming either successful result or thrown exception.

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:36-70](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L36-L70)
- [app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt:41-70](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L41-L70)

### Error Propagation and Resource Cleanup

| Concern | Implementation | Implication |
|---|---|---|
| Network errors | Thrown by repository after exhausting retryable mirrors | Callers must handle exceptions or collect `PlayerManager.error` |
| Stream errors | `_error` flow updated from ExoPlayer listener | UI shows “Stream unavailable” but does not stop playback automatically |
| Cancellation | `CancellationException` propagated from mirror loop and uncaught blocks | Coroutine cancellation is preserved; it is not converted into a retryable error |
| Player lifecycle | Exactly one `ExoPlayer` created once through `ensurePlayer` | Subsequent calls reuse the same instance without recreation |
| Service teardown | Idle listener removes foreground state and calls `stopSelf` | Notification does not linger past stream completion |
| Destruction safety | `onDestroy` detaches listener and clears notification manager reference | Prevents dangling listener references after service disposal |
| Background write | Recent addition launched in its own `Dispatchers.IO` scope | Not cancellable by caller after being launched |
| Exception visibility | `catch (e: Exception)` in `playQueue`, catch blocks in `startService`/`stop` | Low-risk OS calls are tolerated to keep UI transitions smooth |

The combination of `StateFlow.error` and service-driven cleanup works for the expected happy path: a broken stream produces an error message, the notification eventually disappears, and the service shuts down. Unhandled network exceptions travel upward from suspend functions, whereas UI error states are explicitly assigned to flow fields. Contributors adding new failure branches should choose one propagation mechanism deliberately and document whether callers receive exceptions or observe the error flow.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L30)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:26-45](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L26-L45)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:17-25](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L25)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:88-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L88-L97)

## Dependency Analysis

### Module Dependency Direction

| Source module | Depends on | Read direction from | Notes |
|---|---|---|---|
| `ui/*` | `player`, `store`, `data` | — | Renders screens, reads flows, calls `PlayerManager.play*` |
| `player` | `playback`, `store`, `data.model` | `playback` | Owns the sole `ExoPlayer`; notifies service and updates store |
| `playback` | `player` | — | Observes the shared player through `PlayerManager.getOrCreatePlayer` |
| `data` | Retrofit, OkHttp, kotlinx.serialization | — | Purely outbound to remote mirrors; no UI/player/store knowledge |
| `store` | DataStore, `data.Station`, `data.favouriteKey` | — | Two preference files; no Retrofit or network calls |

```mermaid
graph TD
    UI["ui/*"]
    Player["player/PlayerManager"]
    Playback["playback/PlaybackService"]
    Store["store/*"]
    Data["data/*"]
    Remote["remote.radio-browser.info"]

    UI --> Player
    UI --> Store
    UI --> Data
    Player --> Store
    Player --> Playback
    Playback --> Player
    Data --> Remote
    Store -.-> Data
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-15](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L15)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-13](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L13)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-13](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L13)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-5](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L5)

### Ripple Map

| Change location | Likely affected areas | Risk |
|---|---|---|
| `RadioBrowserService` interface | Repository request callers, mirror fallback behavior | Breaking network contract |
| `RadioRepository.withFallback` | Every list screen, search screen, settings discovery path | Changes all mirror behavior globally |
| `RadioBrowserClient.serviceFor` | Injected repositories, tests, mirror caching | May invalidate Retrofit instances |
| `SettingsStore` JSON layout | Backup import/export, migration logic | Silent data corruption if keys change |
| `Station.favouriteKey` | Favourites, recents, lists, backup merging | Existing identities appear duplicated |
| `PlayerManager.play` / `playQueue` | All screens initiating playback, recents | Playback state becomes inconsistent across screens |
| `PlayerManager.togglePlayPause` | Notification controls, now-playing screen | Idle-state reload may restore wrong station |
| `PlaybackService.onCreate` / `onDestroy` | Foreground lifecycle, notification presence | Orphaned notifications or leaked players |
| Compose collection sites | Recomposition frequency, IO dispatch usage | Excessive recomposition causes redundant store reads |

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L136)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:47-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L47-L182)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:43-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L43-L97)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:36-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L36-L158)

## Performance Considerations

The README states that the app should consume minimal resources and limit API demand, which is reflected in several deliberate choices:

- One OkHttpClient and one ExoPlayer avoid repeated socket pools and decoder allocation.
- Retrofit service instances are cached per base URL, preventing duplicate Retrofit builder construction.
- Mirror retries skip non-retryable client and decoding errors after one failed mirror.
- Station deduplication reduces downstream list rendering and storage size.
- Cache files hold only the latest popular list, tags, and search history.
- Recents are capped at 20 entries on every append.
- Recent searches are de-duplicated and limited to 20 entries.
- Debug logging is restricted to `BuildConfig.DEBUG`, so release builds do not allocate interceptors unnecessarily.
- Favicon URLs are wrapped in `runCatching` before parsing, avoiding image-loading exceptions during media-item construction.
- `SettleStore` and `CacheStore` expose `Flow`, allowing Compose to collect only what is rendered, minimizing unnecessary recomposition.
- Search debouncing reduces repeated repository requests while the user types.

Potential optimization opportunities include:

- Moving `Dispatchers.IO` launches into a scoped `CoroutineScope` tied to `PlayerManager` so outgoing writes are cancelled when appropriate.
- Batching multiple recent updates when a queue plays consecutively.
- Introducing an expiry timestamp on cache entries so stale popular lists and tag lists can be evicted without growing indefinitely.
- Preparing a second player buffer for queue navigation instead of rebuilding `MediaItem` arrays on every toggle after idle.
- Limiting country-list load in `stationsByCountryName` to avoid a large JSON payload on every ambiguous country query.
- Replacing unconditional `.clean()` calls with optional cleaning for routes where the caller already sanitized inputs.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:32-78](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L32-L78)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:127-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L182)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:36-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L36-L158)
- [app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt:54-70](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L54-L70)

## Troubleshooting Guide

| Symptom | Likely cause | Where to inspect |
|---|---|---|
| No network results and error shown immediately | Parameter validation or decoding error reached the UI without retries | `RadioRepository.searchByName`, `stationsByUuid`, and calling screens |
| Some mirrors work while others silently fail | Non-retryable exceptions bypass subsequent mirrors | `RadioRepository.withFallback` |
| Station list shows duplicates or reordered top stations | Name sanitization or `sort` flag applied incorrectly | `List.clean` and `topStations` |
| Station detail cannot resolve a playable URL | Only `urlResolved` or `url` starts playback | `PlayerManager.setStationItem` |
| Mini-player controls resume a dead stream | Player entered `STATE_IDLE` but the service has not yet observed idle | `PlayerManager.togglePlayPause` idle branch |
| Notification remains after stream failure | Idle listener did not observe the state transition | `PlaybackService.idleListener` and `onCreate` |
| Playback restarts after leaving Now Playing | Service is sticky and recreates without media items | `PlaybackService.onStartCommand` |
| Recents disappear after a device reboot | Corrupt or incompatible JSON stored under `recent_json` | `SettingsStore.addRecent` and `recent` |
| Imported favourites duplicate previously kept entries | `favouriteKey` matches existing IDs | `UserDataBackup.import` |
| Custom lists merge unexpectedly | De-duplication uses `sameAs`, not raw list name | `SettingsStore.addStationToList` |
| Search keeps requesting after screen navigates away | Coroutine launched from `viewModelScope` should cancel automatically | `SearchViewModel.observeQuery` |
| Build fails for missing keystore properties | Release build expects `keystore.properties` | `app/build.gradle.kts` signing config |

The test suite provides useful anchors:

- `RadioBrowserClientTest` verifies client behavior against a mock server.
- `RadioRepositoryTest` verifies mirror failover.
- `StationTest` covers domain identity helpers.
- `SettingsStoreTest` exercises DataStore-backed store behavior on Robolectric.
- `UserDataBackupTest` checks import/export round-trips.

When debugging playback, begin with `PlayerManager.error`, then check whether `PlaybackService.onCreate` obtained the existing player and whether the notification channel exists. When debugging network issues, check the DEBUG-only OkHttp interceptor output, since release builds suppress verbose logs.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:8-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L30)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:26-45](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L26-L45)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:43-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L43-L97)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:36-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L36-L158)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:40-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L40-L73)
- [app/build.gradle.kts:24-50](file://app/build.gradle.kts#L24-L50)

## Conclusion

NetRadio’s architecture favors simple, testable collaboration over heavyweight frameworks. The domain abstraction in `data/` hides four mirrors and one client behind a small Kotlin interface, while `RadioRepository` owns all retry policy and post-request cleaning. Persistence is split deliberately between a `settings` preference file and a `cache` preference file, with JSON blobs and immutable data classes providing predictable migration-friendly storage.

The most consequential architectural decision is the process-wide singleton `PlayerManager`. It eliminates per-screen player churn and makes a single background stream trivial to coordinate with `PlaybackService` and Compose state. The costs are lifecycle ambiguity, explicit responsibility for cleanup, and a slightly more complex `togglePlayPause` path that must re-create a media item after idle.

Contributors should preserve the one-directional dependency direction: let UI compose and act, let `player` coordinate playback and persistence, let `playback` observe and stop itself, let `data` stay free of Android UI concerns, and let `store` publish clean flows. Mirror failover must remain in `data`, because that is where network failure classification actually belongs. Finally, keep the authentication-free design consistent: adding credentials later will require an explicit token lifecycle, since no refresh or expiry infrastructure exists today.