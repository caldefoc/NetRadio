# Repository Pattern & Business Rules

<cite>
**Referenced Files in This Document**
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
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

`RadioRepository` is the domain-facing data layer for NetRadio. Instead of letting screens construct Retrofit calls, it exposes high-level requests such as `searchByName`, `topStations`, `stationsByTag`, `stationsByCountryName`, and `stationsByUuid`. It is responsible for retrying failed mirrors, normalising station names and tags, removing duplicates from search results, preserving vote order for top stations, mapping country aliases to ISO codes, and bulk-looking up stations by their UUIDs.

The repository does not know about Compose or ViewModels. Its only dependencies are:

- A list of base URLs through the constructor parameter `servers`.
- A mirror factory function `serviceFor` that returns a `RadioBrowserService` for each URL.
- The `Station`, `Country`, and `Tag` serialisable data classes.

This keeps business rules in one place and lets tests substitute fake services without touching Retrofit.

## Project Structure

The repository lives in the data package alongside the network contract and domain models. Screens in the UI package depend on `RadioRepository` through a dependency-injected constructor, while the default construction uses `RadioBrowserClient` for the real service factory.

```mermaid
graph TB
    subgraph "UI Layer"
        SearchScreen["SearchScreen"]
        SearchVM["SearchViewModel"]
        PopularVM["PopularStationsViewModel"]
        CountryVM["CountryViewModel"]
    end

    subgraph "Data Layer"
        Repo["RadioRepository"]
        Station["Station"]
        Country["Country"]
        Tag["Tag"]
    end

    subgraph "Network Layer"
        Service["RadioBrowserService"]
        Client["RadioBrowserClient"]
        Network["Radio Browser Mirror Endpoints"]
    end

    SearchScreen --> SearchVM
    SearchVM --> Repo
    PopularVM --> Repo
    CountryVM --> Repo

    Repo --> Station
    Repo --> Country
    Repo --> Tag
    Repo --> Service
    Client --> Service
    Service --> Network
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [PopularStationsScreen.kt:47-70](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L47-L70)
- [CountryStationsScreen.kt:46-91](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L46-L91)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)

## Core Components

| Component | Responsibility |
|---|---|
| `RadioRepository` | Domain API, mirror fallback, sanitisation, deduplication, sorting, country alias resolution, and UUID bulk lookup. |
| `RadioBrowserService` | Retrofit interface with endpoints for stations, tags, countries, geo queries, and UUID lists. |
| `RadioBrowserClient` | Builds `OkHttp` and `Retrofit` instances, caches services per base URL, and exposes the server list and `serviceFor` factory. |
| `Station` | Domain model and `favouriteKey()` identity used by favourites, recents, and deduplication. |
| `Country` | Result of the countries endpoint with name, optional ISO code, and station count. |
| `Tag` | Result of the tags endpoint with name and station count. |
| `SearchViewModel` | Calls `repository.searchByName` through debounced flow and user submit actions. |
| `PopularStationsViewModel` | Calls `repository.topStations` once when the screen loads. |
| `CountryViewModel` | Calls `repository.stationsByCountry` or `repository.stationsByCountryName`. |

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

## Architecture Overview

The repository sits between presentation state and the remote radio-browser API. Clients pass domain values; the repository produces cleaned, stable, mirror-resilient lists.

```mermaid
sequenceDiagram
    participant Screen as "SearchScreen"
    participant VM as "SearchViewModel"
    participant Repo as "RadioRepository"
    participant Fallback as "withFallback"
    participant Service as "RadioBrowserService"
    participant Mirror as "Radio Browser Mirror"

    Screen->>VM: "onQueryChange(query)"
    VM->>Repo: "searchByName(query)"
    Repo->>Repo: "sanitize query and validate input"
    Repo->>Fallback: "withFallback { searchStations }"
    Fallback->>Service: "create service for first mirror"
    Service->>Mirror: "GET /json/stations/search"
    Mirror-->>Service: "station list"
    Service-->>Fallback: "list of stations"
    Fallback-->>Repo: "raw station list"
    Repo->>Repo: "sanitise names and tags<br/>deduplicate by favouriteKey<br/>sort alphabetically"
    Repo-->>VM: "cleaned List&lt;Station&gt;"
    VM-->>Screen: "SearchUiState with results"
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SearchViewModel.kt:33-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L33-L72)

The call chain is intentionally shallow. Screens never construct URLs, HTTP headers, query parameters, or JSON mappings for station searches. `RadioRepository` owns all of that policy.

## Detailed Component Analysis

