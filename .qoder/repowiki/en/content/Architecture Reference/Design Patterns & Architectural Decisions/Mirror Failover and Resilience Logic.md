# Mirror Failover and Resilience Logic

<cite>
**Referenced Files in This Document**
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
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

This document explains the **mirror failover algorithm** implemented in `RadioRepository.withFallback`, which powers resilient discovery against the distributed radio-browser.info API. The radio-browser.info network consists of many community-hosted mirrors, each an independent replica of the same dataset. Because mirrors can independently go offline, serve 5xx responses, or return malformed payloads, a strategy that calls only a single server would leave a non-trivial fraction of users unable to browse stations, tags, countries, or search results at cold start.

The algorithm solves this by attempting each configured mirror in order until one call succeeds, while short-circuiting early when the failure is clearly *client-side* (invalid parameters, a non-retryable HTTP code, or a decode error) so that the real cause surfaces quickly instead of wasting time on subsequent mirrors.

Key design goals:

- **Resilience**: transparently recover from transient network or server failures.
- **Clarity**: client errors are not hidden behind a cascade of retries.
- **Transparency**: the last encountered error is preserved so callers can render a meaningful message.
- **Configurability**: mirrors are declared in one place; adding a new mirror requires no repository changes.

[No sources needed since this section provides a high-level overview]

## Project Structure

The failover logic lives entirely in the `data` package, split across four collaborators:

| File | Responsibility |
| --- | --- |
| `RadioRepository.kt` | Public data access layer; owns the failover loop in `withFallback`. |
| `RadioBrowserClient.kt` | Defines `servers` (the ordered list), constructs OkHttp/Retrofit clients, caches Retrofit services per base URL. |
| `RadioBrowserService.kt` | Retrofit interface declaring every JSON endpoint. |
| `Station.kt`, `Country.kt`, `Tag.kt` | `kotlinx.serialization` models consumed by the service. |

Supporting tests live under `src/test`: `RadioRepositoryTest.kt` validates every failover branch, and `RadioBrowserClientTest.kt` validates the OkHttp client (User-Agent header, JSON decoding, service instance reuse).

