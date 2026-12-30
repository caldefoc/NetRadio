# Component Interaction Model

<cite>
**Referenced Files in This Document **
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [StationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt)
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

NetRadio is an Android radio-station browser and player. Its top-level behavior begins in `MainActivity.onCreate`, which reads the dark-mode preference, installs a Material 3 theme, and hosts the application UI tree built by `NetRadioApp`. The UI tree composes a navigation scaffold, a dynamic top application bar, bottom tabs, feature screens, and a mini-player overlay.

At runtime, screen components call into `PlayerManager` for playback and into `RadioRepository` for network data. Player actions expose reactive `StateFlow`s that Compose observes for recomposition. Network requests travel from screens through the repository into `RadioBrowserClient`, which constructs Retrofit services over `OkHttpClient` and talks to remote Radio Browser mirrors.

This document focuses on how those components interact at runtime: bootstrap ordering, data interaction paths, error propagation, coroutine cancellation semantics, and the relationship matrix between main components.

[No sources needed since this section summarizes project purpose rather than analyzing specific source lines]

## Project Structure

The relevant production code lives in `app/src/main/java/com/netradio/app`. The layout follows a small package-based layering convention:

| Package | Responsibility | Representative files |
|---|---|---|
| Root package | Application entry point | [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt) |
| `ui` | Navigation scaffold and shared app shell | [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt) |
| `ui.theme` | Theme composition | [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt) |
| `ui.screens` | Feature screens and their state holders | [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt), [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt), [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt), [StationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt) |
| `player` | Cross-screen player state and media control | [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt) |
| `playback` | Foreground playback service and notification | [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt) |
| `data` | Station model, tags, client construction, and repository logic | [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt), [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt), [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt) |
| `store` | Preferences, cache, user data, and selected station flow | [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt), [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt), [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt) |

```mermaid
graph TB
    MainActivity["MainActivity"]
    NetRadioApp["NetRadioApp"]
    Theme["NetRadioTheme"]
    Screens["Feature screens"]
    PlayerManager["PlayerManager"]
    PlaybackService["PlaybackService"]
    Repository["RadioRepository"]
    Client["RadioBrowserClient"]
    StoreLayers["SettingsStore<br/>CacheStore<br/>StationStore"]
    Remote["Radio Browser mirrors"]

    MainActivity --> NetRadioApp
    NetRadioApp --> Theme
    NetRadioApp --> Screens
    Screens --> PlayerManager
    Screens --> Repository
    PlayerManager --> PlaybackService
    PlayerManager --> SettingsStore
    Repository --> Client
    Client --> Remote
    Screens --> StoreLayers
    Screens --> PlayerManager
```

**Diagram sources **
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [NetRadioApp.kt:63-68](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L63-L68)
- [Theme.kt:73-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L73-L89)
- [PlayerManager.kt:19-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L19-L30)
- [RadioRepository.kt:8-12](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L12)
- [RadioBrowserClient.kt:12-22](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L22)

The bootstrap path starts with activity creation. The activity sets content, collects `SettingsStore.isDark` as a Compose state value, and passes it to `NetRadioTheme`. The theme chooses light or dark colors and wraps the rest of the tree. That wrapped tree then contains `NetRadioApp`.

**Section sources**
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [Theme.kt:73-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L73-L89)

## Core Components

### Bootstrap Chain

`MainActivity` is intentionally thin. It calls `super.onCreate`, invokes `setContent`, and creates two pieces of UI infrastructure:

1. A flow-based collection of `isDark`.
2. A themed content wrapper around `NetRadioApp`.

The theme object does not own state beyond its input; it selects one of the predefined color schemes and delegates all styling to `MaterialTheme`.

#### Bootstrap Sequence

