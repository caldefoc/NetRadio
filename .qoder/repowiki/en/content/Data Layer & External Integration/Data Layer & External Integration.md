# Data Layer & External Integration

<cite>
**Referenced Files in This Document**
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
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
This document describes how NetRadio integrates with the radio-browser.info public API through a dedicated data layer. The data layer is composed of an HTTP client wrapper (`RadioBrowserClient`), a Retrofit contract (`RadioBrowserService`), a resilience-and-cleansing facade (`RadioRepository`), and three domain models (`Station`, `Tag`, `Country`). It explains endpoint wiring, fallback behavior across mirrors, response sanitization and deduplication, country lookup, error propagation, testing strategies, and performance characteristics.

## Project Structure
The integration lives in a single Kotlin package under the app module:

```mermaid
graph TB
    subgraph "com.netradio.app.data"
        Client["RadioBrowserClient.kt"]
        Service["RadioBrowserService.kt"]
        Repo["RadioRepository.kt"]
        Station["Station.kt"]
        Tag["Tag.kt"]
        Country["Country.kt"]
    end

    subgraph "Tests"
        TestClient["RadioBrowserClientTest.kt"]
        TestRepo["RadioRepositoryTest.kt"]
    end

    Client --> Service
    Service --> Station
    Service --> Tag
    Service --> Country
    Repo --> Client
    Repo --> Service
    Repo --> Station
    Repo --> Tag
    Repo --> Country
    TestClient --> Client
    TestRepo --> Repo
```

**Diagram sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Core Components
- **RadioBrowserClient**: Constructs a shared `OkHttpClient` per configuration, attaches the `User-Agent` header `NetRadio/1.0 (Android)`, wires kotlinx.serialization as the JSON converter, enables a logging interceptor in debug builds, caches one Retrofit service instance per server URL, and exposes both a default service and a per-base-url factory.
- **RadioBrowserService**: Retrofit interface describing eleven endpoints against `json/*` paths used by radio-browser.info, typed as returning lists of `Station`, `Tag`, or `Country`.
- **RadioRepository**: Resilience and business-rule layer that retries requests on network/server-side failures, short-circuits on deterministic errors, sanitizes station fields, deduplicates results, and applies sorting rules depending on the endpoint semantics. It also implements the full country lookup pipeline.
- **Station / Tag / Country**: Lightweight data classes carrying the serialized fields from the remote API, plus identity helpers used for favourites and recents.

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

## Architecture Overview
The data layer forms a thin, resilient adapter around the public radio-browser.info API. Calls from screens go through `RadioRepository`, which decides which mirror to hit and how to interpret failures. Retrofit creates HTTP requests; OkHttp performs networking; kotlinx.serialization maps payloads into domain objects.

```mermaid
sequenceDiagram
    participant Screen as "UI / ViewModel"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Retrofit as "RetrofitService"
    participant API as "radio-browser.info API"

    Screen->>Repo: searchByName("jazz")
    Repo->>Client: serviceFor(firstServer)
    Client->>Retrofit: create(service)  [cached]
    Retrofit->>API: GET json/stations/search?name=jazz&limit=30
    API-->>Retrofit: List<Station>
    Retrofit-->>Repo: List<Station>
    Repo->>Repo: clean() sanitize + distinctBy name + sort
    Repo-->>Screen: List<Station>

    Note over Repo,API: If the request fails with IOException or HTTP ≥ 500,<br/>the loop advances to the next mirror; 4xx and decoding errors stop immediately.
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Detailed Component Analysis

### RadioBrowserClient
`RadioBrowserClient` is a Kotlin `object` (singleton) that owns everything needed to call the remote API once:

- **Mirror list**: Four well-known radio-browser.info base URLs are declared so retries can hop between geographically distributed mirrors.
- **Shared OkHttpClient**: Built once via Kotlin's `by lazy`. It adds an application-level interceptor that injects the `User-Agent: NetRadio/1.0 (Android)` header on every outgoing request. When `BuildConfig.DEBUG` is true it also installs a `LoggingInterceptor` at `BASIC` level so the full request and response are printed in logs.
- **kotlinx.serialization converter**: A shared `Json` instance is configured with `ignoreUnknownKeys = true` so future field changes from the upstream API do not break deserialization.
- **Per-server Retrofit caching**: A `ConcurrentHashMap<String, RadioBrowserService>` keeps one Retrofit adapter per base URL. Repeated calls with the same base URL return the same object, avoiding re-creation of interceptors and converters. The explicit factory `serviceFor(baseUrl)` makes this cache addressable for tests, while the default `service` property resolves the first mirror.
- **serverList()**: Exposes the configured mirror list to consumers such as `RadioRepository`.

```mermaid
classDiagram
    class RadioBrowserClient {
        -servers : List<String>
        -json : Json
        -client : OkHttpClient
        -services : ConcurrentHashMap
        +service : RadioBrowserService
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List<String>
    }
