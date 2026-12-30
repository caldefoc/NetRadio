# Design Patterns & Architectural Decisions

<cite>
**Referenced Files in This Document **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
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

NetRadio is a single-module Android application that browses the radio-browser.info directory and plays internet radio streams through Media3 ExoPlayer. The project separates responsibilities into `data`, `store`, `player`, `playback`, and `ui` packages, while the UI layer is built with Jetpack Compose and Material 3.

This document describes the six dominant design patterns visible in the implementation and explains the trade-offs behind each:

| Pattern | Primary Location | What It Solves | Main Cost |
|---|---|---|---|
| Singleton + StateFlow | `PlayerManager`, `SettingsStore`, `CacheStore`, `StationStore` | Exactly one source of truth for state shared across unrelated screens without navigation | Global mutable state is harder to unit test and requires explicit cleanup |
| Repository | `RadioRepository` | Mirrors, sanitisation, deduplication, sorting, and country aliasing are hidden from screens | Repository accumulates business logic and can grow independently of network or presentation concerns |
| Adapter Retrofit client | `RadioBrowserClient` | One lazily created and cached Retrofit per mirror keeps configuration identical without manual instantiation | Static caching outlives tests and app lifecycles unless keys are stable |
| Dependency injection by construction | `RadioRepository` constructor | Test doubles and alternate mirrors can be injected without touching global state | Every production site must supply defaults; omitting parameters changes behaviour silently |
| Service-bound lifecycle | `PlaybackService.onCreate` / `onStartCommand` / `onDestroy` | A foreground service survives process death but releases itself when idle so it does not leak | Sticky restarts may start without work if the media queue was cleared |
| Mirror failover | `RadioRepository.withFallback` | Network failures and server-side errors can be retried against another mirror without changing callers | Failover costs extra round trips and only reports the last error if every mirror fails |

The patterns are designed to coexist: repository calls adapt Retrofit services, services are produced through the singleton client, stores publish flows consumed by Compose, and the player lives in a process-wide object bridging the application and its foreground service.

## Project Structure

```mermaid
graph TB
    subgraph "UI"
        MainActivity["MainActivity"]
        NetRadioApp["NetRadioApp"]
        Screens["Compose screens"]
    end

    subgraph "Player"
        PlayerManager["PlayerManager<br/>singleton ExoPlayer + StateFlow"]
        PlaybackService["PlaybackService<br/>foreground Service"]
    end

    subgraph "Persistence"
        SettingsStore["SettingsStore<br/>DataStore JSON"]
        CacheStore["CacheStore<br/>DataStore JSON"]
        StationStore["StationStore<br/>current selection StateFlow"]
    end

    subgraph "Network"
        RadioRepository["RadioRepository<br/>sanitise, deduplicate, sort, mirror"]
        RadioBrowserClient["RadioBrowserClient<br/>Retrofit cache"]
        RadioBrowserService["RadioBrowserService<br/>Retrofit interface"]
    end

    subgraph "Domain"
        Station["Station"]
    end

    Screens --> PlayerManager
    Screens --> SettingsStore
    Screens --> CacheStore
    Screens --> StationStore
    Screens --> RadioRepository

    PlayerManager --> PlaybackService
    PlayerManager --> SettingsStore

    RadioRepository --> RadioBrowserClient
    RadioBrowserClient --> RadioBrowserService
    RadioRepository --> Station
    RadioBrowserService --> Station
```