```mermaid
graph TB
    subgraph "Data Layer"
        Repo["RadioRepository<br/>withFallback loop"]
        Client["RadioBrowserClient<br/>servers + Retrofit builder"]
        Service["RadioBrowserService<br/>Retrofit interface"]
        Models["Station / Country / Tag<br/>kotlinx serialization"]
    end

    subgraph "Network"
        OkHttp["OkHttpClient<br/>User-Agent interceptor + debug logging"]
        Mirrors["radio-browser.info mirrors<br/>all.api / de1 / nl1 / at1"]
    end

    Repo --> Client
    Repo --> Models
    Client --> OkHttp
    OkHttp --> Mirrors
    Client --> Service
    Service --> Models
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

## Core Components

### RadioRepository — the failover owner

`RadioRepository` is constructed with two parameters:

- `servers: List<String>` — defaults to `RadioBrowserClient.serverList()`, giving the ordered mirror list.
- `serviceFor: (String) -> RadioBrowserService` — defaults to `RadioBrowserClient::serviceFor`, allowing tests to inject fake services.

Every public query method (`searchByName`, `topStations`, `tags`, `stationsByTag`, `stationsByCountry`, etc.) delegates to the generic private helper `withFallback { ... }`, passing a lambda that invokes exactly one service method.

`withFallback` is the heart of the resilience policy. Its behaviour is:

1. Declare `lastError: Exception? = null` to remember the most recent failure.
2. Iterate over each `base` URL in `servers`.
3. Create (or reuse) a `RadioBrowserService` for that base URL via `serviceFor(base)`.
4. Try executing `block(svc)`. On success, return immediately — this is the **short-circuit on success**.
5. If any `Exception` is caught:
   - Record it into `lastError`.
   - Classify it as `isNetwork = e is IOException` or `isServerError = e is HttpException && e.code() >= 500`.
   - If **neither** condition holds, `break` out of the loop — this is the **short-circuit on deterministic client failures**.
6. After exhausting mirrors, throw `lastError ?: RuntimeException("Unknown error")`.

Note that `CancellationException` is explicitly re-thrown before the catch-all, so coroutine cancellation propagates correctly and never triggers a retry.

#### Supporting helpers

- `String?.sanitize(maxLength)` strips leading non-alphanumeric characters and trims, clamping length. Used by `clean()` to normalise station names and tag lists.
- `List<Station>.clean(sort)` deduplicates by lowercased trimmed name (keeping the first entry) and optionally sorts alphabetically. Called for search, country, and UUID queries.
- `stationsByTag(tag, limit, offset)` performs its own inner try/catch: if the standard `@Query`-based `stationsByTag` throws, it falls back to `stationsByTagPath` — a different endpoint shape used when some mirrors reject the `tag=` query parameter.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### RadioBrowserClient — configuration and service factory

`RadioBrowserClient` is a Kotlin `object` holding global state:

- `private val servers` — the ordered list of base URLs, currently four mirrors: `https://all.api.radio-browser.info/`, `de1`, `nl1`, and `at1`.
- `private val json` — a `Json` parser with `ignoreUnknownKeys = true`, which makes unknown fields harmless instead of throwing decode exceptions.
- `private val client: OkHttpClient` — lazily built with a custom `User-Agent` header interceptor (`NetRadio/1.0 (Android)`) and, when `BuildConfig.DEBUG` is true, an `HttpLoggingInterceptor` at `Level.BASIC` for debugging.
- `private val services: ConcurrentHashMap<String, RadioBrowserService>` — caches one Retrofit service per base URL, keyed by URL string.
- `val service: RadioBrowserService` — convenience property returning the service bound to the first mirror.
- `fun serviceFor(baseUrl: String): RadioBrowserService` — returns or creates a cached Retrofit service; this is injected into `RadioRepository` for tests.
- `fun serverList(): List<String>` — exposes the mirror list, consumed by `RadioRepository`s default parameter.

Because `services` is a `ConcurrentHashMap` with `getOrPut`, multiple coroutines requesting the same base URL share one Retrofit instance and one OkHttp connection pool — important for performance during bursty browsing.

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

### Data models

- `Station` — annotated with `@Serializable`; fields map JSON keys via `@SerialName` (e.g. `stationuuid` → `id`).
- `Country` — `name`, optional `code` (`iso_3166_1`), and `stationCount`.
- `Tag` — `name` and `stationCount`.

`ignoreUnknownKeys = true` in the `Json` config means additional JSON fields returned by any mirror silently pass through rather than failing deserialization — a deliberate tolerance choice that avoids mirror-discrimination failures.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

## Architecture Overview

The following diagram maps the concrete classes and their relationships in the failover path.