### Repository API Surface

The public methods express domain intent rather than network operations.

| Method | Parameters | Return Type | Behaviour |
|---|---|---|---|
| `searchByName` | `query: String`, `limit: Int = 30` | `List<Station>` | Returns empty list for blank query. Sanitises and deduplicates search results and sorts them alphabetically. |
| `topStations` | `limit: Int = 30` | `List<Station>` | Preserves server vote order and sanitises fields without alphabetical re-sorting. |
| `tags` | `limit: Int = 100` | `List<Tag>` | Fetches tag metadata from the selected mirror. |
| `stationsByTag` | `tag: String`, `limit: Int = 100`, `offset: Int = 0` | `List<Station>` | Uses query form first; falls back to path form if it throws. |
| `stationsByCountry` | `countryCode: String`, `limit: Int = 100` | `List<Station>` | Exact ISO code lookup. |
| `stationsByCountryName` | `country: String`, `limit: Int = 100` | `List<Station>` | Alias map, exact match, substring match, two-letter ISO lookup, then fuzzy search. |
| `stationsByUuid` | `uuids: List<String>` | `List<Station>` | Returns empty list for empty input and joins UUIDs with commas for the bulk request. |

`searchByName` is called from both `SearchViewModel.onQueryChange` and `submitSearch`. `topStations` is called by `PopularStationsViewModel.load`. `stationsByCountry` and `stationsByCountryName` are used by `CountryViewModel.loadByCountryCode` and `loadByCountryName`. None of these screens reach directly into `RadioBrowserService`.

**Section sources**
- [RadioRepository.kt:61-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L61-L136)
- [SearchViewModel.kt:33-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L33-L72)
- [PopularStationsScreen.kt:47-70](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L47-L70)
- [CountryStationsScreen.kt:46-91](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L46-L91)

#### Class Diagram

```mermaid
classDiagram
    class RadioRepository {
        +List~String~ servers
        +Function~String,RadioBrowserService~ serviceFor
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(countryCode, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuid(uuids) List~Station~
        -withFallback(block) T
        -sanitize(value, maxLength) String?
        -clean(stations, sort) List~Station~
    }

    class RadioBrowserService {
        +searchStations(name, limit) List~Station~
        +topStations(limit) List~Station~
        +getTags(order, reverse, limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByTagPath(tag, limit, offset) List~Station~
        +stationsByCountryCode(code, limit) List~Station~
        +stationsByCountry(country, limit) List~Station~
        +stationsByUuid(uuids) List~Station~
        +getCountries(searchterm, limit) List~Country~
        +stationsByCountryFuzzy(country, limit) List~Station~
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

    class Country {
        +String name
        +String? code
        +Int stationCount
    }

    class Tag {
        +String? name
        +Int? stationCount
    }

    RadioRepository --> RadioBrowserService : "invokes through serviceFor"
    RadioRepository --> Station : "produces"
    RadioRepository --> Country : "reads during disambiguation"
    RadioRepository --> Tag : "produces"
    RadioBrowserService --> Station : "returns"
    RadioBrowserService --> Country : "returns"
    RadioBrowserService --> Tag : "returns"
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

### Construction Without Hard Dependency on a Specific Mirror

The constructor accepts:

- `servers: List<String>` — defaults to `RadioBrowserClient.serverList()`.
- `serviceFor: (String) -> RadioBrowserService` — defaults to `RadioBrowserClient::serviceFor`.

Tests demonstrate the intended usage. A test helper maps generated mirror URLs to array-indexed fake services using an `indexOf` lookup. Production code receives the same interface shape, but resolves real `Retrofit` clients through `RadioBrowserClient`. This makes the repository:

- Unit-testable without OkHttp.
- Configurable at application startup.
- Free of Retrofit import pressure at call sites.
- Independent of the built-in mirror list unless default arguments are used.

**Section sources**
- [RadioRepository.kt:5-8](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L5-L8)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioRepositoryTest.kt:35-45](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L35-L45)

### Business Rule 1: URL and Name Sanitisation

Sanitisation is applied in two distinct places.

First, `stationsByUuid` validates that the input is non-empty before calling the network layer. Second, the private `clean` extension sanitises each returned station:

- Station name is stripped of leading non-alphanumeric characters such as `#` or `-`, trimmed, and truncated to 75 characters.
- Tags are truncated to 100 characters after trimming.
- Names are lower-cased and trimmed for deduplication comparisons.

Deduplication uses `distinctBy`, so duplicate entries produced when a directory lists one station per stream keep only the first entry. After that, alphabetically sorted results are returned except for `topStations`, which passes `sort = false` to preserve vote order.

