# RadioRepository — Resilience, Sanitization & Country Pipeline

<cite>
**Referenced Files in This Document **
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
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

`RadioRepository` is the resilience and business-rule layer that sits between Android screens/view models and the remote `RadioBrowserService` contract. It does not know how network calls are constructed; instead it owns three responsibilities:

1. **Mirror resiliency** — iterate a list of API servers until one responds with an acceptable result or a deterministic failure.
2. **Data sanitization and deduplication** — normalize station names and tags before they reach screens.
3. **Country-name-to-code translation** — convert free-form country names into exact ISO codes, then delegate to the rest of the API pipeline.

The design deliberately passes mirror discovery and service construction as constructor-injected parameters, so production code uses the real client and test code can pass small lists of stub services backed by mock responses. Screens never observe these internals directly; they receive stable domain types (`Station`, `Tag`, `List<Station>`).

This document explains the constructor-indirection rationale, the exact retry algorithm, every public method, its callers, error-model propagation, and the performance characteristics that make the repository suitable for coroutine-based UI flows.

## Project Structure

```mermaid
graph TB
    subgraph "UI Layer"
        SearchVM["SearchViewModel"]
        FavVM["FavouritesViewModel"]
        Genres["GenresScreens"]
        Countries["CountryStationsScreen"]
        Popular["PopularStationsScreen"]
    end

    subgraph "Business and Resilience Layer"
        Repo["RadioRepository"]
        Cleanup["sanitize() + clean()"]
        Fallback["withFallback(block)"]
        CountryPipeline["stationsByCountryName() pipeline"]
    end

    subgraph "Remote Contracts"
        Client["RadioBrowserClient"]
        Service["RadioBrowserService"]
    end

    subgraph "Domain Models"
        Station["Station"]
        Tag["Tag"]
        Country["Country"]
    end

    SearchVM --> Repo
    FavVM --> Repo
    Genres --> Repo
    Countries --> Repo
    Popular --> Repo
    Repo --> Client
    Repo --> Service
    Repo --> Cleanup
    Repo --> Fallback
    Repo --> CountryPipeline
    Service --> Station
    Service --> Tag
    Service --> Country
```

**Diagram sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

### Where Repository Instances Are Created

Every screen constructs a default repository because both constructor arguments have default values derived from `RadioBrowserClient`. This keeps the default behavior simple while preserving injectability. The following call sites instantiate repositories without explicit arguments:

| Screen | File | Constructor Call Site | Primary Methods Used |
|---|---|---|---|
| `SearchViewModel` | [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt) | Field initializer | `searchByName(query)` |
| `FavouritesViewModel` | [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt) | Constructor parameter with default | `stationsByUuids(uuids)` |
| `GenresScreens` | [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt) | Multiple field initializers | `tags(limit)`, `stationsByTag(tag, limit, offset)` |
| `CountryStationsScreen` | [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt) | Field initializer | `stationsByCountry(code)`, `stationsByCountryName(name)` |
| `PopularStationsScreen` | [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt) | Field initializer | `topStations(limit)` |

**Section sources**
- [SearchViewModel.kt:25](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L25)
- [FavouritesScreen.kt:45](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L45)
- [GenresScreens.kt:59](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L59)
- [GenresScreens.kt:140](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L140)
- [CountryStationsScreen.kt:60](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L60)
- [PopularStationsScreen.kt:51](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L51)

## Core Components

`RadioRepository` exposes five private/primary building blocks plus seven public suspend methods. The distinction matters because screens only depend on the public surface, while tests replace the private orchestration with controlled behavior.

| Member | Kind | Responsibility |
|---|---|---|
| `servers` | constructor parameter | Ordered mirror base URLs; defaults to `RadioBrowserClient.serverList()` |
| `serviceFor` | constructor parameter | Mirror URL → `RadioBrowserService`; defaults to `RadioBrowserClient::serviceFor` |
| `withFallback(block)` | private suspend | Mirror iteration with exception classification |
| `sanitize(value, maxLength)` | private non-suspend | Strip leading non-alphanumeric characters, trim, hard-cap length |
| `clean(sort)` | private extension on `List<Station>` | Normalize fields, remove duplicate names, optionally sort |
| `searchByName(query, limit)` | public suspend | Blank-query short-circuit → `withFallback` → `clean()` |
| `topStations(limit)` | public suspend | Vote-order preservation via `clean(sort = false)` |
| `tags(limit)` | public suspend | Thin mirror wrapper around tag listing |
| `stationsByTag(tag, limit, offset)` | public suspend | Query form primary, path-form fallback inside `withFallback` |
| `stationsByCountry(countryCode, limit)` | public suspend | Exact country code lookup with normalization |
| `stationsByCountryName(country, limit)` | public suspend | Alias map → full country list → matching → fuzzy fallback |
| `stationsByUuids(uuids)` | public suspend | Empty-input short-circuit, single comma-joined request |