**Diagram sources**
- [MainActivity.kt:11-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L11-L19)
- [PlayerManager.kt:17-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L17-L182)
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)
- [SettingsStore.kt:19-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L158)
- [CacheStore.kt:11-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L61)
- [StationStore.kt:6-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L6-L12)
- [RadioRepository.kt:8-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L136)
- [RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [RadioBrowserService.kt:8-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L76)

The layout follows package-level ownership rather than strict layered routing: `data` knows about domain models but never about screens, while `store` owns persistence without knowledge of the network layer except where recent playback records are appended after play.

**Section sources**
- [MainActivity.kt:11-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L11-L19)

## Core Components

### Stateful Singletons

Four `object`s provide application-wide state exposed as immutable `StateFlow`:

| Component | Mutable State | Public Flow | Responsibility |
|---|---|---|---|
| `PlayerManager` | Current station, playing flag, title, error | `currentStation`, `isPlaying`, `nowPlaying`, `error` | Build and own the `ExoPlayer`, manage media items, update `PlaybackService` |
| `SettingsStore` | DataStore preferences backed by JSON blobs | `isDark`, favourite lists, custom lists, recents | Persist user preferences and library data |
| `CacheStore` | DataStore preferences backed by JSON blobs | `popular`, `tags`, `recentSearches` | Cache directory queries |
| `StationStore` | Selected station | `selected` | Hold the item selected by the current screen tree |

Each store exposes an internal `MutableStateFlow` together with a read-only `StateFlow`. This makes values observable across activity and composition boundaries while keeping writes contained inside the owning object.

`PlayerManager` holds a nullable static `ExoPlayer` and creates it lazily through `ensurePlayer`, attaching listeners that translate Media3 events into flow values. `PlaybackService.onCreate` also asks `PlayerManager.getOrCreatePlayer(this)` instead of constructing a new player, which is what allows the notification manager and UI to observe the same playback instance.

A practical consequence of this design is that the player's lifecycle is implicitly tied to the process. There is no dedicated dispose method that destroys the underlying `ExoPlayer`; calling `stop(context)` stops playback and clears state, but does not release Media3 resources explicitly. Unit testing therefore depends on whether the process resets between cases or on resetting `_currentStation`, `_isPlaying`, `_nowPlaying`, and `_error` before assertions.

**Section sources**
- [PlayerManager.kt:17-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L17-L70)
- [PlayerManager.kt:71-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L71-L182)
- [SettingsStore.kt:19-44](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L44)
- [CacheStore.kt:11-28](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L28)
- [StationStore.kt:6-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L6-L12)

### Repository Abstraction

`RadioRepository` accepts two constructor parameters:

- `servers: List<String>` — defaults to `RadioBrowserClient.serverList()`.
- `serviceFor: (String) -> RadioBrowserService` — defaults to `RadioBrowserClient::serviceFor`.

Every public query either forwards directly to a mirror through `withFallback` or composes multiple endpoint calls. The class centralises four concerns that would otherwise repeat across screens:

1. **Mirror rotation** through `withFallback`.
2. **Sanitisation** of names up to 75 characters and tags up to 100 characters by dropping leading non-alphanumeric characters.
3. **Deduplication** using `distinctBy { it.name?.trim()?.lowercase() }`, keeping the first entry.
4. **Sorting** that is enabled for search results but disabled for top stations so vote order remains visible.

Additional business logic appears here too, notably the country-name-to-code mapping and the multi-step fallback used by `stationsByCountryName`. This is convenient at call sites, but it means repository tests now cover naming conventions, matching rules, and mirror behaviour in the same class.

**Section sources**
- [RadioRepository.kt:8-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L41)
- [RadioRepository.kt:42-79](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L42-L79)
- [RadioRepository.kt:80-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L80-L136)

### Adapter Retrofit Client

`RadioBrowserClient` is the adapter between Retrofit and the rest of the app. Its responsibilities are narrowly scoped:

| Concern | Implementation |
|---|---|
| Endpoint list | In-memory `servers` list of four radio-browser addresses |
| OkHttp builder | Shared through a Kotlin `by lazy` delegate with a default `User-Agent` header |
| Debug logging | Added conditionally from `BuildConfig.DEBUG` |
| Instance cache | `ConcurrentHashMap<String, RadioBrowserService>` keyed by base URL |
| Factory method | `serviceFor(baseUrl)` uses `getOrPut` to create exactly one Retrofit per key |
| Convenience access | `serverList()` and a lazily constructed `service` pointing at the first server |

Because Retrofit instances are expensive and their configuration is uniform, the cache avoids repeated creation. Using a string base URL as the map key ensures that two callers request different mirrors without sharing a generated endpoint proxy.

The cache lifetime matches the Kotlin object, so retained entries survive subsequent use of the application. Tests cannot clear a specific key because the map is private; they bypass it entirely by supplying their own `serviceFor` factory or by operating against a fresh application process.

**Section sources**
- [RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [RadioBrowserService.kt:8-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L76)

### Service-Bound Playback Lifecycle

`PlaybackService` extends `android.app.Service` and owns the media notification plus the long-lived playback session.

Creation steps in `onCreate`:

1. Create a low-importance `NotificationChannel` named `netradio_playback`.
2. Construct a `MediaDescriptionAdapter` that reads the current `MediaMetadata` and opens `MainActivity` from the notification content intent.
3. Obtain the shared `ExoPlayer` from `PlayerManager.getOrCreatePlayer`.
4. Attach an `idleListener` that removes the foreground state and stops the service when playback reaches `STATE_IDLE`.
5. Build a `PlayerNotificationManager` with previous, next, and stop actions.
6. Call `startForeground`.

Lifecycle decisions in `onStartCommand`:

| Condition | Behaviour |
|---|---|
| `intent == null` and media count is zero | Remove the foreground task, stop the service, return `START_NOT_STICKY` |
| Otherwise | Recreate the foreground task and return `START_STICKY` |

The `idleListener` is removed and the references cleared in `onDestroy`. This ordering prevents leaked listener invocations during shutdown and allows a system-killed service to rebuild the notification without holding stale objects.

The `START_STICKY` return value tells the system to recreate the service after a process termination, carrying no `Intent`. If recreation finds no pending media, `onStartCommand` immediately exits; if there is queued media, the notification and playback continue. This is the intended balance between resilience and idling cost.

**Section sources**
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)
- [PlayerManager.kt:155-166](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L155-L166)

## Architecture Overview

```mermaid
sequenceDiagram
    participant Screen as "Compose Screen"
    participant Store as "SettingsStore / StationStore"
    participant Player as "PlayerManager"
    participant Service as "PlaybackService"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Mirror as "Radio Browser Mirror"

    Screen->>Store: collectAsState(flow)
    Store-->>Screen: immutable value snapshot
    Screen->>Player: play(context, station)
    Player->>Player: ensurePlayer(context)
    Player->>Service: startForegroundService
    Player->>Store: addRecent(station)
    Screen->>Repo: searchByName(query)
    Repo->>Client: serviceFor(baseUrl)
    Client-->>Repo: RadioBrowserService
    Repo->>Mirror: network request
    Mirror-->>Repo: Stations
    Repo-->>Screen: sanitized and sorted list
    Service->>Player: observe onIsPlayingChanged
    Player-->>Screen: isPlaying = true
```

**Diagram sources**
- [MainActivity.kt:11-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L11-L19)
- [PlayerManager.kt:71-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L71-L124)
- [PlaybackService.kt:37-86](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L37-L86)
- [RadioRepository.kt:51-58](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L51-L58)
- [RadioBrowserClient.kt:44-55](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L44-L55)

The most important coordination rule is that screens receive data through observable flows or repository functions, never by navigating to obtain a ViewModel. `PlayerManager` is deliberately process-wide because the Now Playing view, Mini Player, and settings share the same stream even when those UI fragments are not simultaneously on the back stack.

## Detailed Component Analysis

### Pattern 1 — Singleton Plus StateFlow Over Jetpack ViewModel

#### Problem Solved

Navigation-based screens often need the same player instance regardless of which tab or destination is active. A ViewModel scoped to a route would not automatically survive cross-route transitions or be naturally available outside any graph. A single object provides one `ExoPlayer`, one playing indicator, one currently selected station, and one error field shared by every consumer.

#### Implementation Outline

- Mutable fields expose read-only `StateFlow` wrappers.
- Media3 event handlers write flow values directly.
- Queue and single-station play methods construct `MediaItem` values from `Station`, optionally record the station in recents, and forward control to `PlaybackService`.
- A `togglePlayPause` path handles the case where the player is idle and must be re-prepared before playback resumes.

#### Trade-off Analysis

| Aspect | Benefit | Drawback |
|---|---|---|
| Global availability | Any screen can observe without passing dependencies | Implicit coupling makes call-site contracts invisible |
| Immutable outputs | Compose can diff snapshots safely | Internal mutability still exists and must be managed carefully |
| No navigation boundary | Player state survives arbitrary navigation | Process lifetime becomes de facto ViewModel lifetime |
| Construction simplicity | Only one object to import | Requires process reset or manual clearing to guarantee isolation |

The main testing cost is that `PlayerManager.exoPlayer`, `appContext`, and all three flow backings persist until garbage collection or process termination. Tests must either run in isolated processes or reset state manually; the code does not yet expose a teardown helper.

**Section sources**
- [PlayerManager.kt:17-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L17-L70)
- [PlayerManager.kt:71-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L71-L182)

#### Class View

```mermaid
classDiagram
    class PlayerManager {
        -exoPlayer ExoPlayer
        -appContext Context
        -_currentStation StateFlow
        -_isPlaying StateFlow
        -_nowPlaying StateFlow
        -_error StateFlow
        +getOrCreatePlayer(context) ExoPlayer
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        +togglePlayPause() void
        +stop(context) void
    }

    class PlaybackService {
        -notificationManager PlayerNotificationManager
        -player Player
        -idleListener Listener
        +onCreate() void
        +onStartCommand(intent, flags, startId) Int
        +onDestroy() void
    }

    class SettingsStore {
        <<object>>
        +favouriteStations(context) Flow~List~
        +setFavourites(context, stations) void
        +addRecent(context, station) void
    }

    class StationStore {
        <<object>>
        +selected StateFlow~Station?~
        +select(station) void
    }

    PlaybackService --> PlayerManager : "shares ExoPlayer"
    PlayerManager --> SettingsStore : "records recent station"
    PlayerManager ..> StationStore : "indirectly shares selection"
```

**Diagram sources**
- [PlayerManager.kt:17-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L17-L182)
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)
- [SettingsStore.kt:19-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L158)
- [StationStore.kt:6-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L6-L12)