**Section sources**
- [RadioRepository.kt:24-59](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L24-L59)
- [RadioRepository.kt:61-71](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L61-L71)
- [RadioRepositoryTest.kt:80-96](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L80-L96)

### Business Rule 2: Deduplication Using Station Identity

Search results can contain multiple entries for the same physical station because the server enumerates each active stream separately. The repository removes duplicates before returning data to the UI.

The comparison key is derived from the station's display name. The identity rule used elsewhere in the app is defined by `favouriteKey()`:

1. Prefer `id`, the station UUID.
2. Otherwise prefer `name`.
3. Otherwise use `urlResolved`.
4. Otherwise fall back to raw `url`.
5. Otherwise return `null`.

This guarantees that favourite and recent station matching survives incomplete directory records. Because `clean` normalises the name before comparison, duplicate rows whose names differ only by leading symbols or whitespace merge into one row whose source is the first entry returned by the server.

The test suite verifies that the preferred UUID becomes the favourite key and that name and URL fallbacks behave correctly.

**Section sources**
- [Station.kt:15-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L15-L22)
- [RadioRepository.kt:45-59](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L45-L59)
- [StationTest.kt:5-19](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L5-L19)

### Business Rule 3: Sorting

Sorting behaviour depends on the domain meaning of each result set.

| Operation | Sort Order | Reason |
|---|---|---|
| `searchByName` | Alphabetical by name | Makes repeated searches predictable and searchable locally. |
| `topStations` | Server vote order | Re-sorting would hide popularity ranking. |
| `stationsByTag` | Preserves server order after sanitisation and deduplication. | Tag ordering should reflect server selection. |
| `stationsByCountry` | Preserves server order. | Geographic listing follows the remote API. |
| `stationsByCountryName` | Preserves server order after fuzzy search. | Approximate matches do not imply an authoritative ranking. |
| `stationsByUuid` | Preserves server order. | Bulk lookups are identified by caller-provided UUID order. |

**Section sources**
- [RadioRepository.kt:45-59](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L45-L59)
- [RadioRepositoryTest.kt:74-79](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L74-L79)

### Business Rule 4: Country Alias Mapping and Disambiguation Pipeline

`stationsByCountryName` transforms ambiguous human input into a deterministic lookup. The pipeline proceeds as follows.

```mermaid
flowchart TD
    Start(["Input country string"]) --> Lower["Trim and lowercase input"]
    Lower --> Alias{"Known alias?"}
    Alias -->|"Yes"| UseCode["Use mapped ISO code"]
    Alias -->|"No"| FetchCountries["Fetch countries from mirror"]
    FetchCountries --> Exact{"Exact case-insensitive name match?"}
    Exact -->|"Yes"| ResolveCode["Resolve ISO code"]
    Exact -->|"No"| Substring{"Contains name match?"}
    Substring -->|"Yes"| PickTop["Pick highest station count"]
    Substring -->|"No"| TwoChar{"Exactly two characters?"}
    TwoChar -->|"Yes"| IsoLookup["Match ISO code"]
    TwoChar -->|"No"| Fuzzy["Call fuzzy country endpoint"]
    IsoLookup --> HasCode{"Code available?"}
    Fuzzy --> HasCode
    ResolveCode --> HasCode
    HasCode -->|"Yes"| CallExact["Call stationsByCountry"]
    HasCode -->|"No"| Fuzzy
    CallExact --> Clean["Clean and return results"]
    Fuzzy --> Clean
```

The alias table maps common English names and abbreviations to ISO codes. Examples include:

- `uk`, `u.k.`, `united kingdom`, `great britain`, `britain`, `england`, `scotland`, `wales`, and `northern ireland` → `GB`.
- `usa`, `u.s.a.`, `us`, `u.s.`, `united states`, and `america` → `US`.

After alias resolution, the repository fetches the full country list. It tries three successive strategies before falling back to fuzzy matching:

1. Exact case-insensitive name match.
2. Case-insensitive substring match, preferring the country with the largest station count.
3. Two-character code lookup when the input length is exactly two.

Only a non-blank ISO code triggers the exact country-code endpoint. If no code is found, the repository falls back to `stationsByCountryFuzzy`. All paths eventually return clean station data.

This design prevents crashes when users type informal country references while still honouring precise codes when provided.

**Section sources**
- [RadioRepository.kt:87-125](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L87-L125)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

### Business Rule 5: UUID Bulk Lookup