### Why Constructor Injection Exists

The two default parameters exist for three reasons:

1. **Production simplicity** — `RadioRepository()` is sufficient during normal app startup because `RadioBrowserClient` already knows the mirror list and creates Retrofit-backed services.
2. **Test isolation** — unit tests can pass a two-element server list and a `serviceFor` lambda that returns an array index, allowing one `FakeService` per mirror with predictable failure semantics.
3. **Global-state avoidance** — `RadioBrowserClient` holds a singleton `ConcurrentHashMap` of created services. Tests do not need to touch this cache; they supply their own service factory so the repository's retry loop observes exactly the injected services.

The injected function has the type `(String) -> RadioBrowserService`, which means `serviceFor(base)` is invoked once per failed mirror attempt rather than being cached through `RadioRepository` itself. Caching remains the responsibility of `RadioBrowserClient.services`.

**Section sources**
- [RadioRepository.kt:7-11](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L11)
- [RadioBrowserClient.kt:37-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L37-L58)
- [RadioRepositoryTest.kt:36-40](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L36-L40)

## Architecture Overview

```mermaid
classDiagram
    class RadioRepository {
        -servers : List~String~
        -serviceFor : (String)->RadioBrowserService
        -withFallback(block) T
        -sanitize(value, maxLength) String?
        -clean(sort) List~Station~
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(countryCode, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class RadioBrowserClient {
        -servers : List~String~
        -services : ConcurrentHashMap~String,RadioBrowserService~
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }

    class RadioBrowserService {
        <<interface>>
        +searchStations(name, limit)
        +topStations(limit)
        +getTags(order, reverse, limit)
        +stationsByTag(tag, limit, offset)
        +stationsByTagPath(tag, limit, offset)
        +stationsByCountryCode(code, limit)
        +stationsByCountry(country, limit)
        +stationsByGeo(lat, lon, radius, limit)
        +stationsByUuid(uuids)
        +getCountries(searchterm, limit)
        +stationsByCountryFuzzy(country, limit)
    }

    class Station {
        +id
        +name
        +url
        +urlResolved
        +favicon
        +tags
        +country
        +bitrate
        +codec
        +geoLat
        +geoLong
    }

    class Tag {
        +name
        +stationCount
    }

    class Country {
        +name
        +code
        +stationCount
    }

    RadioRepository --> RadioBrowserClient : "uses for default mirror list"
    RadioRepository ..> RadioBrowserService : "calls through injected serviceFor()"
    RadioBrowserClient ..> RadioBrowserService : "constructs Retrofit implementation"
    RadioBrowserService --> Station : "returns"
    RadioBrowserService --> Tag : "returns"
    RadioBrowserService --> Country : "returns"
```

**Diagram sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [Tag.kt:6-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L6-L10)
- [Country.kt:6-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L6-L11)

## Detailed Component Analysis

### `withFallback(block)`: Retry Algorithm

The algorithm is intentionally narrow. It only retries when continuing may be useful. Deterministic failures — client requests, malformed input, or response decoding — are expected to fail identically on every mirror, so the loop stops after the first such failure.

#### Step-by-Step Pseudocode

1. Initialize `lastError = null`.
2. For each mirror `base` in `servers`:
   1. Obtain `svc = serviceFor(base)`.
   2. Try executing `block(svc)`.
   3. If execution returns normally, return the result immediately.
   4. If a `CancellationException` is thrown, re-throw it without any modification.
   5. Otherwise, capture the thrown `Exception` into `lastError`.
   6. Classify the exception:
      - `isNetwork = e is IOException`
      - `isServerError = e is HttpException && e.code() >= 500`
   7. If neither condition is true, `break` out of the loop.