### Pattern 2 — Repository Hiding Endpoints, Sanitisation, Deduplication, Sorting

#### Problem Solved

Without a repository, a screen would need to choose mirrors, build URLs, sanitize inputs, remove duplicates, sort alphabetically or by votes, and interpret empty results. Those responsibilities spread quickly and become inconsistent.

#### Implementation Outline

`searchByName` is representative:

1. Return an empty list for blank input.
2. Invoke `withFallback` against the configured service chain.
3. Apply name and tag sanitisation.
4. Drop duplicate lowercase names, keeping the first entry.
5. Sort alphabetically because users expect dictionary order from search.

Other operations follow similar shapes, with small deliberate exceptions such as retaining vote order for `topStations` and falling back to the path-form endpoint for `stationsByTag`.

#### Trade-off Analysis

| Aspect | Benefit | Drawback |
|---|---|---|
| Screen simplicity | Callers request a named result instead of transport details | Repository now understands naming conventions and ranking semantics |
| Single failure policy | `withFallback` centralises mirror retry behaviour | Errors bubble from many endpoints through one loop, obscuring origin |
| Deterministic output | Sanitization, deduplication, and sorting are consistent across screens | Each additional transformation adds complexity and test coverage |
| Testability | Accepting a fake service isolates mirror selection | Production constructors must remain stable or tests must repeat arguments |