```

**Diagram sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

Key behaviors validated by tests:
- The generated `GET` path includes `?limit=` and the injected `User-Agent` header value.
- Two calls with the same base URL resolve to the same service instance.

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)

### RadioBrowserService — Endpoint Reference
All methods return `suspend` functions and use Retrofit annotations. Return types are mapped into `Station`, `Tag`, or `Country` by kotlinx.serialization.

| # | Method | Annotation & Path | Parameters | Default | Notes | Return Type |
|---|--------|-------------------|------------|---------|-------|-------------|
| 1 | `searchStations` | `@GET json/stations/search` | `name: String`, `limit: Int` | `limit = 30` | Search by station name | `List<Station>` |
| 2 | `topStations` | `@GET json/stations/topvote` | `limit: Int` | `limit = 30` | Vote-ordered popular stations | `List<Station>` |
| 3 | `getTags` | `@GET json/tags` | `order: String`, `reverse: Boolean`, `limit: Int` | `order = "stationcount"`, `reverse = true`, `limit = 100` | Tag listing sorted by tag popularity | `List<Tag>` |
| 4 | `stationsByTag` | `@GET json/stations/bytag` | `tag: String`, `limit: Int`, `offset: Int` | `limit = 30`, `offset = 0` | Stations matching a tag (query form) | `List<Station>` |
| 5 | `stationsByTagPath` | `@GET json/stations/bytag/{tag}` | `tag: String` (path), `limit: Int`, `offset: Int` | `limit = 30`, `offset = 0` | Same operation with tag embedded in path | `List<Station>` |
| 6 | `stationsByCountryCode` | `@GET json/stations/bycountrycodeexact/{countrycode}` | `code: String` (path), `limit: Int` | `limit = 100` | Exact ISO code lookup | `List<Station>` |
| 7 | `stationsByCountry` | `@GET json/stations/bycountryexact/{country}` | `country: String` (path), `limit: Int` | `limit = 100` | Exact country-name lookup | `List<Station>` |
| 8 | `stationsByGeo` | `@GET json/stations/bygeo` | `lat: Double`, `lon: Double`, `radius: Double`, `limit: Int` | `limit = 100` | Radius-based search | `List<Station>` |
| 9 | `stationsByUuid` | `@GET json/stations/byuuid` | `uuids: String` | none | Comma-separated UUIDs | `List<Station>` |
| 10 | `getCountries` | `@GET json/countries` | `searchterm: String`, `limit: Int` | `limit = 100` | Country listing with optional prefix filter | `List<Country>` |
| 11 | `stationsByCountryFuzzy` | `@GET json/stations/bycountry/{country}` | `country: String` (path), `limit: Int` | `limit = 100` | Fuzzy country-name lookup | `List<Station>` |

Notes:
- `Station`, `Tag`, and `Country` are the only mapped return types; Retrofit delegates body parsing to the kotlinx.serialization converter registered on the builder.
- Every method carries a sensible default `limit` so callers only pass values when they need more than the default page size.

**Section sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

### RadioRepository — Resilience and Business Rules

#### Retry algorithm: `withFallback(servers)`
The private generic function `withFallback` coordinates per-mirror retries. Conceptual pseudocode:

```text
function withFallback(block):
    lastError ← null
    for each base in servers:
        svc ← serviceFor(base)
        try:
            result ← block(svc)
            return result                    // success anywhere stops the loop
        catch CancellationException:
            throw                            // never swallow cancellation
        catch Exception e:
            lastError ← e
            isNetwork ← e is IOException
            isServerError ← e is HttpException && e.code >= 500
            if !isNetwork AND !isServerError:
                break                        // deterministic error, do not retry
    throw lastError ?: RuntimeException("Unknown error")
