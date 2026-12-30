# Error Propagation and Cancellation Semantics

<cite>
**Referenced Files in This Document**
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [README.md](file://README.md)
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

NetRadio is a single-module Android application that streams internet radio stations from the community-maintained `radio-browser.info` directory. Its interaction model has three responsibilities:

- **Fetch**: `RadioRepository` calls configured mirror endpoints through Retrofit, moving to the next mirror when the failure is transient and short-circuiting when the error is deterministic.
- **Play**: `PlayerManager` owns a process-wide `ExoPlayer`, exposes state through `StateFlow`, and launches work off the main thread.
- **Display**: Compose screens observe that state and render loading indicators, data rows, or error banners without ever throwing up the stack.

This document focuses on how failures propagate across those layers, which cancellation boundaries matter, and which test cases guarantee that the intended behaviour is preserved.

## Project Structure

The relevant files split into four cooperating layers as documented in the project README:

| Layer | Responsibility | Representative Files |
|---|---|---|
| Data | Directory API definition, client setup, repository orchestration | `RadioBrowserService.kt`, `RadioBrowserClient.kt`, `RadioRepository.kt`, `Station.kt` |
| Playback | Foreground service, notification, idle cleanup | `PlaybackService.kt` |
| Player | Shared `ExoPlayer` ownership, playback state flows, queue handling | `PlayerManager.kt` |
| UI | Compose screens observing flows and launching coroutine work | `NowPlayingScreen.kt`, `SearchViewModel.kt`, `SearchScreen.kt` |

```mermaid
graph TB
    subgraph "UI Layer"
        NowPlaying["NowPlayingScreen"]
        SearchVM["SearchViewModel"]
        SearchScreen["SearchScreen"]
    end

    subgraph "Player Layer"
        PlayerMgr["PlayerManager<br/>ExoPlayer singleton"]
        PlaySvc["PlaybackService"]
    end

    subgraph "Data Layer"
        Repo["RadioRepository<br/>withFallback"]
        BrowserSvc["RadioBrowserService (Retrofit)"]
        Client["RadioBrowserClient<br/>mirror list"]
    end

    subgraph "Network"
        DirAPI["radio-browser.info<br/>servers + 4 mirrors"]
    end

    NowPlaying --> PlayerMgr
    SearchScreen --> SearchVM
    SearchVM --> Repo
    NowPlaying --> Repo
    PlayerMgr --> PlaySvc
    Repo --> Client
    Client --> BrowserSvc
    BrowserSvc --> DirAPI
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)

## Core Components

### RadioRepository and Mirror Failover

`RadioRepository` receives two dependencies: a list of mirror base URLs taken from `RadioBrowserClient.serverList()` — the primary server plus three geographic mirrors — and an injection point for constructing `RadioBrowserService` instances. Every public query method routes through a private helper, `withFallback`, whose contract is:

1. Iterate mirrors in order.
2. Call the supplied block with a per-mirror service instance.
3. Re-throw `CancellationException` immediately so coroutines never retry after being cancelled.
4. Record any other exception and classify it:
   - Network exceptions (`IOException`) are treated as transient.
   - HTTP responses with status codes 500 or above are treated as transient.
5. If neither classification applies, break out of the loop early and do not try further mirrors.
6. When the loop exhausts all mirrors, throw the last recorded exception, falling back to `RuntimeException("Unknown error")` if nothing was recorded.

Each public method then invokes its endpoint through that helper and applies post-processing such as cleaning duplicate entries and sorting.

### PlayerManager State Surface

`PlayerManager` is a Kotlin object holding:

- A nullable process-wide `ExoPlayer`.
- A nullable application context used only when the player must be created.
- `currentStation`, `isPlaying`, `nowPlaying`, and `error` as mutable `StateFlow`s exposed through `asStateFlow()`.

Its lifecycle methods include:

- `ensurePlayer(context)` constructs the player once, installs listeners for play state, metadata changes, and Media3 playback errors, and caches the context.
- `playQueue(context, stations, startIndex)` filters out stations without a usable URL, validates the start index, builds `MediaItem` objects from the station data, prepares and plays the queue, updates current-station state, clears previous error text, starts the foreground playback service, and writes the recent entry on `Dispatchers.IO`.
- `play(context, station)` performs single-station mode and similarly launches recents persistence off the main thread.
- `togglePlayPause()` resumes playback by re-preparing the player if it is in the idle state and reloading the current station when the queue is empty.
- `stop(context)` stops playback and the foreground service without destroying the cached player instance.

### Error Flow Consumers

Screens subscribe to `PlayerManager.error`:

- `NowPlayingScreen` collects `error` alongside `currentStation`, `isPlaying`, and `nowPlaying`, then renders the text value using the Material error color when it is non-null and non-blank.
- `SearchViewModel` does not read `PlayerManager.error`; it wraps repository calls in `runCatching` and stores results in its own `SearchUiState.error` field, which `SearchScreen` renders below the search input.

This means there are two independent observation points: a media-error banner controlled by playback events, and a content-fetch error displayed by individual screens.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [SearchScreen.kt:60-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L60-L118)

## Architecture Overview

The following diagram shows how a failure travels from the network layer to the user-visible state. It separates transient network conditions — which trigger mirror movement — from deterministic errors — which are surfaced immediately.

```mermaid
flowchart TD
    Start(["Public repository method"]) --> Route["Route through withFallback"]
    Route --> Loop["For each configured mirror"]
    Loop --> CallBlock{"Call service block"}
    CallBlock -->|Success| Result["Return result for further processing"]
    CallBlock -->|CancellationException| Cancel["Re-throw immediately<br/>do not advance to next mirror"]
    CallBlock -->|IOException| RecordNet["Record error as transient"]
    CallBlock -->|HttpException >= 500| RecordSrv["Record error as transient"]
    CallBlock -->|Other Exception| Short["Short-circuit: stop trying mirrors"]
    RecordNet --> More{"More mirrors remain?"}
    RecordSrv --> More
    More -->|Yes| Loop
    More -->|No| LastErr["Throw last recorded exception"]
    Short --> OtherErr["Throw non-retryable exception"]
    Cancel --> CancelUp("Cancelled by caller scope")
    LastErr --> Up("Bubbles to calling function")
    OtherErr --> Up
```

**Diagram sources**
- [RadioRepository.kt:15-33](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L33)
- [RadioBrowserClient.kt:12-22](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L22)

The player side follows a simpler, non-failing flow: `play(...)` and `playQueue(...)` update state immediately and launch background work. Only genuine runtime failures inside `playQueue` reach the catch block; the Media3 playback listener independently updates `_error.value` when the stream fails.

```mermaid
sequenceDiagram
    participant Screen as "Compose Screen"
    participant Manager as "PlayerManager"
    participant Player as "ExoPlayer"
    participant Service as "PlaybackService"
    participant Store as "SettingsStore"

    Screen->>Manager: play(context, station)
    Manager->>Manager: ensurePlayer(context)
    Manager->>Player: setMediaItem(item)
    Manager->>Player: prepare()
    Manager->>Player: playWhenReady = true
    Manager->>Player: play()
    Manager->>Manager: update currentStation and nowPlaying flows
    Manager->>Service: startForegroundService(...)
    Manager->>Store: addRecent(station) [IO dispatcher]
    Note over Player: Stream may later fail via Player.Listener
    Player-->>Manager: onPlayerError(...)
    Manager->>Manager: _error.value = "Stream unavailable"
    Screen->>Screen: error flow emits banner text
```

**Diagram sources**
- [PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)
- [NowPlayingScreen.kt:55-70](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L55-L70)

## Detailed Component Analysis

### RadioRepository.withFallback Failure Classification

The helper implements three distinct behaviours:

| Situation | Condition | Behaviour |
|---|---|---|
| Success | Block returns normally | Return result before recording any error. |
| Transient failure | `IOException` or `HttpException` with code ≥ 500 | Record the exception and continue to the next mirror. |
| Deterministic failure | Any other `Exception` | Break the loop immediately and eventually surface that exception. |
| Cancellation | `CancellationException` | Throw without modification; the calling coroutine observes cancellation instead of retrying. |
| Exhausted mirrors | All mirrors failed transiently | Throw the most recently recorded exception. |
| Empty mirror list | No mirrors were tried | Throw `RuntimeException("Unknown error")`. |

Two details influence correctness:

- The mirror list comes directly from `RadioBrowserClient.serverList()`, which returns four URLs: one general endpoint and three regional mirrors. That constant defines the exact retry surface.
- Some methods perform additional retries outside `withFallback`. `stationsByTag(tag, limit, offset)` tries the query-parameter form first and falls back to the path variant on any exception, including `CancellationException`, before delegating to `withFallback.clean()`.

```mermaid
flowchart TD
    Entry(["withFallback(block)"]) --> ForEach["Enter outer mirror loop"]
    ForEach --> Create["Create service for base URL"]
    Create --> TryBlock["Try block(service)"]
    TryBlock --> Ok{"Returned without exception?"}
    Ok -->|Yes| ReturnOk["Return successfully"]
    Ok -->|No| CatchCheck{"Is CancellationException?"}
    CatchCheck -->|Yes| RethrowCancel["Throw immediately"]
    CatchCheck -->|No| Classify["Classify IOException or HttpException >= 500"]
    Classify --> Retry{"Transient?"}
    Retry -->|Yes| More{"More mirrors left?"}
    More -->|Yes| ForEach
    More -->|No| Last["Throw last recorded exception"]
    Retry -->|No| BreakLoop["Break loop"]
    BreakLoop --> EitherLast["If error recorded throw it<br/>else throw Unknown error"]
```

**Diagram sources**
- [RadioRepository.kt:15-33](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L33)
- [RadioBrowserClient.kt:12-22](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L22)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

### PlayerManager._error Write Paths

`_error.value` is written at exactly two structural points during normal playback flow, and once more from the media layer:

| Trigger | Location in Logic | Produced Value |
|---|---|---|
| Empty playable queue | Validation after filtering stations without a URL | `"Stream unavailable"` |
| Invalid start station within the queue | Index lookup returns less than zero | `"Stream unavailable"` |
| Single-station URL is null or blank | `setStationItem` returns false | `"Stream unavailable"` |
| Uncaught exception inside `playQueue` | Explicit catch wrapper | `"Playback error: "` followed by the exception message |
| Media3 `onPlayerError` | Installed listener during `ensurePlayer` | `"Stream unavailable"` |

The design intent is important: the screen rendering branch treats an empty or null error string as “show nothing”, so clearing the error happens whenever successful playback begins. A Media3 playback failure is separate from a missing station object — the former represents a live stream drop, while the latter represents invalid playlist construction.

```mermaid
flowchart TD
    QueueStart(["playQueue called"]) --> Ensure["ensurePlayer(context)"]
    Ensure --> Filter["Remove stations without urlResolved or url"]
    Filter --> ValidEmpty{"Filtered list empty or startStation null?"}
    ValidEmpty -->|Yes| ErrEmpty["_error = Stream unavailable"]
    ValidEmpty -->|No| Resolve["Resolve target station id"]
    Resolve --> Found{"Start found in filtered list?"}
    Found -->|No| ErrNotFound["_error = Stream unavailable"]
    Found -->|Yes| Build["Build MediaItems and MediaMetadata"]
    Build --> Prepare["prepare, seekTo, playWhenReady = true, play"]
    Prepare --> Update["Update currentStation and clear error"]
    Update --> Service["startForegroundService"]
    Service --> Recent["Launch addRecent on Dispatchers.IO"]
    Recent --> Done(["Return to caller"])
    ErrEmpty --> Done
    ErrNotFound --> Done
```

**Diagram sources**
- [PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)
- [PlayerManager.kt:30-68](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L30-L68)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:55-70](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L55-L70)

### Coroutine Scope and Cancellation Boundaries

Three scope lifetimes coexist:

1. **Composed screen scope.** Each screen obtains a `CoroutineScope` through `rememberCoroutineScope()`, which is bound to composition and cancellation is triggered when the screen leaves navigation. Work launched from it — favourite toggles, adding items to custom lists, cache writes — therefore cancels together with the screen.

2. **ViewModel scope.** `SearchViewModel` uses `viewModelScope.launch(Dispatchers.IO)` to run debounced queries, which survive recomposition but cancel when the ViewModel is destroyed.

3. **Singleton worker scope.** `PlayerManager.play(...)` and `playQueue(...)` create brand-new `CoroutineScope(Dispatchers.IO).launch { ... }` blocks solely for `SettingsStore.addRecent`. These scopes are not tracked anywhere; they are fire-and-forget background operations that do not reference the composing screen.

Cancellation propagation matters specifically in `withFallback`. The first `catch` block re-throws `CancellationException` verbatim before the transient-failure logic can decide whether to advance mirrors. `RadioRepositoryTest` verifies that cancellation reaches the caller unchanged and that no subsequent mirror was invoked. This matches the expected rule: a cancelled query should never produce spurious network traffic.

A second boundary is the `ExoPlayer` instance. Because `PlayerManager` holds it in a package-level variable and only null-checks rather than releasing it, repeated `stop(...)` calls reset state without invoking `release()`. This is intentional: stopping playback is cheap and reversible, whereas closing the `ExoPlayer` would lose playback state, force expensive recreation, and conflict with `PlaybackService.onCreate`, which calls `PlayerManager.getOrCreatePlayer(this)` and registers its own listener against the same instance.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Playing : "play() or playQueue()"
    Playing --> Paused : "togglePlayPause()"
    Paused --> Playing : "togglePlayPause()"
    Playing --> Idle : "stop() resets state only"
    Playing --> ErrorBanner : "Player.Listener.onPlayerError()"
    ErrorBanner --> Playing : "queue prepared again and played"
    Playing --> Cancellation : "coroutine cancelled"
    Cancellation --> [*]
```

**Diagram sources**
- [PlayerManager.kt:26-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L26-L182)
- [NowPlayingScreen.kt:55-63](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L55-L63)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

### Why play(...) Appears Synchronous but Returns Immediately

`play(context, station)` executes its assignment, `setStationItem(player, station)`, preparation, and `play()` calls synchronously on the calling thread. What makes the call feel asynchronous is that the long-running cost — persisting the recent station to disk — runs inside a newly launched coroutine on `Dispatchers.IO`. The same pattern appears in `playQueue`.

The practical consequence for callers is important:

- The returned value is available immediately.
- Side effects visible elsewhere, such as the recents store, complete asynchronously.
- If the calling coroutine is cancelled before the IO block completes, that IO work is cancelled because `CoroutineScope(...).launch { }` inherits the surrounding scope's cancellation. However, since the work reads a local `station` snapshot, it cannot affect previously updated flows.
- A real error thrown inside `playQueue` escapes the try/catch wrapper and becomes a `Playback error:` banner; a failure occurring inside the separately launched `addRecent` block cannot reach that outer catch.

This explains why `playQueue` handles invalid queues deliberately and why `playQueue` has a much larger explicit error-handling surface than `play`.

**Section sources**
- [PlayerManager.kt:70-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L125)
- [PlayerManager.kt:127-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L145)

### Test Coverage Summary

`RadioRepositoryTest` constructs a `FakeService` adapter backed by a lambda, records invocation counts, and injects multiple fakes through a custom `serviceFor` mapping. Its coverage of error semantics is:

| Test | Scenario Covered | Expected Outcome |
|---|---|---|
| `network failure on one mirror moves to the next` | First mirror throws `IOException` | Second mirror is called and succeeds; both fake services received exactly one call. |
| `server error on one mirror moves to the next` | First mirror returns HTTP 503 | Second mirror supplies the result. |
| `client error is not retried on other mirrors` | First mirror returns HTTP 400 | The exception propagates and the second mirror is never called. |
| `cancellation is not swallowed or retried` | First mirror throws `CancellationException` | The same exception type bubbles upward and no second call occurs. |
| `last error is reported when every mirror fails` | Both mirrors throw `IOException` | The final exception carries the message from the last mirror, not the first. |
| `top stations keep vote order` | List already in rank order | Sorting is skipped for top results. |
| `search results are sorted and sanitised` | Leading punctuation and trimmed names | Output is normalized alphabetically. |
| `a station listed once per stream appears once` | Duplicate name case-insensitively | First entry identity is kept. |
| `blank search does not touch the network` | Whitespace-only query | Repository returns early without invoking the service. |
| `by-tag query falls back to the path form` | Query-form request throws | Path form is tried after the first attempt. |

These tests pin down behaviour that is otherwise implicit in the loop, particularly the distinction between transient and deterministic failures and the ordering guarantees applied after retrieval.

```mermaid
classDiagram
    class RadioRepository {
        -servers List~String~
        -serviceFor Function
        -withFallback(block) T
        -sanitize(text, max) String?
        -clean(list, sort) List~Station~
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(countryCode, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class FakeService {
        +calls Int
        +behaviour suspend () -> List~Station~
        +searchStations(name, limit) List~Station~
        +topStations(limit) List~Station~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByTagPath(tag, limit, offset) List~Station~
    }

    class Station {
        +id String?
        +name String?
        +url String?
        +urlResolved String?
        +favicon String?
        +tags String?
        +country String?
        +bitrate Int?
        +codec String?
        +geoLat Double?
        +geoLong Double?
    }

    RadioRepository --> FakeService : "invokes through injected factory"
    FakeService --> Station : "produces"
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Dependency Analysis

The dependency graph centres on `RadioRepository`, which couples outward to `RadioBrowserClient` and inward to Retrofit-defined endpoints. `PlayerManager` couples to Media3 classes, `SettingsStore`, `PlaybackService`, and the UI through observable flows. Screens depend only on immutable flow properties and simple composable actions.

```mermaid
graph LR
    Repo["RadioRepository"] --> Client["RadioBrowserClient"]
    Repo --> Service["RadioBrowserService"]
    Repo --> Station["Station"]
    Client --> Service
    Service --> Network["radio-browser.info"]

    Screen["NowPlayingScreen"] --> PM["PlayerManager"]
    Screen --> Repo
    PM --> Player["ExoPlayer"]
    PM --> Store["SettingsStore"]
    PM --> Notify["PlaybackService"]
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)

