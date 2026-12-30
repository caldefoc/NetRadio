# UI Threading and Cache Efficiency

<cite>
**Referenced Files in This Document **
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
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

NetRadio keeps its Compose user interface smooth by treating persistent settings, caching, and network data as separate responsibilities:

- `SettingsStore` owns long-lived user preferences, including favourites, recent stations, custom lists, dark mode, and per-store default keys.
- `CacheStore` owns transient, restartable caches for popular stations, tag listings, and recent search history.
- Both stores read values through DataStore `Flow.map`, so JSON decoding happens off the Compose composition thread and never throws into the compositor.
- Network work is centralised in `RadioRepository` with mirror fallback, sanitisation, deduplication, and optional sorting.
- Compose screens collect those flows and only pass lightweight rendering parameters down to `StationListItem`.

This document focuses on why decoding failures do not crash the screen, which caches exist and how large they can grow, how data survives process lifetime changes, and where recomposition traps hide inside this repository.

## Project Structure

```mermaid
graph TB
    Subgraph["Compose screens"]
        Popular["PopularStationsScreen"]
        Favs["FavouritesScreen"]
        Recents["RecentsScreen"]
        Genres["GenresScreen"]
    end

    Subgraph["Store layer"]
        Settings["SettingsStore"]
        Cache["CacheStore"]
        StationState["StationStore"]
    end

    Subgraph["Data layer"]
        Repo["RadioRepository"]
        Client["RadioBrowserClient"]
    end

    Subgraph["Persistence"]
        PrefA["Preferences settings"]
        PrefB["Preferences cache"]
    end

    ListItem["StationListItem"]

    Popular --> Settings
    Popular --> Cache
    Favs --> Settings
    Recents --> Settings
    Genres --> Cache
    Genres --> Repo
    Recents --> ListItem
    Popular --> ListItem
    Favs --> ListItem

    Settings --> PrefA
    Cache --> PrefB
    Repo --> Client
    Client --> Repo
```

**Diagram sources **
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [GenresScreens.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L200)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

The important structural property for performance is that no screen reads preferences directly inside a per-row composable. Screen lambdas call `SettingsStore.toggleFavourite` from a coroutine scope, while `StationListItem` only renders an already-computed boolean flag.

## Core Components

| Component | Responsibility | Default key | Storage mechanism | Deserialisation behaviour |
|---|---|---|---|---|
| `SettingsStore` | Dark mode, favourites, recents, custom lists | `dark`, `fav_json`, `recent_json`, `custom_lists_json`, plus legacy `fav_set` | AndroidX DataStore preferences named `settings` | Reads each flow through `Flow.map`; decodes JSON inside `runCatching` and returns an empty list or default value |
| `CacheStore` | Popular stations, tags, recent searches | `popular_json`, `tags_json`, `search_history_json` | AndroidX DataStore preferences named `cache` | Each read uses `Flow.map` with `runCatching decodeFromString` over `[T]` |
| `StationStore` | In-memory selected station reference | None | Process-scoped `MutableStateFlow` | Not serialised; destroyed when the app process ends |
| `RadioRepository` | Mirror fallback, sanitisation, deduplication | No persistence keys | Memory-only request orchestration | Decoding is handled by Retrofit’s kotlinx.serialization converter |
| `StationListItem` | Single row render function | None | Stateless composable | Receives pre-decoded fields from callers |

Both store APIs expose `Flow` readers and suspend writers. A reader always parses lazily at flow subscription time, while a writer writes an entire list through `Json.encodeToString`.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

## Architecture Overview

```mermaid
sequenceDiagram
    participant Screen as "Compose Screen"
    participant Store as "SettingsStore or CacheStore"
    participant DataStore as "DataStore Preferences"
    participant Codec as "kotlinx.serialization Json"
    participant Repo as "RadioRepository"
    participant HTTP as "OkHttpClient"
    participant API as "RadioBrowser mirror"

    Screen->>Store: favouriteStations(context).collectAsState()
    Store->>DataStore: collect Flow.data
    DataStore-->>Store: Preferences snapshot
    Store->>Codec: decode fav_json
    alt Corrupt JSON blob
        Codec-->>Store: Exception
        Store-->>Screen: empty List
    else Valid JSON blob
        Codec-->>Store: List of items
        Store-->>Screen: updated item list
    end

    Screen->>Repo: topStations()
    Repo->>HTTP: GET top stations
    HTTP->>API: HTTP request
    API-->>HTTP: JSON response
    Repo->>Repo: sanitize names and tags<br/>deduplicate by name
    Repo-->>Screen: stable Station list
```