```

Behavioral consequences:
- `IOException` (no route to host, timeout, DNS failure, etc.) advances to the next mirror.
- `HttpException` with status codes ≥ 500 (bad gateway, service unavailable, internal error) advance to the next mirror.
- All other exceptions — notably 4xx client errors and `CancellationException` — abort the loop and propagate upward unchanged.
- When all mirrors fail, the *last* captured error is rethrown rather than losing context.

```mermaid
flowchart TD
    Start(["withFallback entry"]) --> Loop{"More mirrors?"}
    Loop -->|Yes| Dispatch["Dispatch block(svc)"]
    Dispatch --> TryOK{"Succeeded?"}
    TryOK -->|Yes| Return["Return result"]
    TryOK -->|No| Classify{"IOException or HTTP ≥ 500?"}
    Classify -->|No| FailFast["Break and keep lastError"]
    Classify -->|Yes| Next["Advance to next mirror"]
    Next --> Loop
    FailFast --> End(["Throw lastError"])
    Loop -->|No| End
```

**Diagram sources**
- [RadioRepository.kt:13-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L13-L31)

#### Field sanitization
Station strings are sanitized before being exposed to the UI to avoid malformed tags and excessively long names:

- A nullable helper trims leading non-alphanumeric characters (such as `#`, `-`, spaces).
- If stripping leaves a blank string the original value is trimmed instead.
- Values longer than a maximum length are truncated (75 characters for `name`, 100 for `tags`).

#### Deduplication
Because a single station may be advertised under multiple stream URLs, station lists are deduplicated case-insensitively by the trimmed `name`, keeping the first occurrence.

#### Sorting
Sorting depends on semantic intent:

- Search results: alphabetically by station name.
- Popular/trending lists (`topStations`): **not** re-sorted, because the upstream order is vote rank.
- Tag lists are returned from the server already ordered by popularity (via the `getTags` defaults).

#### Convenience wrappers
Each public repository method wraps its Retrofit call in `withFallback` and then applies `clean()` where appropriate:

- `searchByName(query, limit)` — short-circuits to an empty list when the query is blank; sorts alphabetically after sanitizing.
- `topStations(limit)` — returns the server vote order directly without re-sorting.
- `tags(limit)` — returns tags exactly as fetched.
- `stationsByTag(tag, limit, offset)` — tries the query form first; on failure falls back to the path form. Both flows go through `clean()`.
- `stationsByCountry(countryCode, limit)` — exact ISO-code path call.
- `stationsByCountryName(country, limit)` — implements the full country lookup pipeline described below.
- `stationsByUuids(uuids)` — short-circuits to an empty list when the input is empty; joins UUIDs into a comma-separated string for the `byuuid` endpoint.

```mermaid
flowchart TD
    Start(["stationsByCountryName"]) --> Aliases{"Match code alias?"}
    Aliases -->|Yes| CallExact["Call bycountrycodeexact"]
    Aliases -->|No| FetchCountries["Fetch countries list"]
    FetchCountries --> Exact{"Exact name match?"}
    Exact -->|Yes| UseCode["Resolve ISO code and call bycountrycodeexact"]
    Exact -->|No| Substring{"Substring match by stationCount desc?"}
    Substring -->|Yes| UseCode
    Substring -->|No| TwoChar{"2-char code match?"}
    TwoChar -->|Yes| UseCode
    TwoChar -->|No| Fuzzy["Call bycountry fuzzy"]
    UseCode --> Clean["clean() and return"]
    Fuzzy --> Clean
    CallExact --> Clean
```

**Diagram sources**
- [RadioRepository.kt:93-131](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L93-L131)

#### Country lookup pipeline
When a human-entered country name is given, `stationsByCountryName` resolves it to an ISO code in three stages:

1. **Alias mapping**: Common nicknames and alternative spellings ("uk", "u.k.", "united kingdom", "great britain", "britain", "england", "scotland", "wales", "northern ireland", "usa", "u.s.a.", "us", "u.s.", "united states", "america") are normalized to their ISO codes and resolved immediately via the exact-code endpoint.
2. **Lookup in the countries list**: A fresh request fetches up to 500 countries. It then attempts:
   - exact case-insensitive name match;
   - substring match, preferring entries with more stations;
   - direct 2-character code match.
