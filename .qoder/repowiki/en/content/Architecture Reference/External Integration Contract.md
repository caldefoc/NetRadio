# External Integration Contract

<cite>
**Referenced Files in This Document**
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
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
This document describes NetRadio’s external integration contract with radio-browser.info. The implementation uses OkHttp and Retrofit to reach multiple mirrors, declares the API endpoints declaratively through Retrofit annotations, and places resilience, country disambiguation, and data cleaning inside `RadioRepository`. It is intended for both developers and reviewers who need a clear map from public repository methods to remote endpoints and error behavior.

## Project Structure
The integration lives under the application data layer:
- `RadioBrowserClient` builds network configuration and service instances.
- `RadioBrowserService` is the declarative endpoint contract.
- `RadioRepository` implements fallback retries, disambiguation, sanitization, and deduplication.
- `Station`, `Tag`, and `Country` are kotlinx.serialization models that consume remote JSON.

```mermaid
graph TB
  subgraph "Data Layer"
    Client["RadioBrowserClient"]
    Service["RadioBrowserService"]
    Repository["RadioRepository"]
    Models["Station / Tag / Country"]
  end

  subgraph "Network"
    OkHttp["OkHttpClient"]
    RetrofitEngine["Retrofit + kotlinx.serialization"]
  end

  subgraph "Remote"
    Mirror1["https://all.api.radio-browser.info/"]
    Mirror2["https://de1.api.radio-browser.info/"]
    MirrorN["Other mirror URLs"]
  end

  Repository --> Service
  Client --> Service
  Client --> OkHttp
  Client --> RetrofitEngine
  Service --> RetrofitEngine
  RetrofitEngine --> OkHttp
  OkHttp --> Mirror1
  OkHttp --> Mirror2
  OkHttp --> MirrorN
  Service --> Models
```

**Diagram sources**
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Core Components
- `RadioBrowserClient`: static factory exposing a list of mirrors and lazy Retrofit-based service instances per base URL.
- `RadioBrowserService`: Kotlin interface annotated with `@GET`, `@Query`, and `@Path` that defines all 11 endpoints.
- `RadioRepository`: business boundary providing retry, short-circuiting, sanitization, deduplication, and country normalization.
- Data models: `Station`, `Tag`, and `Country` use kotlinx.serialization with `@SerialName` and ignore extra server fields.

**Section sources**
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [Station.kt:5-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L5-L22)
- [Tag.kt:5-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L5-L10)
- [Country.kt:5-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L5-L11)

## Architecture Overview
The design separates concerns into three layers:

1. Network construction (`RadioBrowserClient`) sets the OkHttp client, logging policy, and serializing converter. Each base URL has one cached `Retrofit` instance holding a single `RadioBrowserService` implementation.
2. Declarative endpoints (`RadioBrowserService`) keep routing logic out of business code.
3. Resilience and validation (`RadioRepository`) orchestrate multiple mirrors and transform results before returning them to callers.

```mermaid
flowchart TD
  Start(["Call starts"]) --> Client["RadioBrowserClient.serviceFor(baseUrl)"]
  Client --> Cache{"Instance already built?"}
  Cache -->|Yes| UseExisting["Reuse Retrofit and RadioBrowserService"]
  Cache -->|No| Build["Build OkHttpClient<br/>Set User-Agent and optional logging<br/>Add kotlinx.serialization converter<br/>Build Retrofit and create service"]
  Build --> Put["Cache in ConcurrentHashMap by baseUrl"]
  Put --> UseExisting
  UseExisting --> Endpoint["Invoke selected @GET method"]
  Endpoint --> Repo["RadioRepository.withFallback"]
  Repo --> MirrorLoop{"Iterate configured servers"}
  MirrorLoop --> Try["Try block call"]
  Try --> OK{"Success?"}
  OK -->|Yes| ReturnResult["Return transformed result"]
  OK -->|No| Classify{"IOException or HttpException >= 500?"}
  Classify -->|Yes| NextServer["Store lastError and continue loop"]
  Classify -->|No| ShortCircuit["Short-circuit on client or decoding errors"]
  NextServer --> EndLoop{"Any servers left?"}
  EndLoop -->|Yes| MirrorLoop
  EndLoop -->|No| ThrowLast["Throw lastError or Unknown error"]
  ShortCircuit --> ThrowLastError["Throw current exception"]
```

**Diagram sources**
- [RadioBrowserClient.kt:22-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L22-L58)
- [RadioRepository.kt:14-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L31)

## Detailed Component Analysis

### RadioBrowserClient: builder and mirror factory
Responsibilities:
- Expose four configured mirror base URLs.
- Create a shared OkHttp client that always sends `User-Agent: NetRadio/1.0 (Android)`.
- Enable `BASIC` level HTTP logging only in debug builds.
- Configure the kotlinx.serialization converter with `ignoreUnknownKeys = true`.
- Cache one `Retrofit` and its generated `RadioBrowserService` per base URL in a `ConcurrentHashMap`.