Mirror retry has an important edge-case interaction: a cancelled operation throws `CancellationException` before any retry decision, whereas an HTTP `4xx` or a decoding exception stops the loop immediately because repeating a malformed request is unlikely to succeed.

**Section sources**
- [RadioRepository.kt:8-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L41)
- [RadioRepository.kr:42-79](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L42-L79)
- [RadioRepositoryTest.kt:26-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L26-L122)

#### Failover Flow

```mermaid
flowchart TD
    Start(["Public repository method"]) --> Blank{"Input invalid?"}
    Blank -->|Yes| Empty["Return empty result"]
    Blank -->|No| Loop["Iterate configured servers"]
    Loop --> Call["Create service and invoke endpoint"]
    Call --> Caught{"Exception?"}
    Caught -->|No| Clean["Sanitize, deduplicate, sort"]
    Call -->|Yes| Type{"Type of error"}
    Type -->|Cancellation| ThrowCancel["Re-throw without retry"]
    Type -->|Network or HTTP 5xx| Next["Record last error and continue"]
    Type -->|Client or decoding| Break["Stop iterating immediately"]
    Next --> More{"More mirrors?"}
    More -->|Yes| Loop
    More -->|No| ThrowLast["Throw last error"]
    Clean --> Done(["Return cleaned list"])
    ThrowCancel --> Done
    ThrowLast --> Done
    Empty --> Done
```

**Diagram sources**
- [RadioRepository.kt:17-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L17-L41)

### Pattern 3 — Adapter-Based Retrofit with One Instance Per Base URL

#### Problem Solved

Every mirrored endpoint needs the same JSON converter, `User-Agent`, optional debug logger, and `OkHttpClient`. Creating Retrofit per call is wasteful; creating it once globally makes it impossible to target a different mirror in tests.

#### Implementation Outline

- `servers` contains four radio-browser hosts.
- `client` is a Kotlin `lazy` property holding one OkHttp builder.
- `services` is a `ConcurrentHashMap` from base URL to `RadioBrowserService`.
- `serviceFor` performs `getOrPut`, building a new Retrofit with the mirror base URL and retrofit's Kotlinx Serialization converter only when the key is absent.