3. After the loop ends, throw `lastError ?: RuntimeException("Unknown error")`.

Two observations follow directly from this algorithm:

- A successful mirror short-circuits the entire repository operation; no later mirrors are ever contacted.
- If every mirror throws deterministically, the repository does not continue past the first non-retryable failure, so at most one mirror performs expensive work after that point.

#### Exception Truth Table

| Thrown Exception Type | Classification | Loop Continues? | Result |
|---|---|---|---|
| Any successful return | Not an exception | N/A | Immediate success value |
| `CancellationException` | Explicitly protected | No | Propagated unchanged |
| `IOException` | Network | Yes | Last mirror error remembered, next mirror tried |
| `HttpException` with code ≥ 500 | Server error | Yes | Last mirror error remembered, next mirror tried |
| `HttpException` with code < 500 | Client-side | No | Throw captured client error immediately |
| Retrofit decoding / serialization exception | Not network or server | No | Throw captured exception immediately |
| Any other `Exception` | Deterministic | No | Throw captured exception immediately |
| Loop finishes without success | No exception produced | N/A | Throw `lastError ?: RuntimeException("Unknown error")` |

The "unknown error" sentinel exists only as a defensive fallback. In current usage every path either returns early or reaches the final `throw lastError ?: ...` line after at least one failure was recorded.

```mermaid
flowchart TD
    Start(["Enter withFallback"]) --> Init["Initialize lastError = null"]
    Init --> HasMore{"Has another mirror?"}
    HasMore -->|No| FinalThrow["Throw lastError<br/>or Unknown error"]
    HasMore -->|Yes| GetSvc["svc = serviceFor(base)"]
    GetSvc --> Exec["Execute block(svc)"]
    Exec --> Success{"Success?"}
    Success -->|Yes| ReturnVal["Return result"]
    Success -->|No| IsCancel{"Is CancellationException?"}
    IsCancel -->|Yes| Propagate["Re-throw immediately"]
    IsCancel -->|No| Record["lastError = e"]
    Record --> Net{"IOException?"}
    Net -->|Yes| NextMirror["Continue to next mirror"]
    Net -->|No| Server{"5xx HttpException?"}
    Server -->|Yes| NextMirror
    Server -->|No| StopLoop["Break loop<br/>deterministic error"]
    NextMirror --> HasMore
    StopLoop --> FinalThrow
```

**Diagram sources**
- [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31)

**Section sources**
- [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31)

### `sanitize(value, maxLength)`: Field Normalization

`sanitize` converts a nullable string into a safe display token. Its behavior depends on whether the input is `null`, blank after stripping, or longer than the maximum length.

| Scenario | Input Form | Behavior | Output Example |
|---|---|---|---|
| Null input | `null` | Returns `null` | `null` |
| Leading symbols | `"# Jazz FM"` | Drop `#` and space; trim remainder | `"Jazz FM"` |
| Leading dash | `"-Pop Radio"` | Drop `-` and space | `"Pop Radio"` |
| Pure whitespace after strip | `"  "` | Treat as blank; use trimmed original | `"  "` |
| Exceeds limit | Value > `maxLength` | Take first `maxLength` characters | Truncated prefix |
| Within limit | Normal name | Trimmed but otherwise untouched | Cleaned name |

Important constraints:

- Only **leading** non-alphanumeric characters are removed. Characters anywhere else in the value are preserved.
- The remaining value is trimmed.
- There is no lowercase transformation here; hard-capping happens exclusively through `take(maxLength)`.
- The default limit of `200` applies to the helper when called directly, while `clean()` passes `75` for names and `100` for tag strings.

Because the repository always passes sanitized data through `clean()`, direct callers should use the default or explicitly selected maximum rather than assuming unbounded output.

**Section sources**
- [RadioRepository.kt:33-44](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L33-L44)

### `clean(sort)`: Deduplication and Ordering

`clean` is a receiver extension on `List<Station>` with an explicit `sort: Boolean` defaulting to `true`. It runs three stages in sequence.

