# Genres / Tag Browsing

<cite>
**Referenced Files in This Document**
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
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
This document describes the **Genres / Tag browsing** sub-feature of NetRadio, which consists of two cooperating Compose screens:

- **GenresScreen** — a browsable list of tags (genres). Each tag is rendered as a Material 3 `Card` and tapping it navigates to the tag's station list.
- **TagStationsScreen** — an infinite-scrolling list of stations belonging to the selected tag, with search, pagination, and error banners.

The feature integrates four layers: UI composables, ViewModels, a `RadioRepository`, and a Retrofit `RadioBrowserService`. It also reuses the Popular screen's caching pattern (`CacheStore.tags`) and the shared `Station.favouriteKey()` id-priority chain for favourites. A key architectural detail is the dual-endpoint fallback inside `stationsByTag`, which tries the JSON-query form first and falls back to the path-form variant when it fails.

## Project Structure
The feature spans data models, the repository/service layer, the cache store, the UI screens, and the navigation host. The table below maps each component to its file and responsibility.

| Component | File | Responsibility |
|-----------|------|----------------|
| `Tag` model | `data/Tag.kt` | Serializable tag with `name` and `stationCount` |
| `Station` model + `favouriteKey()` | `data/Station.kt` | Serializable station; id-priority chain for favourites/recents |
| `RadioBrowserService` | `data/RadioBrowserService.kt` | Retrofit endpoints including both `/bytag` query form and `/bytag/{tag}` path form |
| `RadioRepository` | `data/RadioRepository.kt` | Mirror fallback loop + dual-endpoint `stationsByTag(tag)` fallback |
| `CacheStore` | `store/CacheStore.kt` | Persisted `tags_json` for tag list caching |
| `SettingsStore` | `store/SettingsStore.kt` | Favourites flow and toggle helpers used by screens |
| `GenresViewModel` + `GenresUiState` | `ui/screens/GenresScreens.kt` | Loads and caches tags; provides local text filtering |
| `TagStationsViewModel` + `TagStationsUiState` | `ui/screens/GenresScreens.kt` | Paginated tag station loading, URL decoding, offset bookkeeping |
| `GenresScreen` composable | `ui/screens/GenresScreens.kt` | Renders tag cards, search field, delegates `onSelect` to navigation |
| `TagStationsScreen` composable | `ui/screens/GenresScreens.kt` | Renders station list, "Load More" button, empty/error indicators |
| Navigation host | `ui/NetRadioApp.kt` | Routes `genres` → `tag/{encoded}` and decodes route params into titles |

```mermaid
graph TB
    subgraph "UI Layer"
        GS["GenresScreen"]
        TS["TagStationsScreen"]
        SLC["StationListItem"]
    end

    subgraph "Presentation State"
        GVM["GenresViewModel / GenresUiState"]
        TVM["TagStationsViewModel / TagStationsUiState"]
    end

    subgraph "Data Layer"
        RR["RadioRepository"]
        RBS["RadioBrowserService"]
        CS["CacheStore"]
        SS["SettingsStore"]
    end

    subgraph "Models"
        TAG["Tag"]
        STN["Station"]
    end

    NS["NetRadioApp (navigation)"] --> GS
    GS --> GVM
    TS --> TVM
    GVM --> RR
    TVM --> RR
    RR --> RBS
    GVM --> CS
    TS --> CS
    TS --> SS
    RBS --> TAG
    RBS --> STN
    SLC --> STN
    TS --> SLC
```

**Diagram sources**
- [GenresScreens.kt:1-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L252)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [NetRadioApp.kt:380-410](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L380-L410)

**Section sources**
- [GenresScreens.kt:1-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L252)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [NetRadioApp.kt:380-410](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L380-L410)

## Core Components

### GenresUiState and GenresViewModel
`GenresUiState` holds three fields — `tags: List<Tag>` (default empty), `loading: Boolean` (default false), and `error: String?` (default null). `GenresViewModel` exposes a single public API, `load()`, which launches on `Dispatchers.IO`, sets `loading = true` and clears any previous error, then calls `repository.tags(limit = 100)` via `runCatching`. On success the UI state is replaced with the returned tag list; on failure the state carries `error = it.message`. Note that `tags(limit = 100)` in the repository already wraps the call in the mirror-fallback loop.

**Section sources**
- [GenresScreens.kt:46-71](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L46-L71)
- [RadioRepository.kt:66-68](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L66-L68)

