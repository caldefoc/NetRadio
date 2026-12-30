# Client, Repository & Station Identity Tests

<cite>
**Referenced Files in This Document**
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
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

This document describes the JVM unit tests located under `app/src/test/java/com/netradio/app/data`. Three test classes verify the data layer's identity resolution, Retrofit client wiring, and mirror-failover repository logic:

- **`StationTest`** — verifies the stable identity function `favouriteKey()` used to deduplicate favourite and recents entries.
- **`RadioBrowserClientTest`** — uses an in-process `MockWebServer` to assert that requests carry the required `User-Agent`, hit the correct endpoint, and decode JSON fields including unknown ones without deserialisation failure. It also proves that a per-base Retrofit instance is cached.
- **`RadioRepositoryTest`** — defines an inner `FakeService` implementing every `RadioBrowserService` method and drives a `RadioRepository` with two mirrored factories. It exhaustively exercises network-failure failover, client-error short-circuiting, cancellation propagation, error reporting, list cleaning (sanitise, sort, dedupe), blank-query short-circuiting, and the tag-query path fallback.

The tests are deliberately free of Android dependencies: they compile and run on plain Kotlin/JVM via the Gradle `testDebugUnitTest` task, using only OkHttp `MockWebServer`, Retrofit types, Kotlin Coroutines `runTest`, and JUnit 4 annotations.

## Project Structure

The data-layer package sits alongside the UI and playback layers. The test sources mirror the main source layout one level down:

```mermaid
graph TB
    subgraph "app/src/main/java/com/netradio/app/data"
        StationKt["Station.kt"]
        ServiceKt["RadioBrowserService.kt"]
        ClientKt["RadioBrowserClient.kt"]
        RepoKt["RadioRepository.kt"]
        CountryKt["Country.kt"]
        TagKt["Tag.kt"]
    end

    subgraph "app/src/test/java/com/netradio/app/data"
        StationTestKt["StationTest.kt"]
        ClientTestKt["RadioBrowserClientTest.kt"]
        RepoTestKt["RadioRepositoryTest.kt"]
    end

    StationTestKt --> StationKt
    ClientTestKt --> ServiceKt
    ClientTestKt --> ClientKt
    RepoTestKt --> ServiceKt
    RepoTestKt --> RepoKt
    RepoKt --> ClientKt
    ClientKt --> ServiceKt
    RepoKt --> StationKt
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

**Section sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Core Components

### Station Identity Resolution

The `Station` data class maps RadioBrowser JSON fields (e.g. `stationuuid`, `url_resolved`) using KotlinX Serialization `@SerialName` annotations. The extension function `favouriteKey()` builds the stable identity by chaining `id`, `name`, `urlResolved`, then raw `url`, falling back to `null` when none exist. This chain is what makes favourites and recents durable across app launches even when the remote UUID is missing.

`StationTest` asserts both halves of this contract:

| Test | What it verifies | Expected outcome |
|---|---|---|
| `favourite key prefers the directory uuid` | When `id` is present, it wins over everything else | `"uuid"` equals `station.favouriteKey()` |
| `favourite key falls back to name then urls` | Priority chain when lower-priority fields are absent | `Station(name=..., url=...)` → `"Name"`; `Station(url=..., urlResolved=...)` → `"https://resolved"`; `Station(url=...)` → `"https://stream"`; empty `Station()` → `null` |

The null-return branch is an explicit assertion against `Station().favouriteKey() == null`, guaranteeing that an entirely empty station does not crash callers that use the key for map lookups.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)

### MockWebServer-Based Client Test

`RadioBrowserClientTest` sets up an in-process HTTP server inside `@Before` / `@After` so each test gets a fresh endpoint. It enqueues a single JSON array body that includes an intentionally unknown field (`"unknown":true`) — this confirms that `RadioBrowserClient.json.ignoreUnknownKeys = true` prevents deserialisation failures when the server evolves its schema.

The test decodes `service.topStations(limit = 5)` and then inspects the captured `okhttp3.mockwebserver.MockResponse` request to assert:

- `method == "GET"`
- `path == "/json/stations/topvote?limit=5"`
- `header("User-Agent") == "NetRadio/10 (Android)"`

It further asserts decoded fields: `station.id == "abc"` and `station.urlResolved == "https://stream"`. A second test calls `serviceFor(base)` twice and asserts reference equality (`===`), proving the `ConcurrentHashMap<String, RadioBrowserService>` cache keyed by base URL returns the same Retrofit instance.

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

### FakeService and Repository Failover

`RadioRepositoryTest` declares a private inner `FakeService : RadioBrowserService` whose constructor receives a `behaviour: suspend () -> List<Station>`. Every implementation delegates to that behaviour and increments a shared `calls` counter before returning. Methods that are never invoked by the exercised code paths return `emptyList()` so they remain type-correct without no-op counters.

A companion helper `http(code)` wraps an `HttpException(Response.error(code, ...))` so tests can simulate permissive or authoritative server-side errors without touching the network.

The factory `repository(vararg services: FakeService)` builds a `RadioRepository` where:

- `servers` is derived from the index of each supplied service, producing URLs like `https://mirror0.example/` and `https://mirror1.example/`.
- `serviceFor` strips the `https://mirror` prefix and `.example/` suffix, parses the remaining integer as an index, and looks up the corresponding `FakeService`.