1. **Normalization mapping** — Every station is copied with its `name` sanitized to 75 characters and its `tags` sanitized to 100 characters. The copy preserves all other fields so downstream layers still see UUID, resolved URL, bitrate, codec, and geometry.
2. **Deduplication** — `distinctBy { it.name?.trim()?.lowercase() }` removes repeated names using case-insensitive normalized content. Because Kotlin’s `distinctBy` preserves insertion order, the first occurrence survives. The comment in the source explains the intent: directory listings sometimes repeat stations once per stream variant, and the first entry is assumed to be the most relevant.
3. **Optional alphabetical sorting** — When `sort == true`, results are sorted ascending by station name. When `sort == false`, the list is returned as-is, preserving the server-provided ordering.

The `sort` toggle is the key behavioral difference between search and top-station handling. Alphabetical sorting makes search results predictable, while vote order conveys ranking information that should not be obscured.

```mermaid
flowchart TD
    Input["Input List<Station>"] --> Map["map: sanitize name(75)<br/>and tags(100)"]
    Map --> Distinct["distinctBy:<br/>normalized lowercase name"]
    Distinct --> SortCheck{"sort == true?"}
    SortCheck -->|Yes| AlphaSort["sortedBy ascending by name"]
    SortCheck -->|No| KeepOrder["Keep server order"]
    AlphaSort --> Output["Normalized, deduplicated list"]
    KeepOrder --> Output
```

**Diagram sources**
- [RadioRepository.kt:46-51](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L46-L51)

**Section sources**
- [RadioRepository.kt:46-51](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L46-L51)

### Public Method Reference

| Method | Signature Summary | Preconditions | Postconditions | Example Caller |
|---|---|---|---|---|
| `searchByName` | `suspend(query: String, limit: Int = 30): List<Station>` | None besides parameter types | Empty list for blank query; otherwise sanitized and alphabetically sorted | `SearchViewModel.submitSearch()` and debounce handler |
| `topStations` | `suspend(limit: Int = 30): List<Station>` | None | Results retain server-provided vote order | `PopularStationsScreen` |
| `tags` | `suspend(limit: Int = 100): List<Tag>` | None | Direct passthrough of mirror tag metadata | `GenresScreens.tags()` |
| `stationsByTag` | `suspend(tag: String, limit: Int = 100, offset: Int = 0): List<Station>` | None | Query form attempted first; path form used if query form fails; sanitized and sorted | `GenresScreens` genre browsing |
| `stationsByCountry` | `suspend(countryCode: String, limit: Int = 100): List<Station>` | Code passed through without local validation | Sanitized and alphabetically sorted | `CountryStationsScreen` code branch |
| `stationsByCountryName` | `suspend(country: String, limit: Int = 100): List<Station>` | Free-form country name | Full translation pipeline ending in exact code or fuzzy endpoint | `CountryStationsScreen` name branch |
| `stationsByUuids` | `suspend(uuids: List<String>): List<Station>` | Empty list accepted and converted to empty result | Empty list for empty input; comma-joined request otherwise | `FavouritesViewModel.load(stations)` |

#### `searchByName(query, limit)`

Short-circuits on blank queries before issuing any network call. That invariant is verified by the test asserting zero fake-service invocations. Non-blank queries run through `withFallback` and then `clean()`, producing alphabetically sorted, sanitized output. The UI layer additionally enforces a minimum query length before calling this method.

**Section sources**
- [RadioRepository.kt:53-57](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L53-L57)
- [SearchViewModel.kt:40-70](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L40-L70)
- [RadioRepositoryTest.kt:112-117](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L112-L117)

#### `topStations(limit)`

Preserves server vote order by passing `sort = false` to `clean()`. The corresponding test confirms that an input sequence is returned in the same order. This is the clearest example of why `clean` needs a boolean flag rather than always sorting alphabetically.

**Section sources**
- [RadioRepository.kt:59-62](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L59-L62)
- [PopularStationsScreen.kt:59](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L59)
- [RadioRepositoryTest.kt:105-108](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L105-L108)

#### `tags(limit)`

A thin resiliency wrapper without sanitization because `Tag` contains only a name and station count. Sorting decisions remain with the server; the method forwards `limit` and lets the service choose `order = "stationcount"` and `reverse = true`.

**Section sources**
- [RadioRepository.kt:64-67](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L64-L67)
- [GenresScreens.kt:67](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L67)

#### `stationsByTag(tag, limit, offset)`