```mermaid
sequenceDiagram
    participant System as "Android framework"
    participant Activity as "MainActivity"
    participant Settings as "SettingsStore"
    participant Theme as "NetRadioTheme"
    participant App as "NetRadioApp"

    System->>Activity: "onCreate"
    Activity->>Activity: "setContent"
    Activity->>Settings: "isDark(context)"
    Settings-->>Activity: "Boolean Flow"
    Activity->>Theme: "apply colours with dark mode"
    Theme->>App: "compose application tree"
    App-->>System: "Scaffold with navigation and UI"
```

**Diagram sources **
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [SettingsStore.kt:33-35](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L33-L35)
- [Theme.kt:73-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L73-L89)

### Shell Composition

`NetRadioApp` owns:

- Splash delay logic.
- Navigation controller.
- Status-bar appearance updates.
- Notification permission request for Android 13+.
- Bottom destination list.
- Scaffold structure with `TopAppBar`, tab destinations, feature route mapping, and the mini-player overlay.
- Dynamic top-bar title resolution based on back stack.
- Mini-player visibility decisions.
- Playback observation through `PlayerManager.currentStation` and `PlayerManager.isPlaying`.

The splash display has a fixed delay before it is hidden. After that, the screen composes navigation and the top bar. The top bar title maps explicit routes such as “now_playing”, “popular”, “country”, “genres”, “favourites”, “recents”, “add_by_url”, “station_detail”, and tag routes to string resources or decoded tag values. When none matches, the helper uses the current back-stack destination's label resource.

The mini-player overlay appears when a station exists in `PlayerManager` and the current screen is not the now-playing screen. It collects play-state flows from the same global player object so every screen stays visually synchronized with actual playback.

```mermaid
flowchart TD
    Start(["Compose NetRadioApp"]) --> Splash{"Splash visible?"}
    Splash -->|Yes| ShowSplash["Show SplashScreen"]
    ShowSplash --> Delay["Delay before completion"]
    Delay --> Hide["Hide splash"]
    Splash -->|No| BuildNav["Build navigation controller and destinations"]
    Hide --> BuildNav
    BuildNav --> StatusBar["Update status bar colours"]
    StatusBar --> Permissions["Request notification permission when required"]
    Permissions --> Scaffold["Compose Scaffold"]
    Scaffold --> TopBar["Resolve top-bar title"]
    Scaffold --> Tabs["Render bottom navigation"]
    Scaffold --> Routes["Navigate to destination"]
    Scaffold --> Overlay["Mini-player overlay when needed"]
```

**Diagram sources **
- [NetRadioApp.kt:63-68](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L63-L68)
- [NetRadioApp.kt:70-88](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L88)
- [NetRadioApp.kt:90-123](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L90-L123)
- [NetRadioApp.kt:125-178](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L125-L178)

**Section sources**
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [NetRadioApp.kt:63-178](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L63-L178)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

## Architecture Overview

The component layout separates three responsibilities:

- Presentation: activities, compose shells, screens, view models, and `StateFlow` observations.
- Media runtime: `PlayerManager` and `PlaybackService`.
- Data acquisition and persistence: repository, client, store objects.

```mermaid
graph TB
    subgraph "Presentation Layer"
        MainActivity["MainActivity"]
        NetRadioApp["NetRadioApp"]
        SearchScreen["SearchScreen"]
        PopularScreen["PopularStationsScreen"]
        CountryScreen["CountryStationsScreen"]
        StationsMenu["StationsScreen"]
    end

    subgraph "Media Runtime"
        PlayerManager["PlayerManager"]
        PlaybackService["PlaybackService"]
    end

    subgraph "Data Layer"
        Repository["RadioRepository"]
        ServiceInterface["RadioBrowserService"]
        Client["RadioBrowserClient"]
    end

    subgraph "Persistence"
        SettingsStore["SettingsStore"]
        CacheStore["CacheStore"]
        StationStore["StationStore"]
    end

    subgraph "Remote"
        Mirrors["Radio Browser mirrors"]
    end

    MainActivity --> NetRadioApp
    NetRadioApp --> SearchScreen
    NetRadioApp --> PopularScreen
    NetRadioApp --> CountryScreen
    NetRadioApp --> StationsMenu
    SearchScreen --> PlayerManager
    PopularScreen --> PlayerManager
    CountryScreen --> PlayerManager
    SearchScreen --> Repository
    PopularScreen --> Repository
    CountryScreen --> Repository
    SearchScreen --> SettingsStore
    PopularScreen --> CacheStore
    SearchScreen --> CacheStore
    PlayerManager --> PlaybackService
    PlayerManager --> SettingsStore
    Repository --> ServiceInterface
    ServiceInterface --> Client
    Client --> Mirrors
```