### TagStationsUiState and TagStationsViewModel
`TagStationsUiState` adds pagination bookkeeping: `results: List<Station>`, `loading: Boolean`, `error: String?`, `offset: Int` (default 0), and `hasMore: Boolean` (default true). The view model also keeps a private `currentTag: String?` so that repeated identical calls can be short-circuited.

`load(tag)` performs these steps:

1. Guard early return if `currentTag == tag` and `results.isNotEmpty()` — avoids re-fetching when the same tag is requested while already populated.
2. Update `currentTag`, reset `loading = true`, clear `error`, and reset `results`, `offset`, `hasMore`.
3. Decode the tag with `java.net.URLDecoder.decode(tag, "UTF-8")` wrapped in try/catch returning the raw tag on failure — this handles tags carrying `%XX` percent-encoding.
4. Call `repository.stationsByTag(decoded, limit = 100, offset = 0)` and set `offset = it.size` and `hasMore = it.size >= 100`.

`loadMore()` performs these steps:

1. Resolve `tag = currentTag ?: return` (guard).
2. Guard `if (_ui.value.loading || !_ui.value.hasMore) return`.
3. Reset `loading = true` and clear `error`, decode the tag again, capture `currentOffset = ui.offset`.
4. Call `repository.stationsByTag(decoded, limit = 100, offset = currentOffset)`.
5. On success, append `newStations` via `results + newStations`, advance `offset = currentOffset + newStations.size`, recompute `hasMore = newStations.size >= 100`, and set `loading = false`.
6. On failure, only reset `loading = false` and persist the error message.

Because `offset` accumulates based on page sizes, duplicate stations are possible when the server returns overlapping pages. The list rendering does not deduplicate, so duplicates may appear across initial + incremental fetches.

**Section sources**
- [GenresScreens.kt:166-226](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L166-L226)

### Data Models
`Tag` is a simple serializable pair `@SerialName("name") val name: String?` and `@SerialName("stationcount") val stationCount: Int?`. `Station` mirrors the radio-browser JSON response fields, including `id`, `name`, `url`, `urlResolved`, `favicon`, `tags`, `country`, `bitrate`, `codec`, and geo coordinates. A top-level extension function `Station.favouriteKey()` returns `id ?: name ?: urlResolved ?: url`, which is the canonical id-priority chain reused by favourite detection across the app.

**Section sources**
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview
The flow from user tap to displayed stations involves the UI, view model, repository, service, and the mirror/fallback loop. The diagram below maps actual files and functions.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Nav as "NetRadioApp"
    participant GSC as "GenresScreen"
    participant GVM as "GenresViewModel"
    participant Repo as "RadioRepository"
    participant Svc as "RadioBrowserService"
    participant Cache as "CacheStore"

    User->>GSC: Open Genres tab
    GSC->>GVM: load()
    GVM->>Repo: tags(limit = 100)
    Repo->>Svc: getTags(order=stationcount, reverse=true, limit=100)
    Svc-->>Repo: List<Tag>
    Repo-->>GVM: List<Tag>
    GVM-->>GSC: UiState(tags, loading=false)
    GSC->>Cache: setTags(ctx, tags)
    User->>GSC: Tap tag card
    GSC->>Nav: onSelect(name)
    Nav->>Nav: URLEncoder.encode(name, UTF-8)
    Nav->>Nav: navigate("tag/$encoded")
    Nav->>GSC: TagStationsScreen(tag)