### Coupling Observations

- `RadioRepository` has no dependency on Compose, `androidx.lifecycle`, or UI types, keeping network resilience testable on the JVM.
- `RadioBrowserClient` caches Retrofit services in a `ConcurrentHashMap` keyed by base URL, so failing mirrors reuse their constructed clients.
- `PlayerManager` holds a strong reference to the `ExoPlayer`. `PlaybackService` retrieves it through `getOrCreatePlayer`, meaning the service and all screens share one instance while the service also adds an extra listener in `onCreate`. Cancelling `stop()` is safe precisely because release is not performed.
- `PlaybackService.onDestroy` removes its listener from the shared player before dereferencing it, preventing a lingering callback after service disposal.

## Performance Considerations

- Mirror iteration is ordered and bounded by four entries in production. Retrying on every `IOException` or HTTP 5xx is harmless in practice unless all mirrors respond slowly.
- The loop short-circuits on client errors, which prevents redundant requests for malformed parameters or authentication failures that will repeat identically across servers.
- `stationsByTag` adds a secondary fallback inside `withFallback`, performing two attempts per mirror where the query endpoint rejects the path format.
- Post-processing deduplicates by trimmed lowercased name and sorts only when appropriate. Top results preserve the directory ranking rather than alphabetical order.
- Recents persistence is off the main dispatcher, avoiding blocking the player pipeline. The new `CoroutineScope(Dispatchers.IO)` scope is scoped to the current dispatch context; it does not leak a retained top-level scope.
- `ExoPlayer` construction allocates audio attributes and listeners. Doing it lazily inside `ensurePlayer` avoids creating hardware resources until a station is actually selected.
- Debouncing and filtering under two characters prevent rapid network activity on every keystroke in the search interface.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Network Timeout or Server Down

