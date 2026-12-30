# Adapter-Based Retrofit Client

<cite>
**Referenced Files in This Document**
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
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
This document explains the adapter-based Retrofit client used by RadioBrowser access in the NetRadio application. The design centers on a single `object` that owns one shared HTTP stack and lazily caches per-server service adapters so repeated requests for the same mirror avoid recreating OkHttp connection pools or interceptors.

The flow is:
- `RadioRepository` receives mirrors and a lambda that produces `RadioBrowserService` instances.
- It delegates instance creation to `serviceFor(baseUrl)` on `RadioBrowserClient`.
- `RadioBrowserClient` looks up or builds a `Retrofit` instance cached by base URL.
- A generated-style `RadioBrowserService` interface adapter is created from that `Retrofit` and returned for immediate network use.

This document covers purpose, implementation details, cache behavior, builder configuration, adapter acquisition, repository integration, trade-offs, mirror updates, and debugging guidance.

## Project Structure
The relevant source files live under the app data layer:

```mermaid
graph TB
    subgraph "Data Layer"
        C["RadioBrowserClient<br/>cache + builder"]
        S["RadioBrowserService<br/>adapter interface"]
        R["RadioRepository<br/>mirror fallback + cleanup"]
        ST["Station<br/>@Serializable model"]
        CO["Country<br/>@Serializable model"]
        TG["Tag<br/>@Serializable model"]
    end

    R --> C
    C --> S
    S --> ST
    S --> CO
    S --> TG
```

**Diagram sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

## Core Components
- `RadioBrowserClient`
  - Owns the shared list of default servers.
  - Builds one shared `OkHttpClient` through `lazy`, applying a request interceptor that sets `User-Agent`.
  - Conditionally adds HTTP logging only in debug builds.
  - Maintains a `ConcurrentHashMap<String, RadioBrowserService>` keyed by base URL.
  - Exposes `serviceFor(baseUrl)` and a convenience lazy `service` pointing at the first configured server.

- `RadioBrowserService`
  - Declares suspend functions annotated with Retrofit HTTP annotations.
  - Acts as the generated-style adapter interface obtained from `Retrofit.create(...)` using Kotlin reflection (`::class.java`).

- `RadioRepository`
  - Receives `servers` and `serviceFor` during construction, with defaults taken from `RadioBrowserClient`.
  - Implements mirror fallback for recoverable errors and local cleanup such as sanitization and deduplication.

**Section sources**
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)

## Architecture Overview
The following diagram shows the runtime collaboration between the repository, the cache, the Retrofit builder, and the service adapter.

```mermaid
sequenceDiagram
    participant Caller as "Caller / ViewModel"
    participant Repo as "RadioRepository"
    participant Cache as "RadioBrowserClient.services map"
    participant Builder as "Retrofit.Builder"
    participant Client as "OkHttpClient (shared)"
    participant Adapter as "RadioBrowserService"

    Caller->>Repo: searchByName(...)
    Repo->>Repo: pick next mirror
    Repo->>Cache: getOrPut(baseUrl)
    alt Not cached
        Cache-->>Repo: null
        Repo->>Builder: configure baseUrl + converter + client
        Builder->>Client: attach OkHttpClient
        Builder->>Adapter: create(interface)
        Cache-->>Builder: RadioBrowserService
        Builder-->>Cache: store instance
    else Cached
        Cache-->>Repo: RadioBrowserService
    end
    Repo->>Adapter: call suspend API
    Adapter-->>Caller: decoded List<Station>
```

**Diagram sources**
- [RadioBrowserClient.kt:29-52](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L29-L52)
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)
- [RadioRepository.kt:12-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L12-L27)

## Detailed Component Analysis

### RadioBrowserClient — Lazy Retrofit Instance Management
Purpose:
- Build a `Retrofit` per base URL once and reuse it for subsequent calls.
- Avoid recreating OkHttp connection pools, interceptors, JSON converters, and adapters on every API call.

Cache strategy:
- Uses `ConcurrentHashMap<String, RadioBrowserService>`.
- Entry point is `serviceFor(baseUrl)`, which performs `getOrPut(baseUrl) { ... }`.
- Returns the cached instance when present; otherwise constructs a new `Retrofit` via `Retrofit.Builder`, applies a shared OkHttp client and JSON converter, creates the service adapter, stores it under the key, and returns it.

Shared OkHttp configuration:
- Built once inside `private val client: OkHttpClient by lazy { ... }`.
- Adds an inline request interceptor that sets the `User-Agent` header to `NetRadio/1.0 (Android)`.
- If `BuildConfig.DEBUG` is true, adds a `HttpLoggingInterceptor` at level `BASIC`.
- Every mirrored client reuses this same OkHttp instance.

Default servers and factory access:
- Holds a private `List<String>` containing default mirror URLs.
- Provides `serverList()` for reading that mirror list.
- Also exposes a lazy convenience property `service` bound to the first server, useful when only one endpoint is needed.

