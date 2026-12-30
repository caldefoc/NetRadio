# Performance & Resource Budget

<cite>
**Referenced Files in This Document**
- [spec.txt](file://spec.txt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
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
10. [Appendices](#appendices)

## Introduction
This document explains how NetRadio satisfies the specification requirement that the app “should consume minimal resources,” “utilise local caching to minimise API demand,” and “work with majority of Android devices.” The strategy is deliberately conservative: a single mirror-aware data layer falls back across configured servers for transient failures while failing fast for deterministic errors; image loading is delegated to Coil, which manages its own caches; UI-layer work is stripped from large lists; JSON deserialization is pushed off the composition path; playback uses exactly one `ExoPlayer` with disciplined lifecycle handling; and persistence holds only compact, bounded caches. The result is an implementation that trades aggressive per-screen disk caches for simpler code and fewer long-lived allocations while keeping bandwidth, CPU wakeups, and memory usage low.

## Project Structure
NetRadio is a single Gradle module organized by responsibility:

| Area | Responsibility | Representative files |
|---|---|---|
| Data access | Mirrors, Retrofit endpoints, repository deduplication | `data/RadioBrowserClient.kt`, `data/RadioBrowserService.kt`, `data/RadioRepository.kt`, `data/Station.kt` |
| Persistence | Settings, recents, custom lists, popular/tag/search caches | `store/SettingsStore.kt`, `store/CacheStore.kt`, `store/StationStore.kt` |
| Playback | Single global `ExoPlayer` instance and foreground service | `player/PlayerManager.kt`, `playback/PlaybackService.kt` |
| User interface | Compose screens, list items, search flow | `ui/...` including `StationListItem.kt` and `PopularStationsScreen.kt` |
| Build manifest | Network permissions, foreground media service declaration | `AndroidManifest.xml` |

The README confirms this split and notes that DataStore Preferences stores JSON blobs, Retrofit with OkHttp performs networking, and Coil supplies images.

```mermaid
graph TB
    UI["Compose screens<br/>searching, lists, now playing"] --> Repo["RadioRepository"]
    Repo --> Client["Retrofit + OkHttp client"]
    Client --> Service["RadioBrowserService endpoints"]
    Repo --> MirrorFailover["Mirror failover loop"]
    Repo --> Cleanup["String sanitization and deduplication"]
    Store["DataStore settings + cache stores"] -->|JSON Flow| UI
    Player["PlayerManager singleton"] --> Service["ExoPlayer"]
    Player --> FM["PlaybackService foreground lifecycle"]
    Image["AsyncImage via Coil"] --> Cache["Coil disk and memory caches"]
```

**Diagram sources**
- [RadioRepository.kt:11-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L136)
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [SettingsStore.kt:14-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L14-L158)
- [CacheStore.kt:11-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L61)
- [PlayerManager.kt:14-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L14-L182)
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components
The performance budget rests on five coordinated components:

1. **Mirror failover in `RadioRepository`** — retries through the next configured base URL for transient failures and stops early on non-recoverable errors.
2. **Repository payload cleanup** — truncates metadata strings and deduplicates stations before lists are rendered.
3. **Lazy, exception-safe deserialization** — every `Flow.map` in `SettingsStore` and `CacheStore` parses JSON when collected rather than eagerly, returning empty collections on decode failure.
4. **Single-player discipline** — `PlayerManager` creates at most one `ExoPlayer`, tracks state, and avoids redundant prepares.
5. **Bounded caches** — the app retains a limited number of popular entries, tags, recent searches, and up to 20 recents.

**Section sources**
- [RadioRepository.kt:11-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L136)
- [SettingsStore.kt:41-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L41-L158)
- [CacheStore.kt:11-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L61)
- [PlayerManager.kt:14-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L14-L182)

## Architecture Overview
Network requests originate in UI ViewModels or screens but cross two performance-critical boundaries before reaching the wire. First, they enter `RadioRepository`, where mirror selection occurs. Second, they reach `RadioBrowserClient`, which constructs Retrofit services backed by a shared `OkHttpClient` and caches each service instance by base URL. Responses then pass through repository cleanup logic and finally into the UI as small lists.

Persistence returns `Flow` values. `SettingsStore.favouriteStations`, `SettingsStore.customLists`, `SettingsStore.recent`, `CacheStore.popular`, `CacheStore.tags`, and `CacheStore.recentSearches` parse JSON inside `map { ... }`, so parsing happens only when collectors exist and only once per emission.

```mermaid
sequenceDiagram
    participant UI as "UI screen or ViewModel"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant OkHttp as "OkHttpClient"
    participant Browser as "mirror endpoint"

    UI->>Repo: searchByName / topStations / stationsByTag
    Repo->>Repo: withFallback(next mirror on retry)
    Repo->>Client: serviceFor(baseUrl)
    Client-->>Repo: cached Retrofit service
    Repo->>OkHttp: suspend call
    OkHttp->>Browser: HTTP request
    Browser-->>OkHttp: JSON response
    OkHttp-->>Repo: deserialized objects
    Repo->>Repo: sanitize, distinctBy, sort
    Repo-->>UI: reduced List<Station>
```

**Diagram sources**
- [RadioRepository.kt:11-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L136)
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [RadioBrowserService.kt:5-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L5-L76)

## Detailed Component Analysis

### Mirror Failover and Deterministic Failure Handling
`withFallback` iterates over `RadioBrowserClient.serverList()`. It catches `CancellationException` so coroutine cancellation propagates immediately, records each non-cancelled exception, and decides whether the current error is recoverable:

| Condition | Behaviour |
|---|---|
| `IOException` | Treats the request as transient and tries the next mirror. |
| `HttpException` with status ≥ 500 | Treats the request as a server-side transient condition and tries the next mirror. |
| Any other exception | Stops the loop because further mirrors will likely produce the same decoding or protocol error. |

If all attempts fail, it throws the last recorded exception. This design prevents hammering a broken mirror after the first failure type indicates the problem is local or encoding-related rather than network-specific.

The four servers live in `RadioBrowserClient.servers`, starting with the main endpoint and followed by geographic mirrors. The shared `OkHttpClient` adds a identifying `User-Agent` header and enables `HttpLoggingInterceptor.Level.BASIC` only under debug builds. A separate `ConcurrentHashMap` caches `RadioBrowserService` instances per base URL so mirror creation is cheap.

```mermaid
flowchart TD
    Start(["Enter withFallback"]) --> NextServer["Select next mirror service"]
    NextServer --> Attempt["Invoke block"]
    Attempt --> Result{"Returned normally?"}
    Result -->|Yes| Return(["Return result"])
    Result -->|No| ExceptionType{"Is CancellationException?"}
    ExceptionType -->|Yes| Rethrow(["Throw cancellation"])
    ExceptionType -->|No| IsTransient{"IOException or HttpException >= 500?"}
    IsTransient -->|Yes| RecordError["Record exception and try next server"]
    RecordError --> MoreServers{"More mirrors?"}
    MoreServers -->|Yes| NextServer
    MoreServers -->|No| ThrowLast(["Throw last recorded error"])
    IsTransient -->|No| ThrowNow(["Throw immediately"])
```

**Diagram sources**
- [RadioRepository.kt:11-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L29)
- [RadioBrowserClient.kt:9-58](file://app/src/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)

**Section sources**
- [RadioRepository.kt:11-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L29)
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [spec.txt:48-56](file://spec.txt#L48-L56)

### Payload Reduction and Deduplication
Every method returning `Station[]` applies `clean()` before returning to callers. The cleanup performs three actions:

| Step | Purpose |
|---|---|
| Sanitize `name` (length ≤ 75) | Removes leading non-alphanumeric characters and truncates oversized names. |
| Sanitize `tags` (length ≤ 100) | Prevents oversized tag blobs from being stored or rendered. |
| `distinctBy { name?.trim()?.lowercase() }` | Reduces downstream row count by removing duplicate entries. |
| Sort alphabetically when requested | Keeps user-facing lists stable except for vote-ranked results. |

The sanitized strings are small and safe for both Jetpack Compose text measurement and any persisted copies later written by stores. `stationsByTag` uses a second branch that falls back from the query-parameter variant to the path-variant endpoint on failure, then cleans results. Country discovery normalizes common aliases such as UK and US before querying; if no exact code matches, it falls back to fuzzy station searching. That fallback still calls `.clean()`, so the final list remains deduplicated.

Downstream UI can therefore render fewer rows with safer string lengths, reducing layout passes and bitmap inflation pressure.

**Section sources**
- [RadioRepository.kt:31-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L31-L136)
- [Station.kt:5-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L5-L22)

### Lazy Deserialization and Decode Safety
Both storage modules expose JSON content through `Flow` properties obtained from `DataStore.data.map { prefs -> ... }`. Each mapping function:

1. Reads the raw `String` value or defaults to `"[]"`.
2. Invokes `runCatching { Json.decodeFromString(...) }`.
3. Returns an empty collection on malformed JSON.

This means deserialization is lazy and does not run during application startup unless a collector exists. It also protects the compositor: a corrupt `settings.json` file cannot crash the screen tree. The following flows share this shape:

| Flow | Stored model | Default when absent or corrupt |
|---|---|---|
| `SettingsStore.favouriteStations` | `List<Station>` | Empty list |
| `SettingsStore.customLists` | `List<CustomList>` | Empty list |
| `SettingsStore.recent` | `List<RecentEntry>` | Empty list |
| `CacheStore.popular` | `List<Station>` | Empty list |
| `CacheStore.tags` | `List<Tag>` | Empty list |
| `CacheStore.recentSearches` | `List<String>` | Empty list |

`favouriteStations` additionally supports the legacy `stringSetPreferencesKey` form by falling back to id-only stations when JSON decoding fails, improving resilience during migration.

```mermaid
flowchart TD
    Collect["CollectAsState reads Flow"] --> ReadPref["Read Preference key or default array"]
    ReadPref --> Parse["runCatching decodeFromString"]
    Parse --> Success{"Parsed successfully?"}
    Success -->|Yes| Emit["Emit typed list"]
    Success -->|No| Empty["Emit empty list"]
    Emit --> Render["Compose renders rows"]
    Empty --> Render
```

**Diagram sources**
- [SettingsStore.kt:41-73](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L41-L73)
- [SettingsStore.kt:79-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L79-L158)
- [CacheStore.kt:18-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L18-L61)

**Section sources**
- [SettingsStore.kt:41-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L41-L158)
- [CacheStore.kt:11-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L61)

### Image Loading Delegation to Coil
`StationListItem` renders album art through Compose’s `AsyncImage(model = station.favicon)`, with a launcher icon used as both placeholder and error painter. It does not implement explicit size-based scaling logic, download cancellation beyond what Compose supplies, or its own disk or memory cache. The deliberate choice is to delegate to Coil:

- Coil maintains a process-level memory cache and a disk cache configured by the library.
- Coil decodes images only when needed and can respect target dimensions supplied through its `size` modifier.
- Artwork remains best-effort. Radio-browser entries often omit logos, so missing favicons do not require expensive retries or application-level fallback fetching.
- A missing favicon degrades gracefully to the launcher icon without affecting playback or metadata rendering.

The downside is implicit behaviour control: tuning coil sizes, cache bounds, or cancellation requires inspecting Coil configuration rather than inspecting NetRadio’s own code. For this project, delegation keeps `StationListItem` predictable and avoids duplicating cache invalidation semantics.

**Section sources**
- [StationListItem.kt:62-83](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L62-L83)
- [README.md:55-60](file://README.md#L55-L60)

### Repository-Level Data Cleaning Flow
Clean-up runs once per repository response, before any UI collection begins. Its ordering makes it cheap: map into normalized copies first, then remove duplicates, and finally sort only when alphabetical order matters.

```mermaid
flowchart TD
    Raw(["Raw Station list from endpoint"]) --> MapSanitize["Create copy with truncated name and tags"]
    MapSanitize --> Distinct["Remove duplicates by lowercase trimmed name"]
    Distinct --> NeedsSort{"Called with alphabetical sort?"}
    NeedsSort -->|Yes| Sort["Sorted alphabetically"]
    NeedsSort -->|No| KeepOrder["Keep API ranking order"]
    Sort --> Return(["Return deduplicated list"])
    KeepOrder --> Return
```

**Diagram sources**
- [RadioRepository.kt:31-38](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L31-L38)

**Section sources**
- [RadioRepository.kt:31-38](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L31-L38)

### Search Throttling and Error Boundaries
`SearchViewModel.observeQuery` debounces input for 400 ms and applies `distinctUntilChanged`, preventing unnecessary repository calls while typing. Queries shorter than two characters clear results instead of sending a request. The manual submit and the observe pipeline both wrap repository calls in `runCatching`, converting failures into a UI `error` field and resetting `loading`.

These guards reduce network I/O but do not cancel older coroutines automatically; cancellation is provided by collecting on `viewModelScope`, which ends when the ViewModel is cleared.

**Section sources**
- [SearchViewModel.kt:13-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L13-L72)

### Popular-Stations Local Cache Update
The popular-stations screen loads fresh results through `repository.topStations()` and writes them into `CacheStore.setPopular` only when the new list is non-empty. On render, it prefers the live list and falls back to cached data. The cached list is refreshed only when `load()` completes, avoiding per-composition network activity. This cache reduces repeated full-list requests for popular stations but does not paginate; the view displays the returned subset.

**Section sources**
- [PopularStationsScreen.kt:44-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L44-L116)

### Player Resource Discipline
`PlayerManager` exposes exactly one globally created `ExoPlayer`. Creation is deferred until `ensurePlayer` runs and captures `applicationContext`. The player registers listeners for play-state changes, metadata updates, and playback errors, publishing those events through private `MutableStateFlow` fields exposed as immutable `StateFlow` values.

Resource rules enforced by the class:

| Rule | Location | Reason |
|---|---|---|
| One player lifetime | `ensurePlayer` singleton variable | Avoids duplicated audio sessions, threads, and hardware decoder ownership. |
| No redundant `prepare` in `togglePlayPause` | Checks `STATE_IDLE` and rebuilds queue if necessary | Prevents repeated prepare cost after idle or stream failure. |
| Track `isPlaying` externally | Listener publishes `_isPlaying` | Lets the UI and service decide state transitions without polling. |
| Release through stop | `stop` calls `p.stop()` and clears state | Releases buffers and notification references when the user stops playback. |
| Foreground lifecycle | PlaybackService listens for `STATE_IDLE` and calls `stopForeground(STOP_FOREGROUND_REMOVE)` plus `stopSelf()` | Clears notification and terminates the service when playback actually stops. |

A subtle detail is that `PlayerManager` does not explicitly call `release()` on destruction or `onStop`; it relies on `Application` context binding and the foreground-service termination path. Tests should confirm that background processes do not retain the service longer than required. Additionally, `startForegroundService` exceptions are swallowed, which prevents crashes but suppresses diagnostics; logcat or crash reporters should be used when debugging start failures.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "play / playQueue"
    Preparing --> Playing : "setMediaItems + prepare + playWhenReady + play"
    Playing --> Paused : "pause"
    Paused --> Playing : "play"
    Playing --> Idle : "stop or stream error sets STATE_IDLE"
    Playing --> Error : "unavailable stream"
    Error --> Idle : "stop removes queue"
    Idle --> [*] : "service onDestroy releases listener"
```

**Diagram sources**
- [PlayerManager.kt:34-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L34-L182)
- [PlaybackService.kt:20-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L20-L97)

**Section sources**
- [PlayerManager.kt:14-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L14-L182)
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)
- [AndroidManifest.xml:21-29](file://app/src/main/AndroidManifest.xml#L21-L29)

### Cache Sizing Policy
The app stores only three logical caches, each bounded:

| Cache | Storage | Bound | Notes |
|---|---|---|---|
| Popular stations | `cache_store` → `popular_json` | Whatever `topStations` returns, typically about 30 | Written after successful load, read lazily via `Flow.map`. |
| Tags | `cache_store` → `tags_json` | Returned tag count, typically around 100 | Small enough for preferences blob size limits when tag names are short. |
| Recent searches | `cache_store` → `search_history_json` | 20 unique entries | `distinct().take(20)` on insert. |
| Favourites | `settings` → `fav_json` | Unbounded in principle | Uses object snapshots; callers should keep the favourite list small. |
| Recents | `settings` → `recent_json` | 20 entries | Truncated on write and after insertion. |
| Custom lists | `settings` → `custom_lists_json` | Unbounded in principle | Contains embedded `Station` objects; grow slowly. |

There is no dedicated pagination cache for tag pages or country pages. Pagination remains network-only; the view must hold or re-fetch later results. This is consistent with the stated trade-off of avoiding a second-level disk cache layer, trading some repeated slow-mirror latency for simpler code and fewer snapshot boundaries.

**Section sources**
- [CacheStore.kt:11-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L61)
- [SettingsStore.kt:79-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L79-L158)
- [README.md:38-43](file://README.md#L38-L43)

## Dependency Analysis
High-level dependencies align with the documented split between data, store, player, and UI layers.

```mermaid
graph LR
    StationListItem["StationListItem"] --> Station["Station"]
    PopularStationsScreen["PopularStationsScreen"] --> RadioRepository
    PopularStationsScreen --> SettingsStore
    PopularStationsScreen --> CacheStore
    PopularStationsScreen --> PlayerManager
    SearchViewModel --> RadioRepository
    RadioRepository --> RadioBrowserClient
    RadioRepository --> RadioBrowserService
    RadioBrowserClient --> RadioBrowserService
    PlayerManager --> SettingsStore
    PlayerManager --> PlaybackService
    PlaybackService --> PlayerManager
```

**Diagram sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

Note that `PlaybackService` accesses `PlayerManager.getOrCreatePlayer`, creating a mutual import direction between service and manager. Both sides are stable because neither is constructed synchronously at class-load time; `PlayerManager.ensurePlayer` lazily initializes `exoPlayer`.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Performance Considerations
This section summarizes the budget decisions that satisfy the spec without introducing heavy subsystems.

**Network cost**
- Sequential mirror failover prevents sustained hits on one host by advancing to the next mirror only for transient conditions.
- Exact-detection errors terminate immediately so the rest of the mirror list is not wasted.
- Debug-only `HttpLoggingInterceptor.BASIC` prevents release builds from logging every request and body.
- Requested limits cap responses: 30 by default for name and top searches, 100 for tags and country lists.

**Render cost**
- `distinctBy { name?.trim()?.lowercase() }` removes visually identical rows before Compose receives them.
- `sanitize(name, 75)` and `sanitize(tags, 100)` reduce text measurement work and prevent excessive layout measurements on very long titles.
- `StationListItem` shows a 40.dp leading image, minimizing decoded bitmap area per row.
- `LazyColumn` renders only visible rows, and `itemsIndexed(filtered, key = ...) { idx, _ -> idx }` uses an index key so item stability depends only on position, not on mutable remote objects.

**Parsing cost**
- Every JSON decode is wrapped in `runCatching` and invoked only inside a `Flow.map` collector.
- Corrupt preference blobs emit empty collections instead of crashing screens.
- `debounce(400)` plus `distinctUntilChanged` in `SearchViewModel` cuts request volume during typing.

**Player resource cost**
- Exactly one `ExoPlayer` instance reduces audio focus contention, decoder allocation, and media-session overhead.
- `togglePlayPause` handles `STATE_IDLE` and reloads the current item before playing.
- `stop` resets `playWhenReady`, clears playing state, and stops the foreground service.
- `PlaybackService.onDestroy` unregisters listeners and detaches the player reference from `PlayerNotificationManager`.

**Cache sizing**
- Popular, tags, and recent-search caches are bounded at their source-return size or by explicit truncation.
- Recents are capped at 20.
- No per-page navigation cache exists beyond these three logical stores.

**Deliberate latency trade-off**
On slow mirrors, the app accepts the round-trip time of the selected mirror rather than introducing a second-level disk cache layer. This keeps the architecture focused on one cache boundary per domain and avoids cache coherency issues across popular, tag, recent, and session data.

[No sources needed since this section aggregates previously analyzed decisions rather than analyzing new files]

## Troubleshooting Guide

### Using Android Studio Profilers

| Concern | What to measure | Where to look |
|---|---|---|
| CPU spikes during search | Method traces while typing | Profile CPU while filtering `SearchViewModel.observeQuery` debounce |
| Frame drops during scrolling | GPU layout and draw times | Profile `LazyColumn` scrolling in `PopularStationsScreen` |
| Memory growth from images | Heap and allocations | Watch `AsyncImage` models and Coil Bitmaps |
| Background wakeups | Network profiler and system trace | Observe OkHttp calls and `ExoPlayer` thread usage |
| Foreground service leak | Process graph and bound services | Verify `PlaybackService` disappears after `STATE_IDLE` |

**Steps**
1. Run the Debug build from Android Studio so the OkHttp logging interceptor is active.
2. Open **CPU Profiler**, select Method profile mode, and record while changing the search query. Expect few or no calls below 2 characters and no calls during short bursts shorter than the debounce window.
3. Open **Memory Profiler**. Trigger a large list refresh, scroll to steady state, and confirm that bitmap and `ExoPlayer` allocation counts stabilize rather than growing continuously.
4. Open **Network Profiler**. Confirm that failed endpoints appear at most once per request before the retry advances mirrors.
5. Open **System Trace** and check whether `PlaybackService` exits shortly after `STATE_IDLE`. If it remains, inspect `idleListener` registration and `onDestroy`.

### Filtering logcat for Networking and Playback

- Filter for `OkHttp` to see logged requests and responses only under debug builds.
- Filter for `PlaybackService` to trace foreground start, idle shutdown, and sticky restart behavior.
- Filter for `PlayerManager` to trace player preparation and error reporting.
- Use `logcat -v threadtime` to correlate coroutine threads such as `DefaultDispatcher` workers launched by `CoroutineScope(Dispatchers.IO).launch` after playback starts.

### Common regressions introduced by optimization

- **Allocations per recomposition.** Creating network scopes, Retrofit clients, or list transforms inside composables causes per-frame allocations. Keep `RadioRepository`, `Flow` builders, and derived filters outside or memoized.
- **Uncanceled network calls.** Long-lived coroutines holding ViewModel references leak state when navigating away. Prefer `viewModelScope` for search operations and ensure `DisposableEffect` or `LaunchedEffect` cancellations apply to long observation chains.
- **Fragments holding contexts.** Retaining old fragments after navigation retains Context or Activity references. Use View Hierarchy Inspector to confirm stale views disappear.
- **Unbounded `stateIn`.** A `stateIn(scope = viewModelScope)` scope without explicit cleanup will retain its backing `StateFlow` as long as the ViewModel lives. Combine it with explicit `cancel()` or replace with `collectAsStateWithLifecycle` when appropriate.
- **Duplicate player instances.** Constructing a second `ExoPlayer` breaks audio focus and doubles buffer usage. Access it only through `PlayerManager.getOrCreatePlayer`.
- **Accidentally restoring redundant metadata.** Modifying `Station.name` or `tags` directly may bypass `sanitize` or `distinctBy`. Prefer repository methods that normalize results.
- **Unbounded favourites or lists.** Storing arbitrarily large objects in DataStore increases JSON serialization work and preference file size. Limit favorites and custom lists through the UI.

**Section sources**
- [SearchViewModel.kt:47-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L47-L72)
- [RadioBrowserClient.kt:28-41](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L28-L41)
- [PlaybackService.kt:20-30](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L20-L30)
- [PlayerManager.kt:14-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L14-L182)

## Conclusion
NetRadio meets its minimum-resource goal through restraint rather than layered caching. Mirror failover provides resilience against transient outages while deterministic failures stop quickly and cheaply. Repository normalization shrinks payloads and reduces downstream rows. DataStore-backed JSON deserialization is lazy and exception-safe, protecting the compositor. Image loading is fully delegated to Coil so artwork remains optional and lightweight. Playback is centered on a single managed `ExoPlayer` with a self-terminating foreground service. Persistence holds compact, named caches, with recents explicitly limited to 20 and no pagination cache layer added. Accepting occasional mirror latency preserves simplicity while keeping bandwidth, memory, and CPU budgets predictable across ordinary Android devices.

[No sources needed since this section summarizes findings without analyzing additional files]

## Appendices

### Appendix A: Source File Index Used in This Document

| File | Role in the budget |
|---|---|
| `spec.txt` | Minimum-resource, fallback, and caching requirements |
| `RadioRepository.kt` | Mirror failover, sanitization, deduplication |
| `RadioBrowserClient.kt` | Mirror list, debug logging, service caching |
| `RadioBrowserService.kt` | Retrofit endpoint signatures |
| `Station.kt` | Serializable minimal domain model |
| `SettingsStore.kt` | Lazy JSON decode, recents limit, custom-list deduplication |
| `CacheStore.kt` | Bounded popular, tag, and recent-search caches |
| `StationStore.kt` | Selected-station StateFlow |
| `PlayerManager.kt` | Singleton `ExoPlayer`, state tracking, stop discipline |
| `PlaybackService.kt` | Foreground service, idle-driven self-termination |
| `StationListItem.kt` | Coil-powered best-effort artwork row |
| `PopularStationsScreen.kt` | Screen-level cache update and list filtering |
| `SearchViewModel.kt` | Debounced search with error boundaries |
| `AndroidManifest.xml` | Internet and foreground-media permissions |
| `README.md` | Architecture and technology summary |

[No sources needed since this appendix repeats earlier references in table form]