**Diagram sources **
- [SettingsStore.kt:24-52](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L24-L52)
- [CacheStore.kt:18-36](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L18-L36)
- [RadioRepository.kt:16-70](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L70)
- [RadioBrowserClient.kt:12-51](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L51)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

Two design choices keep the UI responsive:

1. All stored collections are deserialised inside `Flow.map`, so Compose does not execute the decoder during composition.
2. Every decoder call is wrapped with `runCatching`, so a corrupted blob produces `null` instead of propagating an exception into composition.

The UI still observes changes because both stores return Flows collected through `collectAsState`. Updating a writer therefore eventually replays the same `Flow.map` path, allowing recovery after corruption.

## Detailed Component Analysis

### SettingsStore deserialisation and migration

`SettingsStore` persists four main areas:

| Stored value | Key | Type | Default content | Bounded size | Notes |
|---|---|---|---|---:---|---|
| Dark mode | `dark` | Boolean | `true` | 1 entry | Fast preference lookup |
| Favourites | `fav_json` | String | Empty JSON list string | One encoded list | Migrated from `fav_set` on write |
| Recent stations | `recent_json` | String | Empty JSON list string | Up to 20 entries | Newest-first insertion |
| Custom lists | `custom_lists_json` | String | Empty JSON list string | One encoded list | Includes nested stations |

Favourites have two formats:

- Legacy format: `fav_set` stores a plain ID set and reconstructs a station identity using only the ID.
- Current format: `fav_json` stores full serialized `Station` objects.

Read priority is intentional: if `fav_json` exists, it is used even if `fav_set` also remains behind. Only `setFavourites` and `toggleFavourite` remove the legacy key after encoding the current list.

```mermaid
flowchart TD
    Start(["Decode favourites"]) --> HasJson{"Is fav_json present?"}
    HasJson -->|"Yes"| TryDecode["Decode JSON"]
    TryDecode --> DecodeOK{"Decode succeeded?"}
    DecodeOK -->|"No"| UseEmpty["Return empty list"]
    DecodeOK -->|"Yes"| ReturnFav["Return decoded stations"]
    HasJson -->|"No"| HasLegacy{"Is fav_set present?"}
    HasLegacy -->|"No"| ReturnEmpty["Return empty list"]
    HasLegacy -->|"Yes"| BuildFallback["Build fallback stations from IDs"]
    BuildFallback --> ReturnLegacy["Return legacy fallback"]
    ReturnFav --> End(["Result"])
    ReturnEmpty --> End
    UseEmpty --> End
    ReturnLegacy --> End
```

**Diagram sources **
- [SettingsStore.kt:28-43](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L43)

`setRecents` caps stored entries at 20 before persisting. `addRecent` removes any previous entry with the same ID, inserts the newest entry first, and again truncates at 20. This means recents never become unbounded and never force the screen to paint thousands of rows.

Custom lists use `Station.sameAs`, which compares non-null `id`, then matching `url` plus `name`, and intentionally does not match two null IDs. That rule prevents accidental merging of unknown stations.

**Section sources**
- [SettingsStore.kt:24-52](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L24-L52)
- [SettingsStore.kt:94-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L94-L158)
- [Station.kt:18-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L18-L22)

#### Migration timing

The migration strategy is lazy but destructive once a write occurs:

1. First read finds only `fav_set` and builds `Station(id = it, name = it)`.
2. Any later favourite toggle or fresh save writes `fav_json` and deletes `fav_set`.
3. After that write, reads stop parsing the legacy format entirely.