Testing contract:
- Tests confirm that the `User-Agent` header is injected.
- Tests confirm that two calls with the same base URL return the identical `RadioBrowserService` instance, proving cache reuse.

Trade-off:
- The static cache lives for the lifetime of the process. This prevents accidental recreation but means that changing mirrors at runtime requires clearing or replacing the cache explicitly elsewhere if desired.

**Section sources**
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [RadioBrowserClientTest.kt:24-47](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L24-L47)

#### Flowchart — Cache Lookup and Retrofit Construction
```mermaid
flowchart TD
    Start(["serviceFor(baseUrl)"]) --> Lookup["services.getOrPut(baseUrl)"]
    Lookup --> Found{"Instance found?"}
    Found -->|Yes| ReturnCached["Return cached RadioBrowserService"]
    Found -->|No| Build["Build Retrofit.Builder()"]
    Build --> SetBase["Set base URL"]
    SetBase --> AddConverter["Add kotlinx.serialization JSON converter"]
    AddConverter --> AttachClient["Attach shared OkHttpClient"]
    AttachClient --> CreateAdapter["create(RadioBrowserService::class.java)"]
    CreateAdapter --> Store["Store in services map"]
    Store --> ReturnNew["Return new RadioBrowserService"]
    ReturnCached --> End(["Exit"])
    ReturnNew --> End
```

**Diagram sources**
- [RadioBrowserClient.kt:45-52](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L45-L52)

### RadioBrowserService — Generated Adapter Interface
Role:
- Represents the remote API surface through Retrofit annotations.
- Each function declares a suspend signature returning deserialized domain models.

Endpoints covered:
- Search stations.
- Top-voted stations.
- Tags.
- Stations by tag (query form) and by tag path.
- Stations by country code and fuzzy country name.
- Geo-based station lookup.
- Stations by UUID list.
- Countries.

Serialization targets:
- Response lists are mapped to `List<Station>`, `List<Tag>`, or `List<Country>`, all declared as Kotlin data classes with `@Serializable` and optional `@SerialName` mappings.

Integration note:
- There is no hand-written generated class. Instead, `Retrofit.create(RadioBrowserService::class.java)` constructs the adapter at runtime using the supplied `OkHttpClient`, base URL, and conversion factories.

**Section sources**
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

### RadioRepository — Mirror Selection and Service Delegation
Factory pattern:
- The constructor accepts:
  - `servers: List<String>` with a default derived from `RadioBrowserClient.serverList()`.
  - `serviceFor: (String) -> RadioBrowserService` with a default delegate to `RadioBrowserClient::serviceFor`.
- This indirection means the repository never constructs or manages the Retrofit lifecycle directly.

Mirror fallback:
- Internal helper `withFallback(block)` iterates over configured mirrors, obtains a service for each mirror through `serviceFor(base)`, runs the block, and:
  - Propagates `CancellationException` without retrying other mirrors.
  - Treats `IOException` and server-side errors (`HttpException` with status `≥ 500`) as retriable across mirrors.
  - Stops immediately for client errors such as `4xx`, because they are unlikely to succeed on another mirror.
  - Re-throws the last caught error if all mirrors fail.

Local cleanup and precedence:
- Sanitizes names and tags before display/storage.
- Deduplicates stations by normalized name while preserving the first occurrence.
- Preserves vote order for top stations.
- For tag lookups, retries the path-style endpoint when the query-style endpoint fails.

Testing highlights:
- Verifies fallback on network failure.
- Verifies fallback on server errors.
- Verifies that client errors do not trigger further mirror retries.
- Verifies cancellation is propagated without swallowing or retrying.
- Verifies last error propagation when all mirrors fail.
- Verifies that top station ordering is preserved.
- Verifies sanitization, deduplication, blank-search shortcut, and the tag-path fallback behavior.

**Section sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

### Class Relationships
The relationship below shows how repository and client collaborate with Retrofit and the generated-style adapter.

```mermaid
classDiagram
    class RadioBrowserClient {
        -List~String~ servers
        -Json json
        -OkHttpClient client
        -ConcurrentMap~String,RadioBrowserService~ services
        +service : RadioBrowserService
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }

    class RadioRepository {
        -List~String~ servers
        -(String)->RadioBrowserService serviceFor
        -withFallback(block) T
        -String.sanitize(maxLength) String?
        -List~Station~.clean(sort) List~Station~
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(code, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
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

    class Retrofit {
        +create(adapterClass) Any
    }

    class OkHttpClient

    RadioRepository --> RadioBrowserClient : "delegates serviceFor()"
    RadioBrowserClient --> Retrofit : "builds and caches per base URL"
    Retrofit --> RadioBrowserService : "create()"
    RadioBrowserClient --> OkHttpClient : "applies headers and logging"
```

**Diagram sources**
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)