Key elements:
- `serverList()` returns the configured mirror URLs for repositories and tests.
- `service: RadioBrowserService` lazily builds a service instance for the first mirror.
- `serviceFor(url)` caches `Retrofit.Builder().baseUrl(...).addConverterFactory(...) .client(okHttpClient).build().create(RadioBrowserService::class.java)`.

Protocol notes relevant to this component:
- Authentication tokens are not used; identity is expressed solely through the `User-Agent` header.
- Server rate limits are not enforced here; rate limiting remains delegated to each radio-browser.info mirror.

```mermaid
classDiagram
  class RadioBrowserClient {
    -servers : List~String~
    -json : Json
    -client : OkHttpClient
    -services : ConcurrentHashMap~String, RadioBrowserService~
    +service : RadioBrowserService
    +serviceFor(baseUrl) RadioBrowserService
    +serverList() List~String~
  }
  class Retrofit
  class OkHttpClient
  class RadioBrowserService
  RadioBrowserClient --> Retrofit : "builds per baseUrl"
  RadioBrowserClient --> OkHttpClient : "configures once"
  RadioBrowserClient --> RadioBrowserService : "creates via Retrofit"
```

**Diagram sources**
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)

**Section sources**
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)

### RadioBrowserService: endpoint contract
The interface defines eleven endpoints using `@GET`, `@Query`, and `@Path` annotations:

| Method | Annotated Path | Key Parameters |
|---|---|---|
| `searchStations` | `json/stations/search` | `name`, `limit` |
| `topStations` | `json/stations/topvote` | `limit` |
| `getTags` | `json/tags` | `order`, `reverse`, `limit` |
| `stationsByTag` | `json/stations/bytag` | `tag`, `limit`, `offset` |
| `stationsByTagPath` | `json/stations/bytag/{tag}` | `tag`, `limit`, `offset` |
| `stationsByCountryCode` | `json/stations/bycountrycodeexact/{countrycode}` | `countrycode`, `limit` |
| `stationsByCountry` | `json/stations/bycountryexact/{country}` | `country`, `limit` |
| `stationsByGeo` | `json/stations/bygeo` | `lat`, `lon`, `radius`, `limit` |
| `stationsByUuid` | `json/stations/byuuid` | `uuids` |
| `getCountries` | `json/countries` | `searchterm`, `limit` |
| `stationsByCountryFuzzy` | `json/stations/bycountry/{country}` | `country`, `limit` |

All endpoints return suspend functions producing typed lists consumed by kotlinx.serialization.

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
```

**Diagram sources**
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)

**Section sources**
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)

### RadioRepository: resilience boundary and data transformation
Responsibilities:
- Iterate over mirrors until an endpoint succeeds.
- Rethrow `CancellationException` without treating it as a retriable failure.
- Treat `IOException` and server-side `HttpException` codes `>= 500` as retriable across mirrors.
- Short-circuit immediately on client errors and decoding errors because they will also fail on every mirror.
- Transform results by sanitizing names and tags, deduplicating stations by lowercased trimmed name, and optionally sorting.

Resilience loop behavior:
- `withFallback(block)` records the most recent non-transient error.
- A successful call returns immediately.
- Non-retriable exceptions cause short-circuiting.
- If all mirrors fail, it throws the recorded error, falling back to `RuntimeException("Unknown error")` when none is present.

```mermaid
flowchart TD
  Entry(["withFallback(block)"]) --> ForEach["For each configured server"]
  ForEach --> Invoke["Call block(service)"]
  Invoke --> Success{"Returns successfully?"}
  Success -->|Yes| ReturnOk["Return result"]
  Success -->|No| CatchEx{"Catch exception e"}
  CatchEx --> Cancel{"e is CancellationException?"}
  Cancel -->|Yes| ReThrow["Rethrow e immediately"]
  Cancel -->|No| Record["Record lastError = e"]
  Record --> IsRetriable{"IOException or HttpException code >= 500?"}
  IsRetriable -->|Yes| Continue["Continue loop next server"]
  IsRetriable -->|No| ShortCut["Short-circuit and throw e"]
  Continue --> DoneServers{"Any servers remaining?"}
  DoneServers -->|Yes| ForEach
  DoneServers -->|No| FinalError["Throw lastError ?: Unknown error"]
