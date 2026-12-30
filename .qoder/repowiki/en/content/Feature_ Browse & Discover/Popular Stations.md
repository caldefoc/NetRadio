# Popular Stations

<cite>
**Referenced Files in This Document**
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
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
The Popular Stations sub-feature exposes the radio-browser.info `topStations` ranking directly to the user. The ranking is a community-vote ordering supplied by the remote server and must be preserved exactly: no alphabetical re-sorting, no client-side rearrangement. A user expects to see what the community currently votes for most, not a dictionary order.

The feature is implemented as a single Compose screen backed by a small `ViewModel`. It also demonstrates an important caching contract: on a successful network response the popular list is written to persistent storage, while errors gracefully fall back to the previously cached list instead of showing a blank page.

## Project Structure
The Popular Stations flow touches three primary modules plus supporting domain and UI components:

| Layer | Responsibility | Key File |
|---|---|---|
| Presentation | Ranking screen, search filter, row rendering, two side-effects | `PopularStationsScreen.kt` |
| State model | `PopularUiState` and `PopularStationsViewModel` with default repository parameter | `PopularStationsScreen.kt` |
| Data | Vote-order preservation via `clean(sort = false)` and mirror fallback | `RadioRepository.kt`, `RadioBrowserService.kt`, `RadioBrowserClient.kt` |
| Storage | Persistent cache for the populated list and favourite resolution | `CacheStore.kt`, `SettingsStore.kt` |
| Playback | Queue-based play limited to the filtered subset only | `PlayerManager.kt` |
| Navigation | `popular` title mapping and transition into Now Playing | `NetRadioApp.kt` |

```mermaid
graph TB
  NS["NetRadioApp<br/>'popular' top bar label"] --> PS["PopularStationsScreen"]
  PS --> VM["PopularStationsViewModel<br/>load()"]
  VM --> REPO["RadioRepository.topStations()"]
  REPO --> SVC["RadioBrowserService.topStations"]
  SVC --> API["radio-browser.info /json/stations/topvote"]
  PS --> CACHE["CacheStore.popular / setPopular"]
  PS --> FAVS["SettingsStore.favourites"]
  PS --> PLAYER["PlayerManager.playQueue(filtered, index)"]
  PLAYER --> PLSVC["PlaybackService"]
```

**Diagram sources**
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [SettingsStore.kt:1-80](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L80)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

**Section sources**
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Core Components

### `PopularUiState`
The presentation state has exactly three fields so that nothing else can accidentally mutate UI concerns:

| Field | Type | Meaning |
|---|---|---|
| `results` | `List<Station>` | Server-supplied vote ranking; empty initially |
| `loading` | `Boolean` | True between launch and completion |
| `error` | `String?` | Non-null when the request failed |

The default instance is completely empty (`results = emptyList()`, `loading = false`, `error = null`). That matters because the display resolver treats an empty `results` list as “not loaded yet”, which makes the cache readable before the first network round-trip.

**Section sources**
- [PopularStationsScreen.kt:38-45](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L38-L45)

### `PopularStationsViewModel`
The view model takes a `RadioRepository` parameter with a default of `RadioRepository()` so the normal production path works without injection, while tests can substitute a test double.

| Member | Notes |
|---|---|
| `repository` | Default constructor argument enables `viewModel()` lookup without dependency wiring |
| `_ui` / `ui` | `MutableStateFlow` exposed read-only via `asStateFlow()` |
| `load()` | Launches work on `Dispatchers.IO` |
| Loading guard | Sets `loading = true` and clears any previous error before calling the repository |
| Result handling | `onSuccess` writes `results`; `onFailure` writes `error` |
| Failure swallowing | No exception propagates to Compose — the failure is stored in `error` instead |

A critical observation: because `load()` always resets `error = null` before the network call, a subsequent successful load will clear any earlier error. However, there is no explicit `loading = false` write inside `onSuccess`/`onFailure`, so the progress indicator depends on the next recomposition cycle after state assignment.

**Section sources**
- [PopularStationsScreen.kt:47-66](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L47-L66)

## Architecture Overview

The Popular Stations flow uses two independent side-effects rather than a single lifecycle hook:

1. **First composition trigger**: `LaunchedEffect(Unit) { vm.load() }` runs once when the screen enters the composition tree and starts the background vote-ranking request.
2. **Result persistence trigger**: `LaunchedEffect(state.value.results) { ... }` runs every time the results list reference changes. When the new list is non-empty, it persists the complete ranked list through `CacheStore.setPopular(ctx, ...)`.