```

**Diagram sources**
- [NetRadioApp.kt:380-410](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L380-L410)
- [GenresScreens.kt:18-165](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L18-L165)
- [RadioRepository.kt:1-70](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L70)

## Detailed Component Analysis

### GenresScreen rendering
`GenresScreen(onSelect: (String) -> Unit)` follows a pattern mirrored from `PopularStationsScreen`:

- `LaunchedEffect(Unit) { vm.load() }` triggers the initial fetch.
- `LaunchedEffect(state.value.tags) { if (state.value.tags.isNotEmpty()) CacheStore.setTags(ctx, tags) }` writes the result back to persistent storage using the same `cache_store.preferencesDataStore("cache")` key under `tags_json`.
- `val display = if (state.value.tags.isNotEmpty()) state.value.tags else cached.value` implements the fallback display strategy: live data wins over cache.
- `var searchQuery by remember { mutableStateOf("") }` holds local filter state, and `display.filter { it.name?.contains(searchQuery, ignoreCase = true) == true }` applies case-insensitive substring matching locally. Filtering is fully client-side and does not trigger network calls.

Each tag is rendered inside a Material 3 `Card` with elevation `2.dp`, rounded corners of `8.dp`, and a surface container color. Inside the card a `ListItem` shows:
- headline: the tag name, styled `titleMedium`,
- supporting content: `${tag.stationCount ?: 0} stations`,
- leading icon: `Icons.Filled.Category` tinted with `colorScheme.primary`.

Tapping the card invokes `onSelect(name)`, which the host navigation layer encodes as a URL parameter and navigates to `composable("tag/{tag}")`. When no tags exist, `LazyColumn` renders nothing because `filtered` is empty.

**Section sources**
- [GenresScreens.kt:73-165](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L73-L165)
- [PopularStationsScreen.kt:60-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L60-L116)
- [CacheStore.kt:33-42](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L33-L42)

### TagStationsScreen rendering and UX
`TagStationsScreen(tag, onPlay, onOpenDetail)` drives its VM with `LaunchedEffect(tag) { vm.load(tag) }`, so navigating to a different tag recomputes the list.

Rendering includes several UX features:

- **Search**: a `TextField` bound to local `searchQuery`; filtering is done on `state.value.results` with the same `it.name?.contains(searchQuery, ignoreCase = true) == true` predicate, and the placeholder reflects the decoded tag name.
- **Loading indicator**: shown only when `state.value.loading && state.value.results.isEmpty()`.
- **Error banner**: rendered only when `state.value.error != null`, printing the stored error string or a default `"Error"` sentinel.
- **Favourite detection**: for each station, `val favId = station.id ?: station.name ?: station.urlResolved ?: station.url` (the id-priority chain) is resolved and compared against `favs` from `SettingsStore.favourites(ctx)`. The resulting `isFavourite` is passed to `StationListItem`.
- **Infinite scroll / pagination**: a `Button` is appended only when `state.value.hasMore && searchQuery.isBlank()`. Its label is "Load More" unless `loading`, in which case a small `CircularProgressIndicator` is shown; the button is disabled while loading. Clicking it calls `vm.loadMore()`.

The decoded tag name is computed once per composable via `remember(tag) { java.net.URLDecoder.decode(tag, "UTF-8") } catch { tag }`, ensuring the title never throws even for malformed URLs.

**Section sources**
- [GenresScreens.kt:228-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L228-L252)

### Dual-endpoint fallback inside RadioRepository.stationsByTag
`stationsByTag(tag, limit = 100, offset = 0)` returns `withFallback { svc -> ... }.clean()`. Inside the closure it attempts `svc.stationsByTag(tag, limit, offset)` (the JSON-query form). Any exception other than `CancellationException` is caught and immediately retries the same parameters against `svc.stationsByTagPath(tag, limit, offset)` (the path-form variant). After the outer `withFallback` succeeds, `.clean()` deduplicates by normalized name and sorts alphabetically — except that sorting is skipped when called from `topStations`, whereas here it always runs.

The inner exception handling is deliberately narrow: `CancellationException` propagates upward (so coroutine cancellation cancels promptly), while all other exceptions trigger the path-form retry. Note that the path-form call is inside the inner try/catch, so a second failure there would escape outward and cause `withFallback` to move to the next mirror.

Why two forms exist: some mirrors implement the path-style `/api/json/station/search?tag=` style endpoint more reliably than the JSON-body form. Providing both endpoints ensures broader mirror compatibility without surfacing errors to the user. The dedicated test asserts exactly this behaviour: a service that throws `IOException` on `stationsByTag` causes `repo.stationsByTag("jazz")` to return the path-form result instead.

```mermaid
flowchart TD
    Start(["stationsByTag(tag, limit, offset)"]) --> WithFallback["withFallback block"]
    WithFallback --> TryQuery["Try svc.stationsByTag(query form)"]
    TryQuery --> QueryOk{"Success?"}
    QueryOk -->|Yes| Clean["List<Station>.clean(sort=true)"]
    QueryOk -->|No - CancellationException| Propagate["Throw CancellationException"]
    QueryOk -->|No - other Exception| TryPath["Retry svc.stationsByTagPath(path form)"]
    TryPath --> PathOk{"Success?"}
    PathOk -->|Yes| Clean
    PathOk -->|No| NextMirror["Fail outward -> withFallback advances mirror"]
    Clean --> End(["List<Station>"])