The interface `RadioBrowserService` declares Retrofit annotations, while the client supplies transport and serialization details. This keeps endpoint declarations near the wire format and keeps networking concerns separate from repository logic.

#### Trade-off Analysis

| Aspect | Benefit | Drawback |
|---|---|---|
| Concurrency | `ConcurrentHashMap` supports concurrent access without synchronization blocks | Reflection-created proxies are retained indefinitely |
| Test substitution | Tests may pass a `serviceFor` lambda that ignores the cache | Private cache state cannot be asserted or cleared |
| Configuration consistency | All mirrors share one OkHttp pipeline | Changing headers affects every mirror uniformly |
| Discovery | `serverList()` publishes the active list | Adding mirrors still requires editing a private constant |

The existing client test validates two things: that requests carry the correct `User-Agent` and path, and that repeated `serviceFor` calls with the same base URL return the same instance.

**Section sources**
- [RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [RadioBrowserClientTest.kt:10-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L10-L48)

### Pattern 4 — Dependency Injection by Construction

#### Problem Solved

Constructor injection keeps repository behaviour testable without relying on static mutable state. Tests supply concrete mirror strings and a `serviceFor` function whose index is derived from those strings, allowing each mirror to be backed by a `FakeService` that counts calls and throws controlled exceptions.

#### How It Works

Production code typically accepts the default parameters:

- `servers` falls back to the client's known list.
- `serviceFor` falls back to the client's cached factory.

Tests override both:

- `servers` identifies each `FakeService`.
- `serviceFor` routes a base URL to the corresponding fake implementation.

This arrangement isolates repository logic from actual network topology while preserving the same public API.

#### Trade-off Analysis

| Aspect | Benefit | Drawback |
|---|---|---|
| Isolation | No reflection, registry, or DI framework required | Default parameters make behaviour change silently if callers do not read them carefully |
| Directness | Dependencies are explicit and readable | Large classes gain longer constructors over time |
| Swapping | Alternate mirrors and fakes substitute easily | Callers in non-test code must accept defaults intentionally |
| Compatibility | Retrofit and OkHttpClient remain unchanged | Mixing real and fake services in one test requires stable base URL keys |

The failing-mirror tests demonstrate the expected contract: `IOException` and HTTP `5xx` trigger another attempt, `4xx` does not, cancellation propagates immediately, and every failed mirror should report its final error.

**Section sources**
- [RadioRepository.kt:8-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L41)
- [RadioRepositoryTest.kt:13-25](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L13-L25)
- [RadioRepositoryTest.kt:26-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L26-L122)

### Pattern 5 — Service-Bound Lifecycle

#### Problem Solved

Background streaming requires a foreground service. The notification must show track metadata, support previous and next commands, and disappear when playback ends. At the same time, the system may destroy the app process without warning.

#### Lifecycle Contract

```mermaid
stateDiagram-v2
    [*] --> NotStarted
    NotStarted --> OnCreate : "startForegroundService"
    OnCreate --> Foreground : "build channel, player, notification"
    Foreground --> IdleDetected : "onPlaybackStateChanged to STATE_IDLE"
    Foreground --> RestartRequired : "process killed"
    RestartRequired --> Foreground : "system recreates with START_STICKY"
    RestartRequired --> Stopped : "mediaCount is zero"
    IdleDetected --> Stopped : "remove foreground task"
    Stopped --> NotStarted : "onDestroy"
    Foreground --> Destroying : "explicit stopService"
    Destroying --> Stopped : "cleanup listeners"
```

**Diagram sources**
- [PlaybackService.kt:37-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L37-L96)
- [PlayerManager.kt:155-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L155-L182)

The service is self-terminating: once the player enters `STATE_IDLE`, the notification is removed and `stopSelf` is requested. A sticky restart without work returns `START_NOT_STICKY`, preventing an indefinite background presence. An explicit stop from `PlayerManager.stop` terminates playback and calls `context.stopService`.

#### Trade-off Analysis

| Aspect | Benefit | Drawback |
|---|---|---|
| Auto-stop | Idle playback does not consume battery after completion | A stopped player must be prepared again before resuming |
| Sticky restart | Streams survive process termination | Restart callbacks may arrive with no `Intent` |
| Listener ownership | `onCreate` registers and `onDestroy` removes | A second player instance could hold stale notifications if lifecycle handling changes |
| Notification identity | Low-importance channel reduces notification noise | Users may need to opt into higher importance if alerts matter |

The `IdleListener` is attached to the `ExoPlayer` obtained through `PlayerManager`, so both service-owned and caller-owned views of playback agree on `STATE_IDLE`.

**Section sources**
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)
- [PlayerManager.kt:125-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L125-L182)