```mermaid
classDiagram
    class RadioRepository {
        -List~String~ servers
        -function serviceFor(String) RadioBrowserService
        -withFallback(block) T
        -sanitize(String?, Int) String?
        -clean(List~Station~, Boolean) List~Station~
        +searchByName(String, Int) List~Station~
        +topStations(Int) List~Station~
        +tags(Int) List~Tag~
        +stationsByTag(String, Int, Int) List~Station~
        +stationsByCountry(String, Int) List~Station~
        +stationsByCountryName(String, Int) List~Station~
        +stationsByUuids(List~String~) List~Station~
    }

    class RadioBrowserClient {
        -List~String~ servers
        -Json json
        -OkHttpClient client
        -ConcurrentMap~String,RadioBrowserService~ services
        +RadioBrowserService service
        +serviceFor(String) RadioBrowserService
        +serverList() List~String~
    }

    class RadioBrowserService {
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

    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
        +String tags
        +String country
        +Int bitrate
        +String codec
        +Double geoLat
        +Double geoLong
    }

    class Country {
        +String name
        +String code
        +Int stationCount
    }

    class Tag {
        +String name
        +Int stationCount
    }

    RadioRepository ..> RadioBrowserClient : "consumes serverList and serviceFor"
    RadioRepository --> RadioBrowserService : "invokes endpoints"
    RadioBrowserClient --> RadioBrowserService : "builds Retrofit instances"
    RadioBrowserService --> Station : "returns"
    RadioBrowserService --> Country : "returns"
    RadioBrowserService --> Tag : "returns"
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

## Detailed Component Analysis

### `withFallback` — the failover loop

The algorithm is best understood step by step. For a given query, `withFallback` loops over the configured mirrors. On each iteration it:

1. Builds a `RadioBrowserService` for the current base URL.
2. Executes the supplied block exactly once.
3. On **success**, returns the result immediately — no further mirrors are contacted.
4. On **failure**, inspects the exception type:
   - `IOException` → network-level failure (DNS resolution failed, connection refused, socket timeout, TLS handshake failure). Retriable across mirrors.
   - `HttpException` with `code >= 500` → server-side error (internal server error, bad gateway, service unavailable). Retriable because another mirror may be healthy.
   - Anything else (including `HttpException` codes below 500 such as 4xx, plus `kotlinx.serialization` exceptions) → treated as a deterministic client or parsing error. The loop `break`s, so no further mirrors are tried.
5. After the loop, throws `lastError` (if one was recorded) or a `RuntimeException("Unknown error")` as a guard against an empty mirror list.

A subtlety worth highlighting: `CancellationException` is **not** caught by the general `catch (e: Exception)` block in Kotlin — it is a subclass of `Throwable` but not `Exception`. The explicit `catch (e: CancellationException) { throw e }` exists to make this intent explicit and protect future changes. This ensures that cancelling a browser screen does not accidentally trigger retries and waste work.

```mermaid
flowchart TD
    Start(["withFallback called"]) --> Init["init lastError = null"]
    Init --> LoopCheck{"More mirrors?"}
    LoopCheck -->|No| ThrowLast["throw lastError or Runtime Error"]
    LoopCheck -->|Yes| BuildSvc["svc = serviceFor(base)"]
    BuildSvc --> Exec["try block(svc)"]
    Exec --> Success{"Succeeded?"}
    Success -->|Yes| ReturnVal(["return result"])
    Success -->|No| CatchCanc{"Is CancellationException?"}
    CatchCanc -->|Yes| RethrowCancel(["rethrow CancellationException"])
    CatchCanc -->|No| RecordErr["lastError = e"]
    RecordErr --> Classify{"is IOException OR<br/>HttpException code >= 500?"}
    Classify -->|Yes| NextMirror["continue to next mirror"]
    NextMirror --> LoopCheck
    Classify -->|No| BreakLoop["break (deterministic failure)"]
    BreakLoop --> ThrowLast
    RethrowCancel --> End(["caller receives cancellation"])
    ReturnVal --> End
    ThrowLast --> End