Mirrors are cycled automatically. If the primary endpoint is unreachable, the repository switches to the next available mirror without the screen needing to react. Users see loading progress until either a working mirror answers or all mirrors fail.

If the problem persists across all mirrors, the last recorded exception surfaces to the caller. In `SearchViewModel`, this becomes `SearchUiState.error`, rendered as plain text beneath the input field.

### Decode Failure or Malformed Response

Decoding problems are not classified as network exceptions and are not HTTP codes, so `withFallback` treats them as deterministic. The loop breaks and the original decoding exception reaches the caller. Screens display the exception message as an error banner or text field value rather than crashing.

### Empty Result Set

An empty collection is not an error. `RadioRepository.searchByName(query)` short-circuits with `emptyList()` for blank input, and every query method returns whatever the directory produces. `SearchViewModel.onFailure` still runs only when a suspending function throws, so a valid empty response simply clears loading and leaves the result list empty.

### Permission Denied

Permission or manifest-level problems surface through Retrofit's exception hierarchy or Java-level I/O handling, both of which propagate up. Neither is caught inside `withFallback`, so it behaves like any other transient or deterministic exception depending on its concrete type. For file picker and backup failures, the README indicates these areas receive manual verification rather than unit-test automation.

### Stream Drops After Start

Once playback begins, a `Player.Listener.onPlayerError` handler sets the `error` flow to `"Stream unavailable"`. `NowPlayingScreen` displays that text in the error colour. Because the `ExoPlayer` instance remains alive, `togglePlayPause()` reloads the queued item and re-prepares instead of recreating the player.