### Pattern 6 — Mirror Failover in `withFallback`

#### Problem Solved

Community directories frequently take individual mirrors offline while others stay up. Callers should not distinguish between a local connectivity problem and a remote server error.

#### Retry Rules

`withFallback` iterates the configured servers and applies these rules:

1. Catch `CancellationException` first and re-throw without attempting another mirror.
2. Treat `IOException` as recoverable and try the next mirror.
3. Treat HTTP responses with a status code of `500` or above as recoverable.
4. Stop iteration for every other exception type because the request itself is likely wrong.
5. After exhausting all mirrors, throw the most recent captured error or a generic runtime exception if none was recorded.

```mermaid
flowchart TD
    Entry(["Enter withFallback"]) --> TryNext{"Next server available?"}
    TryNext -->|No| LastError["Throw last exception"]
    TryNext -->|Yes| Request["Invoke block with RadioBrowserService"]
    Request --> Success{"Returned normally?"}
    Success -->|Yes| Return(["Return value"])
    Success -->|No| Cancel{"CancellationException?"}
    Cancel -->|Yes| Rethrow["Propagate without retry"]
    Cancel -->|No| Recover{"IOException or HTTP >= 500?"}
    Recover -->|Yes| Record["Save lastError"]
    Record --> TryNext
    Recover -->|No| BreakLoop["Break mirror loop"]
    BreakLoop --> LastError
```

**Diagram sources**
- [RadioRepository.kt:17-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L17-L41)

#### Trade-off Analysis

| Aspect | Benefit | Drawback |
|---|---|---|
| Transparency | Screens handle a single response shape | Total latency grows with the number of failed mirrors |
| Robustness | Single mirror outage does not fail visible queries | Repeated retries may temporarily inflate network usage |
| Intent preservation | Cancellation is preserved for coroutines | Clients see only the last error when everything fails |
| Predictability | Known classification prevents meaningless repeats | A transient client-side validation error is not retried anywhere, which is usually correct |

There is also a subtle difference between this retry strategy and the one used by `stationsByTag`. That method catches its own endpoint-specific exceptions inside a nested `try` block and tries `stationsByTagPath` before returning to `clean`, so path fallback operates within the same mirror while `withFallback` selects a mirror. The distinction matters for debugging logs and performance: a path-only failure does not waste another geographic mirror.

**Section sources**
- [RadioRepository.kt:17-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L17-L41)
- [RadioRepository.kt:80-96](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L80-L96)
- [RadioRepositoryTest.kt:26-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L26-L122)

## Dependency Analysis

```mermaid
graph LR
    App["Android Application Process"] --> UI["Compose UI"]
    UI --> Stores["StateFlow Stores"]
    UI --> Repository["RadioRepository"]
    UI --> Player["PlayerManager"]
    Stores --> DataStore["DataStore Preferences"]
    Repository --> Client["RadioBrowserClient"]
    Client --> Retrofit["Retrofit"]
    Retrofit --> OkHttp["OkHttp"]
    Retrofit --> Interface["RadioBrowserService"]
    Player --> Media3["ExoPlayer"]
    Player --> Service["PlaybackService"]
    Service --> Notification["Media Notification"]
    Interface --> Directory["radio-browser.info Mirrors"]
```

