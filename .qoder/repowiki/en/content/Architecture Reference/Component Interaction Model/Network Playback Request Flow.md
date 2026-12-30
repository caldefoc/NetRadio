# Network Playback Request Flow

<cite>
**Referenced Files in This Document **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [README.md](file://README.md)
- [spec.txt](file://spec.txt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure Relevant to Playback](#project-structure-relevant-to-playback)
3. [Play Trigger and UI Lifecycle](#play-trigger-and-ui-lifecycle)
4. [Internal Playback Chain](#internal-playback-chain)
5. [Foreground Service Lifecycle](#foreground-service-lifecycle)
6. [Network Fetch Path](#network-fetch-path)
7. [Sequence Diagram of the Full Request Lifecycle](#sequence-diagram-of-the-full-request-lifecycle)
8. [StateFlow-Driven Now Playing Recomposition](#stateflow-driven-now-playing-recomposition)
9. [Performance Considerations](#performance-considerations)
10. [Dependency Analysis](#dependency-analysis)
11. [Troubleshooting Guide](#troubleshooting-guide)
12. [Conclusion](#conclusion)

## Introduction

This document describes how NetRadio turns a screen tap into playback while still allowing the same network layer to serve browsing screens. A station selection can originate in `SearchScreen`, `PopularStationsScreen`, or any other list, but playback responsibility is intentionally centralized in `PlayerManager`. The network browsing path is separate: screens and view models read stations through `RadioRepository`, which uses `RadioBrowserClient` and generated Retrofit endpoints against the radio-browser.info service directory.

The app follows a split model that the project README summarizes as `data/` handling network access, `player/` and `playback/` owning the stream, and `ui/` rendering it. That separation makes it possible to trace one request from Compose until either playback starts or remote station metadata reaches the list.

[No sources needed since this section summarizes without analyzing specific source files]

## Project Structure Relevant to Playback

```mermaid
graph TB
    Search["SearchScreen"]
    Popular["PopularStationsScreen"]
    NowPlaying["NowPlayingScreen"]
    ListItem["StationListItem"]

    PlayerManager["PlayerManager"]
    PlaybackService["PlaybackService"]
    Repository["RadioRepository"]
    Client["RadioBrowserClient"]
    Service["RadioBrowserService"]

    Search --> PlayerManager
    Popular --> PlayerManager
    ListItem --> PlayerManager
    Search --> Repository
    Popular --> Repository
    NowPlaying --> PlayerManager
    NowPlaying --> ListItem

    PlayerManager --> PlaybackService
    Repository --> Client
    Client --> Service
```

**Diagram sources **
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)

**Section sources**
- [README.md:45-70](file://README.md#L45-L70)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)

## Play Trigger and UI Lifecycle

The two entry screens documented in the objective work differently but meet at the same playback APIs.

### SearchScreen

`SearchScreen` observes its own search state through `SearchViewModel.uiState` and shows loading indicators, error text, and recent searches. When the user taps play on a result, the screen calls `PlayerManager.playQueue(ctx, results, index)`. It then forwards the selected station to the navigation callback supplied by the caller.

| Aspect | Behavior |
|---|---|
| State observation | View model exposes `SearchUiState` with query, results, loading flag, and error |
| Search execution | Debounced flow plus explicit submit branch |
| Result display | `LazyColumn` renders `StationListItem` for each station |
| Play action | Calls `PlayerManager.playQueue` with the full result list and matching index |
| Metadata use | Uses stable identity keys derived from `Station.id` and related fields for favourites |

The search UI also records recent queries in local cache when a non-blank query is submitted.

### PopularStationsScreen

`PopularStationsScreen` loads ranking data through `PopularStationsViewModel.load()`, which launches repository work on the IO dispatcher. On success, the results replace the UI state; on failure, the error string replaces results rather than crashing the composition.

Important behaviors:

- The view model debounces search input locally.
- Remote results are cached under popular content so later screens can render something before a retry.
- If no remote results exist yet, the cached list is used as the initial display source.
- Tap handling invokes `PlayerManager.playQueue(ctx, filtered, index)` using whatever set is currently rendered.

Both lists derive favourite identity from `Station.favouriteKey()`, which prefers `stationuuid`, then name, resolved URL, and finally raw URL.

**Section sources**
- [SearchScreen.kt:45-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L45-L118)
- [SearchViewModel.kt:22-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L22-L72)
- [PopularStationsScreen.kt:38-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L38-L116)
- [Station.kt:13-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L13-L22)

## Internal Playback Chain

`PlayerManager` is a Kotlin `object`, meaning there is one shared player instance per process. Its main responsibilities are state exposure, lazy ExoPlayer creation, item construction, queue handling, and foreground service startup.

### Shared state

The manager publishes four flows:

| State flow | Type | Purpose |
|---|---|---|
| `currentStation` | `Station?` | Selected station shown in the player UI |
| `isPlaying` | `Boolean` | Whether ExoPlayer reports active playback |
| `nowPlaying` | `String?` | Live track title received from station metadata |
| `error` | `String?` | Current error description for the player surface |

Exposing these as immutable `StateFlow`s lets screens subscribe once and update only when values change.

### Lazy player creation

`ensurePlayer(context)` creates an `ExoPlayer` only once. During construction it configures audio attributes for music and attaches a listener that updates `isPlaying`, `nowPlaying`, and `error`. Because the builder stores the application context, the player survives activity recreation.

### Queue playback

`playQueue` filters entries without usable URLs, finds the requested start index, maps every remaining station into a `MediaItem`, sets the media list, prepares the player, seeks to the correct position, and enables auto-play. After starting playback, it updates `currentStation`, clears stale metadata and error states, starts the foreground service, and schedules adding the station to recents.

### Single-station playback

`play(context, station)` builds one `MediaItem` through `setStationItem`, then prepares and plays immediately. Like the queue path, it updates current station state, resets transient UI state, starts the foreground service, and schedules the recency update.

### Pause, idle recovery, and stop

`togglePlayPause()` handles three cases:

1. An actively playing player is paused.
2. An idle player reloads the current station if its queue was cleared.
3. Any other case attempts to start playback.

`stop(context)` halts the player, disables auto-play, resets notification-related state, stops the background service, and catches the underlying exception rather than failing the calling screen.

**Section sources**
- [PlayerManager.kt:18-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L18-L182)
- [Station.kt:13-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L13-L22)

## Foreground Service Lifecycle

`PlaybackService` exists so playback survives process lifecycle changes and remains visible even when the app is not on top.

| Service method | Responsibility |
|---|---|
| `onCreate` | Create notification channel, build media description adapter, attach `Player.Listener`, wire next/previous/stop actions, and start the foreground notification |
| `onStartCommand` | Recover from sticky restart and drop early if there is nothing to play |
| `onDestroy` | Remove the idle listener and detach notification binding |
| Idle listener | Stop the foreground task and call `stopSelf()` when `ExoPlayer.state == STATE_IDLE` |

The service captures the existing `ExoPlayer` returned by `PlayerManager.getOrCreatePlayer(this)`, so both the UI thread and the background service interact with the same player object. The media description adapter returns titles directly from `mediaMetadata.title`, falling back to the application name for content title and to the artist field where available.

Next, previous, and stop buttons come from `PlayerNotificationManager`; stopping the stream removes queued items, which is why `togglePlayPause()` must rebuild a missing current item before resuming.

```mermaid
flowchart TD
    Start["PlaybackService.onCreate"]
    Channel["Create notification channel netradio_playback"]
    Adapter["Build MediaDescriptionAdapter"]
    PlayerRef["Obtain shared ExoPlayer from PlayerManager"]
    Listener["Register idle listener"]
    Notification["Start foreground notification 1001"]

    Sticky{"Sticky onStartCommand?"}
    EmptyCheck{"No intent and zero media items?"}
    Terminate["Stop foreground and self"]
    Resume["Resume foreground notification"]

    Start --> Channel
    Channel --> Adapter
    Adapter --> PlayerRef
    PlayerRef --> Listener
    Listener --> Notification

    Sticky -->|Yes| EmptyCheck
    EmptyCheck -->|Yes| Terminate
    EmptyCheck -->|No| Resume
```

**Diagram sources **
- [PlaybackService.kt:22-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L97)

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:156-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L156-L182)

## Network Fetch Path

The network fetch path is independent of playback but shares the same `Station` model and image pipeline.

### RadioRepository responsibilities

| Method | Data operation | Mirror behavior |
|---|---|---|
| `searchByName` | Name search with default limit | Mirrors on I/O and 5xx errors |
| `topStations` | Vote-ranked stations | Mirrors; keeps server ranking instead of alphabetical sort |
| `tags` | Genre tag list | Mirrors |
| `stationsByTag` | Tag-based station list | Retries path variant on first-method failure |
| `stationsByCountry` | Exact country code lookup | Mirrors |
| `stationsByCountryName` | Alias lookup, country lookup, code match, then fuzzy fallback | Mirrors throughout |
| `stationsByUuids` | UUID batch lookup | Mirrors |

The private `withFallback` helper loops over all configured bases, skips `CancellationException`, and continues to the next mirror only for network exceptions or HTTP status codes 500 and above. Client-side failures such as malformed or unsupported responses do not trigger mirror switching because they would fail everywhere.

`sanitize` removes leading non-alphanumeric characters and bounds strings to their maximum lengths. `clean` applies name and tags sanitization, deduplicates by lowercase trimmed name while keeping the first occurrence, and optionally sorts alphabetically unless ranking order must be preserved.

### RadioBrowserClient responsibilities

The client holds:

- A fixed list of radio-browser.info base URLs.
- A single OkHttp client with identification header injection.
- Debug-only HTTP logging.
- A concurrency-safe memoized Retrofit instance map keyed by base URL.

`serviceFor(baseUrl)` creates or returns a `RadioBrowserService` implementation from the matching Retrofit instance. Each unique base URL gets exactly one Retrofit object; different repositories or callers requesting the same base share that object.

### Generated Retrofit endpoints

`RadioBrowserService` declares typed suspension functions for search, top votes, tags, tag-based stations, exact and path-based country methods, geographic lookup, UUID lookup, country listing, and fuzzy country endpoint. Query parameters and path placeholders come from Retrofit annotations, while response objects are deserialized through kotlinx.serialization.

**Section sources**
- [RadioRepository.kt:9-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L9-L136)
- [RadioBrowserClient.kt:13-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L13-L58)
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)

## Sequence Diagram of the Full Request Lifecycle

```mermaid
sequenceDiagram
    participant Screen as "SearchScreen"
    participant ViewModel as "SearchViewModel"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Service as "RadioBrowserService"
    participant Remote as "Remote mirror"
    participant Manager as "PlayerManager"
    participant Player as "ExoPlayer"
    participant ServiceProc as "PlaybackService"

    Screen->>ViewModel: Submit search query
    ViewModel->>Repo: searchByName(query)
    Repo->>Client: serviceFor(baseUrl)
    Client-->>Repo: RadioBrowserService implementation
    Repo->>Service: searchStations(name, limit)
    Service->>Remote: GET json/stations/search
    Remote-->>Service: Station list
    Service-->>Repo: List of Station
    Repo-->>ViewModel: Cleaned results
    ViewModel-->>Screen: Updated UI state

    Screen->>Manager: playQueue(context, results, index)
    Manager->>Manager: ensurePlayer(context)
    Manager->>Player: setMediaItems(items)
    Manager->>Player: prepare and seekTo(index, 0)
    Manager->>Player: set playWhenReady = true
    Manager->>Player: play()
    Manager->>ServiceProc: startForegroundService(intent)
    ServiceProc->>Player: add idle listener
    Player-->>Manager: isPlaying changed
    Player-->>Manager: nowPlaying updated
    Manager-->>Screen: currentStation recomposition
```

**Diagram sources **
- [SearchScreen.kt:45-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L45-L118)
- [SearchViewModel.kt:22-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L22-L72)
- [RadioRepository.kt:22-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L22-L136)
- [RadioBrowserClient.kt:33-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L33-L58)
- [RadioBrowserService.kt:9-20](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L9-L20)
- [PlayerManager.kt:35-137](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L35-L137)
- [PlaybackService.kt:39-81](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L39-L81)

## StateFlow-Driven Now Playing Recomposition

`NowPlayingScreen` observes `PlayerManager.currentStation`, `isPlaying`, `nowPlaying`, and `error`. The most important architectural point is that each `collectAsState` call subscribes to a distinct `StateFlow`. Composition therefore recomposes only when the observed value changes.

| Subscription | Reacts to |
|---|---|
| `currentStation` | Station replacement after `play` or `playQueue` |
| `isPlaying` | Player lifecycle events emitted by the listener added during player construction |
| `nowPlaying` | Track titles delivered through `MediaMetadata` |
| `error` | Stream-unavailable or explicit error writes |

The live track title is intentionally printed only when present and different from the station name. This avoids redundant redraws when `mediaMetadata.title` matches the already displayed station label.

A notable edge case exists in the queue path: after constructing items and seeking, the current state setter refreshes `currentStation`, but the manual `nowPlaying` reset temporarily blanks the live title until the network begins delivering fresh metadata. This does not break playback, because artwork and station name continue updating, and the service notification uses the underlying `mediaMetadata` directly.

**Section sources**
- [NowPlayingScreen.kt:48-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L48-L200)
- [PlayerManager.kt:18-137](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L18-L137)

## Performance Considerations

### Dedupe and sanitisation reduce rendering work

Network responses may contain multiple entries for the same stream because directory listings can include aliases. `RadioRepository.clean()` keeps the first matching row after lowercasing and trimming names. Since Compose list indices become part of the key expression passed to `itemsIndexed`, removing duplicates means fewer list items, smaller lambda invocations, and fewer image requests.

Sanitizing station names and tags limits text width calculations and prevents unusually large strings from being passed into Coil image models or text measurements.

### Retrofit and mirror failover

Retrofit instances are memoized per base URL through a concurrent hash map. This avoids rebuilding converters, JSON configuration, and OkHttp instances for repeated calls. Mirror failover stops after a small number of iterations, so a misbehaving response format fails quickly instead of consuming every configured base.

### Coil caching reduces repeated downloads

`StationListItem` and `NowPlayingScreen` pass favicon URIs to Coil's `AsyncImage`. Coil caches decoded bitmaps and original images behind the scene, so identical favicon URLs are not decompressed or redecoded repeatedly during scrolling or recreation. Both components also provide placeholder resources and fall back to an app icon on decode error, preventing blank layout space.

### Stable keys and distinct list slices

The search and popular lists compute an explicit stable identifier for favourites. That identifier depends on the presence of `id`, `urlResolved`, or `url`, which keeps favourite state consistent even when downstream servers omit optional metadata. The lists pass an index-based key to `itemsIndexed`, so the play index stays meaningful despite filtering.

### Coroutines and scope

UI screens use `rememberCoroutineScope()` for user-triggered persistence operations and view models use `viewModelScope`. `PlayerManager` schedules the recency write on `Dispatchers.IO` so it does not block the animation thread. Playback itself remains under ExoPlayer, which performs streaming, buffering, and decoding off the main thread.

### Guarded service transitions

Background service boundaries catch exceptions so a permission or service problem does not crash a compose tree. However, because the exception is ignored internally, a persistent failure will not surface automatically to the screen unless playback itself fails and emits an error event.

**Section sources**
- [RadioRepository.kt:32-48](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L32-L48)
- [RadioBrowserClient.kt:33-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L33-L58)
- [StationListItem.kt:44-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L44-L95)
- [SearchScreen.kt:45-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L45-L118)
- [PopularStationsScreen.kt:38-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L38-L116)
- [PlayerManager.kt:146-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L146-L182)

## Dependency Analysis

```mermaid
classDiagram
    class PlayerManager {
        -exoPlayer ExoPlayer
        -currentStation StateFlow
        -isPlaying StateFlow
        -nowPlaying StateFlow
        -error StateFlow
        +play(context, station)
        +playQueue(context, stations, startIndex)
        +togglePlayPause()
        +stop(context)
        -ensurePlayer(context)
        -setStationItem(player, station)
        -startService(context)
    }

    class PlaybackService {
        -notificationManager PlayerNotificationManager
        -player Player
        -idleListener Player.Listener
        +onCreate()
        +onStartCommand(intent, flags, startId)
        +onDestroy()
    }

    class RadioRepository {
        -servers List<String>
        -serviceFor Function
        +searchByName(query, limit)
        +topStations(limit)
        +stationsByTag(tag, limit, offset)
        +stationsByCountry(countryCode, limit)
        +stationsByCountryName(country, limit)
        -withFallback(block)
        -clean(stations)
        -sanitize(value, maxLength)
    }

    class RadioBrowserClient {
        +service baseUrl
        +serviceFor(baseUrl)
        +serverList()
    }

    class RadioBrowserService {
        +searchStations(name, limit)
        +topStations(limit)
        +getTags(order, reverse, limit)
        +stationsByTag(tag, limit, offset)
        +stationsByCountryCode(code, limit)
        +stationsByCountry(country, limit)
        +getCountries(searchterm, limit)
        +stationsByCountryFuzzy(country, limit)
    }

    class Station {
        +id String
        +name String
        +url String
        +urlResolved String
        +favicon String
        +tags String
    }

    PlayerManager --> PlaybackService : "starts"
    PlayerManager --> Station : "wraps as MediaItem"
    RadioRepository --> RadioBrowserClient : "delegates"
    RadioBrowserClient --> RadioBrowserService : "creates"
    RadioBrowserService --> Station : "serializes"
```

**Diagram sources **
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)

**Section sources**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)

## Troubleshooting Guide

| Symptom | Likely cause | Where to inspect |
|---|---|---|
| Tapping play does nothing | URL or resolved URL is empty, or no matching start index exists | `setStationItem` and `playQueue` early returns |
| Error banner appears | Stream cannot be loaded, or station URL is invalid | ExoPlayer listener error path and `playQueue` validation |
| Background notification appears but no sound | Process started `PlaybackService` without a queued item | `onStartCommand` empty-item guard |
| Notification disappears too early | Player entered idle state | `idleListener` in `PlaybackService` |
| Previous/next button has no effect | Queued items were cleared by stop | `togglePlayPause()` idle recovery path |
| Country name returns empty results | Aliases did not match country list and no code matched | `stationsByCountryName` alias and code branches |
| Same station listed twice | Server duplicate rows survived cleanup | `RadioRepository.clean()` |
| Image never updates | Coil model is null or URI parsing failed | `StationListItem` and `PlayerManager` metadata paths |

Because `RadioRepository.withFallback` propagates non-network and non-server errors immediately, a mirror returning a broken response shape should reach the calling screen rather than silently trying additional mirrors. Conversely, a mirror that is unreachable or returns a 5xx code causes the loop to try the next configured address.

**Section sources**
- [PlayerManager.kt:66-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L66-L182)
- [PlaybackService.kt:24-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L97)
- [RadioRepository.kt:14-48](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L48)

## Conclusion

NetRadio separates browsing from playback but shares a single `Station` model and image pipeline across both paths.

Screens collect observable state, then delegate actual playback to `PlayerManager`. That manager creates the singleton player once, converts each station into a `MediaItem` with title and artwork, enqueues items, seeks to the requested index, and promotes playback to a foreground service. `PlaybackService` shares the player instance and stops itself when playback becomes idle.

The parallel read path uses `RadioRepository` as a resilient wrapper around `RadioBrowserClient` and generated Retrofit endpoints. Network mirroring, parameter escaping, name/tag sanitization, duplicate removal, and Coil’s image cache together keep list rendering predictable and avoid repeating expensive work for identical station metadata.

For best operational results, verify that stations carry usable URLs, treat the error flow as a primary debugging signal, and remember that the queue path deliberately clears `nowPlaying` until the live metadata pipe re-establishes its title.

[No sources needed since this section summarizes without analyzing specific source files]