**Diagram sources **
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [NetRadioApp.kt:63-68](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L63-L68)
- [SearchScreen.kt:55-79](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L55-L79)
- [PlayerManager.kt:19-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L19-L30)
- [RadioRepository.kt:8-12](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L12)
- [RadioBrowserClient.kt:12-22](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L22)
- [SettingsStore.kt:27-35](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L27-L35)
- [CacheStore.kt:13-18](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L13-L18)

The request flow is synchronous-looking from presentation but asynchronous underneath. Screens invoke repository functions and await results inside ViewModel or `LaunchedEffect` scopes. The repository iterates the mirror list and throws only when no usable result is available.

```mermaid
sequenceDiagram
    participant Screen as "Composable screen"
    participant VM as "Screen ViewModel"
    participant Repo as "RadioRepository"
    participant Mirror as "First RadioBrowserService"
    participant Client as "RadioBrowserClient"
    participant Server as "Radio Browser mirror"

    Screen->>VM: "submit search"
    VM->>Repo: "searchByName(query)"
    Repo->>Client: "serviceFor(baseUrl)"
    Client-->>Repo: "Retrofit service"
    Repo->>Mirror: "suspend search function"
    Mirror->>Server: "HTTP GET"
    Server-->>Mirror: "JSON stations"
    Mirror-->>Repo: "List of stations"
    Repo-->>VM: "cleaned List of Station"
    VM-->>Screen: "StateFlow updates"
    Screen->>Screen: "recompose with results"
```

**Diagram sources **
- [SearchViewModel.kt:45-53](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L45-L53)
- [RadioRepository.kt:37-45](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L37-L45)
- [RadioBrowserService.kt:9-13](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L9-L13)
- [RadioBrowserClient.kt:43-54](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L43-L54)

## Detailed Component Analysis

### Play and Queue Entry Points

`PlayerManager` is a process-wide object holding:

- A nullable `ExoPlayer` instance.
- Application context reference.
- Reactive flows for current station, playing state, now-playing title, and error message.
- Helper methods to obtain or create the media player.
- Public play entry points.
- Internal service management and stop handling.

`play(station)` obtains a player, converts the station into a single `MediaItem`, prepares the player, enables play-when-ready, starts playback, publishes the current station, clears the now-playing field, clears any previous error, starts the foreground service, and launches a background task that adds the station to recent entries.

`playQueue(stations, startIndex)` performs more defensive queue building. It filters entries without playable URLs, finds the target start index, builds full `MediaItem` lists, configures them, prepares, seeks, plays, publishes state, and records recents in the same background scope pattern.

Both entry points wrap their execution body in a try-catch block and assign `_error` on failure. Empty or invalid queues also write the same stream-unavailable style error.

```mermaid
flowchart TD
    Start(["play or playQueue"]) --> Ensure["Ensure ExoPlayer exists"]
    Ensure --> Validate{"Station or queue valid?"}
    Validate -->|No| SetError["Write empty queue error"]
    SetError --> ReturnEarly(["Return immediately"])
    Validate -->|Yes| BuildItems["Build MediaItem items"]
    BuildItems --> Configure["Prepare player and enable play"]
    Configure --> Publish["Publish current station and clear error"]
    Publish --> StartService["Start PlaybackService"]
    StartService --> AddRecent["Launch CoroutineScope(IO).addRecent"]
    AddRecent --> End(["Call returns immediately"])
```