This mirrors the real `RadioBrowserClient.serverList()` pattern but lets tests control which mirror responds how.

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Architecture Overview

The data layer composes three collaborators, and the tests cover each boundary:

```mermaid
classDiagram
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
        -List~String~ servers
        -Json json
        -OkHttpClient client
        -ConcurrentHashMap~String, RadioBrowserService~ services
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }

    class RadioRepository {
        -List~String~ servers
        -serviceFor(String) RadioBrowserService
        +withFallback(block) T
        +sanitize(maxLength) String?
        +clean(sort) List~Station~
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(countryCode, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class FakeService {
        -behaviour : suspend () -> List~Station~
        +calls : Int
    }

    Station <.. RadioRepository : "produces"
    RadioBrowserClient --> RadioBrowserService : "creates"
    RadioRepository --> RadioBrowserService : "delegates"
    RadioRepository --> Station : "filters/cleans"
    FakeService ..|> RadioBrowserService : "implements"
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Detailed Component Analysis

### StationTest

`StationTest` is the smallest test in the package and focuses purely on the deterministic identity function. It uses no mocks and no coroutines, making it extremely fast and deterministic.

```mermaid
flowchart TD
    Start(["favouriteKey() called"]) --> HasId{"id is non-null?"}
    HasId -->|Yes| ReturnId["return id"]
    HasId -->|No| HasName{"name is non-null?"}
    HasName -->|Yes| ReturnName["return name"]
    HasName -->|No| HasResolved{"urlResolved is non-null?"}
    HasResolved -->|Yes| ReturnResolved["return urlResolved"]
    HasResolved -->|No| HasUrl{"url is non-null?"}
    HasUrl -->|Yes| ReturnUrl["return url"]
    HasUrl -->|No| ReturnNull["return null"]
```

**Diagram sources**
- [Station.kt:20-21](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L21)

The test cases map onto each branch:

1. `uuid wins first` — constructs `Station(id = "uuid", name = "Name", url = "https://stream")` and asserts `"uuid"`.
2. `falls back to name` — `Station(name = "Name", url = "https://stream")` yields `"Name"`.
3. `falls back to urlResolved` — `Station(url = "https://stream", urlResolved = "https://resolved")` yields `"https://resolved"`.
4. `falls back to raw url` — `Station(url = "https://stream")` yields `"https://stream"`.
5. `null fallback on empty station` — `Station().favouriteKey()` asserts `null`.

**Section sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### RadioBrowserClientTest

This test demonstrates the canonical in-process HTTP testing pattern for a Retrofit-backed client.

```mermaid
sequenceDiagram
    participant Test as "RadioBrowserClientTest"
    participant Server as "MockWebServer"
    participant Client as "RadioBrowserClient"
    participant Retrofit as "Retrofit instance"
    participant Svc as "RadioBrowserService"

    Test->>Server: start()
    Test->>Server: enqueue(MockResponse{...})
    Test->>Client: serviceFor(server.url("/").toString())
    Client->>Client: services.getOrPut(base)
    Client->>Retrofit: build().create(RadioBrowserService)
    Retrofit-->>Client: Svc instance
    Client-->>Test: Svc
    Test->>Svc: topStations(limit = 5)
    Svc->>Server: GET /json/stations/topvote?limit=5<br/>User-Agent: NetRadio/1.0 (Android)
    Server-->>Svc: [{"stationuuid":"abc","name":"Test Radio",...}]
    Svc-->>Test: Station(id="abc", urlResolved="https://stream")
    Test->>Server: takeRequest()
    Test->>Test: assert method, path, header, fields
    Test->>Client: serviceFor(base) again
    Client-->>Test: same instance (===)