```

**Diagram sources**
- [RadioRepository.kt:16-32](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L32)

#### Short-circuit conditions decoded

| Failure source | Exception type | Is network? | Is server error? | Behaviour |
| --- | --- | --- | --- | --- |
| DNS / connection refused / socket timeout | `IOException` | Yes | No | Retry next mirror |
| TCP reset / closed channel | `IOException` | Yes | No | Retry next mirror |
| TLS handshake failure | `IOException` | Yes | No | Retry next mirror |
| Server throws 500–599 | `HttpException` (code ≥ 500) | No | Yes | Retry next mirror |
| Request rejected / rate limited | `HttpException` (4xx) | No | No | Stop loop, propagate |
| Unknown host | `IOException` | Yes | No | Retry next mirror |
| Malformed JSON payload | `kotlinx.serialization` exception | No | No | Stop loop, propagate |
| Invalid parameter format | `kotlinx.serialization` / validation | No | No | Stop loop, propagate |
| Coroutine cancelled | `CancellationException` | N/A | N/A | Re-throw immediately, do not retry |

**Section sources**
- [RadioRepository.kt:16-32](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L32)

#### Decision table for the caller

| Error type | Outcome | Rationale |
| --- | --- | --- |
| Network IO (`IOException`) | Retry next mirror | The failure is local/transient; other mirrors may be reachable. |
| Timeout | Retry next mirror | Treat as network IO; some mirrors respond faster. |
| HTTP 5xx | Retry next mirror | Server-side problem; a healthy mirror should succeed. |
| HTTP 4xx | Give up (do not retry) | Indicates invalid parameters / permission issue that every mirror shares. |
| Decode error (`kotlinx.serialization`) | Give up | Indicates mismatched schema between client and server; all mirrors would fail identically. |
| `CancellationException` | Immediately re-throw | Do not consume or retry a cancellation signal. |

**Section sources**
- [RadioRepository.kt:16-32](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L32)

### Error propagation and the "last error" invariant

`withFallback` keeps a single `lastError` reference. On every failure it is overwritten with the newest exception, so after the loop completes without success, the thrown exception corresponds to the **last mirror that was attempted**. In tests this is verified directly: when both mirrors throw `IOException` with distinct messages `"a"` and `"b"`, the outermost exception has message `"b"`. If no exception was ever recorded (empty mirror list), it throws `RuntimeException("Unknown error")` as a defensive fallback.

Callers receive this exception directly — there is no wrapping, no aggregation wrapper, and no suppressed-exception chaining. The trade-off is that stack traces remain shallow and readable, and a UI layer can inspect the message to show something like *"Could not reach any radio-browser mirror"* versus a precise cause.

**Section sources**
- [RadioRepository.kt:16-32](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L32)
- [RadioRepositoryTest.kt:72-78](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L72-L78)

### Configuration — where mirrors are declared

The mirror list is a single constant inside `RadioBrowserClient.servers`:

- Position 0: `https://all.api.radio-browser.info/`
- Position 1: `https://de1.api.radio-browser.info/`
- Position 2: `https://nl1.api.radio-browser.info/`
- Position 3: `https://at1.api.radio-browser.info/`

`RadioRepository` reads it via its default parameter `servers: List<String> = RadioBrowserClient.serverList()`. Because the loop iterates this list, inserting a new mirror at any index automatically participates in the retry chain with zero changes to repository code. The ordering determines priority: the first reachable mirror wins every time.

Additional configuration points visible in the same module:

- `json.ignoreUnknownKeys = true` — tolerate extra JSON fields from any mirror.
- `User-Agent: NetRadio/1.0 (Android)` — required by the radio-browser.info policy so requests are identifiable and rate-limited fairly.
- `HttpLoggingInterceptor.Level.BASIC` enabled only under `BuildConfig.DEBUG` — prints request method, URL, response code, and body size, invaluable for confirming which mirror actually answered.

**Section sources**
- [RadioBrowserClient.kt:13-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L13-L58)

### By-tag endpoint dual-path fallback

Beyond cross-mirror failover, `stationsByTag` demonstrates a **same-mirror** resilience technique: it wraps a call to `stationsByTag(tag=...)` (the `@Query`-based endpoint) in a try/catch, and on any exception falls back to `stationsByTagPath(tag, ...)` (the `@Path`-based endpoint). A test verifies that when the query form throws, the path form is invoked instead. This complements the mirror-level loop because a specific endpoint shape may behave differently across mirrors even when both mirrors are otherwise healthy.

**Section sources**
- [RadioRepository.kt:78-87](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L78-L87)
- [RadioRepositoryTest.kt:112-121](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L112-L121)

### Sequence of a successful multi-mirror retrieval