**Diagram sources**
- [MainActivity.kt:11-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L11-L19)
- [SettingsStore.kt:19-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L158)
- [CacheStore.kt:11-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L61)
- [RadioRepository.kt:8-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L136)
- [RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [PlayerManager.kt:17-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L17-L182)
- [PlaybackService.kt:17-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L17-L97)

The direction of dependencies is largely acyclic at package level:

- `ui` depends on `player`, `store`, and `data`.
- `player` depends on `store` and `playback`.
- `playback` depends on `player`.
- `data` depends only on domain models and network libraries.
- `store` depends only on domain models and DataStore.

The `player` ↔ `playback` cycle is bounded: `PlayerManager.startService` starts `PlaybackService`, while `PlaybackService.onCreate` asks `PlayerManager` for an already-existing `ExoPlayer` rather than starting another service. This avoids unbounded recursion.

## Performance Considerations

Several decisions have measurable runtime impact:

| Decision | Performance Effect | Mitigation |
|---|---|---|
| One `ExoPlayer` per process | Avoids codec and buffer reinitialization | Explicitly release the player on process exit |
| Retrofit cached per base URL | Prevents redundant connection-pool and interceptors setup | Keep base URL stable |
| Coroutine-scheduled `.addRecent` | Keeps play interactions off the UI thread | Avoid launching additional scopes around already async paths |
| JSON blob storage | Reduces schema parsing overhead | Limit history sizes as the store already truncates recents and searches |
| Metadata-free tag/popular caches | Improves first paint before network results arrive | Refresh caches on updates rather than always |
| `distinctBy` on name | Guarantees predictable deduplication | Keep the comparison simple since names are already trimmed |
| `START_STICKY` | Survives process loss | Immediate exit when media count is zero |
| Mirror loop | Retries across geographic endpoints | Short-circuit for deterministic failures |

The largest risk is resource accumulation: the static `ExoPlayer`, stored Retrofit proxies, and JSON-parsed lists remain reachable while the object exists. A future refactor could introduce explicit ownership transfer or a process-scoped dependency holder so that teardown can close players, cancel ongoing flows, and release caches deterministically.

## Troubleshooting Guide

| Symptom | Likely Cause | Where to Investigate |
|---|---|---|
| Notification shows but no audio plays | Player reached `STATE_IDLE` or stream was unavailable | `togglePlayPause` idle path and `setStationItem` URL validation |
| Error persists after switching stations | Mutable error flow not replaced by newer state | Play, toggle, and queue methods that set `error` to `null` |
| Search returns duplicates | Input names or tags differ after sanitisation | `sanitize` and `distinctBy` logic in `clean` |
| Top stations are alphabetical | Unexpected sorting flag applied | `topStations.clean(sort = false)` |
| Another mirror is tried unexpectedly | Exception classified as `IOException` or HTTP `500+` | `withFallback` exception branch |
| Mirror is never tried again | Exception was `4xx`, decode failure, or request invalid | Same branch followed by `break` |
| Stubbed service is not called in tests | Real `serviceFor` was used | Verify constructor parameters are passed |
| Test fails intermittently due to cached instance | `ConcurrentHashMap` retains Retrofit | Supply `serviceFor` that ignores or replaces keys |
| Background stream dies after home press | Service recreated without `Intent` | `onStartCommand` initial guard |
| Foreground task remains after stopping | Player did not reach `STATE_IDLE` | `idleListener` and `stopForeground` path |
| Favourites or recents disappear | Corrupted or legacy preference format | `decodeFavourites` and `setRecents` |

Debugging tip: `RadioBrowserClient` automatically logs OkHttp requests when `BuildConfig.DEBUG` is enabled. Combine this with the repository tests' `FakeService` call counters to confirm which endpoint and mirror were used.

**Section sources**
- [PlayerManager.kt:125-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L125-L182)
- [RadioRepository.kt:17-41](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L17-L41)
- [RadioBrowserClient.kt:29-42](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L29-L42)
- [SettingsStore.kt:37-44](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L37-L44)
- [SettingsStore.kt:149-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L149-L158)

## Conclusion

NetRadio's architecture is compact but deliberately layered:

1. **Singletons publish immutable values**, letting screens react without passing a player reference through the navigation graph. The trade-off is implicit global state and less isolated unit testing.
2. **The repository hides transport, formatting, and business rules** so screens ask for `searchByName` instead of constructing Retrofit calls. This improves consistency at the cost of a growing domain layer.
3. **Retrofit adapters are cached by base URL**, avoiding per-call construction while staying replaceable for tests.
4. **Constructor injection** keeps mirror lists and factories swappable without static registries.
5. **The playback service owns its lifecycle**, creating channels and listeners in `onCreate` and terminating itself when idle.
6. **Failover retries only recoverable failures**, protecting clients from deterministic misconfiguration while accepting the latency cost of trying additional mirrors.

The most valuable future improvement is to give long-lived global state an explicit owner that can shut down the `ExoPlayer`, cancel flows, invalidate caches, and expose deterministic reset behaviour for tests. Until then, the existing tests provide strong guarantees for the repository, client adapter, and DataStore-backed stores, while manual checks cover playback and notifications.