```

**Diagram sources**
- [RadioBrowserClientTest.kt:19-47](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L19-L47)
- [RadioBrowserClient.kt:30-56](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L30-L56)

Key design points validated:

- **Lifecycle**: `MockWebServer.start()` in `@Before` and `shutdown()` in `@After` ensure isolation between tests.
- **Unknown keys**: The enqueued payload contains `"unknown":true`, which would break strict JSON decoding if `ignoreUnknownKeys` were not set. This is a deliberate guard against future schema drift.
- **Header injection**: The `User-Agent` header is added by an OkHttp interceptor attached to the shared `OkHttpClient`, which the test reads back via `request.getHeader("User-Agent")`.
- **Caching contract**: `serviceFor` uses `ConcurrentHashMap.getOrPut`, so repeated calls with the same base URL must return the identical Retrofit instance. The `assertTrue(... === ...)` assertion encodes this requirement directly.

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

### RadioRepositoryTest

`RadioRepositoryTest` is the richest test class. It verifies the full `withFallback` strategy surface plus the list-cleaning pipeline.

#### Helper and Fixture Strategy

| Fixture / Helper | Purpose |
|---|---|
| `FakeService(behaviour)` | Implements all 11 `RadioBrowserService` methods; `searchStations`, `topStations`, `stationsByTag`, and `stationsByTagPath` delegate to `behaviour()` and increment `calls`; other methods return `emptyList()`. |
| `http(code)` | Constructs `HttpException(Response.error(code, ""))` for simulating server-side vs. client-side errors. |
| `repository(services)` | Builds `RadioRepository(servers = ["https://mirror0.example/", "https://mirror1.example/"], serviceFor = { base -> services[...] })`, where the index is extracted by stripping the `https://mirror` prefix and `.example/` suffix. |
| `station(name, votes)` | Convenience builder producing a `Station` with matching `id`, `name`, and `url`. |

#### Mirror Selection Algorithm

```mermaid
flowchart TD
    Start(["withFallback(block)"]) --> LoopStart["Iterate mirrors in order"]
    LoopStart --> CallSvc["svc = serviceFor(base)"]
    CallSvc --> TryBlock["Try block(svc)"]
    TryBlock --> Cancellation{"CancellationException?"}
    Cancellation -->|Yes| ThrowCancel["Throw upward immediately"]
    Cancellation -->|No| CatchAny{"Any Exception?"}
    CatchAny -->|No| ReturnResult["Return result"]
    CatchAny -->|Yes| RecordError["lastError = e"]
    RecordError --> IsNetwork{"IOException?"}
    IsNetwork -->|Yes| NextMirror["Continue to next mirror"]
    IsNetwork -->|No| IsServerError{"HttpException >= 500?"}
    IsServerError -->|Yes| NextMirror
    IsServerError -->|No| Break["Break loop (client error)"]
    NextMirror --> LoopStart
    Break --> Done{"More mirrors?"}
    Done -->|Yes| LoopStart
    Done -->|No| Rethrow["Throw lastError or RuntimeException"]
```

**Diagram sources**
- [RadioRepository.kt:12-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L12-L29)

#### Test Enumeration

| Test | Setup | Assertion |
|---|---|---|
| `network failure on one mirror moves to the next` | `first` throws `IOException`; `second` returns one station. | Result name is `"Second"`; `first.calls == 1`; `second.calls == 1`. Both mirrors touched exactly once. |
| `server error on one mirror moves to the next` | `first` throws `http(503)`; `second` returns one station. | Single result has name `"Second"`. |
| `client error is not retried on other mirrors` | `first` throws `http(400)`; `second` returns one station. | Throws `HttpException`; `first.calls == 1`; `second.calls == 0`. |
| `cancellation is not swallowed or retried` | `first` throws `CancellationException`; `second` returns one station. | Throws `CancellationException`; `second.calls == 0`. |
| `last error is reported when every mirror fails` | `first` throws `IOException("a")`; `second` throws `IOException("b")`. | `IOException.message == "b"`. |
| `top stations keep vote order` | `service` returns `[Zeta, Alpha, Mid]`. | Order preserved: `["Zeta", "Alpha", "Mid"]` (no alphabetical re-sort). |
| `search results are sorted and sanitised` | Returns `["#Zeta Radio", "-Alpha"]`. | Names become `["Alpha", "Zeta Radio"]` after leading punctuation stripping + sorting. |
| `a station listed once per stream appears once, keeping the first entry` | Returns two stations sharing URL `"u"` plus a distinct `"Other"` station. | Names `["Jazz FM", "Other"]`; IDs `["a", "c"]` — duplicate collapsed, first entry kept. |
| `blank search does not touch the network` | Service would return `["X"]` if called. | `searchByName("   ")` is empty AND `service.calls == 0`. |
| `by-tag query falls back to the path form` | Delegation object throws `IOException("query form rejected")`; `stationsByTagPath` returns `[station("Path")]`. | `stationsByTag("jazz")` returns `["Path"]`. |