The selection rule `display = if (results.isNotEmpty()) results else cached.value` guarantees two things:

- A successful non-empty response **always overrides** the persisted cache for this UI session.
- A network failure leaves `results` empty, so the resolver falls back to the last successfully cached list instead of showing nothing.

This is the intended graceful-degradation behaviour. The flip side is that a cached stale list remains visible until a new successful request arrives.

```mermaid
flowchart TD
  C["Compose enter<br/>first LaunchedEffect(Unit)"] --> L["vm.load() on Dispatchers.IO"]
  L --> S1{"Repository returns?"}
  S1 -->|"success"| R["results populated"]
  S1 -->|"failure"| E["error populated"]
  R --> P{"isNotEmpty?"}
  P -->|"yes"| W["CacheStore.setPopular(ctx, results)"]
  P -->|"no"| SK["write skipped"]
  E --> F
  W --> D
  SK --> D
  F["display = results.isEmpty() ? cached : results"] --> H{"results not empty?"}
  H -->|"yes"| N["network ranking shown, cache ignored"]
  H -->|"no"| B["cached value shown"]
```

**Diagram sources**
- [PopularStationsScreen.kt:69-100](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L69-L100)
- [CacheStore.kt:14-30](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L30)

**Section sources**
- [PopularStationsScreen.kt:69-100](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L69-L100)

## Detailed Component Analysis

### Ranking Ordering Must Be Preserved

The endpoint used is `RadioBrowserService.topStations(limit)`, mapped to `/json/stations/topvote`, which orders stations by community vote score. `RadioRepository.topStations(limit)` therefore calls `.clean(sort = false)`.

Compare that with every other repository path:

| Repository method | Call to `clean()` | Sorting behaviour |
|---|---|---|
| `topStations()` | `.clean(sort = false)` | **No sort** — preserves vote rank |
| `searchByName()` | `.clean()` | Sorts alphabetically by name |
| `stationsByTag()` | `.clean()` | Sorts alphabetically by name |
| `stationsByCountry(code)` | `.clean()` | Sorts alphabetically by name |
| `stationsByCountryName()` | `.clean()` | Sorts alphabetically by name |
| `stationsByUuids()` | none | No cleaning or sorting at all |

The difference is deliberate. Alphabetical sorting hides the community vote ranking, so the top-stations path explicitly disables it. Any caller wanting the ranking must observe that the data class contains `tags`, `country`, and metadata alongside `name`, but the list position itself is the UX value.

`clean()` still performs sanitization and de-duplication:

- Each station’s `name` is sanitized to at most 75 characters by stripping leading non-alphanumeric symbols.
- Each station’s `tags` field is sanitized to at most 100 characters.
- Duplicate names are removed with `distinctBy { it.name?.trim()?.lowercase() }`, keeping the first occurrence.

Because `sort = false`, the first surviving entry of any duplicated name wins, and no additional reordering occurs.

```mermaid
flowchart LR
  RAW["Raw topStations result"] --> SAN["Sanitize name and tags"]
  SAN --> DEDUP["distinctBy lowercased name"]
  DEDUP --> ORDER{"sort flag?"}
  ORDER -->|"true"| ALPHA["sortedBy name"]
  ORDER -->|"false"| VOTE["preserve vote order"]
  ALPHA --> OUT["Cleaned list"]
  VOTE --> OUT
```

**Diagram sources**
- [RadioRepository.kt:50-59](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L50-L59)
- [RadioRepository.kt:71-77](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L71-L77)

**Section sources**
- [RadioRepository.kt:50-77](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L50-L77)
- [RadioBrowserService.kt:11-17](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L11-L17)

### The Two `LaunchedEffect` Contract

| Side-effect | Trigger | Effect |
|---|---|---|
| Load effect | `Unit` | Invokes `vm.load()` exactly once per composition entry |
| Persist effect | `state.value.results` changes | Persists the non-empty result list to persistent storage |

Persistence is guarded by `isNotEmpty`. Consequently, if `topStations` returns zero items or fails, **the cache is never overwritten**. This is why the resolver is safe: `cached.value` still holds whatever was successfully written on the previous successful visit, unless this is the very first app launch, in which case both lists are empty and nothing renders.

