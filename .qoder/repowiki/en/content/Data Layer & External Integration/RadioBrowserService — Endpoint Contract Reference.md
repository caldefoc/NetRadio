# RadioBrowserService — Endpoint Contract Reference

<cite>
**Referenced Files in This Document**
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
- [TESTING.md](file://docs/TESTING.md)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Endpoint Contract Reference](#endpoint-contract-reference)
6. [Pagination and Ordering Semantics](#pagination-and-ordering-semantics)
7. [Return Type Mapping](#return-type-mapping)
8. [Error Propagation Through Retrofit](#error-propagation-through-retrofit)
9. [Worked Examples](#worked-examples)
10. [Testing with MockWebServer](#testing-with-mockwebserver)
11. [Dependency Analysis](#dependency-analysis)
12. [Conclusion](#conclusion)

## Introduction

`RadioBrowserService` is the Retrofit contract interface that NetRadio uses to communicate with the radio-browser.info directory API. It declares eleven suspend functions, each bound to a REST endpoint through `@GET`, `@Path`, and `@Query` annotations. Every function returns a plain Kotlin collection rather than a Retrofit response object, so network errors are represented as Retrofit exceptions and successful results are decoded directly into model objects by kotlinx.serialization.

The contract itself contains no error-classification logic; it describes only method signatures and HTTP semantics. That classification happens above the layer, where `withFallback` examines `HttpException` status codes and `IOException` failures to decide whether to retry another mirror.

This document explains every endpoint, its parameters, its mapped return type, its default values, and how the returned collections relate to `Station`, `Tag`, and `Country`. It also covers pagination, ordering, error propagation, example requests and responses, and the testing approach used in this repository.

## Project Structure

The contract lives under `app/src/main/java/com/netradio/app/data`, together with the data classes it deserializes into and the Retrofit client that instantiates it. Tests live under `app/src/test/java/com/netradio/app/data`.

```mermaid
graph TB
    Client["RadioBrowserClient<br/>Retrofit factory"]
    Service["RadioBrowserService<br/>Contract interface"]
    Station["Station<br/>Station JSON model"]
    Tag["Tag<br/>Tag JSON model"]
    Country["Country<br/>Country JSON model"]
    TestClient["RadioBrowserClientTest<br/>MockWebServer verification"]
    TestRepo["RadioRepositoryTest<br/>Faux Service fallback behaviour"]
    ModelTest["StationTest<br/>favouriteKey identity rules"]

    Client --> Service
    Service --> Station
    Service --> Tag
    Service --> Country
    TestClient --> Service
    TestRepo --> Service
    ModelTest --> Station
```

**Diagram sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)

**Section sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Core Components

| Component | Responsibility | Key characteristics |
|---|---|---|
| `RadioBrowserService` | Declare the eleven remote endpoints | All methods are `suspend` and return typed lists |
| `RadioBrowserClient` | Build and cache Retrofit instances per base URL | Adds `User-Agent: NetRadio/1.0 (Android)` and optional debug logging |
| `Station` | Decode individual station objects | All properties nullable; provides `favouriteKey()` for identity |
| `Tag` | Decode tag entries from the tags endpoint | Holds display name and `stationcount` |
| `Country` | Decode country entries from the countries endpoint | Holds display name, ISO code, and `stationcount` |
| `RadioBrowserClientTest` | Validate request format and JSON decoding | Uses `MockWebServer` instead of the real API |
| `RadioRepositoryTest` | Validate fallback, deduplication, sorting, and cancellation | Implements a fake `RadioBrowserService` |
| `StationTest` | Validate favourite identity resolution | Independent of network behaviour |

**Section sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)

## Architecture Overview

NetRadio obtains a service instance through `RadioBrowserClient.serviceFor(baseUrl)`, which caches one `RadioBrowserService` per base URL in a concurrent map. The default `service` property selects the first mirror. Retrofit performs the following transformation for every endpoint:

1. Construct the absolute path from `baseUrl` plus the annotated template.
2. Substitute any `@Path` segments.
3. Append `@Query` parameters as key-value pairs.
4. Serialize the result list using kotlinx.serialization.
5. Convert server errors into `HttpException`, transport failures into `IOException`.

```mermaid
flowchart LR
    Caller["Repository or screen coroutine"] --> ServiceCall["Suspending call on RadioBrowserService"]
    ServiceCall --> RetrofitBuild["Retrofit builds final request URL"]
    RetrofitBuild --> JsonSerializer["kotlinx.serialization JSON decoder"]
    JsonSerializer --> Success["List&lt;Station&gt;, List&lt;Tag&gt; or List&lt;Country&gt;"]
    ServiceCall --> NetworkFailure["HttpError or IOException"]
    NetworkFailure --> FallbackClassifier["withFallback classifies error"]
    FallbackClassifier --> RetryOrThrow["Retry next mirror or short-circuit"]
```

**Diagram sources**
- [RadioBrowserClient.kt:24-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L24-L57)
- [RadioBrowserService.kt:8-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L75)
- [RadioRepositoryTest.kt:20-63](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L20-L63)

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Endpoint Contract Reference

Every endpoint returns either `List<Station>`, `List<Tag>`, or `List<Country>`. Parameters without explicit nullability are non-null, and parameters declared with a default value are optional at the call site.

| Method | Path template | Primary parameter | Optional parameters | Return type | Notes |
|---|---|---|---|---|---|
| `searchStations` | `json/stations/search` | `name: String` | `limit: Int = 30` | `List<Station>` | Searches stations whose metadata contains the name segment |
| `topStations` | `json/stations/topvote` | none | `limit: Int = 30` | `List<Station>` | Popular stations sorted by vote count |
| `getTags` | `json/tags` | none | `order: String = "stationcount"`, `reverse: Boolean = true`, `limit: Int = 100` | `List<Tag>` | Ordering is applied before filtering; reversing sorts largest counts first |
| `stationsByTag` | `json/stations/bytag` | `tag: String` | `limit: Int = 30`, `offset: Int = 0` | `List<Station>` | Query-parameter variant |
| `stationsByTagPath` | `json/stations/bytag/{tag}` | `tag: String` as path | `limit: Int = 30`, `offset: Int = 0` | `List<Station>` | Invoked after `stationsByTag` fails |
| `stationsByCountryCode` | `json/stations/bycountrycodeexact/{countrycode}` | `code: String` as path | `limit: Int = 100` | `List<Station>` | Exact ISO code match |
| `stationsByCountry` | `json/stations/bycountryexact/{country}` | `country: String` as path | `limit: Int = 100` | `List<Station>` | Exact country name match |
| `stationsByGeo` | `json/stations/bygeo` | `lat: Double`, `lon: Double`, `radius: Double` | `limit: Int = 100` | `List<Station>` | No default radius; caller supplies location scope |
| `stationsByUuid` | `json/stations/byuuid` | `uuids: String` | none | `List<Station>` | Comma-separated UUID list, mandatory |
| `getCountries` | `json/countries` | `searchterm: String` | `limit: Int = 100` | `List<Country>` | Mandatory search term |
| `stationsByCountryFuzzy` | `json/stations/bycountry/{country}` | `country: String` as path | `limit: Int = 100` | `List<Station>` | Fuzzy matching endpoint for unresolved names |

### Endpoint grouping and shared semantics

The four station-query endpoints share similar shape but differ in trigger conditions:

- `searchStations` performs a free-text name search.
- `topStations` retrieves the most-voted stations.
- `stationsByTag` sends the tag as a query parameter.
- `stationsByTagPath` sends the same tag as a path segment.

Only `stationsByTagPath` is explicitly treated as a fallback: when `stationsByTag` raises an error, the caller attempts the path variant instead of immediately surfacing the failure. All other endpoints do not automatically switch variants within this contract.

```mermaid
sequenceDiagram
    participant Caller as "Repository caller"
    participant Service as "RadioBrowserService"
    participant Mirror1 as "Primary mirror"
    participant Mirror2 as "Secondary mirror"

    Caller->>Service: stationsByTag(tag, limit, offset)
    Service->>Mirror1: GET /json/stations/bytag?tag=...
    Mirror1-->>Service: HttpException or IOException
    Caller->>Service: stationsByTagPath(tag, limit, offset)
    Service->>Mirror1: GET /json/stations/bytag/{tag}
    Mirror1-->>Service: List<Station>
    Service-->>Caller: Decoded stations
    Note over Caller,Service: Tag queries fall back only for the tag branch
```

**Diagram sources**
- [RadioBrowserService.kt:33-44](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L33-L44)
- [RadioRepositoryTest.kt:114-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L114-L122)

**Section sources**
- [RadioBrowserService.kt:8-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L75)
- [RadioRepositoryTest.kt:114-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L114-L122)

## Pagination and Ordering Semantics

The repository uses `limit` and `offset` primarily for tag-based station discovery. These two parameters allow a consumer to walk forward through potentially large result sets without re-fetching earlier pages. Because all page functions return flat `List<T>` values, the caller is responsible for updating `offset` and appending subsequent pages until the server's response shrinks below `limit`.

Ordering semantics apply distinctly to different endpoints:

| Endpoint | Ordering mechanism | Default behavior | Direction control |
|---|---|---|---|
| `getTags` | Server-side tag order field | `stationcount` | `reverse = true` puts highest counts first |
| `topStations` | Vote count | Highest votes first | Not exposed in the contract |
| `searchStations` | Search relevance | Defined by server | Not exposed in the contract |
| `stationsByTag` | Directory-defined tag sort | Server default | Not exposed in the contract |
| `stationsByGeo` | Proximity definition | Server default | Not exposed in the contract |

When `order = "stationcount"` and `reverse = true`, tags are returned from the highest number of associated stations downward. A consumer displaying genres should rely on this ordering rather than reordering locally unless later business rules require a secondary sort.

For popular-station browsing, the existing test asserts that the sequence returned by `topStations` preserves the server's vote order. Repository-level sorting and deduplication apply afterward, so downstream consumers must not assume that raw service results are alphabetically ordered.

**Section sources**
- [RadioBrowserService.kt:16-44](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L16-L44)
- [RadioRepositoryTest.kt:83-97](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L83-L97)
- [TESTING.md:15-17](file://docs/TESTING.md#L15-L17)

## Return Type Mapping

Each endpoint decodes into exactly one of three models. kotlinx.serialization maps fields case-insensitively according to their `@SerialName` declarations. Unknown fields are ignored because the client configuration enables `ignoreUnknownKeys`.

| Model | Purpose | Important properties | Nullable defaults |
|---|---|---|---|
| `Station` | Individual station record | `id`, `name`, `url`, `urlResolved`, `tags`, `country`, `bitrate`, `codec`, `geoLat`, `geoLong` | All nullable; missing values become `null` |
| `Tag` | Tag descriptor | `name`, `stationCount` | Both nullable |
| `Country` | Country descriptor | `name`, `code`, `stationCount` | Only `code` is nullable |

The `Station.favouriteKey()` helper establishes stable identity for favourites and recents. It prefers the directory UUID, then the station name, then the resolved stream URL, and finally the original URL. If none is available, identity resolution returns `null`. This fallback matters because the contract never guarantees that `stationuuid` is present in every response.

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
        +favouriteKey() String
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

    RadioBrowserService --> Station : "returns"
    RadioBrowserService --> Tag : "returns"
    RadioBrowserService --> Country : "returns"
```

**Diagram sources**
- [RadioBrowserService.kt:8-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L75)
- [Station.kt:7-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L7-L22)
- [Tag.kt:7-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L7-L10)
- [Country.kt:7-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L7-L11)

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioBrowserClient.kt:17-22](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L17-L22)

## Error Propagation Through Retrofit

The contract does not use `Response<T>` wrapping or custom exception types. Retrofit therefore propagates:

| Condition | Exception type | Typical classification |
|---|---|---|
| HTTP error response | `retrofit2.HttpException` | Status code determines retry behavior |
| Transport or cancellation failure | `java.io.IOException` | Treated as transient |
| Coroutine cancellation | `kotlin.coroutines.CancellationException` | Must not be retried |
| Successful response | Deserialized list | No wrapper involved |

`withFallback` classifies these errors before deciding what to do next:

- `IOException` represents connectivity issues or intermediate transport problems.
- `HttpException` with a status code of 500 or higher is treated as server error and retried against another mirror.
- Client-error status codes such as 4xx are not retried across mirrors; they are short-circuited.
- `CancellationException` is rethrown immediately.
- When every mirror fails, the last observed error is reported to the caller.

```mermaid
flowchart TD
    Call["Suspend service call"] --> Outcome{"Remote outcome"}
    Outcome -->|Success| Results["Return decoded list"]
    Outcome -->|IOException| ClassifyIO["IOException received"]
    Outcome -->|HttpException| CheckStatus["Read HTTP status"]
    ClassifyIO --> NextMirror["Retry next mirror"]
    CheckStatus --> ServerError{"Status ≥ 500?"}
    ServerError -->|Yes| NextMirror
    ServerError -->|No| ShortCircuit["Short-circuit and throw"]
    NextMirror --> AllFailed{"No mirrors remain?"}
    AllFailed -->|No| Call
    AllFailed -->|Yes| ReportLast["Report last mirror error"]
    ShortCircuit --> Caller["Fail caller immediately"]
```

**Diagram sources**
- [RadioRepositoryTest.kt:20-75](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L20-L75)
- [RadioBrowserService.kt:8-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L75)

**Section sources**
- [RadioRepositoryTest.kt:20-75](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L20-L75)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Worked Examples

### Fetching popular stations

A popular-station browse calls `topStations(limit = n)`. Retrofit appends `/json/stations/topvote?limit=n` and decodes the array into `List<Station>`. The existing client test verifies both the exact request path and the `User-Agent` header.

| Item | Value |
|---|---|
| Base path | `json/stations/topvote` |
| Required parameters | none |
| Optional parameter | `limit`, default `30` |
| Returned field sample | `stationuuid`, `name`, `url_resolved`, `votes` |
| Decoded destination | `Station.id`, `Station.name`, `Station.urlResolved` |

The test payload includes an unknown boolean field, confirming that unrecognized server JSON attributes are ignored rather than causing decode failures.

### Resolving country codes

Resolving countries requires `getCountries(searchterm, limit)`. The mandatory `searchterm` lets callers narrow a country list before displaying choices. Each entry becomes a `Country` object containing `name`, optional `code`, and `stationCount`. When only a name is known, `stationsByCountry` can attempt an exact name match, while `stationsByCountryFuzzy` can try broader matching as a separate endpoint with the country name embedded in the path.

| Scenario | Preferred endpoint | Parameter form |
|---|---|---|
| Match exact ISO code | `stationsByCountryCode` | `{countrycode}` path segment |
| Match exact country name | `stationsByCountry` | `{country}` path segment |
| Broad name lookup | `stationsByCountryFuzzy` | `{country}` path segment |
| Narrow country listing | `getCountries` | `searchterm` query parameter |

### Tag fallback workflow

A typical tag browse starts with `stationsByTag(tag, limit, offset)`. If that call fails for a reason unrelated to malformed user input, the caller retries with `stationsByTagPath(tag, limit, offset)`. Both support identical `limit` and `offset` semantics, so pagination state should be preserved during the retry.

**Section sources**
- [RadioBrowserClientTest.kt:28-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L28-L48)
- [RadioBrowserService.kt:11-44](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L11-L44)
- [RadioRepositoryTest.kt:114-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L114-L122)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

## Testing with MockWebServer

The recommended approach is to start a `MockWebServer`, enqueue one or more `MockResponse` values, construct a Retrofit-backed service with the mock base URL, execute the endpoint, and inspect the captured request. This avoids any network dependency and allows precise validation of generated URLs and headers.

The existing client test demonstrates the essential verification steps:

1. Create and start the mock server.
2. Enqueue a JSON array containing a minimal station object.
3. Obtain a service instance via `serviceFor(mockBaseUrl)`.
4. Invoke a single endpoint and take the single element.
5. Inspect `request.method`, `request.path`, and `request.getHeader("User-Agent")`.
6. Assert decoded fields such as `station.id` and `station.urlResolved`.

Validating `Query` serialization follows the same pattern. For example, asserting that `topStations(limit = 5)` produces the path `/json/stations/topvote?limit=5` confirms proper encoding. Add additional assertions for multi-parameter endpoints such as `stationsByTag(tag = "jazz", limit = 20, offset = 10)` to guarantee comma-delimited `uuids`, correct decimal representation for latitude and longitude, and proper URL-path escaping for tag or country segments.

Additional useful verifications include:

| Verification | Recommended assertion |
|---|---|
| Default value application | Call `topStations()` without arguments and assert the generated path includes `limit=30` |
| Multiple query parameters | Call `stationsByTag` with non-default `limit` and `offset`; verify both keys appear |
| Path substitution | Call `stationsByCountryCode` and confirm the code appears inside the path template |
| Mandatory parameter presence | Verify that `stationsByUuid` always serializes `uuids` even for a long comma-separated string |
| Request body absence | Confirm no HTTP request body is sent, since every endpoint is a GET |
| Instance caching | Reuse the same mock base URL twice and assert service identity |

**Section sources**
- [RadioBrowserClientTest.kt:11-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L11-L48)
- [RadioBrowserClient.kt:46-56](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L46-L56)
- [TESTING.md:15-17](file://docs/TESTING.md#L15-L17)

## Dependency Analysis

`RadioBrowserService` is the lowest networking abstraction in this module. Nothing outside the data layer imports it except code that needs to invoke a directory endpoint. Its direct collaborators are the three data-model classes. `RadioBrowserClient` owns construction and caching, while tests inject a fake implementation to validate repository fallback behavior.

```mermaid
graph TB
    subgraph "Data Layer"
        Service["RadioBrowserService"]
        StationModel["Station"]
        TagModel["Tag"]
        CountryModel["Country"]
        Client["RadioBrowserClient"]
    end

    subgraph "Tests"
        ClientTest["RadioBrowserClientTest"]
        RepoTest["RadioRepositoryTest<br/>FakeService"]
        StationTest["StationTest"]
    end

    Client --> Service
    Service --> StationModel
    Service --> TagModel
    Service --> CountryModel
    ClientTest --> Service
    RepoTest --> Service
    StationTest --> StationModel
```

**Diagram sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)

**Section sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Conclusion

`RadioBrowserService` is a small, focused Retrofit contract covering eleven directory endpoints. Its design keeps HTTP details outside business logic: templates, parameters, and return types describe intent, while Retrofit handles URL assembly and kotlinx.serialization handles conversion. Errors reach consumers as `HttpException` or `IOException`, allowing `withFallback` to implement clear, policy-driven mirroring.

Consumers should treat `limit` and `offset` as their primary pagination tools for tag endpoints, rely on `getTags` with `order = "stationcount"` and `reverse = true` for descending genre popularity, and preserve pagination state when falling back from `stationsByTag` to `stationsByTagPath`. Validation belongs in `MockWebServer`-based unit tests that assert serialized query strings, path substitution, response decoding, and exception handling independently of the live API.