This method wraps its own try/catch around the primary query-form call **inside** the `withFallback` block. The structure matters:

1. `withFallback` obtains a service and begins executing the provided block.
2. Inside the block, the query-form endpoint is attempted first.
3. A `CancellationException` from that block is re-thrown directly.
4. Any other exception causes the inner catch to switch to `stationsByTagPath(tag, limit, offset)`.
5. Path-form invocation happens under the same `withFallback` scope, so if path invocation also fails with a retryable error, the outer mirror loop continues to the next mirror.
6. The resulting stations are sanitized and alphabetically sorted.

This design avoids a second HTTP round trip when the query form succeeds, while retaining mirror-level resilience when the query form refuses the payload.

**Section sources**
- [RadioRepository.kt:69-79](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L69-L79)
- [RadioBrowserService.kt:34-51](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L34-L51)
- [GenresScreens.kt:152](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L152)
- [GenresScreens.kt:171](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L171)
- [RadioRepositoryTest.kt:118-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L118-L122)

#### `stationsByCountry(countryCode, limit)`

Delegates to the exact-exact country-code endpoint and sanitizes the result. There is no local validation beyond what `withFallback` provides; an invalid code reaches the remote service, where a non-server error terminates mirroring early.

**Section sources**
- [RadioRepository.kt:81-84](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L81-L84)
- [CountryStationsScreen.kt:70](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L70)

#### `stationsByCountryName(country, limit)`: Country Lookup Pipeline

This is the most consequential flow in the repository. It transforms user-entered text into a concrete remote call without exposing intermediate states to screens.

**Step 1 — Exact alias mapping**

The lowercased input is looked up in a static map containing common aliases for two countries.

| Input Alias | Mapped Code |
|---|---|
| `uk` | `GB` |
| `u.k.` | `GB` |
| `united kingdom` | `GB` |
| `great britain` | `GB` |
| `britain` | `GB` |
| `england` | `GB` |
| `scotland` | `GB` |
| `wales` | `GB` |
| `northern ireland` | `GB` |
| `usa` | `US` |
| `u.s.a.` | `US` |
| `us` | `US` |
| `u.s.` | `US` |
| `united states` | `US` |
| `america` | `US` |

When a match is found, the method returns immediately by calling `stationsByCountry(mappedCode, limit)`. No country list fetch is performed.

**Step 2 — Fetch full country inventory**

If no alias matched, the repository retrieves the complete country list using `getCountries("", 500)` inside `withFallback`. Passing an empty search term asks for the largest supported page; the limit is high enough to include the full known set rather than performing multiple paginated calls.

**Step 3 — Exact case-insensitive name match**

The first country whose `name` equals the input case-insensitively wins.

**Step 4 — Substring match ordered by descending station count**

If there is no exact match, candidates are sorted by descending `stationCount`, then the first entry containing the input substring wins. Ordering by station count prefers more populated countries, which reduces ambiguity for short inputs.

**Step 5 — Two-letter code shortcut**

If the input length is exactly two and no match has been found, a case-insensitive code comparison is attempted against `Country.code`. This supports users entering `DE`, `FR`, or similar two-character codes.

**Step 6 — Fuzzy fallback**

If none of the above produces a non-blank `code`, the repository calls `stationsByCountryFuzzy(country, limit)` and sanitizes the results alphabetically. This is the only stage that performs a new network request after the country list fetch.

```mermaid
flowchart TD
    Enter(["stationsByCountryName(country, limit)"]) --> Lower["lower = country.trim().lowercase()"]
    Lower --> AliasLookup{"Alias map match?"}
    AliasLookup -->|Yes| ExactCode["Return stationsByCountry(mappedCode)"]
    AliasLookup -->|No| Fetch["countries = getCountries(\"\", 500)"]
    Fetch --> ExactName{"Exact name match?"}
    ExactName -->|Yes| ExtractCode["Extract non-blank code"]
    ExactName -->|No| BySubstring["Sort by descending stationCount,<br/>first substring match"]
    BySubstring --> MatchFound{"Match found?"}
    MatchFound -->|Yes| ExtractCode
    MatchFound -->|No| CodeShortcut{"Input length == 2?"}
    CodeShortcut -->|Yes| TwoLetter{"Two-letter code match?"}
    CodeShortcut -->|No| Fuzzy
    TwoLetter -->|Yes| ExtractCode
    TwoLetter -->|No| Fuzzy["stationsByCountryFuzzy(country, limit)"]
    ExtractCode --> UseCode{"Non-blank code available?"}
    UseCode -->|Yes| CodeCall["Return stationsByCountry(code)"]
    UseCode -->|No| Fuzzy
    Fuzzy --> Clean["Sanitize and sort results"]
    Clean --> Done(["Returned List<Station>"])
    CodeCall --> Done
```