```

**Diagram sources**
- [RadioRepository.kt:70-80](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L70-L80)
- [RadioBrowserService.kt:42-52](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L42-L52)

**Section sources**
- [RadioRepository.kt:70-80](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L70-L80)
- [RadioBrowserService.kt:42-52](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L42-L52)
- [RadioRepositoryTest.kt:109-121](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L109-L121)

### Navigation and URL encoding
The navigation layer registers two routes:

- `composable("genres")` hosts `GenresScreen`. Its `onSelect` encodes the tag name with `java.net.URLEncoder.encode(tag, StandardCharsets.UTF_8.toString())` and navigates to `"tag/$encoded"`.
- `composable("tag/{tag}")` extracts the URL-decoded argument and constructs `TagStationsScreen(tag, ...)`. The TopAppBar's title branch for `"tag/{tag}"` also URL-decodes the argument for display, falling back to the raw value on parse failure.

This means the `tag` argument reaching `TagStationsViewModel` is percent-encoded, which is precisely why `load` and `loadMore` must decode it before passing to the repository.

**Section sources**
- [NetRadioApp.kt:152-171](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L152-L171)
- [NetRadioApp.kt:380-410](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L380-L410)

### Shared patterns reused from the Popular screen
The Genres screen deliberately mirrors the Popular screen's structure:

- Identical `LaunchedEffect(Unit) { vm.load() }` / `LaunchedEffect(state.value.*) { if (result.isNotEmpty()) CacheStore.setX(ctx, result) }` pairing.
- Identical `val display = if (live.isNotEmpty()) live else cached.value` and identical `filter { it.name?.contains(searchQuery, ignoreCase = true) == true }` predicate.
- Same id-priority chain for favourites (`station.id ?: station.name ?: station.urlResolved ?: station.url`).
- The same `StationListItem` component with favourite toggling and open-detail callbacks.

This consistency reduces maintenance surface and makes the two screens predictable twins differing primarily in data source.

**Section sources**
- [PopularStationsScreen.kt:60-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L60-L116)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [SettingsStore.kt:48-60](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L48-L60)

### Class Relationships

```mermaid
classDiagram
    class Tag {
        +String? name
        +Int? stationCount
    }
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
        +favouriteKey() String?
    }
    class GenresUiState {
        +List~Tag~ tags
        +Boolean loading
        +String? error
    }
    class GenresViewModel {
        -MutableStateFlow~GenresUiState~ _ui
        +load() void
    }
    class TagStationsUiState {
        +List~Station~ results
        +Boolean loading
        +String? error
        +Int offset
        +Boolean hasMore
    }
    class TagStationsViewModel {
        -MutableStateFlow~TagStationsUiState~ _ui
        -String? currentTag
        +load(tag) void
        +loadMore() void
    }
    class RadioRepository {
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
    }
    class RadioBrowserService {
        +getTags(order, reverse, limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByTagPath(tag, limit, offset) List~Station~
    }
    class GenresScreen
    class TagStationsScreen

    GenresViewModel --> GenresUiState : "holds"
    TagStationsViewModel --> TagStationsUiState : "holds"
    GenresViewModel --> RadioRepository : "calls"
    TagStationsViewModel --> RadioRepository : "calls"
    RadioRepository --> RadioBrowserService : "wraps"
    GenresScreen --> GenresViewModel : "consumes"
    TagStationsScreen --> TagStationsViewModel : "consumes"
    Tag ..> Station : "referenced by Tag.stationCount"
```

**Diagram sources**
- [GenresScreens.kt:46-226](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L46-L226)
- [RadioRepository.kt:1-80](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L80)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Dependency Analysis
The feature depends on stable contracts rather than concrete implementations, which makes it easy to unit-test the repository independently.

```mermaid
graph LR
    GenresScreen --> GenresViewModel
    TagStationsScreen --> TagStationsViewModel
    GenresViewModel --> RadioRepository
    TagStationsViewModel --> RadioRepository
    RadioRepository --> RadioBrowserService
    RadioRepository --> RadioBrowserClient
    GenresScreen --> CacheStore
    TagStationsScreen --> CacheStore
    TagStationsScreen --> SettingsStore
    TagStationsScreen --> StationListItem
    RadioRepository --> Tag
    RadioRepository --> Station
    RadioBrowserService --> Tag
    RadioBrowserService --> Station
```

**Diagram sources**
- [GenresScreens.kt:1-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L252)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

Coupling details:

- `GenresViewModel` and `TagStationsViewModel` accept a `RadioRepository` instance; tests override it via constructor injection.
- `RadioRepository` receives both a `servers` list and a `serviceFor` factory, allowing tests to inject a fake service without network access.
- The `withFallback` helper iterates servers and only moves to the next mirror on `IOException` or server errors (`HttpException.code() >= 500`); client/decoding errors break out immediately because they will fail identically on every mirror.
- `CacheStore` uses AndroidX Data Store preferences under a fixed file name, exposing `Flow<List<Tag>>` for reactive reads and `suspend fun setTags` for writes.

**Section sources**
- [RadioRepository.kt:1-40](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L40)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

## Performance Considerations
- **Pagination size**: both `load` and `loadMore` use `limit = 100`, so each page transfers up to one hundred station objects. Pages above 100 set `hasMore = false`, capping total pages at around ten for a typical tag.
- **Deduplication cost**: `clean()` sanitizes names up to 75 characters and tags up to 100 characters, then calls `distinctBy` and `sortedBy`, giving O(n log n) behavior per page. For large tag result sets this dominates memory churn on refresh.
- **Compose recomposition**: `searchQuery` is a local `mutableStateOf`, so typing filters only recomposes the list entries whose content differs. The entire `LazyColumn` still recomposes on every keystroke but `itemsIndexed` keys keep stable identity for items whose index changes.
- **Cached tag list**: `CacheStore.tags` returns a `Flow`, so re-entering the Genres screen after a cold start renders instantly from disk and refetches in parallel.
- **Decoding**: `URLDecoder.decode` is called twice per tag load — once in `load` and once again in `loadMore` — and once in the composable's `remember(tag)` block. All are cheap, but callers should avoid excessive navigation bursts between identical tags, which the `currentTag` guard handles.
- **Mirror cycling**: `withFallback` may attempt several mirrors on network/server errors; long chains of slow mirrors add latency, but cancellation exceptions propagate immediately to avoid holding resources.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely origins in the implementation:

- **Empty tag list after launch**: `genres` loads via `LaunchedEffect(Unit)` only once. If the first request fails, `error` is set and no tags are displayed. Re-entering the screen restarts `load()` and rewrites the cache only on success. Clear the Data Store prefs key `tags_json` (via `CacheStore.setTags`) to force a fresh fetch.
- **Tags not found when tapped**: ensure the tag name contains printable characters. Tags starting with `#` or `-` go through `sanitize` upstream; if they become blank after stripping, `names` becomes empty and the list stays empty.
- **Special-character tags crash**: tags containing `%XX` percent-encoded sequences are URL-encoded by the navigation layer and must be decoded before being sent to the repository. The try/catch blocks in `load`, `loadMore`, and the composable's `remember(tag)` block ensure a malformed tag degrades to the raw string rather than throwing.
- **Duplicate stations after "Load More"**: `offset` is accumulated as `currentOffset + newStations.size`, assuming no gaps between pages. Overlapping pages from the service therefore produce duplicates because `TagStationsScreen` does not deduplicate the combined list. Deduplication would need to be added on the compose side.
- **Has-more button stays visible on error**: `loadMore` resets `loading = false` but preserves `hasMore`, so a failed incremental fetch leaves the button available. Tapping it retrys and re-triggers the error banner. This is intentional; users can retry indefinitely.
- **Error banner persists across navigations**: `error` is part of `TagStationsUiState` and is only cleared when a new `load(tag)` is launched (e.g., when `tag` changes) or when a successful call resets the state. Manually clearing `state.value.error` is required to dismiss it.

**Section sources**
- [GenresScreens.kt:166-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L166-L252)
- [RadioRepository.kt:1-80](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L80)

## Conclusion
The Genres / Tag browsing feature cleanly separates concerns across four layers. `GenresScreen` focuses on tag discovery with a familiar caching/filtering pattern borrowed from the Popular screen, while `TagStationsViewModel` manages paginated station retrieval, careful URL decoding, and optimistic `hasMore` signalling. The repository encapsulates the most subtle logic: a dual-endpoint fallback that prefers the JSON-query form but transparently retries the path-form variant, plus a mirror-fallback loop for availability. Together these pieces yield a robust tag-based browsing experience that works across heterogeneous mirrors, persists data efficiently, and degrades gracefully under malformed inputs.