UUID bulk lookup converts a `List<String>` into a comma-separated query through `joinToString(",")`. Empty input returns an empty list immediately and avoids any network call. This supports screens that preload or restore a previously selected queue by UUID strings received from the player, cache, or navigation payload.

**Section sources**
- [RadioRepository.kt:127-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L127-L136)
- [RadioBrowserService.kt:61-66](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L61-L66)

### Mirror Fallback Strategy

The private `withFallback` method iterates over every configured base URL and invokes `serviceFor(base)` for each. Its failure semantics are deliberate.

| Error Type | Action |
|---|---|
| `CancellationException` | Rethrown immediately without trying other mirrors. |
| `IOException` | Treated as transient network failure; try next mirror. |
| `HttpException` with status ≥ 500 | Treated as transient server error; try next mirror. |
| Other exception | Stop the loop and surface the error. |

Every attempt records the last exception. When no mirror succeeds, the repository throws that last recorded exception. If nothing was ever attempted, it throws a generic runtime error.

This distinction matters because malformed requests, validation failures, and 4xx client errors will reproduce identically across mirrors. Retrying them wastes time and could amplify throttling.

```mermaid
flowchart TD
    Start(["withFallback enters"]) --> Next["Select next mirror"]
    Next --> CreateSvc["Create service via serviceFor"]
    CreateSvc --> TryBlock["Execute repository block"]
    TryBlock --> Success{"Success?"}
    Success -->|"Yes"| ReturnResult["Return result"]
    Success -->|"No"| CheckCancel{"CancellationException?"}
    CheckCancel -->|"Yes"| ThrowCancel["Rethrow cancellation"]
    CheckCancel -->|"No"| Classify["Classify exception"]
    Classify --> IsTransient{"IOException or 5xx HttpException?"}
    IsTransient -->|"Yes"| StoreError["Record last error"]
    StoreError --> MoreMirrors{"More mirrors?"}
    MoreMirrors -->|"Yes"| Next
    MoreMirrors -->|"No"| ThrowLast["Throw last recorded error"]
    IsTransient -->|"No"| ThrowCurrent["Throw current exception"]
```

**Diagram sources**
- [RadioRepository.kt:10-23](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L23)

**Section sources**
- [RadioRepository.kt:10-23](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L23)
- [RadioRepositoryTest.kt:47-72](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L47-L72)

### Tag Query Path Fallback

`stationsByTag` prefers the standard query-based endpoint. On any exception other than cancellation, it retries using the path-based variant. This handles servers or proxies that reject certain query forms while still accepting the path form.

**Section sources**
- [RadioRepository.kt:73-85](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L73-L85)
- [RadioBrowserService.kt:31-53](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L31-L53)
- [RadioRepositoryTest.kt:102-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L102-L122)

### Call Site Integration

`SearchViewModel` demonstrates the expected integration pattern:

1. Keep a `MutableStateFlow` for the typed query.
2. Debounce input by 400 milliseconds and remove duplicate consecutive values.
3. Set loading to true and clear previous errors before the repository call.
4. Wrap the call in `runCatching`.
5. Update `results` and loading state on success.
6. Persist `error.message` on failure.

The Composable collects this state and displays either a progress indicator, an error text node, or a list of stations. It does not invoke Retrofit itself.

`PopularStationsViewModel` performs a single `topStations` load and caches the outcome in `CacheStore.popular`. `CountryViewModel` distinguishes between `stationsByCountry` and `stationsByCountryName` and tracks the current search term so redundant loads are skipped.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Composable as "SearchScreen"
    participant VM as "SearchViewModel"
    participant Repo as "RadioRepository"

    User->>Composable: "Types query"
    Composable->>VM: "onQueryChange(query)"
    VM->>VM: "Debounce and distinctUntilChanged"
    VM->>VM: "Set loading = true"
    VM->>Repo: "searchByName(query)"
    Repo-->>VM: "List&lt;Station&gt;"
    VM->>VM: "Set results, loading = false"
    VM-->>Composable: "Updated SearchUiState"
    Composable-->>User: "Render station list"