**Diagram sources**
- [RadioRepository.kt:86-124](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L86-L124)

**Section sources**
- [RadioRepository.kt:86-124](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L86-L124)
- [Country.kt:6-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L6-L11)
- [CountryStationsScreen.kt:81](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L81)

#### `stationsByUuids(uuids)`

The empty-list precondition prevents a request with an empty UUID parameter. When the input is non-empty, all UUIDs are joined into a single comma-separated string using `joinToString(",")`, producing one request instead of one per station. This is important for the favourites view model, which filters stored entries down to well-formed UUIDs before fetching refreshed metadata. Returned data replaces only the matching stored entries; stations without IDs fall back to locally persisted URL metadata.

**Section sources**
- [RadioRepository.kt:126-130](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L126-L130)
- [FavouritesScreen.kt:48-62](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L48-L62)

### Error-Model Propagation

The repository separates three concerns:

| Concern | Layer | Mechanism |
|---|---|---|
| Coroutine cancellation | Repository | Rethrown immediately without wrapping |
| Network failure | Retrofit / OkHttp | Becomes `IOException`, triggers next mirror |
| Server failure | Retrofit | Becomes `HttpException` with code ≥ 500, triggers next mirror |
| Client error | Retrofit | Becomes `HttpException` with code < 500, stops mirroring |
| Parsing / decoding failure | Serialization | Propagates as the underlying exception, stops mirroring |
| Exhausted mirrors | Repository | Throws captured error or `RuntimeException("Unknown error")` |

Screens are responsible for converting exceptions into user-facing state. Current patterns vary slightly but share one principle: they wrap repository calls with `runCatching` and handle success and failure separately.

- `SearchViewModel` sets `loading = false` and stores `e.message` as the visible error message.
- `FavouritesViewModel` uses `getOrElse { emptyList() }`, treating refresh failure as a no-op because locally persisted stations still contain usable stream URLs.
- Genre and country screens similarly place calls inside `runCatching`.

Screens should avoid swallowing `CancellationException` explicitly unless they intend to cancel a long-running background task. The repository already preserves it.

**Section sources**
- [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31)
- [SearchViewModel.kt:48-70](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L48-L70)
- [FavouritesScreen.kt:51-56](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L51-L56)

### Data Flow Between Layers

```mermaid
sequenceDiagram
    participant VM as "ViewModel / Screen"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Svc as "RadioBrowserService"
    participant Remote as "Radio Browser Mirror"

    VM->>Repo: searchByName(query, limit)
    Repo->>Repo: check blank query
    alt Blank query
        Repo-->>VM: emptyList()
    else Valid query
        Repo->>Client: serviceFor(mirrorBaseUrl)
        Client->>Svc: create or reuse Retrofit service
        Svc->>Remote: GET json/stations/search
        alt Success
            Remote-->>Svc: station list
            Svc-->>Repo: raw List<Station>
            Repo->>Repo: clean(sort = true)
            Repo-->>VM: sanitized list
        else Network or 5xx
            Repo->>Client: serviceFor(nextMirror)
            Client->>Svc: next mirror service
            Svc->>Remote: retry request
        else Deterministic failure
            Repo-->>VM: throw exception
        end
    end
```

**Diagram sources**
- [RadioRepository.kt:53-57](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L53-L57)
- [RadioBrowserClient.kt:37-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L37-L58)
- [RadioBrowserService.kt:10-17](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L10-L17)

## Dependency Analysis

The repository depends directly on three package-private contracts and consumes default configuration from a shared client object.