A subtle consequence worth understanding during debugging: if a user navigates away and back, `LaunchedEffect(results)` observes the same stable list object reference again and does not repeat the write unless the list identity changed. So repeated navigation around the screen is cheap and does not keep re-writing identical JSON.

**Section sources**
- [PopularStationsScreen.kt:69-82](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L69-L82)
- [CacheStore.kt:14-30](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L30)

### Display Selection Rule

```kotlin
val display = if (results.isNotEmpty()) results else cached.value
```

The semantics are:

1. **Successful request wins.** If `results` has any element, the in-memory ranked list is displayed regardless of what is in `CacheStore`.
2. **Failure falls back gracefully.** If the request left `results` empty, the component renders the last cached list.
3. **Both empty means empty.** Nothing renders beyond the search field.
4. **Error visibility is separate.** `PopularUiState.error` exists but is not printed anywhere in `PopularStationsScreen` — an error state silently delegates to the cached list when one exists, and shows nothing otherwise. This is intentional degradation rather than a user-facing error banner.

| Scenario | `results` | `cached` | `display` | Visible content |
|---|---|---|---|---|
| First launch, request running | `[]` | `[]` | `[]` | Search field only |
| First launch, request succeeded | Non-empty | `[]` or old | Network list | Ranked rows |
| First launch, request failed | `[]` | `[]` | `[]` | Search field only |
| Revisit after a prior success | Empty / non-empty | Prior list | Cache or network | Prior rows or new ranking |

**Section sources**
- [PopularStationsScreen.kt:83-84](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L83-L84)

### In-Process Filter Over the Loaded List

The filter is applied inline over `display`:

```kotlin
val filtered = if (searchQuery.isBlank()) display else display.filter {
    it.name?.contains(searchQuery, ignoreCase = true) == true
}
```

Important characteristics:

- It is **client-side filtering only**, not another network request.
- It operates on the already-loaded `display` list.
- It matches against `Station.name` using `ignoreCase = true`.
- Results with a `null` name do not pass the filter because `null?.contains(...)` produces `null`, and the equality comparison yields `false`.
- The list produced is recreated on every recomposition where either `display` or `searchQuery` changes, since `filter` returns a new `List`.

**Performance caveat:** Filtering a large popular list runs on the main thread whenever the text input changes. With a typical limit of 30–100 stations this is negligible, but if the limit were ever increased significantly the character-by-character `contains` check across a large list becomes a genuine main-thread workload. Keep the effective upper bound of the popular list small, and consider moving this work off the main thread if the ranking surface grows.

**Section sources**
- [PopularStationsScreen.kt:85](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L85)

### Row Rendering and Identity

Each row is rendered through `itemsIndexed(filtered, key = { idx, _ -> idx })`. Because the key is the numeric index, reordering the filtered list causes item identities to shift, which keeps recomposition cheap but means animations will reflect index shifts rather than stable station identity. For a simple static ranking list this is acceptable.

Favourite resolution follows the same priority chain used elsewhere in the app:

```text
station.id
  ?: station.name
  ?: station.urlResolved
  ?: station.url
```

If the resulting identifier is non-null and present in `SettingsStore.favourites(ctx)`, the star icon renders filled. Note that this local computation does not call `favouriteKey()` directly; it duplicates the priority chain rather than reusing the helper. The two should stay synchronized.

#### Sequence Diagram: Row Play Path

```mermaid
sequenceDiagram
  participant User as "User"
  participant Screen as "PopularStationsScreen"
  participant Player as "PlayerManager"
  participant Settings as "SettingsStore"
  participant Service as "PlaybackService"

  User->>Screen: tap fav row
  Screen->>Player: playQueue(filtered, index)
  Player->>Player: discard entries without url/urlResolved
  Player->>Player: find start entry inside filtered list
  Player->>Settings: addRecent(station) [IO]
  Player->>Service: startForegroundService
  Player-->>Screen: queue prepared
  Screen->>Screen: onPlay(station) navigation callback
```

**Diagram sources**
- [PopularStationsScreen.kt:90-111](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L90-L111)
- [PlayerManager.kt:73-127](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L73-L127)
- [SettingsStore.kt:120-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L120-L158)

The most important detail is that **the playback queue is built from `filtered`, not from `results`**. When the user has typed a query, only the matching subset is queued. The `index` passed down from `itemsIndexed` refers to the filtered list position, so the target item resolves correctly inside the filtered sequence. After queuing, the screen invokes `onPlay(station)` with the original matched `station` object — this is the notification/now-playing pointer used by the rest of the app.