```mermaid
sequenceDiagram
    participant VM as "SearchViewModel"
    participant Repo as "RadioRepository"
    participant Cfg as "RadioBrowserClient"
    participant Svc as "RadioBrowserService"
    participant Ok as "OkHttpClient"
    participant Mir as "Mirror #1"

    VM->>Repo: topStations(limit)
    Repo->>Cfg: serviceFor(first mirror)
    Cfg-->>Repo: cached RadioBrowserService
    Repo->>Svc: topStations(30)
    Svc->>Ok: execute GET /json/stations/topvote
    Ok->>Mir: HTTP request
    Mir-->>Ok: 200 + JSON array
    Ok-->>Svc: List~Station~
    Svc-->>Repo: decoded stations
    Repo-->>VM: clean and sorted list
```

**Diagram sources**
- [RadioRepository.kt:52-57](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L52-L57)
- [RadioBrowserClient.kt:45-56](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L45-L56)

### Sequence of a mirror failure with failover

```mermaid
sequenceDiagram
    participant Repo as "RadioRepository"
    participant Svc1 as "RadioBrowserService @ mirror1"
    participant Svc2 as "RadioBrowserService @ mirror2"
    participant Mir1 as "Mirror #1"
    participant Mir2 as "Mirror #2"

    Repo->>Svc1: topStations(30)
    Svc1->>Mir1: GET /json/stations/topvote
    Mir1-->>Svc1: 503 Service Unavailable
    Svc1-->>Repo: HttpException(503) -> lastError set
    Repo->>Svc2: topStations(30)
    Svc2->>Mir2: GET /json/stations/topvote
    Mir2-->>Svc2: 200 + JSON array
    Svc2-->>Repo: List~Station~
    Repo-->>Repo: return immediately, no more mirrors
```

**Diagram sources**
- [RadioRepository.kt:16-32](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L32)
- [RadioRepositoryTest.kt:51-62](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L51-L62)

## Dependency Analysis

The dependency direction is strictly inward: higher layers depend on lower ones, never the reverse.