```mermaid
graph LR
    SearchVM["SearchViewModel"] -- "searchByName" --> Repo["RadioRepository"]
    FavVM["FavouritesViewModel"] -- "stationsByUuids" --> Repo
    Genres["GenresScreens"] -- "tags, stationsByTag" --> Repo
    Countries["CountryStationsScreen"] -- "stationsByCountry, stationsByCountryName" --> Repo
    Popular["PopularStationsScreen"] -- "topStations" --> Repo

    Repo --> Client["RadioBrowserClient"]
    Repo -.default arg only .-> Client
    Repo --> Service["RadioBrowserService"]
    Repo --> Models["Station, Tag, Country"]
```

**Diagram sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [Tag.kt:6-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L6-L10)
- [Country.kt:6-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L6-L11)

### Dependency Characteristics

| Dependency | Coupling Style | Test Replacement Strategy |
|---|---|---|
| Mirror URL list | Default parameter bound to `RadioBrowserClient.serverList()` | Supply custom `List<String>` |
| Service factory | Default parameter bound to `RadioBrowserClient::serviceFor` | Supply lambda returning `RadioBrowserService` |
| `RadioBrowserService` | Interface dependency used only through injection | Implement interface with controlled behavior |
| `Station`, `Tag`, `Country` | Domain data classes | Use plain data instances |
| Retrofit exceptions | Checked via `is` checks | Construct identical exception types in tests |

The repository has no global mutable state outside the default argument evaluation. All mutable behavior needed for testing is supplied through constructor parameters. This makes the retry logic easy to reason about and isolates it from Retrofit’s internal service cache.

**Section sources**
- [RadioRepository.kt:7-11](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L11)
- [RadioBrowserClient.kt:11-19](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L19)

## Performance Considerations

### Early Short-Circuit on Deterministic Errors

The `withFallback` loop stops after the first non-network, non-server-error exception. Without this rule, retrying a malformed request across four mirrors would produce four unnecessary HTTP attempts and quadruple exception processing. The rule is specifically what allows `stationsByUuids("")` and `searchByName("  ")` to become nearly instantaneous.

### Single Comma-Separated Request for UUIDs

`stationsByUuids` joins all identifiers into one request instead of iterating over them. For a favourite list containing many stations, this changes complexity from O(n) remote calls to O(1). The tradeoff is that the remote API must support comma-separated identifiers, which the service contract expresses as a single `uuids: String` parameter.

### Payload Reduction Through `sanitize`

Both `clean()` stages trim or truncate names and tags. Names are limited to 75 characters and tag payloads to 100 characters. Reducing payload size lowers memory pressure on deserialization, limits retained string allocations, and prevents oversized values from reaching rendering layers.

### Vote Order Avoids Unnecessary Re-sorting

`topStations(limit)` passes `sort = false` to `clean()`. If `clean` were changed to always sort alphabetically, rank visibility would disappear and sorting work would increase unnecessarily. Keeping the explicit toggle documents intent while avoiding redundant traversal of already-ranked data.

### Country Pipeline Minimizes Requests

The alias map is checked before fetching the full country list. Users entering `UK` or `US` therefore make one request instead of two. Only ambiguous or misspelled names trigger the larger `getCountries("", 500)` call and possibly a subsequent fuzzy endpoint.

### Deduplication Keeps List Processing Cheap

`distinctBy` operates on normalized lowercase names after `map` copying. Keeping deduplication before optional sorting guarantees that the sort step receives unique elements. The repository also retains the canonical `Station` instance, so URL and identifier fields come from the first occurrence.

**Section sources**
- [RadioRepository.kt:11-51](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L51)
- [RadioRepository.kt:59-62](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L59-L62)
- [RadioRepository.kt:86-124](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L86-L124)
- [RadioRepository.kt:126-130](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L126-L130)

## Troubleshooting Guide

### Symptom: Search Appears Instantly Empty

This occurs when the query is blank or whitespace-only. `searchByName` returns `emptyList()` without touching the network. Confirm by verifying the caller's preprocessing, since `SearchViewModel` also rejects inputs shorter than two characters before invoking the repository.

### Symptom: Mirrors Are Not Tried

Only `IOException` and `HttpException` with code ≥ 500 trigger continuation. A `4xx` response, a Retrofit encoding problem, or a parsing exception terminates mirroring immediately. To diagnose, inspect the caught exception type before it leaves the repository.