#### List-Cleaning Pipeline

Two private methods drive the post-processing asserted by the last four tests above:

- `sanitize(maxLength)` — drops leading non-letter-or-digit characters (`#`, `-`, spaces), trims, then clamps length at `maxLength` (used as 75 for `name` and 100 for `tags`).
- `clean(sort)` — maps each station to a copy with sanitized `name`/`tags`, applies `distinctBy { name?.trim()?.lowercase() }`, then optionally sorts alphabetically unless `sort = false`.

`topStations` explicitly passes `sort = false` because the upstream server returns stations already ranked by vote count, while `searchByName` and the tag/country flows pass the default `sort = true`.

```mermaid
flowchart TD
    Input(["Raw station list"]) --> Sanitize["map { name.sanitize(75)<br/>tags.sanitize(100) }"]
    Sanitize --> Dedupe["distinctBy { name.trim().lowercase() }"]
    Dedupe --> SortCheck{"sort flag?"}
    SortCheck -->|true| Alphabetical["sortedBy { name }"]
    SortCheck -->|false| KeepOrder["keep server order"]
    Alphabetical --> Output(["Cleaned list"])
    KeepOrder --> Output
```

**Diagram sources**
- [RadioRepository.kt:31-55](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L31-L55)

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Dependency Analysis

The tests exercise several dependency boundaries. The diagram below shows the test-to-source graph and where each boundary is guarded.

```mermaid
graph LR
    StationTest["StationTest"] --> StationKt["Station.kt"]
    ClientTest["RadioBrowserClientTest"] --> ClientKt["RadioBrowserClient.kt"]
    ClientTest --> ServiceKt["RadioBrowserService.kt"]
    RepoTest["RadioRepositoryTest"] --> RepoKt["RadioRepository.kt"]
    RepoTest --> ServiceKt
    RepoKt --> ClientKt
    ClientKt --> ServiceKt
    RepoKt --> StationKt
```

**Diagram sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### Coupling and Cohesion Notes

- **Tight coupling within `FakeService`** — All 11 interface methods are implemented in one class, which keeps the fixture small and self-contained. The unused-method stubs returning `emptyList()` add ~80 bytes of dead code but avoid a much larger interface split; cohesion stays high because the class represents a single test double.
- **Loose coupling at the boundary** — `RadioRepository` accepts `serviceFor: (String) -> RadioBrowserService`, so the test injects a completely different implementation than the production `RadioBrowserClient::serviceFor`. This is the seam the tests rely on.
- **No circular dependencies** — `Station` depends only on `kotlinx.serialization`; `RadioBrowserService` depends only on Retrofit annotations; `RadioBrowserClient` depends on `RadioBrowserService`; `RadioRepository` depends on both. No cycles exist.
- **External integrations tested** — `MockWebServer` stands in for the HTTP transport; `build.gradle.kts` supplies the `org.jetbrains.kotlinx:kotlinx-coroutines-test` dependency used by `runTest`.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

## Performance Considerations

- **`StationTest` is O(1)** — constant-time string comparison with no allocations beyond the constructed objects. It runs virtually instantly and is suitable to be embedded in any test suite profile.
- **`RadioBrowserClientTest` is O(1)** — single synchronous request/response cycle inside a single coroutine scope. `MockWebServer` adds negligible overhead compared to a real network call.
- **`RadioRepositoryTest` is O(n × m)** where n is the number of mirrors and m is the cost of a single call. Because `FakeService` is in-process, the effective cost is dominated by object construction, and the 10–11 mirror permutations remain far below the typical 5-second test timeout.
- **Caching correctness matters more than speed here** — the `===` assertion in `RadioBrowserClientTest` guards against unbounded Retrofit instance creation, which would leak OkHttpClient threads and connection pools. Adding a new mirror should not accidentally bypass `getOrPut`.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common failure modes and their likely causes