This avoids a full background migration pass, which would otherwise block application start or force a dedicated migration transaction. It also means the first read after install sees one fast conversion loop from strings to partial objects rather than a slow structured decode.

The cost is that the very first read cannot recover malformed JSON from the legacy key through the modern decode path. That trade-off is acceptable because the legacy data is small and simply degrades to an empty list when reconstruction fails.

**Section sources**
- [SettingsStore.kt:28-52](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L52)
- [Station.kt:18-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L18-L22)

### CacheStore bounded caches

`CacheStore` uses three separate DataStore preference files under the `cache` namespace:

| Cache | Key | Payload type | Default | Bound |
|---|---|---|---|---|
| Popular stations | `popular_json` | `List<Station>` | Empty JSON list | Unlimited until refreshed, limited by the producing repository call |
| Tags | `tags_json` | `List<Tag>` | Empty JSON list | Limited by the repository request limit |
| Search history | `search_history_json` | `List<String>` | Empty JSON list | New item prepended, `distinct()`, capped at 20 |

There is no paginated representation in these caches. A popular station list or tag list is replaced entirely by the next successful load. The only bounded structure is search history.

```mermaid
flowchart TD
    Read(["Cache read"]) --> Collect["Collect DataStore Flow"]
    Collect --> Snapshot["Receive Preferences snapshot"]
    Snapshot --> HasKey{"Key present?"}
    HasKey -->|"No"| Default["Use empty JSON array"]
    HasKey -->|"Yes"| TakeValue["Take stored string"]
    TakeValue --> TryDecode["Run catch-and-resolve JSON decode"]
    TryDecode --> Ok{"Decoded successfully?"}
    Ok -->|"No"| Empty["Return empty collection"]
    Ok -->|"Yes"| Value["Return typed list"]
    Default --> DefaultType["Parse empty list"]
    DefaultType --> DefaultOk{"Decoded successfully?"}
    DefaultOk -->|"No"| Empty
    DefaultOk -->|"Yes"| Value
```

**Diagram sources **
- [CacheStore.kt:18-36](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L18-L36)
- [CacheStore.kt:38-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L38-L61)

Important implication for regression testing: a populated cache is retained across configuration changes because the underlying DataStore file persists. However, a process restart restores only previously written snapshots — the runtime state held by ViewModel flows is lost and recreated by collecting the store flows again.

**Section sources**
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

### RadioRepository deduplication and sanitisation

Network results enter the UI through `clean(...)`, which performs three operations:

1. Sanitise `name` to at most 75 characters.
2. Sanitise `tags` to at most 100 characters.
3. Drop duplicates by normalised, lowercased, trimmed display name.
4. Optionally sort alphabetically.

`sanitize` strips leading non-alphanumeric punctuation such as hashes, dashes, and whitespace, then trims the remaining text. If stripping leaves blank content, the original string is trimmed instead. Long values are truncated. This makes repeated filters cheap and reduces layout variation across mirrors.

Top stations intentionally keep their server-side ordering because ranking information would otherwise disappear after alphabetical sorting. Other list operations normally sort names.

Mirror fallback stops early for client errors and decoding errors because every mirror will fail identically. Network failures and server errors advance to the next mirror.

```mermaid
flowchart TD
    Call(["Repository call"]) --> SelectService["Select service for mirror"]
    SelectService --> Execute["Execute API call"]
    Execute --> Success{"Call succeeded?"}
    Success -->|"No"| ErrorType{"Error type"}
    ErrorType -->|"Cancellation"| Rethrow["Rethrow cancellation"]
    ErrorType -->|"Network or server error"| NextMirror["Try next mirror"]
    ErrorType -->|"Client or decode error"| StopFail["Stop trying mirrors"]
    NextMirror --> Execute
    StopFail --> Throw["Throw last error"]
    Success --> Clean["Sanitize names and tags"]
    Clean --> Distinct["Remove duplicate display names"]
    Distinct --> Sort{"Should sort?"}
    Sort -->|"Yes"| Alphabetical["Sort by name"]
    Sort -->|"No"| KeepOrder["Keep server order"]
    Alphabetical --> Result(["Return clean list"])
    KeepOrder --> Result
```