### Unexpected Repeated Requests

Repeated mirrors indicate that only transient-classified exceptions occurred. Inspect the actual exception type to determine whether it qualifies as `IOException` or an HTTP response code of 500 or greater. A non-network `Exception` will stop further mirror attempts.

**Section sources**
- [RadioRepository.kt:15-33](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L15-L33)
- [PlayerManager.kt:38-68](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L68)
- [PlayerManager.kt:127-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L160)
- [SearchViewModel.kt:40-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L40-L72)
- [NowPlayingScreen.kt:55-70](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L55-L70)
- [README.md:60-79](file://README.md#L60-L79)

## Error Handler Mapping

The table below maps common failure types to how the repository classifies them, which component writes state, and the recommended user-facing message.

| Failure Type | Where It Is Detected | Recovery Behaviour | Recommended User Message |
|---|---|---|---|
| Network timeout or unreachable server | `IOException` raised by OkHttp or transport layer | Advance to the next configured mirror in `withFallback`; keep the last recorded exception if all mirrors fail. | "Trying another radio directory. Please wait." |
| HTTP 500 or higher server error | `HttpException.code() >= 500` | Treat as transient and try the next mirror. | "Server busy. Trying again..." |
| Decoding failure | Retrofit / kotlinx.serialization conversion error | Classified as deterministic; loop breaks without further mirrors. | "Received data that could not be interpreted. Try again later." |
| Empty search input | Guard before `withFallback` | Return empty list immediately; no network request is made. | Not applicable; show the history list or placeholder. |
| Empty directory result set | Successful response containing an empty array | Do not treat as an error; update the result list and clear loading. | "No stations match your search." |
| Permission denied | Manifest or storage permission failure reaching the repository | Bubbles as a normal exception to the caller. | "Access required. Check app permissions in settings." |
| Missing station URL | `setStationItem` or queue filter rejecting a station | Set `_error.value = "Stream unavailable"` and return without playing. | "This station has no playable link." |
| Playback stream failure | `Player.Listener.onPlayerError` | Keep the player alive; expose the message through the `error` flow. | "Stream unavailable. Tap play again to reconnect." |
| Corrupted playlist index | Start index not present in filtered stations | Set `_error.value = "Stream unavailable"` and return early. | "Selected station is no longer available." |
| All mirrors failed | Loop exhausts every configured server | Throw the last recorded exception upwards. | "All directory servers are currently unavailable. Try again shortly." |

A crucial distinction applies to the streaming case: the Media3 error flow and the repository error flow are independent. A decoded result may be correct while the live audio source is temporarily unavailable. Applications should therefore render both the content error produced by the screen view model and the playback error emitted by `PlayerManager.error`.

[No sources needed since this section aggregates observed handlers without quoting specific implementation lines]

## Conclusion

NetRadio's error model separates transient infrastructure problems from deterministic application problems. Mirror retries belong to the data layer and are fully specified by exception type, with explicit protection for coroutine cancellation so that cancelled searches never waste network resources. The player layer owns a process-scoped `ExoPlayer` and publishes errors through `StateFlow` strings so that Compose screens can render banners without catching or surfacing exceptions. Finally, synchronous-looking `play(...)` and `playQueue(...)` remain non-blocking by launching disk persistence on `Dispatchers.IO`, while legitimate playback failures arrive later through a Media3 listener and are merged into the same `error` flow. The provided test suite pins the retry, classification, ordering, and cancellation expectations that keep this separation reliable.

[No sources needed since this section summarizes without analyzing specific files]