```

**Diagram sources**
- [RadioRepository.kt:14-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L31)

Country disambiguation behavior:
- Lowercase and trim the incoming country string.
- Check an alias map so aliases such as `uk`, `u.k.`, `united kingdom`, `usa`, `u.s.a.`, and `america` resolve directly to two-letter codes.
- Fetch the full country list and search for an exact case-insensitive name match.
- If no exact match, sort descending by `stationCount` and accept the first substring match.
- If still unmatched but input length is two characters, attempt a two-letter code match.
- Resolve to a station list via `stationsByCountryCode` when a valid code exists; otherwise fall back to fuzzy matching through `stationsByCountryFuzzy`.

Sanitization and cleaning:
- `sanitize(maxLength)` removes leading non-alphanumeric characters, trims whitespace if content remains, and truncates at `maxLength`.
- `clean(sort)` applies `sanitize` to names and tags, deduplicates by lowercased trimmed name while keeping the first occurrence, and sorts alphabetically unless the caller requests original order preservation.
- Vote-ranked flows disable alphabetical sorting so returned rank is preserved.

Endpoint-specific considerations:
- `stationsByTag` tries the query form first and falls back to the path-form variant on any exception other than cancellation.
- Empty or blank inputs can short-circuit without contacting the network.

```mermaid
flowchart TD
  Start(["stationsByCountryName(country)"]) --> Normalize["lower and trim country"]
  Normalize --> Alias{"Alias present?"}
  Alias -->|Yes| DirectCode["Resolve to two-letter code and return stationsByCountry(code)"]
  Alias -->|No| FetchCountries["Fetch countries list via getCountries"]
  FetchCountries --> Exact{"Exact name match?"}
  Exact -->|Yes| ExtractCode["Extract code and return stationsByCountry(code)"]
  Exact -->|No| Substring{"Substring match after sorting by stationCount?"}
  Substring -->|Yes| ExtractCode
  Substring -->|No| TwoChar{"Input is two characters?"}
  TwoChar -->|Yes| CodeMatch{"Two-letter code matches?"}
  CodeMatch -->|Yes| ExtractCode
  CodeMatch -->|No| Fallback["stationsByCountryFuzzy(country)"]
  TwoChar -->|No| Fallback
  Fallback --> Clean["Clean and sort result"]
```

**Diagram sources**
- [RadioRepository.kt:90-125](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L90-L125)

**Section sources**
- [RadioRepository.kt:14-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L31)
- [RadioRepository.kt:32-49](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L32-L49)
- [RadioRepository.kt:51-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L51-L136)
- [RadioRepositoryTest.kt:37-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L37-L122)

### Data models
- `Station` maps common fields such as identifier, name, URL variants, favicon, tags, country, bitrate, codec, and coordinates using `@SerialName`. A stable `favouriteKey()` helper derives identity from `id`, `name`, resolved URL, or raw URL.
- `Tag` carries a nullable name and station count.
- `Country` exposes `name`, optional ISO code, and `stationCount`, which determines ranking during substring disambiguation.

The serialization engine ignores unknown response keys, making the models forward-compatible when radio-browser.info adds new fields.

**Section sources**
- [Station.kt:5-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L5-L22)
- [Tag.kt:5-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L5-L10)
- [Country.kt:5-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L5-L11)

## Dependency Analysis
`RadioRepository` depends on `RadioBrowserService`, which depends on Retrofit-generated implementations backed by `RadioBrowserClient`. The models depend only on kotlinx serialization.

```mermaid
graph LR
  Repo["RadioRepository"] --> Svc["RadioBrowserService"]
  Repo -.uses models.-> Station["Station"]
  Repo -.uses models.-> Tag["Tag"]
  Repo -.uses models.-> Country["Country"]
  Client["RadioBrowserClient"] --> Svc
  Svc --> OkHttp["OkHttpClient"]
  OkHttp --> Mirrors["radio-browser.info mirrors"]
```

**Diagram sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)

**Section sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:11-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L58)

## Performance Considerations
- Per-base-url caching avoids rebuilding Retrofit instances and interceptors on repeated calls within `RadioBrowserClient`.
- Retry only occurs on transient failures, minimizing unnecessary round trips.
- Sorting is disabled for vote-ranked responses to preserve ranking without O(n log n) reordering costs.
- Sanitization operates linearly over collections, with bounded truncation lengths.
- Extra response fields are ignored rather than causing parsing overhead or failures.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common scenarios and how the implementation responds:
- A single unreachable mirror succeeds if another mirror responds: the repository moves to the next server.
- A server error such as 503 causes the repository to try the next mirror.
- Client errors such as 400 do not trigger retries; the exception propagates immediately.
- Coroutine cancellation is never swallowed and does not trigger mirror switching.
- When all mirrors fail, the final non-null error is thrown; only when no exception was recorded does the repository throw a generic “Unknown error”.
- A tag listing may try the path variant automatically when the query variant fails, except for cancellations.
- Blank search queries return empty lists without calling the network.
- Duplicate stations with the same normalized name appear only once, preserving the first encountered entry.

**Section sources**
- [RadioRepositoryTest.kt:37-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L37-L122)
- [RadioRepository.kt:14-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L31)
- [RadioRepository.kt:51-89](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L51-L89)

## Conclusion
NetRadio integrates with radio-browser.info through a small, explicit boundary between declarative Retrofit endpoints and resilient repository logic. `RadioBrowserClient` supplies mirrors and network configuration, `RadioBrowserService` encodes the remote contract, and `RadioRepository` handles mirror switching, transient error recovery, deterministic disambiguation, and safe output shaping. The absence of authentication tokens, delegation of rate limiting to the mirrors, and tolerant serialization collectively keep the integration robust against server heterogeneity while remaining predictable for callers.

[No sources needed since this section summarizes without analyzing specific files]