**Diagram sources **
- [RadioRepository.kt:16-70](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L70)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### StationListItem rendering discipline

`StationListItem` is a stateless composable. Its parameters include:

- `station`: a fully prepared `Station`.
- `isFavourite`: a precomputed boolean.
- Action callbacks: `onPlay`, `onToggleFavourite`, `onOpenDetail`, and optional `extraAction`.

It does not create new domain objects, does not access the DataStore, and does not call the network layer. Its only expensive rendering action is passing `station.favicon` to Coil’s `AsyncImage`, which performs asynchronous image loading, caching, and placeholder/error replacement.

Because the caller computes `isFavourite`, recomposition still triggers for every changed station object. That is expected: the row must redraw when the favourite state changes. What matters is that the per-row work is constant-time list membership checks rather than another DataStore read or parse.

The component also supplies stable Material icons, static shapes, and static colors from theme resources, so changing rows should not allocate new icon objects or shapes unless the caller changes them.

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)

### Screen storage of rendered states

Popular, genre, and tag screens mix two states:

| Screen | Remote source | Local cache | Rendering rule | Pagination cache |
|---|---|---|---|---|
| Popular stations | `topStations` | `CacheStore.popular_json` | Show remote result when available; otherwise fall back to cached list | No pagination; whole list replaced |
| Genres | `tags` | `CacheStore.tags_json` | Show remote tags when available; otherwise show cached tags | No pagination; whole tag list replaced |
| Tag stations | `stationsByTag` | None in cache | ViewModel holds offset and `hasMore`; appends loaded pages | Yes, kept in ViewModel state |
| Favourites | User favourites | None | View model refreshes metadata by UUID when possible | No pagination |
| Recents | `SettingsStore.recent_json` | None | Directly maps stored entries to `Station` instances | Capped at 20 |

`TagStationsViewModel` is the notable pagination holder. It retains `currentTag`, accumulated `results`, numeric `offset`, and the `hasMore` flag across recompositions. That pattern is correct for scroll-backed pagination but is distinct from the `CacheStore` population semantics.

**Section sources**
- [PopularStationsScreen.kt:45-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L45-L116)
- [GenresScreens.kt:116-200](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L116-L200)
- [FavouritesScreen.kt:34-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L34-L106)
- [RecentsScreen.kt:22-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L22-L77)

## Dependency Analysis

```mermaid
classDiagram
    class SettingsStore {
        +isDark(context) Flow
        +favouriteStations(context) Flow
        +favourites(context) Flow
        +recent(context) Flow
        +setFavourites(context, stations) void
        +toggleFavourite(context, station) void
        +setRecents(context, entries) void
        +addRecent(context, station) void
    }

    class CacheStore {
        +popular(context) Flow
        +tags(context) Flow
        +recentSearches(context) Flow
        +setPopular(context, stations) void
        +setTags(context, tags) void
        +addRecentSearch(context, query) void
    }

    class RadioRepository {
        +searchByName(query, limit) List
        +topStations(limit) List
        +tags(limit) List
        +stationsByTag(tag, limit, offset) List
        +stationsByCountry(code, limit) List
        +stationsByCountryName(country, limit) List
        +stationsByUuids(uuids) List
    }

    class RadioBrowserClient {
        +serviceFor(baseUrl) Service
        +serverList() List
        +service Service
    }

    class StationListItem {
        +StationListItem(
            station,
            isFavourite,
            onPlay,
            onToggleFavourite,
            onOpenDetail,
            extraAction
        ) void
    }

    SettingsStore ..> RadioBrowserClient : "not directly"
    CacheStore ..> RadioBrowserClient : "not directly"
    RadioRepository --> RadioBrowserClient : "creates services"
    StationsScreen --> SettingsStore : "reads and mutates"
    StationsScreen --> CacheStore : "reads and writes"
    StationsScreen --> RadioRepository : "network requests"
    StationsScreen --> StationListItem : "renders rows"
```

**Diagram sources **
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [PopularStationsScreen.kt:45-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L45-L116)