| Symptom | Likely cause | Fix |
|---|---|---|
| `assertThrows` reports `AssertionError` instead of the expected exception | The wrapped call ran outside a coroutines test context, so `CancellationException` was swallowed by `runBlocking` semantics. | Use `kotlinx.coroutines.test.runTest` or explicitly wrap with `kotlinx.coroutines.runBlocking` as the tests do. |
| `Unexpected request method: POST` | The Retrofit annotation changed or the client is not being created against the injected base URL. | Confirm `serviceFor` received the exact base URL returned by `server.url("/")`. |
| `Unknown key ignored` warning floods logs | `ignoreUnknownKeys` is missing from the `Json` config. | Ensure `RadioBrowserClient.json` sets `ignoreUnknownKeys = true`. |
| `AssertionError: expected:<1> but was:<0>` on the second mirror | A client error (HTTP < 500) broke the fallback loop early. This is intentional behavior verified by `client error is not retried on other mirrors`. | Verify the thrown code is genuinely `< 500`; otherwise change the expectation. |
| `NullPointerException` on `station.name` | A station arrived through a code path that bypasses `clean()` (which sanitises and dedupes). | Route the flow through `clean()` or sanitize manually. |
| Mirror-order regression after adding a mirror | New mirror inserted at the wrong index in the `servers` list, shifting the numeric extraction in `repository(...)`. | Always append mirrors to the end and update the mirror-count assertions accordingly. |

### Verification commands

The tests under this package execute via the standard Gradle single-test filter. Run them individually or together:

```bash
# Station identity resolution
./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.StationTest'

# Retrofit client identity and request shape
./gradlew :app:testDebugUnitTest --tests '*RadioBrowserClientTest*'

# Repository failover, cleaning, and fallback
./gradlew :app:testDebugUnitTest --tests '*RadioRepositoryTest*'

# All tests in the package
./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.*'
```

Report output is produced at:

```
app/build/reports/tests/testDebugUnitTest/classes/
```

Inspect individual test classes under:

```
app/build/reports/tests/testDebugUnitTest/classes/com/netradio/app/data/
```

**Section sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Conclusion

These three test classes form a layered safety net for the data layer:

- **`StationTest`** guarantees that the stability-critical `favouriteKey()` identity chain behaves deterministically in every branch, including the edge case where a station has no fields at all.
- **`RadioBrowserClientTest`** locks in the HTTP contract: the correct endpoint, the mandated `User-Agent`, tolerance for unknown JSON keys, correct field mapping, and the per-base Retrofit instance cache.
- **`RadioRepositoryTest`** is the most valuable in terms of behavioural coverage: it proves failover semantics (network/server errors advance, client errors stop), preserves cancellation signals, reports the last error, and validates the sanitise/sort/dedupe pipeline plus the blank-query shortcut and the tag-query path fallback.

The recurring pattern is consistent and worth preserving: inject a fake `RadioBrowserService` through the `serviceFor` constructor parameter rather than constructing real clients, assert on resulting list state rather than timing-dependent behaviour, and mirror existing mirror-count assertions so that failover regressions cannot silently return.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Appendix A: Test Command Quick Reference

| Goal | Command |
|---|---|
| Run all tests in `data` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.*'` |
| Run `StationTest` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.StationTest'` |
| Run `RadioBrowserClientTest` | `./gradlew :app:testDebugUnitTest --tests '*RadioBrowserClientTest*'` |
| Run `RadioRepositoryTest` | `./gradlew :app:testDebugUnitTest --tests '*RadioRepositoryTest*'` |
| View HTML report | Open `app/build/reports/tests/testDebugUnitTest/index.html` |

### Appendix B: Adding a New Repository Test

Follow these steps to keep `RadioRepositoryTest` maintainable and hermetic:

1. **Add a `FakeService` entry** to the `services` vararg passed to `repository(...)`. Its position determines the mirror index produced by the `https://mirror<n>.example/` convention.
2. **Choose the behaviour** — throw an `IOException` for transient/network failures, `http(5xx)` for server errors, `http(< 500)` for client errors, or return a `List<Station>` for success.
3. **Assert on outcomes** — prefer list-state assertions (names, IDs, counts) over timing checks. If you need to prove failover, assert `first.calls` and `second.calls` explicitly.
4. **Mirror-count assertions** — whenever you add a mirror permutation, add matching `calls` assertions so that a future refactor cannot silently skip a mirror.
5. **Keep blank-input shortcuts** — if your new code path short-circuits on blank input, add a `service.calls == 0` assertion alongside an emptiness check.
6. **Use `runTest`** — wrap async behaviour in `runTest` to avoid accidental `CancellationException` swallowing.

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)