```

**Diagram sources**
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [SearchScreen.kt:39-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L39-L118)

**Section sources**
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [SearchScreen.kt:39-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L39-L118)
- [PopularStationsScreen.kt:50-70](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L70)
- [CountryStationsScreen.kt:46-91](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L46-L91)

## Dependency Analysis

`RadioRepository` has low coupling and high cohesion. It groups protocol-specific concerns together while keeping presentation logic out of the data layer.

```mermaid
graph LR
    SearchVM["SearchViewModel"] --> Repo["RadioRepository"]
    PopularVM["PopularStationsViewModel"] --> Repo
    CountryVM["CountryViewModel"] --> Repo

    Repo --> Service["RadioBrowserService"]
    Repo --> Station["Station"]
    Repo --> Country["Country"]
    Repo --> Tag["Tag"]

    DefaultClient["RadioBrowserClient"] --> Service
    DefaultClient --> Repo

    Tests["RadioRepositoryTest"] --> Repo
    Tests --> Fake["FakeService implementing RadioBrowserService"]
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

There is no circular dependency between the repository and its callers. The view models own coroutine scopes and UI state, while the repository owns retry, normalisation, and domain transformation. The only mutable shared object is `RadioBrowserClient.services`, a concurrency-safe map of base URL to Retrofit instance.

## Performance Considerations

- Input filtering happens before the network call. Blank queries from `searchByName` and empty UUID lists avoid `withFallback` entirely.
- `SearchViewModel` debounces keystrokes by 400 ms and ignores duplicate query values.
- `topStations` disables alphabetical sorting to retain server ranking.
- Deduplication uses `distinctBy`, which is linear in result size relative to station objects.
- Country disambiguation performs one additional `getCountries` request only when the name branch is taken. For known aliases, it goes directly to `stationsByCountry` and skips the country list.
- Retrofit service instances are cached per base URL through `ConcurrentHashMap.getOrPut`, so constructing services is inexpensive after initial setup.
- Mirror fallback stops early on non-transient errors instead of iterating every mirror.
- Tag requests retry only once, using the path form as a narrow recovery strategy.

A useful further improvement would be explicit caching of the country list, since name-based resolution currently reloads it on every `stationsByCountryName` call. Application-scoped caching could reduce repeated 500-result requests.

## Troubleshooting Guide

| Symptom | Likely Cause | Resolution |
|---|---|---|
| No network activity after typing a short query | Query shorter than two characters is rejected. | Require at least two visible characters before requesting results. |
| Results appear alphabetically even though popularity is requested | The wrong operation was selected. | Use `topStations`, which explicitly preserves server vote order. |
| Duplicate station entries appear | Data came from the wrong layer. | Confirm results pass through `clean`, which deduplicates by normalised name. |
| One mirror fails silently and another succeeds | Correct repository fallback behaviour. | Inspect logs to confirm the first mirror threw a transient error. |
| Every mirror fails and the same error repeats | Non-transient client error or invalid request. | Do not add more mirrors. Fix the query or configuration. |
| Cancellation appears swallowed | Bug in wrapper logic. | `withFallback` must rethrow `CancellationException` without trying other mirrors. |
| Country search returns unexpected results | Ambiguous input followed fuzzy fallback. | Enter an ISO code or an exact country name where possible. |
| Test shows no second mirror called | Non-transient error terminated early. | Validate the tested exception type against `withFallback` semantics. |

When every mirror fails, `withFallback` surfaces the final recorded exception. UI code must unwrap the error message safely and present it to the user rather than swallowing it. In practice, that means treating the repository exception as a terminal failure for the current request and showing a toast or error panel. `nowPlaying` flows should also catch terminal errors before attempting playback, and background recovery should only retry after a genuine transient condition.

**Section sources**
- [RadioRepository.kt:10-23](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L23)
- [RadioRepositoryTest.kt:47-72](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L47-L72)
- [SearchViewModel.kt:33-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L33-L72)
- [PopularStationsScreen.kt:50-70](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L70)
- [CountryStationsScreen.kt:46-91](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L46-L91)

## Conclusion

`RadioRepository` converts network uncertainty into a stable domain API. It removes responsibility for URL construction, JSON mapping, mirror rotation, name cleaning, duplicate elimination, country disambiguation, and UUID joining from screens. Its public methods read like user intent: find a station by name, load popular stations, list tags, filter by genre tag, resolve a country name, or recover stations by UUID.

The important implementation details are consistent:

- Mirror failures try the next mirror; client errors do not.
- Search results are sanitised, deduplicated, and sorted.
- Top stations preserve server rankings.
- Country inputs follow a predictable alias → exact → substring → ISO → fuzzy pipeline.
- UUID lists become comma-separated bulk identifiers.
- Fakes and the `serviceFor` factory make the repository independently testable.

Future changes should preserve these contracts. New mirrors can be added to the default server list, new disambiguation cases can be inserted into the country pipeline, and new sanitisation rules can be applied inside `clean` without touching screens. Error handling should continue to treat terminal repository exceptions as something the UI must display rather than ignore.