Coupling is deliberately shallow at the store boundary: screens depend on store interfaces and flows, but store implementations depend only on DataStore, JSON, and domain classes. Repository methods are pure from the UI perspective once given input.

The strongest coupling exists in `RadioBrowserClient`, which builds Retrofit and OkHttpClient instances. Debug logging is added there conditionally based on `BuildConfig.DEBUG`, which keeps production clients free of unconditional interceptor allocations.

**Section sources**
- [RadioBrowserClient.kt:12-51](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L51)
- [PopularStationsScreen.kt:56-68](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L56-L68)

## Performance Considerations

### Offloading deserialization

Every stored collection is parsed through `Flow.map`. When Compose collects the flow, Jetpack Compose evaluates the lambda on the collecting coroutine context rather than during composition. For DataStore `data`, that evaluation runs in a coroutine controlled by the DataStore implementation rather than on the main thread’s composition phase.

The `runCatching` wrapper adds further protection: a malformed blob returns an empty list instead of propagating an exception into the composition path. Combined, these two properties mean a damaged disk state cannot corrupt the compositor or stall recomposition permanently.

### Cost of current patterns

| Operation | Complexity | Performance notes |
|---|---|---|
| Decoding favourites, recents, custom lists, popular, tags | Linear in stored entries | Executed only when the store Flow is collected or replayed |
| Searching favourite or recent IDs | O(k) per row | Runs inside the row lambda on every recomposition |
| Adding and removing recent entries | O(n) scan plus linear filter | Acceptable for n ≤ 20 |
| Deduplicating repository results | O(n log n) after sanitisation | Dominated by sorting; executed once per network response |
| Top stations without sort | O(n) map, deduplicate | Faster when the API already returns ranked data |

The dominant runtime cost for heavy lists is therefore not data storage but repeated filtering over already-rendered items. `LazyColumn` mitigates most row-cost issues by computing visible rows only, provided row inputs remain cheap.

### Object allocation risks

Recomposition can allocate more often than network calls. Avoid creating:

- New `Station` copies inside the body of a per-row composable.
- New icon vectors, shapes, or theme values inside list items.
- New lambdas that capture mutable view-model variables but are recreated every pass.
- Unnecessary intermediate `List` copies during filtering.

In this repository, `StationListItem` follows the right direction by receiving immutable domain objects and precomputed booleans. `RecentsScreen` allocates a fresh `Station` per remembered entry when mapping persisted entries, which is bounded by the recents cap.

### Snapshot emission risks

Unbounded scopes can emit far more snapshots than needed. Typical problems in this codebase style are:

- Scoping a `stateIn` or `flow` transformation to `viewModelScope` without `latestOnly`, causing every intermediate snapshot to reach the collector.
- Creating a new flow transformation per composition.
- Storing large derived lists in view-state instead of computing them inside a narrow `LaunchedEffect` or remembered block.
- Running an unbounded `flow` builder directly in a screen scope instead of limiting emission through downstream collectors.

Use explicit `cancelOnDestroy` or lifecycle-aware cancellation when observing flows created outside `viewModelScope`, and avoid turning large lists into broad view-model state unless a dedicated screen needs it.

### Image pipeline considerations

Coil receives the favicon URL and manages download, memory cache, disk cache, placeholder, and error fallback. `StationListItem` passes `contentDescription = null`, which signals to accessibility tools that the icon is decorative. The renderer should not repeat network logic itself.

If favicon URLs are unstable between app launches, images may reload frequently. Prefer stable identifiers through `Station.id`, `Station.urlResolved`, or `Station.favicon` whenever possible.

### Recommendations

1. Keep DataStore reads through `Flow` and never parse them inline inside high-frequency compositions.
2. Use `remember` for filtered lists whose inputs do not change often.
3. Keep column keys stable and unique; current index-based keys change meaning when items shift.
4. Preserve `hasMore` flags and offsets strictly inside view models rather than composables.
5. Keep sanitisation and deduplication close to the repository boundary.
6. Treat `SettingsStore` and `CacheStore` as single-writer, multi-consumer stores, with one canonical write path per logical value.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Confirm the screen uses one effective network call