```mermaid
graph LR
    TestRepo["RadioRepositoryTest"] --> Repo["RadioRepository"]
    TestClient["RadioBrowserClientTest"] --> Client["RadioBrowserClient"]
    Repo --> Client
    Repo --> Service["RadioBrowserService"]
    Repo --> Model["Station / Country / Tag"]
    Client --> Service
    Service --> Model
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)

Notable characteristics:

- **Loose coupling through constructor injection**: `RadioRepository` takes `serviceFor` as a function parameter, so the test suite can supply a `FakeService` implementation without touching production code.
- **Service caching eliminates duplication**: `RadioBrowserClient.services` is a `ConcurrentHashMap`, so repeated lookups within the failover loop are cheap once the first mirror's service is created.
- **No circular dependencies**: `RadioRepository` depends on `RadioBrowserClient` only via its public surface; `RadioBrowserClient` depends on `RadioBrowserService`, which has no reverse edge.

**Section sources**
- [RadioRepository.kt:1-10](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L10)
- [RadioBrowserClient.kt:45-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L45-L58)

## Performance Considerations

The failover loop has a clear cost profile:

- **Each failed mirror costs a full network round-trip.** During cold-start browsing (first launch, first screen after app start), the user experiences the sum of the latencies of every mirror that fails before a healthy one is found. With four mirrors, a worst case is roughly four sequential latency spikes.
- **Service construction is cheap but not free.** `serviceFor` builds a new Retrofit instance on the first call per base URL and then reuses it forever. Since `withFallback` constructs a fresh service reference per mirror per invocation, the first mirror pays construction cost; subsequent mirrors reuse cached instances.
- **Short-circuit is essential for UX.** The `break` on non-network, non-5xx errors prevents the expensive "try all four mirrors" path for cases like invalid parameters or malformed responses, where doing so would add unnecessary latency and hide the real cause behind a later-timeout message.

Recommended trade-offs:

| Option | Benefit | Cost |
| --- | --- | --- |
| Keep current unbounded retry | Maximum chance of recovery on partial outages. | Potential latency spike on cold start; rare double-timeouts. |
| Cap retries (e.g., max 2) | Predictable upper bound on delay. | Lower recovery rate when the first two mirrors are down. |
| Add per-mirror timeouts | Prevent one slow mirror from blocking the whole chain. | More aggressive cuts when networks are congested globally. |
| Parallel probes | Reduce perceived latency for the first request. | Higher bandwidth/CPU; risks hammering all mirrors simultaneously if the first is down. |
| Cache results | Avoid network entirely for hot data. | Requires TTL / invalidation; mirrors may diverge slightly. |

The current design deliberately chooses transparency and simplicity over optimisation: fail fast on deterministic errors, and fall back exhaustively on transient ones. Adding a per-call timeout or a fixed cap would need to balance correctness (don't lose recoverable errors) against responsiveness.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Confirming which mirror was actually hit

Enable debug logging by running a debug build (where `BuildConfig.DEBUG` is true). The `OkHttpClient` then registers an `HttpLoggingInterceptor` at `Level.BASIC`, which logs the outgoing method, URL, and response code for every request. Because the mirror list is the first entry in the log output, you can visually confirm:

- Which mirror answered successfully (look for a `200 OK`).
- How many mirrors were attempted before success.
- Whether a failure landed on the expected mirror.

If you see repeated identical URLs across retries, verify that the `serviceFor` cache key matches the `servers` list element character-for-character — any trailing-slash inconsistency would create duplicate keys and defeat the cache.

### Diagnosing common symptoms

| Symptom | Likely cause | Where to look |
| --- | --- | --- |
| "Could not reach any radio-browser mirror" always | All mirrors blocked/firewalled, or DNS resolution failing universally. | Network connectivity; check `servers` list reachability. |
| Search returns nothing but tags load | `searchByName` input sanitisation dropped everything, or a 4xx was returned. | Inspect `query.isBlank()` and the logged `HttpException` code. |
| Decode errors appear | Response schema changed; `ignoreUnknownKeys` only tolerates unknown fields, not missing required ones. | Check `kotlinx.serialization` exception type. |
| Cancellation causes no retry | Expected — `CancellationException` is re-thrown eagerly. | Verify no downstream code swallows it. |
| Very slow first browse | Multiple mirrors failing sequentially in the loop. | Enable debug logging; count attempts. |
| Rate limiting or bans | Missing or non-compliant `User-Agent`. | Verify `NetRadio/1.0 (Android)` header is present. |

### Tests you can adapt for your investigation

- `network failure on one mirror moves to the next` — asserts that after an `IOException`, the second mirror is called exactly once and returns the result.
- `server error on one mirror moves to the next` — asserts that a 503 triggers a retry and the next mirror's data is returned.
- `client error is not retried on other mirrors` — asserts that a 400 stops the loop and the second mirror is never touched.
- `cancellation is not swallowed or retried` — asserts that `CancellationException` propagates without invoking the second mirror.
- `last error is reported when every mirror fails` — asserts the message comes from the final mirror.
- `by-tag query falls back to the path form` — asserts the alternate endpoint is selected on failure.

**Section sources**
- [RadioBrowserClient.kt:22-40](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L22-L40)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Conclusion

`RadioRepository.withFallback` is a compact, well-scoped resilience layer that separates three categories of failure cleanly:

- **Transient/network errors** → advance to the next mirror.
- **Server-side 5xx errors** → advance to the next mirror.
- **Deterministic client/decode errors** → stop early and expose the real cause.

Its design decisions matter: the `break` on non-retryable errors keeps failures fast and informative; preserving `lastError` lets callers render accurate diagnostics; injecting `serviceFor` makes the loop trivially unit-testable without mocking OkHttp or Retrofit internals; and centralising `servers` in `RadioBrowserClient` makes mirror management a single-edit operation. The remaining performance concern — sequential mirror probing on cold start — is acknowledged but not yet addressed; capping retries or adding per-mirror timeouts are natural next steps should latency become a measurable user-facing problem.

[No sources needed since this section summarizes without analyzing specific files]