3. **Fuzzy fallback**: If no code could be resolved, the caller receives the result of the fuzzy endpoint.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### Domain Models

```mermaid
classDiagram
    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
        +String tags
        +String country
        +Int bitrate
        +Double geoLat
        +Double geoLong
        +favouriteKey() String?
    }

    class Tag {
        +String name
        +Int stationCount
    }

    class Country {
        +String name
        +String code
        +Int stationCount
    }
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

Field summary and nullability:

| Model | Fields | Nullability | Defaults | Notes |
|-------|--------|-------------|----------|-------|
| `Station` | `id`, `name`, `url`, `urlResolved`, `favicon`, `tags`, `country`, `bitrate`, `codec`, `geoLat`, `geoLong` | All nullable (`?`) | Kotlin `null` | Mapped from snake_case JSON keys via `@SerialName`; used as the primary entity for playback and listings. |
| `Tag` | `name`, `stationCount` | `name` nullable; `stationCount` nullable | Kotlin `null` | Used in the genre/genre-list screen. |
| `Country` | `name`, `code`, `stationCount` | `code` nullable | `stationCount = 0`; `name` has no Kotlin default but uses a serializer-compatible constructor argument | Used for the country browsing UI and country-name resolution. |

Identity functions:
- `Station.favouriteKey()` returns the first non-null value among `id`, `name`, `urlResolved`, and `url`. This stabilizes equality when comparing favourites and recents even if the server-reported UUID is missing for user-added streams.
- `Station.sameAs(other)` (or its equivalent identity logic) drives equality across favourites and lists; the key choice above ensures two objects representing the same logical station compare equal regardless of which transport stream was observed.

Default constructors:
- Because these are `data class`es and every property declares either an explicit default or a nullable type, locally created instances can be constructed with partial arguments and a valid identity will still resolve from the available fields.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

### Error-Model Propagation Back to Screens
Errors bubble out of `RadioRepository` unchanged:

- `CancellationException` escapes immediately without any retry attempt, preserving coroutine cancellation semantics.
- `HttpException` with codes < 500 propagates to the UI, enabling message-level handling (for example, a `Bad Request` indicates a malformed query rather than a transient network problem).
- Any other exception (including `IOException`) is propagated once all mirrors have been exhausted; the final exception is the last one recorded, giving meaningful diagnostics.
- A guarded sentinel `"Unknown error"` covers the degenerate path where no mirror was attempted at all.

Screens should observe these concrete types so they can distinguish a temporary outage ("try again later") from a user mistake ("invalid query").

**Section sources**
- [RadioRepository.kt:13-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L13-L31)

### Testing Advice
The repository accepts an injectable `serviceFor: (String) -> RadioBrowserService`, allowing tests to substitute a real or fake implementation.

- **MockWebServer for the full stack**: `RadioBrowserClientTest` starts a local `MockWebServer`, enqueues a JSON array body with one `Station` payload (including an intentionally unknown field to prove `ignoreUnknownKeys` works), constructs a service bound to the mock URL via `serviceFor(...)`, asserts the generated path and `User-Agent`, and confirms decoded fields such as `station.id` and `station.urlResolved`.
- **Injecting a fake service for repository tests**: `RadioRepositoryTest` defines an anonymous `FakeService` implementing every Retrofit method and counting invocations. Repositories are built with an explicit list of mirror URIs and a `serviceFor` lambda resolving each mirror index to a different fake instance. Tests verify:
  - network failure (`IOException`) on the first mirror causes a switch to the second;
  - server errors (`HttpException(503)`) are retried on the next mirror;
  - client errors (`HttpException(400)`) are *not* retried;
  - `CancellationException` is propagated without touching a second mirror;
  - when all mirrors fail, the last exception is reported;
  - popular station ordering is preserved;
  - search results are sanitized and alphabetically sorted;
  - duplicate stations are collapsed, keeping the first entry;
  - a blank search avoids the network entirely;
  - the `stationsByTag` query form falls back to the path form automatically.

```mermaid
sequenceDiagram
    participant Test as "RadioRepositoryTest"
    participant Repo as "RadioRepository"
    participant Fake as "FakeService"
    Test->>Repo: topStations()
    Repo->>Fake: block(Fake) via withFallback
    Fake-->>Repo: throws IOException
    Repo->>Repo: classify error → network, advance mirror
    Repo->>Fake: block(second) via withFallback
    Fake-->>Repo: List<Station>
    Repo-->>Test: result