Add the OkHttp logging interceptor only for diagnostic sessions:

1. Enable debug logging temporarily in `RadioBrowserClient` or use a debug-only dependency variant.
2. Open the relevant screen and observe `GET` lines for RadioBrowser hosts.
3. Confirm that navigation away immediately stops new request construction.
4. Refresh or return to the screen and confirm whether cached responses were served through DataStore rather than the network.
5. Repeat after clearing the app’s data to verify the cold path.

The existing debug branch already adds a BASIC-level logger when `BuildConfig.DEBUG` is true. Production builds skip that step.

**Section sources**
- [RadioBrowserClient.kt:12-51](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L51)

### Diagnose slow frames

Measure frame performance under three conditions:

- Cold start before any cache exists.
- Warm app with cached favourites and recents.
- Large generated tag or country list.

Use:

- Android Studio Profiler CPU timeline to spot blocks running on the main thread.
- Frame timing view to locate Jank above 16 ms.
- Method trace around `setContent`, LazyColumn item callbacks, and `onDraw`.
- Layout Inspector overdraw and layout bounds to find excessive overlapping containers.
- Memory profiling during rapid scrolling to detect temporary list copies.

A healthy list render should show:

- No JSON decoding during item draw.
- Short item measurement.
- Reuse of placeholder and icon resources.
- No additional network calls for rows that already display local data.

**Section sources**
- [StationListItem.kt:29-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L29-L95)
- [PopularStationsScreen.kt:94-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L94-L116)

### Reproduce and survive corrupt preferences

Intentionally insert malformed JSON into `settings` or `cache`:

1. Open Device File Explorer.
2. Navigate to the DataStore preferences directory.
3. Edit the affected key so its value is invalid UTF-8 or partial JSON.
4. Launch or resume the app.
5. Confirm the screen shows an empty or restored state rather than crashing.
6. Perform a write operation.
7. Confirm the corrupted value is replaced and subsequent reads succeed.

Corrupted `fav_json` should degrade to an empty favourites list; existing `fav_set` is ignored once `fav_json` exists. A completely missing key should also resolve safely.

**Section sources**
- [SettingsStore.kt:28-52](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L52)
- [CacheStore.kt:18-36](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L18-L36)

### Check for unnecessary recomposition

Log only inside deliberate observer points:

1. Add logs inside `LaunchedEffect` bodies.
2. Avoid logging inside LazyColumn item lambdas at scale.
3. Measure number of item callbacks for a single scroll gesture.
4. Confirm that toggling a favourite updates only the affected row’s parameter.
5. Confirm that typing into a search field updates only `display` or `filtered`, not all stored flows unnecessarily.

### Confirm favourite and recency stability

Record the following state:

- Number of rows.
- Display name consistency.
- Favoured status stability.
- Recents count.
- Order stability.

Then perform:

- App restart.
- Configuration change.
- Multiple add/remove cycles.
- Duplicate station submission.
- Null-id submission.

Null-ID stations must not merge with each other, and `sameAs` comparison must remain symmetric and idempotent.

**Section sources**
- [SettingsStore.kt:140-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L158)
- [FavouritesScreen.kt:66-100](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L66-L100)
- [RecentsScreen.kt:34-75](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L34-L75)

## Conclusion

NetRadio’s UI-performance contract rests on three layers:

- Stores treat persistence as reactive streams, parse JSON defensively, and bound persisted collections.
- Repository logic normalises strings, deduplicates results, sorts where required, and retries mirrors without confusing permanent decode failures with recoverable connectivity problems.
- Compose screens own only narrow UI state, delegate mutation to stores, and pass lightweight, immutable values to `StationListItem`.

The largest remaining regression surface is not the network path but recomposition-side work: per-item object creation, unbounded snapshot emissions, retained contexts, and uncancelled network tasks. Testing should therefore measure not only whether the correct stations appear, but how many snapshots are emitted, how many frames take longer than one target interval, and whether data corruption silently degrades to safe defaults instead of failing loudly.