**Section sources**
- [PopularStationsScreen.kt:90-111](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L90-L111)
- [PlayerManager.kt:73-127](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L73-L127)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [SearchScreen.kt:111-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L111-L118)

### Error Handling Summary

| Failure point | Behaviour |
|---|---|
| Network failure or server error | `load()` stores `error` in UI state; `results` stays empty |
| Response decodes successfully but contains zero items | `isNotEmpty` is `false`, so the cache is **never written** and nothing renders beyond the search field |
| Cached store deserialization fails | `CacheStore.popular` returns `emptyList()`, not `null`, so the display resolver still falls back safely |
| Row favourite toggle throws | `toggleFavourite` swallows internally; failure is invisible at the UI level |
| `PlayerManager.playQueue` cannot build a valid queue | Sets `_error = "Stream unavailable"` rather than throwing |
| Playback exception | `playQueue` catches, prints the stack trace, and sets `_error = "Playback error: …"` |

Note that `PopularStationsScreen` does **not** observe `PlayerManager.error`, so stream-unavailable conditions are reflected only in playback rather than on the popular list. Likewise, `PopularUiState.error` is not rendered anywhere in the screen. This is a design choice focused on silent degradation, and it is the single largest source of surprise during troubleshooting.

**Section sources**
- [PopularStationsScreen.kt:58-66](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L58-L66)
- [CacheStore.kt:15-22](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L15-L22)
- [PlayerManager.kt:73-127](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L73-L127)

### Relationship with `TopStations` Navigation and Now Playing

In the navigation layer, the `popular` route maps to the `"Popular"` top bar label. Navigation into the now-playing screen is driven by the `onPlay(station)` lambda wired by the routing layer, while row taps use `PlayerManager.playQueue(filtered, index)` to build the queue and then call `onOpenDetail(station)`.

The practical consequences are:

- Tapping a row queues the filtered subset beginning at that filtered index.
- Passing the original unfiltered `station` to `onPlay` ensures the correct entry surfaces in the now-playing screen even when many rows exist.
- Navigation into detailed station metadata uses `onOpenDetail`, which is forwarded into the detail screen from the host application.

This mirrors the search screen’s own row behaviour, which passes `results` directly and reuses the identical favourite-key priority chain. Keeping the two screens aligned is essential; diverging would make favourites appear inconsistently depending on where the user arrived from.

**Section sources**
- [NetRadioApp.kt:105-152](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L105-L152)
- [PopularStationsScreen.kt:68-115](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L68-L115)
- [SearchScreen.kt:111-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L111-L118)

## Dependency Analysis

```mermaid
classDiagram
  class PopularStationsViewModel {
    -repository RadioRepository
    -_ui MutableStateFlow~PopularUiState~
    +ui StateFlow~PopularUiState~
    +load() void
  }

  class PopularUiState {
    +results List~Station~
    +loading Boolean
    +error String?
  }

  class RadioRepository {
    +topStations(limit) List~Station~
    +clean(sort) List~Station~
  }

  class RadioBrowserService {
    +topStations(limit) List~Station~
  }

  class RadioBrowserClient {
    +serverList() List~String~
    +serviceFor(baseUrl) RadioBrowserService
  }

  class CacheStore {
    +popular(context) Flow~List~Station~~
    +setPopular(context, stations) void
  }

  class SettingsStore {
    +favourites(context) Flow~Set~String~~
    +toggleFavourite(context, station) void
  }

  class PlayerManager {
    +playQueue(context, stations, startIndex) void
  }

  class Station {
    +id String?
    +name String?
    +url String?
    +urlResolved String?
    +favicon String?
    +tags String?
    +country String?
  }

  PopularStationsViewModel --> RadioRepository : "calls topStations()"
  PopularStationsViewModel --> PopularUiState : "produces"
  RadioRepository --> RadioBrowserService : "delegates"
  RadioBrowserService --> RadioBrowserClient : "constructed by"
  PopularStationsScreen --> CacheStore : "read and write"
  PopularStationsScreen --> SettingsStore : "favourite lookups"
  PopularStationsScreen --> PlayerManager : "queues filtered list"
  PopularStationsScreen --> Station : "renders"
```

**Diagram sources**
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [SettingsStore.kt:1-80](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L80)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

The notable coupling points are:

- `PopularStationsViewModel` defaults its `RadioRepository`, which defaults `RadioBrowserClient.serverList()` — a four-level chain that is hard to override without passing factories explicitly.
- `PopularStationsScreen` owns the cache write, not the view model. That keeps persistence logic out of the ViewModel but couples the screen to `Context` and DataStore.
- Both favourite resolution paths in `PopularStationsScreen` and `SearchScreen` replicate the `Station.favouriteKey()` priority chain, creating a maintenance surface rather than enforcing a shared identity helper.

## Performance Considerations

| Concern | Current behaviour | Risk | Mitigation |
|---|---|---|---|
| Main-thread search filter | `display.filter { ... }` recomputes on every keystroke | O(n) CPU on the main thread per keystroke | Keep the popular list small; move to `remember` + coroutines if the limit grows |
| List allocation | Every filter call allocates a new `List` | Extra GC pressure under rapid typing | Acceptable at low n; deduplicate if necessary |
| Image decoding | Favicons decoded per `AsyncImage` in `StationListItem` | May stall scrolling | Coil’s default memory policy applies; avoid extremely large favicons |
| Favourite lookups | `favId in favs` over a `Set<String>` | Constant-time membership check | Correctly sized as a `Set`; no change required |
| Queue building | `PlayerManager.playQueue` filters and maps each requested playlist | Allocates `MediaItem` objects | Avoid repeatedly re-queueing the same list |
| Mirror retries | `withFallback` tries successive servers for network/server errors | Extra latency when several mirrors are down | Tune retry scope; clients should prefer nearby mirrors |

The dominant interaction cost is the per-keystroke main-thread substring scan. At a typical ranking size of roughly thirty entries, the cost is below observable thresholds. As soon as the limit is raised above about a thousand entries, each character event begins doing meaningful work on the UI thread.

## Troubleshooting Guide

| Symptom | Likely cause | Where to look |
|---|---|---|
| Popular list appears alphabetically ordered | An accidental extra `sortedBy` was added, or another code path was used | `RadioRepository.topStations` must call `clean(sort = false)` |
| Cache keeps showing old rankings after a reload | The new response had zero items or failed, so `isNotEmpty` skipped the write | Inspect `topStations` return size and `PopularUiState.error` |
| Nothing renders on first launch after clearing cache | Cache miss plus pending request | `CacheStore.popular` returns `emptyList()`; `results` is still empty |
| Row plays the wrong station after searching | `index` mismatch between `filtered` and the queue | Verify `playQueue(filtered, index)` and `onPlay(station)` arguments |
| Favourite toggle appears inconsistent between screens | Local favourite-id priority chain differs from the search path | Compare both screens’ `station.id ?: name ?: urlResolved ?: url` expressions |
| Stream unavailable immediately after tapping a row | Neither `url` nor `urlResolved` is available; queue rejected | `PlayerManager.playQueue` discards such entries and reports an error |
| Error text never appears on screen | `PopularUiState.error` is never observed or rendered | Add an observer or render the field for debug builds |
| Navigation title does not say “Popular” | `RootDestination` routes missing `popular` branch | Check `NetRadioApp.kt` top bar route map |

To reproduce systematically, clear the cache, navigate to Popular Stations, confirm the search field alone is visible, wait for the network call, confirm the cached JSON is written only on a non-empty result, type a partial station name, and verify that only matching rows remain and that tapping one plays within the matching subset.

**Section sources**
- [PopularStationsScreen.kt:58-115](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L58-L115)
- [RadioRepository.kt:71-77](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L71-L77)
- [CacheStore.kt:14-30](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L30)
- [PlayerManager.kt:73-127](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L73-L127)
- [NetRadioApp.kt:105-152](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L105-L152)

## Conclusion
Popular Stations is deliberately minimal and intentionally strict. The server’s vote ordering is the core value, so it is protected by disabling alphabetical cleanup while still benefiting from sanitization and duplicate suppression. Two `LaunchedEffect` blocks provide the complete lifecycle: one initiates loading, the other persistently stores only genuinely successful lists. The display resolver then chooses the live ranking when present and silently falls back to the cached ranking otherwise. Filtering is intentionally lightweight and in-process, trading off main-thread work for simplicity. Users who need to extend the feature should pay particular attention to three fragile synchronizations: keeping `clean(sort = false)` exclusive to the ranking path, keeping the favourite-id priority chain consistent with the search screen, and ensuring the playback queue index always refers to the filtered list being played.