## Dependency Analysis
Key dependency relationships and their implications:
- `RadioRepository` depends on a `(String) -> RadioBrowserService` factory rather than concrete Retrofit objects.
- `RadioBrowserClient` depends on:
  - `OkHttp` for networking and logging interception.
  - Kotlinx serialization converter provided through `asConverterFactory`.
  - Retrofit for producing service adapters.
- Retrofit adapters depend on the configured base URL, OkHttp client, and JSON converter.

External dependencies include Retrofit, OkHttp, and Kotlinx serialization. The design intentionally isolates those dependencies behind the client and repository abstractions.

```mermaid
graph LR
    Repo["RadioRepository"] --> Factory["(String)->RadioBrowserService"]
    Factory --> Client["RadioBrowserClient"]
    Client --> Map["ConcurrentHashMap<URL, Service>"]
    Client --> RetrofitC["Retrofit (per URL)"]
    RetrofitC --> OkHttp["OkHttpClient"]
    RetrofitC --> Converter["JSON Converter"]
    RetrofitC --> Adapter["RadioBrowserService"]
```

**Diagram sources**
- [RadioRepository.kt:7-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L27)
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)

**Section sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)

## Performance Considerations
- One shared `OkHttpClient`: All mirrored clients share a single OkHttp instance created once through `lazy`. Connection pools, DNS resolver caches, and SSL context caching are therefore reused.
- Per-base-url Retrofit and adapter cache: `ConcurrentHashMap.getOrPut` guarantees that repeated calls for the same URL return the same `RadioBrowserService`. Retrofit internally keeps its own state such as the converted client and codec references.
- No per-call Retrofit construction: Because `serviceFor(baseUrl)` only constructs a new `Retrofit` when the key is absent, network calls avoid heavy object creation overhead.
- Costly side effect: Adding a new mirror does not require rebuilding the shared `OkHttpClient`; it only requires updating the `servers` list so the repository can try additional endpoints.

Potential optimization opportunities:
- Consider expiring or invalidating mirrors based on health checks if long-lived connections begin targeting unhealthy nodes.
- Monitor cache growth if mirrors are dynamically extended by callers.
- Ensure `limit` values remain reasonable to control response size and deserialization cost.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Logging enabled versus disabled builds
- Enabled build: When `BuildConfig.DEBUG` is true, a `HttpLoggingInterceptor` at level `BASIC` is added to the shared client. Expect method, URL, content type, body summary, and timing lines for requests made through any mirror.
- Disabled build: The logging interceptor is not registered. Network calls still occur; only application-level logs remain visible.

How to verify the difference:
- Switch build variants between debug and release.
- Observe whether HTTP logging appears around network operations.
- Confirm that `User-Agent: NetRadio/1.0 (Android)` is always present, regardless of build variant.

Common symptoms and causes:
- No HTTP output in debug builds: Verify that `BuildConfig.DEBUG` is true for the selected build variant and that the request goes through the client’s shared OkHttp instance.
- Duplicate entries: Some logging frameworks may record the same interceptor invocation twice if a separate logger is attached elsewhere. Keep logging additive at one level.
- Missing `User-Agent`: If requests reach the service, ensure the client is constructed by `RadioBrowserClient`. Manually constructing OkHttp without the interceptor will omit the header.

Mirror rotation pitfalls:
- Network failures and server-side errors trigger migration to the next mirror.
- Client errors (`4xx`) stop early and are not retried on other mirrors.
- Cancellation exceptions propagate immediately without attempting alternative mirrors.
- If every mirror fails, the repository throws the last observed exception. Validate error messages to distinguish network connectivity issues from server-side problems.

Testing hooks:
- Inject a fake `RadioBrowserService` implementation into the repository.
- Control responses and error behaviors.
- Assert that the fallback logic chooses correct mirrors and preserves expected result ordering.

**Section sources**
- [RadioBrowserClient.kt:21-42](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L21-L42)
- [RadioRepository.kt:12-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L12-L27)
- [RadioRepositoryTest.kt:54-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L54-L122)
- [RadioBrowserClientTest.kt:24-47](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L24-L47)

## Conclusion
`RadioBrowserClient` implements an efficient, thread-safe, cache-backed entry point for Retrofit adapters. The combination of a single shared `OkHttpClient` and a per-base-URL `ConcurrentHashMap` ensures that repeated network operations against the same mirror reuse connection pools and adapters, while keeping mirror selection simple and testable through the `RadioRepository` factory lambda.

When maintaining this feature, remember:
- Changing mirrors means updating the server list passed to `RadioRepository`, not touching the shared client builder.
- Endpoint changes must be reflected both in `RadioBrowserService` annotations and in the corresponding repository method.
- Debug logging is gated by `BuildConfig.DEBUG`, while the `User-Agent` header is always applied.
- Use repository tests to validate mirror fallback, cleanup, and error propagation without depending on real networks.

[No sources needed since this section summarizes without analyzing specific files]