**Diagram sources **
- [PlayerManager.kt:64-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L64-L125)
- [PlayerManager.kt:127-149](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L149)
- [SettingsStore.kt:148-157](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L148-L157)

#### Class Relationships Inside PlayerManager

```mermaid
classDiagram
    class PlayerManager {
        -exoPlayer ExoPlayer
        -appContext Context
        -currentStation MutableStateFlow
        -isPlaying MutableStateFlow
        -nowPlaying MutableStateFlow
        -error MutableStateFlow
        +getOrCreatePlayer(context) ExoPlayer
        +play(context, station) void
        +playQueue(context, stations, startIndex) void
        +togglePlayPause() void
        +stop(context) void
        -ensurePlayer(context) ExoPlayer
        -setStationItem(player, station) Boolean
        -startService(context) void
    }

    class PlaybackService {
        -notificationManager PlayerNotificationManager
        -player Player
        -idleListener Player.Listener
        +onBind(intent) IBinder
        +onCreate() void
        +onStartCommand(intent, flags, startId) Int
        +onDestroy() void
    }

    class ExoPlayer {
        +prepare() void
        +play() void
        +pause() void
        +stop() void
        +seekTo(index, timeMs) void
        +isPlaying Boolean
    }

    PlayerManager --> PlaybackService : "starts and stops"
    PlayerManager --> ExoPlayer : "creates once"
    PlaybackService --> PlayerManager : "observes created player"
```

**Diagram sources **
- [PlayerManager.kt:19-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L19-L30)
- [PlayerManager.kt:50-63](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L50-L63)
- [PlayerManager.kt:151-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L151-L182)
- [PlaybackService.kt:23-36](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L23-L36)
- [PlaybackService.kt:50-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L50-L97)

The `ExoPlayer` instance is created lazily through `ensurePlayer`. It is constructed once per application lifetime because the field is retained inside the singleton. The service retrieves the same instance through `PlayerManager.getOrCreatePlayer`. Therefore the playback hardware layer survives activity recreation and can continue when the process is restarted, as long as `PlaybackService` binds and receives a non-empty media queue.

The idle listener defined by the service removes the foreground state and stops the service when the player reaches `STATE_IDLE`. This prevents an abandoned notification and service from remaining after playback ends.

