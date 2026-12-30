# Adding a Network Endpoint

<cite>
**Referenced Files in This Document**
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [settings.gradle.kts](file://settings.gradle.kts)
- [TESTING.md](file://docs/TESTING.md)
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
10. Appendices

## Introduction

This guide explains how to add a new network endpoint to NetRadio end-to-end, using the smallest viable commit while keeping mirror failover intact. NetRadio talks to the public Radio-Browser.info API through Retrofit with a kotlinx.serialization decoder, and every repository method is wrapped in `withFallback` so that transient server outages move to the next mirror automatically. The steps below walk through each layer in order: service interface, DTO data class, repository convenience wrapper, test coverage, and finally consumption in the UI screen. Following these rules ensures the change survives the existing `RadioRepositoryTest` suite (which asserts that a network error or a 5xx moves to the next mirror, but a 4xx does not) without needing to touch the real network.

## Project Structure

The project is a single-module Android app (`:app`) written in Kotlin, using Jetpack Compose for the UI, Retrofit + OkHttp for networking, and kotlinx.serialization for JSON decoding. The dependency graph shows the root Gradle file declaring the three build plugins applied by the module, and the module Gradle file wiring up Retrofit, the kotlinx-serialization converter, MockWebServer for unit tests, and Coroutines Test for suspend-based assertions.

```mermaid
graph TB
    Root["Root build.gradle.kts"] --> AppGradle["app/build.gradle.kts"]
    AppGradle --> DataLayer["data: RadioBrowserService, RadioRepository, RadioBrowserClient, Station/Tag/Country"]
    AppGradle --> UiLayer["ui: screens/* ViewModels and composables"]
    AppGradle --> StoreLayer["store: CacheStore, SettingsStore, StationStore"]
    AppGradle --> PlayerLayer["player/PlaybackService"]
    AppGradle --> Tests["src/test: RadioRepositoryTest, RadioBrowserClientTest, ..."]
```

**Diagram sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

### Layered responsibility map

| Layer | Package / folder | Responsibility | Relevant files |
|---|---|---|---|
| HTTP contract | `com.netradio.app.data` | Declares radio-browser.info endpoints as Retrofit interfaces | `RadioBrowserService.kt` |
| HTTP client | `com.netradio.app.data` | Configures OkHttp, the User-Agent header, JSON factory, and per-mirror Retrofit instances | `RadioBrowserClient.kt` |
| Serialisable DTOs | `com.netradio.app.data` | Plain Kotlin classes annotated with `@Serializable` mirroring the wire shape | `Station.kt`, `Tag.kt`, `Country.kt` |
| Repository | `com.netradio.app.data` | Suspense façade over multiple mirrors; centralises sanitisation, deduplication, sorting, and blank-input guards | `RadioRepository.kt` |
| Unit tests | `src/test` | JVM-only verification of fallback behaviour, JSON decoding, and repository post-processing | `RadioRepositoryTest.kt`, `RadioBrowserClientTest.kt` |
| UI | `com.netradio.app.ui.screens` | ViewModels consume the repository via coroutine scopes on `Dispatchers.IO`; composable screens render state | `PopularStationsScreen.kt`, `SearchScreen.kt`, `GenresScreens.kt` |

**Section sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:75-116](file://app/build.gradle.kts#L75-L116)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Core Components

Four collaborators are involved in every request from a screen to radio-browser.info:

- `RadioBrowserService` — a plain Retrofit interface whose methods are mapped to HTTP routes. It carries no logic.
- `RadioBrowserClient` — the singleton that owns the OkHttp client, configures the required `User-Agent` header ("NetRadio/1.0 (Android)"), installs the kotlinx-serialization converter, caches one Retrofit instance per base URL, and exposes the list of mirrors.
- `RadioRepository` — the only entry point used by ViewModels. Its `withFallback { }` block iterates mirrors and rethrows on non-transient errors. Public methods apply `.clean()` where appropriate, guard against blank inputs, and disable sorting when the remote order must be preserved.
- The serialisable DTOs — `Station`, `Tag`, `Country` — declared with `@Serializable` and `@SerialName(...)` mapping the wire field names to idiomatic Kotlin property names.

Each of these has a clear ownership boundary. A new endpoint should touch only the first four layers plus one or two ViewModels/screens if needed.

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

## Architecture Overview

The diagram below maps the runtime call chain for a request originating from a screen. Each box corresponds to a real class in the codebase; arrows show the direction of control flow.

```mermaid
sequenceDiagram
    participant Screen as "Screen ViewModel<br/>PopularStationsScreen"
    participant VM as "ViewModel.load()"
    participant Repo as "RadioRepository"
    participant Fallback as "withFallback loop"
    participant Client as "RadioBrowserClient"
    participant Retrofit as "Retrofit Service"
    participant Mirror1 as "Mirror #1 (all.api)"
    participant Mirror2 as "Mirror #2 (de1.api)"
    
    Screen->>VM: load()
    VM->>Repo: topStations(limit)
    Repo->>Fallback: withFallback { svc -> ... }
    Fallback->>Client: serviceFor(server[0])
    Fallback->>Retrofit: svc.topStations(limit)
    Retrofit->>Mirror1: GET json/stations/topvote?limit=...
    alt network error OR 5xx
        Mirror1-->>Fallback: IOException / HttpException(>=500)
        Fallback->>Client: serviceFor(server[1])
        Fallback->>Mirror2: GET json/stations/topvote?limit=...
        Mirror2-->>Fallback: 200 OK + JSON body
    else 4xx or other
        Mirror1-->>Fallback: HttpException(<500)
        Fallback-->>Repo: rethrow immediately
    end
    Fallback-->>Repo: List<Station>
    Repo->>Repo: .clean(sort=false) preserving vote order
    Repo-->>VM: List<Station>
    VM-->>Screen: UiState populated
```

**Diagram sources**
- [PopularStationsScreen.kt:46-77](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L46-L77)
- [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:14-18](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L14-L18)

## Detailed Component Analysis

### Step 1 — Declare the new endpoint in `RadioBrowserService`

The service is a single Retrofit interface. Every method is annotated with `@GET("json/...")` because radio-browser.info serves all endpoints over HTTPS GET, and parameters come from either query strings (`@Query`) or path segments (`@Path`). The existing patterns to imitate are:

| Method | Route | Parameters |
|---|---|---|
| `searchStations` | `json/stations/search` | `name` (query), `limit` (query, default 30) |
| `topStations` | `json/stations/topvote` | `limit` (query, default 30) |
| `getTags` | `json/tags` | `order`, `reverse`, `limit` (query) |
| `stationsByTag` | `json/stations/bytag` | `tag`, `limit`, `offset` (query) |
| `stationsByTagPath` | `json/stations/bytag/{tag}` | `tag` (path), `limit`, `offset` (query) |
| `stationsByCountryCode` | `json/stations/bycountrycodeexact/{countrycode}` | `countrycode` (path), `limit` (query) |
| `stationsByCountry` | `json/stations/bycountryexact/{country}` | `country` (path), `limit` (query) |
| `stationsByGeo` | `json/stations/bygeo` | `lat`, `lon`, `radius`, `limit` (query) |
| `stationsByUuid` | `json/stations/byuuid` | `uuids` (query) |
| `getCountries` | `json/countries` | `searchterm`, `limit` (query) |
| `stationsByCountryFuzzy` | `json/stations/bycountry/{country}` | `country` (path), `limit` (query) |

Choosing a route follows the rule "**declare exactly what radio-browser.info documents**": use `@GET` with a leading slash stripped, put filterable values in `@Query`, and put immutable identifiers embedded in the URL (like a country code) in `@Path`. When a value is optional in the wire protocol but you always pass it, declare a Kotlin default parameter (e.g. `limit: Int = 30`) rather than making callers repeat magic numbers.

Add the new method as a `suspend fun` returning either `List<Station>` directly or `List<YourDto>` when the response shape differs. Suspend functions are required because every caller already suspends inside `viewModelScope.launch(Dispatchers.IO)`, and Retrofit's `suspend fun` overload integrates cleanly with coroutines. Do not introduce blocking versions or `Call<T>` wrappers — they would break cancellation propagation and mirror failover.

Reference paths for imitation:

- Query-parameter style: [RadioBrowserService.kt:6-12](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L12)
- Path-parameter style: [RadioBrowserService.kt:31-36](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L31-L36)
- Multi-query style: [RadioBrowserService.kt:19-24](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L19-L24)

**Section sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

### Step 2 — Add a `@Serializable` data class for non-plain responses

Only add a new data class when the endpoint returns a shape that cannot be expressed by the existing `Station`, `Tag`, or `Country` models. Every such class lives in `com.netradio.app.data` and looks like:

- Declared as `@Serializable data class YourModel(...)`.
- All properties use nullable types or defaults to tolerate fields the API omits.
- Wire-field mapping uses `@SerialName("wire_name") val camelCaseName: T`.
- Unknown JSON keys are tolerated globally because `RadioBrowserClient.json` is configured with `ignoreUnknownKeys = true`.

The existing `Station`, `Tag`, and `Country` classes demonstrate the exact pattern; the `@SerialName` annotations in `Station.kt` (mapping `stationuuid` → `id`, `url_resolved` → `urlResolved`, etc.) show how snake_case API fields become idiomatic Kotlin names. Any new model should follow this convention so the deserialiser does not crash on renamed fields across mirrors.

Adding a data class here is part of the same smallest-viable commit as step 1: the service will not compile until the return type exists, so both files land together.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioBrowserClient.kt:22-24](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L22-L24)
- [app/build.gradle.kts:125-126](file://app/build.gradle.kts#L125-L126)

### Step 3 — Wrap the call in a repository convenience method

Every public method on `RadioRepository` follows the same contract. Study these established patterns before adding your own:

```mermaid
flowchart TD
    Entry["New suspend fun myEndpoint(param): ResultType"] --> Guard{"Blank / empty input?"}
    Guard -->|Yes| ShortCircuit["Return emptyList() (no network)"]
    Guard -->|No| Wrap["withFallback { svc -> svc.myEndpoint(param) }"]
    Wrap --> PostProcess{"Post-process list?"}
    PostProcess -->|.clean() sort=true| CleanSorted["sanitise + distinctBy(name) + sortedBy(name)"]
    PostProcess -->|.clean(sort=false)| CleanVoteOrder["sanitise + distinctBy(name) + preserve vote order"]
    PostProcess -->|No processing| ReturnResult["Return decoded value"]
    CleanSorted --> ReturnResult
    CleanVoteOrder --> ReturnResult
    ShortCircuit --> ReturnResult
```

**Diagram sources**
- [RadioRepository.kt:32-65](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L32-L65)
- [RadioRepository.kt:107-113](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L107-L113)

Rules distilled from the existing code:

1. **Wrap in `withFallback { ... }` unconditionally.** Every outbound call must go through the private helper so a single failing mirror does not surface an error to the user. See [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31).

2. **Guard blank inputs at the top of the method, before touching the network.** The `searchByName(query, ...)` implementation short-circuits on `query.isBlank()` and returns `emptyList()` — the corresponding unit test asserts `service.calls == 0`. Apply the same rule for any method taking free-text input.

3. **Apply `.clean()` after decoding, but choose `sort` correctly.**
   - Use `.clean(sort = true)` (the default) for user-facing lists where alphabetical ordering improves discoverability, e.g. `searchByName`, `stationsByTag`, `stationsByCountry`, `stationsByCountryName`.
   - Use `.clean(sort = false)` when the server order is meaningful. `topStations` is the canonical example: the endpoint returns votes-ranked stations, so re-sorting alphabetically would destroy the ranking. See [RadioRepository.kt:52-56](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L52-L56).
   - Do not call `.clean()` on non-station payloads (tags, countries); there is nothing to deduplicate or sanitise.

4. **Do not swallow exceptions yourself.** Letting Retrofit exceptions escape `withFallback` is what triggers the fallback decision. Only `CancellationException` is special-cased (see section "Error handling").

5. **Handle secondary-route fallbacks inside the lambda when a service offers both a query form and a path form.** The `stationsByTag` method tries the query-string endpoint first and, on any non-cancellation failure, calls the `bytag/{tag}` path variant. Mirror this pattern only if the underlying API genuinely offers alternate forms; otherwise leave it out.

Concrete example layout matching the objective (path references only — read them for the exact code shape):

- Service declaration pattern: [RadioBrowserService.kt:14-18](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L14-L18)
- Repository wrapper pattern: [RadioRepository.kt:44-50](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L44-L50)
- Vote-order preservation pattern: [RadioRepository.kt:52-56](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L52-L56)
- Blank-input guard pattern: [RadioRepository.kt:44-49](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L44-L49)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### Step 4 — Extend `RadioRepositoryTest` with a MockWebServer endpoint

`RadioRepositoryTest` today exercises the repository through a hand-written `FakeService` implementing `RadioBrowserService`. That fake lets tests throw specific exception types (`IOException`, `HttpException`, `CancellationException`) deterministically, which is why the mirror-failure matrix is trivial to assert. When your new method lands, extend the fake so it can trigger the new endpoint too, and add a parallel assertion for it.

For a single-assertion MockWebServer test, follow the shape of the existing client test rather than the repository test. `RadioBrowserClientTest` shows the minimum ceremony required:

1. Create a `MockWebServer` in `@Before`, `shutdown()` in `@After`.
2. `server.enqueue(MockResponse().setBody(...))` with a JSON payload matching your new DTO's wire shape.
3. Build a `RadioBrowserService` via `RadioBrowserClient.serviceFor(server.url("/").toString())` — this bypasses the real mirror list.
4. Call the new endpoint under `runTest { }` and assert on both the decoded object and `server.takeRequest()` for method/path/header checks.

If your new repository method needs fallback semantics verified off-network, add a dedicated `@Test` inside `RadioRepositoryTest` mirroring the "`network failure on one mirror moves to the next`" test: construct two `FakeService` instances that both implement the new method, throw `IOException` on the first, return a value on the second, and assert that the result comes from mirror #2 while both `calls` counters equal 1. The same recipe applies for the 5xx case; the 4xx assertion mirrors the "`client error is not retried on other mirrors`" test (assert `first.calls == 1`, `second.calls == 0`).

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [TESTING.md:9-19](file://docs/TESTING.md#L9-L19)

### Step 5 — Consume the method from the relevant screen

Screens live in `com.netradio.app.ui.screens` and pair a `@Composable` function with a `ViewModel` whose constructor injects `RadioRepository()`. Two shapes exist:

- **Eager loading** — `PopularStationsViewModel` and `GenresViewModel` expose `fun load()` that flips `loading = true`, calls a repository method inside `runCatching { ... }.onSuccess/onFailure`, and writes the outcome back into a `MutableStateFlow`. The composable triggers `load()` once from a `LaunchedEffect(Unit)`. See [PopularStationsScreen.kt:46-77](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L46-L77) and [GenresScreens.kt:42-63](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L42-L63).
- **Query-driven loading** — `SearchViewModel` (used by `SearchScreen`) receives explicit queries and submits them on user action, showing a progress bar during flight and an inline error text on failure. See [SearchScreen.kt:35-99](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L35-L99).

Whichever shape fits your feature, do not call `RadioBrowserService` from a screen — that would bypass `withFallback`. Always go through the new `RadioRepository` method, and let the ViewModel convert the resulting list or error into UI state. If your endpoint returns pagination metadata, follow the `TagStationsViewModel.loadMore()` pattern ([GenresScreens.kt:132-159](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L132-L159)), which accumulates results, tracks an offset, and toggles `hasMore` based on the returned page size.

**Section sources**
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [GenresScreens.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L200)

## Dependency Analysis

The following diagram shows the static import relationships among the components involved in a new endpoint. It is deliberately scoped to the data layer and its direct consumers.

```mermaid
classDiagram
    class RadioBrowserService {
        <<interface>>
        +searchStations(name, limit) List~Station~
        +topStations(limit) List~Station~
        +getTags(order, reverse, limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByTagPath(tag, limit, offset) List~Station~
        +stationsByCountryCode(code, limit) List~Station~
        +stationsByCountry(country, limit) List~Station~
        +stationsByGeo(lat, lon, radius, limit) List~Station~
        +stationsByUuid(uuids) List~Station~
        +getCountries(searchterm, limit) List~Country~
        +stationsByCountryFuzzy(country, limit) List~Station~
    }
    class RadioBrowserClient {
        +servers : List~String~
        +service : RadioBrowserService
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }
    class RadioRepository {
        +withFallback(block) T
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(countryCode, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }
    class Station {
        +id String?
        +name String?
        +urlResolved String?
        +favouriteKey() String?
    }
    class Tag {
        +name String?
        +stationCount Int?
    }
    class Country {
        +name String
        +code String?
        +stationCount Int
    }
    class PopularStationsViewModel {
        +load() void
        +ui StateFlow
    }
    class GenresViewModel {
        +load() void
        +ui StateFlow
    }

    RadioRepository --> RadioBrowserClient : "obtains services"
    RadioRepository --> RadioBrowserService : "invokes"
    RadioBrowserClient --> RadioBrowserService : "creates via Retrofit"
    RadioBrowserService --> Station : "returns"
    RadioBrowserService --> Tag : "returns"
    RadioBrowserService --> Country : "returns"
    PopularStationsViewModel --> RadioRepository : "uses"
    GenresViewModel --> RadioRepository : "uses"
    Station ..> Tag : "coexists in data package"
```

**Diagram sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [PopularStationsScreen.kt:46-77](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L46-L77)
- [GenresScreens.kt:42-63](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L42-L63)

Key dependency observations:

- `RadioBrowserClient` is the sole owner of `OkHttpClient` and the `Retrofit.Builder`, and caches one service per base URL in a `ConcurrentHashMap`. New endpoints inherit User-Agent injection and Basic HTTP logging for debug builds without any extra work.
- `RadioRepository` has no direct knowledge of specific base URLs. Mirrors are injected via constructor parameters (`servers` and `serviceFor`), which is what makes `RadioRepositoryTest` able to install deterministic fakes. Preserve this injectability; never hard-code a mirror list inside `RadioRepository`.
- The `RadioBrowserService` interface is the single source of truth for endpoint URLs and query parameter names. Screens must never reference it directly.

**Section sources**
- [RadioBrowserClient.kt:38-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L38-L58)
- [RadioRepository.kt:7-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L31)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Performance Considerations

- **Suspend everywhere.** Retrofit `suspend fun` calls run on a background dispatcher via OkHttp's executor, so calling them from `viewModelScope.launch(Dispatchers.IO)` never blocks the main thread. Never add `GlobalScope` or Java threads around the repository.
- **Per-mirror service cache.** `RadioBrowserClient.services` memoises Retrofit instances keyed by base URL, so switching mirrors inside a `withFallback` loop costs only a hash lookup and a possible lazy construction. No performance penalty for failover.
- **Debug-only HTTP logging.** `HttpLoggingInterceptor.Level.BASIC` is installed only when `BuildConfig.DEBUG` is true. In release builds, headers still carry the required User-Agent but no verbose log lines leak into production logs.
- **JSON parsing overhead.** `Json { ignoreUnknownKeys = true }` is cheap enough for station pages; prefer paging parameters (`limit` ≤ 100) over fetching huge pages so decoding stays fast and memory bounded.
- **`.clean()` cost.** Sanitising and de-duplicating a list is O(n) per call; keep it in the repository so callers get pre-normalised data. For very large lists consider moving the pipeline behind `Dispatchers.Default` — but note that the current tests assume synchronous, in-coroutine transformation, so introducing dispatchers changes the test surface.

## Troubleshooting Guide

### Error-handling contract of `withFallback`

The private helper is the entire failover mechanism. Understanding its branches prevents accidental regressions:

| Exception thrown by the service | Behaviour inside `withFallback` | Caller sees |
|---|---|---|
| `IOException` (DNS failure, connection refused, TLS handshake failure) | Retried on the next mirror; recorded as `lastError` | Value from a working mirror, or the final `IOException` if all mirrors fail |
| `HttpException` with status ≥ 500 | Retried on the next mirror | Value from a working mirror, or the final `HttpException` |
| `HttpException` with status < 500 (4xx) | Loop stops immediately | The original `HttpException` propagates to the caller |
| Any other `Exception` (decoding errors, programming bugs) | Loop stops immediately — those failures would repeat identically on every mirror | The original exception |
| `CancellationException` | Rethrown untouched, without touching `lastError` or advancing the loop | Cancellation propagates so `Job.cancel()` and ViewModel teardown remain cooperative |

Why `CancellationException` is explicitly rethrown: Kotlin coroutines use it as a signal that the enclosing job was cancelled. Swallowing it would keep the loop alive and try the remaining mirrors, leaking work after the UI has moved on. The `catch (e: CancellationException) { throw e }` branch appears both in `withFallback` itself and inside the `stationsByTag` secondary-route retry, and the "`cancellation is not swallowed or retried`" unit test locks that contract in place.

What the caller sees when **every** mirror fails: `withFallback` exits the `for` loop normally and throws the last recorded exception (or a `RuntimeException("Unknown error")` if none were recorded). The `last error is reported when every mirror fails` test verifies that the final `IOException` from the last mirror reaches the caller verbatim — important because ViewModels display `it.message` inside their error state.

A concrete worked example, walking through the whole commit sequence and asserting a single outcome via MockWebServer, lives alongside the existing tests. Reference points:

- Service declaration to add: [RadioBrowserService.kt:14-18](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L14-L18)
- Wrapper to add: [RadioRepository.kt:44-50](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L44-L50)
- Fallback loop to study: [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31)
- Existing mirror-failure assertion templates: [RadioRepositoryTest.kt:51-79](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L51-L79)
- Single-assertion MockWebServer template: [RadioBrowserClientTest.kt:27-45](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L27-L45)

**Section sources**
- [RadioRepository.kt:11-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L31)
- [RadioRepository.kt:66-78](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L66-L78)
- [RadioRepositoryTest.kt:31-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L31-L122)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)

## Verification Steps

Run these in order from the repository root. Everything above depends on the first step succeeding.

1. **Unit tests (offline)**  
   ```text
   ./gradlew testDebugUnitTest
   ```
   Expect success in JVM mode with no network access. Your new test cases in `RadioRepositoryTest` — the "moves to next mirror on network error", "does not retry on 4xx", and "cancellation propagates" variants — must appear in the report. If a new test hits the real API, the run will fail because sandboxed CI environments block network.

2. **Real traffic confirmation (debug build)**  
   Install a debug APK, navigate to the screen exercising the new endpoint, and confirm in Logcat that requests originate from `RadioBrowserClient`'s interceptor with the expected `User-Agent: NetRadio/1.0 (Android)` header, correct path, and JSON response bodies. Debug builds enable `HttpLoggingInterceptor.Level.BASIC`, so each attempt prints the method, URL, and status line — enough to confirm that failover kicks in when a mirror is unreachable and that the retry actually reaches a healthy mirror.

3. **Manual regression sweep (before release)**  
   Follow the manual pass described in `TESTING.md`: Popular keeps vote order, Genres load stations, Country lists stations, and Search returns results. A change to `RadioRepository` should not visibly alter any of these flows because the fallback contract is unchanged.

**Section sources**
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)
- [app/build.gradle.kts:127-128](file://app/build.gradle.kts#L127-L128)
- [RadioBrowserClient.kt:33-42](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L33-L42)

## Conclusion

Adding a new endpoint to NetRadio is a five-step exercise that stays within the smallest possible diff: declare a `suspend fun` on `RadioBrowserService`, optionally add a `@Serializable` DTO in `com.netradio.app.data`, wrap it in a `RadioRepository` method guarded by blank-input checks and routed through `withFallback`, extend `RadioRepositoryTest` with a MockWebServer-backed assertion, and consume it from a ViewModel on `Dispatchers.IO`. The fallback contract already covers every realistic failure mode — network errors and 5xx responses advance to the next mirror, 4xx responses and cancellation propagate straight through, and a total outage surfaces the last recorded exception. By respecting the boundaries laid out above, a contributor can ship a new endpoint without destabilising the mirror failover that keeps NetRadio usable when any single radio-browser.info node goes down.