```

**Diagram sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Dependency Analysis
High-level dependency direction: screens depend on `RadioRepository`, which depends on `RadioBrowserClient` and `RadioBrowserService`; services depend on the domain models. No circular dependencies exist in this package.

```mermaid
graph LR
    UI["UI / ViewModels"] --> Repo["RadioRepository"]
    Repo --> Client["RadioBrowserClient"]
    Repo --> Svc["RadioBrowserService"]
    Svc --> Station["Station"]
    Svc --> Tag["Tag"]
    Svc --> Country["Country"]
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Performance Considerations
- **Request fan-out is sequential, not parallel**. Mirrors are tried one at a time inside `withFallback`. This avoids hammering all mirrors simultaneously and keeps network contention low while still delivering fast failover on the first unreachable mirror. For latency-sensitive flows, consider batching within a coroutine scope instead of fanning out in the UI layer.
- **Service caching prevents redundant construction**. `ConcurrentHashMap`-backed service reuse means only one `OkHttpClient`, one `Json`, and one converter survive for the lifetime of the process. Adding new mirrors does not add per-request overhead.
- **Payload reduction via `limit`**. Every endpoint exposes a small default `limit` (typically 30–100). Callers should only raise it when the screen actually needs more items; avoid using unbounded queries such as `topStations` with very large limits, since the payload grows linearly.
- **Local deduplication is cheap**. Deduplicating `Station` lists happens on `clean()` using `distinctBy` over a normalized name, which is O(n) and inexpensive relative to network round-trips.
- **Avoid unnecessary refreshes**. Short-circuit paths in `searchByName` (blank query) and `stationsByUuids` (empty collection) prevent spurious network calls. Screens should leverage them instead of issuing pointless requests.
- **`ignoreUnknownKeys` protects against schema drift**. Future fields added by radio-browser.info will not fail deserialization, avoiding costly crash-and-restart cycles during upgrades.
- **Country lookup trades one extra request for accuracy**. The `stationsByCountryName` pipeline may issue a second request to `getCountries` before the final country search. This is acceptable for the relatively rare case of a human-written country name versus an explicit code.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
- **"Not Found" / 4xx responses never retry.** These are treated as deterministic failures, so switching mirrors will not help. Check the spelling of tags, country names, or UUIDs before retrying.
- **`Cancelled` or interrupted flows propagate immediately.** Do not wrap UI-layer cancellations in a generic error handler; check for `CancellationException` explicitly if you need custom behaviour.
- **Last error visible on total failure.** When all mirrors fail, the message of the last captured exception surfaces, which is usually sufficient to diagnose whether the failure came from the first or last mirror.
- **Unexpected tags or truncated names.** Verify that values exceed 75 characters (`name`) or 100 characters (`tags`); these are intentionally truncated by sanitization. Leading `#` or `-` prefixes are stripped.
- **Duplicate stations in a list.** This normally indicates identical names that were somehow not collapsed — inspect `station.name` nullability and whitespace. Empty or all-whitespace names fall through to the trimmed original value.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

## Conclusion
NetRadio's data layer isolates external radio-browser.info integration behind three clear responsibilities. `RadioBrowserClient` handles connection setup, identification headers, and per-server Retrofit caching. `RadioBrowserService` pins down the exact REST contract — eleven endpoints typed to `Station`, `Tag`, and `Country`. `RadioRepository` provides resiliency with deterministic retry semantics, defensive sanitization, deterministic deduplication, meaningful sorting, and a robust country-resolution pipeline. Together these components give predictable retries without fan-out storms, stable identity for favourites, and graceful error propagation that screens can handle meaningfully. The existing test suite demonstrates how to drive every path — successful responses, per-mirror failover, deterministic error short-circuiting, cancellation propagation, sanitization, deduplication, and the tag-query-to-path fallback — using a combination of `MockWebServer` and an injectable fake service.

[No sources needed since this section summarizes without analyzing specific files]