**Section sources**
- [PlayerManager.kt:19-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L19-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

### Request Flow and Cancellation Semantics

#### Repository Fallback Loop

`RadioRepository.withFallback` is the central retry-and-mirror loop. It:

1. Iterates configured base URLs.
2. Creates or reuses the Retrofit service for each base URL.
3. Invokes the supplied block.
4. Rethrows `CancellationException` immediately instead of treating it as a retryable error.
5. Records the last exception.
6. Continues to the next mirror only for network failures and server errors.
7. Breaks on client-side or decoding problems.
8. Throws the last recorded exception when every mirror fails.

`stationsByTag` additionally wraps its first endpoint in an inner try-catch and falls back to a path-based endpoint when that variant fails. `stationsByCountryName` combines multiple strategies: common code aliases, a countries lookup, exact name matching, name containment, two-letter code matching, and finally fuzzy country lookup.

All public request functions return cleaned results. Cleaning sanitizes names and tags and deduplicates by normalized station name.

```mermaid
flowchart TD
    Call(["withFallback(block)"]) --> Init["Save last error"]
    Init --> Loop{"More servers?"}
    Loop -->|No| ThrowLast["Throw last error"]
    Loop -->|Yes| CreateSvc["Get or create RetroFit service"]
    CreateSvc --> TryBlock["Run caller block"]
    TryBlock --> Cancelled{"CancellationException?"}
    Cancelled -->|Yes| PropagateCancel(["Propagate cancellation"])
    Cancelled -->|No| Success{"Returned normally?"}
    Success -->|Yes| ReturnOk(["Return result"])
    Success -->|No| Classify{"Network or server error?"}
    Classify -->|Yes| Next["Keep last error and continue"]
    Classify -->|No| Break["Break loop immediately"]
    Next --> Loop
    Break --> ThrowLast
```

**Diagram sources **
- [RadioRepository.kt:15-35](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L35)
- [RadioRepository.kt:72-93](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L72-L93)
- [RadioRepository.kt:96-135](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L96-L135)

#### Cancellation Handling

Two separate cancellation policies exist:

- **UI-scoped coroutines**: ViewModels launch work through `viewModelScope`. When a screen navigates away or is destroyed, these coroutines are cancelled. Because `withFallback` rethrows `CancellationException` without falling back to another mirror, canceled UI searches do not waste additional mirror attempts after cancellation.
- **Process-wide media session**: The underlying `ExoPlayer` is not tied to a screen. It belongs to `PlayerManager`, which retains it until the process changes. Consequently, background playback and notification state may outlive a deleted screen.

The service's sticky restart handles the case where the process was killed and recreated without an incoming intent. If there is no intent and the player has zero media items, the service removes the foreground notification and exits.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Loading : "repository request started"
    Loading --> Results : "successful response"
    Loading --> Error : "network error"
    Loading --> Error : "decoding error"
    Error --> Loading : "retry next mirror"
    Loading --> Canceled : "UI scope cancelled"
    Canceled --> Idle : "cancel propagated without extra retry"
    Results --> Idle : "screen removed"
    Error --> Idle : "last mirror exhausted"
```

**Diagram sources **
- [RadioRepository.kt:15-35](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L35)
- [PlaybackService.kt:28-36](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L28-L36)
- [PlaybackService.kt:79-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L79-L88)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

### Data Interaction Paths

Each major screen follows a similar pattern: collect reactive state, issue a repository call on a background dispatcher, update mutable UI state, and surface results or errors to Compose.

#### Search Path

`SearchScreen` composes a text field and submits a search when the user presses Enter or taps the search icon. The ViewModel maintains debounced query observation and manual submit logic. Both paths:

- Guard short queries.
- Set loading state.
- Call `repository.searchByName`.
- Convert success into result state.
- Convert failure into string error state.

The screen observes favourites from `SettingsStore`, recents from `CacheStore`, and displays a progress indicator or error text. Play action uses `PlayerManager.playQueue` with the resulting list and selected index.

#### Popular Path

`PopularStationsScreen` loads top stations through `repository.topStations()`. On success, it writes results to `CacheStore.popular`. The display logic prefers fresh network results and falls back to cached results while keeping results available for local filtering. Each item uses `PlayerManager.playQueue(filtered, index)` when played.

#### Country Path

`CountryStationsScreen` supports country-code loading and country-name lookup. Detected location triggers loading through the repository when permissions allow. Local search filters existing results rather than issuing additional network requests. The view model guards duplicate refreshes by comparing the current search term with existing results.

```mermaid
sequenceDiagram
    participant Screen as "Screen composable"
    participant State as "Screen StateFlow"
    participant ViewModel as "Screen ViewModel"
    participant Repository as "RadioRepository"
    participant Store as "SettingsStore or CacheStore"

    Screen->>Store: "collect Flow"
    Store-->>Screen: "reactive values"
    Screen->>ViewModel: "user action"
    ViewModel->>Repository: "suspend request"
    Repository-->>ViewModel: "List of Station"
    ViewModel->>State: "update loading, results, error"
    State-->>Screen: "recomposition"
    Screen->>PlayerManager: "play or playQueue"
    Screen->>Store: "persist favourite or cache"
```

**Diagram sources **
- [SearchScreen.kt:55-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L55-L118)
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [PopularStationsScreen.kt:70-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L70-L116)
- [CountryStationsScreen.kt:1-110](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L110)

#### Error Surface Map

| Source | Location | Behavior |
|---|---|---|
| Empty or invalid queue | `play` and `playQueue` | Writes `_error.value = "Stream unavailable"` |
| Decoder or malformed station | `play` catch block | Writes `_error.value = "Playback error: <message>"` |
| Playback exception | `ExoPlayer` listener | Writes `_error.value = "Stream unavailable"` |
| Network failure | `withFallback` | Retries next mirror |
| Decoding or client failure | `withFallback` | Stops iteration and throws |
| Last mirror failure | `withFallback` | Throws `RuntimeException` when no error remains |
| Repository call | Screen ViewModel | Converts exception message to UI string error |
| Empty country search | `repositories` direct guard | Returns early or continues fallback strategy |

Screens render error text directly from ViewModel state. The player error flow is observed separately by screens using `PlayerManager.error`. The design keeps repository errors under ViewModels and media-layer errors under player state.

```mermaid
flowchart TD
    Request["Repository request"] --> Result{"Response ok?"}
    Result -->|Yes| Clean["Clean and return list"]
    Result -->|No| Classify{"Exception type"}
    Classify -->|"Cancellation"| Cancel(["Throw without extra retries"])
    Classify -->|"IOException"| Retry["Try next mirror"]
    Classify -->|"Http 5xx"| Retry
    Classify -->|"Other"| Fail(["Throw immediately"])
    Retry --> More{"More mirrors?"}
    More -->|Yes| Request
    More -->|No| Throw["Throw stored exception"]
    Fail --> View["ViewModel stores message"]
    View --> Ui["Screen shows error text"]
```

**Diagram sources **
- [RadioRepository.kt:15-35](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L35)
- [PlayerManager.kt:80-89](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L89)
- [PlayerManager.kt:103-111](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L103-L111)
- [SearchViewModel.kt:45-53](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L45-L53)

**Section sources**
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [CountryStationsScreen.kt:1-110](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L110)

### Synchronous-Looking Calls That Launch Coroutines

The following calls appear synchronous to callers but launch background work:

| Method | Immediate return behavior | Background work |
|---|---|---|
| `PlayerManager.play` | Updates player state immediately and returns | Adds recent entry using `CoroutineScope(Dispatchers.IO).launch` |
| `PlayerManager.playQueue` | Builds queue immediately and returns | Adds recent entry using `CoroutineScope(Dispatchers.IO).launch` |
| `SettingsStore.addRecent` | Executes within the launched IO coroutine | Persists JSON to DataStore preferences |
| `SettingsStore.setFavourites` | Executes within caller scope | Overwrites JSON and removes legacy set |
| `SettingsStore.toggleFavourite` | Executes within caller scope | Reads, mutates, and rewrites JSON |
| `CacheStore.addRecentSearch` | Executes within caller scope | Replaces history with first distinct entry and up to 20 records |

A caller should treat immediate `play` completion as “player requested,” not as “stream buffering completed.” Buffering and network availability are reflected later through the player’s reactive flows.

**Section sources**
- [PlayerManager.kt:127-149](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L149)
- [PlayerManager.kt:64-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L64-L125)
- [SettingsStore.kt:87-157](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L87-L157)
- [CacheStore.kt:49-60](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L49-L60)

## Dependency Analysis

### Component Relationship Matrix

| Component | Creates/Owns | Observes | Notes |
|---|---|---|---|
| `MainActivity` | `setContent` lambda | `SettingsStore.isDark` | Thin entry point; never holds business state. |
| `NetRadioApp` | `NavController`, splash flag, top bar logic, bottom bar configuration, mini-player overlay | `PlayerManager.currentStation`, `PlayerManager.isPlaying` | Owns navigation shell and app-bar titles. |
| `PlayerManager` | Singleton `ExoPlayer`, six `MutableStateFlow` fields, process-wide application context reference | None externally except exposed flows | Survives activity recreation; starts and stops `PlaybackService`. |
| `PlaybackService` | `PlayerNotificationManager`, notification channel, `Player.Listener` | `PlayerManager.getOrCreatePlayer()` output via returned `Player` | Sticky service; stops itself when player becomes idle. |
| `RadioRepository` | Configurable mirror list and Retrofit factory callback | None directly | Central retry policy; sanitization and cleanup belong here. |
| `SettingsStore` | DataStore-backed JSON and boolean/string-set keys | None internally except test hook | Exposes reactive flows for favourites, recents, custom lists, and dark theme. |
| `CacheStore` | DataStore JSON keys for popular, tags, and search history | None internally | Lightweight cache replacement layer. |
| `StationStore` | In-memory `MutableStateFlow<Station?>` | None | Only present in memory; discarded when the process exits. |

### Import and Module Boundaries

```mermaid
graph LR
    Main["MainActivity"]
    AppShell["NetRadioApp"]
    ThemeNode["Theme"]
    SearchView["SearchViewModel"]
    ScreenNode["SearchScreen"]
    PopularNode["PopularStationsScreen"]
    CountryNode["CountryStationsScreen"]
    MenuNode["StationsScreen"]
    Player["PlayerManager"]
    ServiceNode["PlaybackService"]
    Repo["RadioRepository"]
    ServiceApi["RadioBrowserService"]
    ClientObj["RadioBrowserClient"]
    Settings["SettingsStore"]
    Cache["CacheStore"]
    StationState["StationStore"]

    Main --> AppShell
    AppShell --> ThemeNode
    AppShell --> ScreenNode
    AppShell --> PopularNode
    AppShell --> CountryNode
    AppShell --> MenuNode
    ScreenNode --> SearchView
    SearchView --> Repo
    ScreenNode --> Player
    ScreenNode --> Settings
    ScreenNode --> Cache
    PopularNode --> Repo
    PopularNode --> Settings
    PopularNode --> Cache
    PopularNode --> Player
    CountryNode --> Repo
    CountryNode --> Settings
    CountryNode --> Player
    Player --> ServiceNode
    Player --> Settings
    Repo --> ServiceApi
    ServiceApi --> ClientObj
    StationState -. "in-process only" .-> ScreenNode
```

**Diagram sources **
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [NetRadioApp.kt:63-68](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L63-L68)
- [SearchViewModel.kt:6-7](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L6-L7)
- [SearchScreen.kt:55-79](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L55-L79)
- [RadioRepository.kt:8-12](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L12)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

`StationStore` differs from other stores. It holds only a selected station in memory. No disk key is persisted for it, so its contents reset when the process is rebuilt. Other stores rely on KotlinX Serialization for JSON snapshots in DataStore.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Performance Considerations

Several patterns affect responsiveness and reliability:

- **Debounced search:** `SearchViewModel.observeQuery` applies a 400 ms debounce before issuing another request. Reducing this value increases network churn during typing; increasing it delays perceived feedback.
- **Minimum query length:** Two-character guarding avoids unnecessary network calls for incomplete input.
- **Distinct until changed:** The query-flow operator prevents identical consecutive submissions.
- **Result deduplication:** Repository cleaning normalizes names and tags, then selects the first station per normalized name. This reduces duplicates but may discard alternative entries sharing a normalized name.
- **Cache fallback:** `PopularStationsScreen` displays fresh results when available and otherwise falls back to cached results, improving perceived performance without blocking on a stale network call.
- **Single Retrofit service per mirror:** `RadioBrowserClient.serviceFor` caches Retrofit instances using a concurrent map keyed by base URL.
- **Singleton player:** One `ExoPlayer` avoids repeated audio session setup cost, but it also couples playback lifecycle tightly to the process lifetime.
- **Limited recent histories:** Recents and recent searches cap at 20 entries, reducing write amplification and preference size.

Recommended monitoring areas:

- Mirror round-trip latency across `all.api.radio-browser.info`, `de1`, `nl1`, and `at1`.
- Frequency of the `Stream unavailable` error after `play` versus after successful preparation.
- Number of `withFallback` iterations caused by transient server responses.
- Recomposition count in screens collecting multiple `StateFlow`s simultaneously.

[No sources needed since this section provides general guidance derived from previously analyzed implementation behavior]

## Troubleshooting Guide

### Common Error Scenarios

| Symptom | Likely cause | Where it originates | Recommended fix or inspection |
|---|---|---|---|
| “Stream unavailable” shown immediately after tap | Invalid or blank station URL, or filtered station list did not match start index | `play` or `playQueue` | Verify station `urlResolved` or `url`; inspect queue selection logic |
| “Stream unavailable” shown while streaming | `ExoPlayer` reported `PlaybacksException` | Player listener | Inspect network access and mirror availability |
| “Playback error: …” shown immediately | Exception raised during queue or item building | `play` catch block | Check favicon parsing and metadata construction |
| Search returns no results for long input | Query shorter than two characters, or mirrored server returned no hits | ViewModel guard or repository | Validate minimum length and check remote JSON |
| Country search fails silently | Country alias mismatch or missing geo address information | Country view model and geocoder fallback | Inspect detected country code and fuzzy endpoint path |
| App bar title not updated after navigation | Back-stack route mapping misses a nested route | `NetRadioApp` top-bar title block | Add route to `titleText` mapping |
| Notification persists after stopping | Player did not reach `STATE_IDLE` quickly enough | `PlaybackService.idleListener` | Confirm `stop` clears player state |

### Debugging Recommendation Map

| Problem area | Inspection point |
|---|---|
| Bootstrap failures | `MainActivity.setContent` and theme instantiation |
| Dark mode not applying | `SettingsStore.isDark` default and preference edit path |
| Playback button does nothing | `PlayerManager.exoPlayer` nullability and service start path |
| Error text not displayed | ViewModel error assignment and screen conditional rendering |
| Cache not refreshed | `CacheStore` JSON encode decode path |
| Recent not added | `PlayerManager` IO coroutine launching `SettingsStore.addRecent` |
| Mirror rotation unexpected | `withFallback` cancellation and exception classification |

**Section sources**
- [PlayerManager.kt:50-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L50-L182)
- [RadioRepository.kt:15-35](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L35)
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [NetRadioApp.kt:125-178](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L125-L178)
- [PlaybackService.kt:28-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L28-L97)

## Conclusion

NetRadio organizes its runtime behavior along a clear vertical boundary: presentation views observe flows, repositories coordinate remote data, and the player subsystem manages a process-wide media instance.

Bootstrap is minimal: `MainActivity.onCreate` reads the theme preference and installs `NetRadioTheme` before hosting `NetRadioApp`. The app shell then builds navigation, the dynamic title bar, bottom tabs, feature routes, and the mini-player overlay.

The most important runtime contract involves synchronization between asynchronous work and state propagation. Repository functions perform suspend-safe network traversal, while `PlayerManager.play` and `playQueue` update presentation-visible state immediately and schedule persistent background tasks. Errors are written to distinct flows depending on whether they originate from media playback or network fetching. `withFallback` implements mirror rotation that respects coroutine cancellation and treats client-side decoding failures as terminal.

Because the `ExoPlayer` is retained by the player object rather than by a screen, playback can survive process boundaries, while repository work remains scoped to active ViewModels and cancels cleanly when users navigate away. Understanding this separation is essential for diagnosing playback timing issues, unexpected error messages, and stale navigation state.

[No sources needed since this section summarizes findings without introducing new file-specific analysis]