### Symptom: Coroutines Stop Abruptly

`CancellationException` escapes `withFallback` unchanged. This is intentional: coroutine cancellation must not be wrapped or swallowed, or structured concurrency will lose the cancellation signal.

### Symptom: Tags Appear Out of Expected Order

`tags()` relies on the server's `order = "stationcount"` and `reverse = true`. Do not assume repository-level alphabetical sorting applies to tags.

### Symptom: Stations Show Duplicate Names

Deduplication compares normalized lowercase names. Variants such as `" jazz fm "` and `"Jazz FM"` collapse into the first entry. Check whether the desired representative appears first in the server response when ordering matters beyond the first-occurrence rule.

### Symptom: Country Search Falls Back Unexpectedly

When the alias map, exact match, substring match, and two-letter code match all fail, the repository calls `stationsByCountryFuzzy(country, limit)`. A fuzzy result should be considered approximate; it is not guaranteed to correspond to a valid `iso_3166_1` code.

### Testing Advice Using Injected `serviceFor`

The existing test strategy demonstrates the recommended approach:

1. Create a minimal `RadioBrowserService` implementation that records invocation counts.
2. Build the repository with an indexed `servers` list and a `serviceFor` that returns the corresponding fake service.
3. Configure the fake service to throw controlled exceptions.
4. Assert:
   - Whether the next mirror was invoked.
   - Which exception propagates.
   - That cancelled operations did not continue to later mirrors.
   - That the final error is the last recorded error when all mirrors fail.
   - That vote order survives `topStations`.
   - That search results are sanitized and alphabetically sorted.
   - That duplicate names resolve to the first occurrence.
   - That blank searches perform zero network calls.
   - That the tag endpoint falls back to the path variant when the query form throws.

The `http(code)` helper shows how to construct an `HttpException` with a specific status code for server-vs-client verification. The cancellation and exhausted-mirror tests verify edge cases that cannot be reliably observed in instrumented device tests.

**Section sources**
- [RadioRepositoryTest.kt:18-40](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L18-L40)
- [RadioRepositoryTest.kt:42-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L42-L122)

## Conclusion

`RadioRepository` concentrates resiliency where it is cheapest to change. Mirror iteration is isolated behind a private algorithm, service creation is abstracted behind an injectable function, and data cleanup is expressed as small pure helpers. Screens receive stable domain collections and remain unaware of network topology, exception taxonomy, or whether a country name was translated from an alias, an exact match, a substring match, a two-letter code, or fuzzy lookup.

The design yields three measurable benefits:

- **Resilience** — transient networks and server-side failures move to the next mirror automatically.
- **Correctness** — deterministic failures stop promptly, cancellation preserves coroutine semantics, and duplicate station names resolve predictably.
- **Performance** — blank queries, empty UUIDs, alias shortcuts, single UUID requests, normalized payloads, and conditional sorting keep costs proportional to actual work rather than worst-case mirror fan-out.

Future extensions should preserve the existing separation. New endpoints belong in `RadioBrowserService`, mirror policy belongs in `withFallback`, normalization belongs in `sanitize`/`clean`, and higher-level translation logic belongs in dedicated repository methods such as `stationsByCountryName`.

## Appendices

### A. Mirror Configuration

The default server list lives in `RadioBrowserClient.servers` and includes several geographic regions. Production code obtains it through `RadioBrowserClient.serverList()`, while tests override it entirely through the repository constructor.

**Section sources**
- [RadioBrowserClient.kt:12-19](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L19)

### B. Public Contract Summary

The following table summarizes the contract that screens rely upon.

| Operation | Determines Failure Behavior | Applies Sanitization | Preserves Original Order |
|---|---|---|---|
| `searchByName` | Yes | Name 75, tags 100 | Alphabetical |
| `topStations` | Yes | Name 75, tags 100 | Vote order |
| `tags` | Yes | No | Server order |
| `stationsByTag` | Yes, with internal fallback | Name 75, tags 100 | Alphabetical |
| `stationsByCountry` | Yes | Name 75, tags 100 | Alphabetical |
| `stationsByCountryName` | Yes | Only through fuzzy branch | Alphabetical |
| `stationsByUuids` | Yes | No | Not applicable |

[No additional sources needed because this appendix summarizes previously analyzed methods.]