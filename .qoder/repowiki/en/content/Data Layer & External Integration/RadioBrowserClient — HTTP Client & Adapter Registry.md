# RadioBrowserClient — HTTP Client & Adapter Registry

<cite>
**Referenced Files in This Document**
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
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

`RadioBrowserClient` is the single network bootstrap point for NetRadio's data layer. It owns four cooperating concerns that every network call depends on:

1. **Mirror list** — the static `servers` list of four radio-browser.info mirrors (`all.api`, `de1.api`, `nl1.api`, `at1.api`).
2. **Shared `OkHttpClient`** — built lazily through a Kotlin `lazy {}` delegate and configured with a custom interceptor injecting `User-Agent: NetRadio/1 (Android)` and a conditional `HttpLoggingInterceptor` bound to `BuildConfig.DEBUG`.
3. **JSON serializer configuration** — a kotlinx `Json` instance with `ignoreUnknownKeys = true`, wired into Retrofit as the `application/json` converter factory.
4. **Per-URL Retrofit adapter registry** — a `ConcurrentHashMap<String, RadioBrowserService>` keyed by base URL, so repeated calls return the same service instance without rebuilding interceptors or codecs.

Because `RadioBrowserClient` is a Kotlin `object`, it is a process-wide singleton. This design is deliberate: the shared `OkHttpClient` enables a connection pool, DNS cache, and SSL context reuse across all calls, while the per-base-URL service map prevents Retrofit from recreating its codec factories and OkHttp interceptors on every request.

The class exposes three public members that callers consume:

| Member | Type | Purpose |
| --- | --- | --- |
| `service: RadioBrowserService` | Delegated lazy property | Default service backed by `servers.first()`. |
| `serviceFor(baseUrl: String): RadioBrowserService` | Function | Returns a cached `Retrofit` + `RadioBrowserService` for the given base URL, creating one if absent. |
| `serverList(): List<String>` | Function | Exposes the mirror list used by `RadioRepository`. |

This document explains each member, the construction contract, the test override pattern using `MockWebServer`, and common failure modes.

## Project Structure

All relevant files live under `app/src/main/java/com/netradio/app/data`:

```mermaid
graph TB
    subgraph "Data Layer"
        RBC["RadioBrowserClient<br/>(singleton object)"]
        RBS["RadioBrowserService<br/>(Retrofit interface)"]
        RR["RadioRepository<br/>(fallback + sanitization)"]
        STN["Station / Tag / Country<br/>(serializable models)"]
    end

    subgraph "Networking"
        RT["Retrofit"]
        OKH["OkHttpClient<br/>(shared via lazy {})"]
        LI["HttpLoggingInterceptor<br/>(DEBUG only)"]
        UA["Custom Interceptor<br/>User-Agent header"]
    end

    subgraph "Remote"
        MB["radio-browser.info Mirrors"]
    end

    RR -->|"serviceFor(url)"| RBC
    RBC -->|"create(service)"| RT
    RT -->|"converts JSON"| RBS
    RT -->|"executes via"| OKH
    OKH --> UA
    OKH --> LI
    OKH --> MB
```

**Diagram sources**
- [RadioBrowserClient.kt:10-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L58)
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

## Core Components

### The Mirror List

The private `servers` list is declared at class scope and enumerates four mirrors:

| Index | Base URL | Notes |
| --- | --- | --- |
| 0 | `https://all.api.radio-browser.info/` | Primary fallback mirror; used as `servers.first()` for the default `service`. |
| 1 | `https://de1.api.radio-browser.info/` | German regional mirror. |
| 2 | `https://nl1.api.radio-browser.info/` | Dutch regional mirror. |
| 3 | `https://at1.api.radio-browser.info/` | Austrian regional mirror. |

These values are never mutated after class load. `serverList()` returns the same list reference to callers, so `RadioRepository` receives an immutable snapshot of available endpoints.

**Section sources**
- [RadioBrowserClient.kt:11-16](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L16)
- [RadioBrowserClient.kt:57-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L57-L57)

### Shared OkHttpClient Built Lazily

The `client` property uses Kotlin's `by lazy` initializer to defer OkHttp construction until the first access. Inside the initializer, an `OkHttpClient.Builder` is constructed with two potential interceptors:

1. **User-Agent interceptor (always installed)** — wraps every outgoing request, copying headers from the original request and adding `User-Agent: NetRadio/1 (Android)`. The library comment notes that radio-browser.info asks clients to identify themselves.
2. **HTTP logging interceptor (conditional)** — added only when `BuildConfig.DEBUG` is `true`; configured with `HttpLoggingInterceptor.Level.BASIC`.

Because the builder is created inside the lazy block and `build()` produces an immutable `OkHttpClient`, the resulting client instance is created exactly once and shared by every `Retrofit` instance produced through `serviceFor`.

A singleton client is required for three concrete reasons:

- **Connection pool** — keeps HTTP connections alive and reuses them instead of opening a new TCP handshake per request.
- **DNS cache** — avoids redundant DNS lookups for the same hostname across successive calls.
- **SSL session reuse** — shares TLS state so renegotiation costs are amortized.

If a new `OkHttpClient` were constructed per `Retrofit`, these optimizations would be lost entirely.

**Section sources**
- [RadioBrowserClient.kt:18-38](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L18-L38)

### JSON Serializer and Retrofit Converter Factory

The `json` field holds a kotlinx serialization `Json` instance created with `ignoreUnknownKeys = true`. This setting tolerates extra fields returned by the server that NetRadio's data classes do not declare — for example, future server-side additions — instead of throwing a deserialization error.

The `Json` instance is bound to Retrofit inside `serviceFor` by calling `json.asConverterFactory(contentType)` where `contentType` is `"application/json".toMediaType()`. The returned converter factory is registered with `.addConverterFactory(...)`, which tells Retrofit to use this serializer for both request bodies (if any POST/PATCH existed) and response payloads.

**Section sources**
- [RadioBrowserClient.kt:17-17](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L17-L17)
- [RadioBrowserClient.kt:46-53](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L46-L53)

### Per-URL Service Registry

The private `services` field is a `ConcurrentHashMap<String, RadioBrowserService>` mapping a base URL string to the corresponding generated Retrofit service. It provides thread-safe lazy construction:

- `getOrPut(baseUrl) { ... }` atomically retrieves the existing entry if present, otherwise evaluates the lambda to construct a new `Retrofit` instance, registers the `Json` converter factory, attaches the shared `client`, builds the `Retrofit`, and creates the `RadioBrowserService`.
- The constructed `RadioBrowserService` is then cached under `baseUrl`.

The critical performance property here is that the entire Retrofit pipeline — including the injected `OkHttpClient` with its two interceptors and the JSON converter factory — is rebuilt **only on the first call for a given base URL**. Subsequent calls with the same `baseUrl` short-circuit through the map lookup and return the already-built service. Note that because `baseUrl` is the map key, different base URLs (i.e., different mirrors) deliberately produce distinct services.

The class also exposes a delegated lazy property `service` initialized to `serviceFor(servers.first())`, giving callers a ready-to-use default service pointing at the primary mirror.

**Section sources**
- [RadioBrowserClient.kt:39-54](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L39-L54)

## Architecture Overview

The following diagram shows how `RadioRepository` flows through `RadioBrowserClient.serviceFor(url)` into Retrofit, OkHttp, and finally a remote mirror. Mirror rotation happens inside `RadioRepository.withFallback`, which iterates the `servers` list and retries on specific failure types.

```mermaid
sequenceDiagram
    participant Caller as "UI / ViewModel"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Map as "services ConcurrentHashMap"
    participant Retrofit as "Retrofit"
    participant OkHttp as "OkHttpClient (shared)"
    participant UA as "User-Agent Interceptor"
    participant Log as "HttpLoggingInterceptor"
    participant Mirror as "radio-browser.info Mirror"

    Caller->>Repo: stationsByCountryCode(code, limit)
    Repo->>Repo: withFallback(block)
    loop for each base in servers
        Repo->>Client: serviceFor(base)
        Client->>Map: getOrPut(base)
        alt cache miss
            Map-->>Client: create Retrofit + service
            Client-->>Repo: RadioBrowserService
        else cache hit
            Map-->>Client: existing service
            Client-->>Repo: RadioBrowserService
        end
        Repo->>Retrofit: execute(searchStations / bycountrycodeexact/{code})
        Retrofit->>OkHttp: dispatch request
        OkHttp->>UA: inject User-Agent
        UA->>Log: pass through (DEBUG only)
        Log->>Mirror: TCP + TLS over HTTP
        Mirror-->>Log: response body
        Log-->>OkHttp: proceed
        OkHttp-->>Retrofit: raw bytes
        Retrofit-->>Repo: List<Station>
        Repo-->>Caller: clean() deduplicated list
    end
```

**Diagram sources**
- [RadioBrowserClient.kt:11-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L57)
- [RadioRepository.kt:11-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L29)
- [RadioBrowserService.kt:8-21](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L8-L21)

## Detailed Component Analysis

### Public Members Reference

#### `service: RadioBrowserService by lazy { serviceFor(servers.first()) }`

| Attribute | Value |
| --- | --- |
| Visibility | `val` (public) |
| Type | `RadioBrowserService` |
| Initialization | Delegated with `by lazy`, evaluated on first access |
| Base URL | `servers.first()` → `https://all.api.radio-browser.info/` |
| Caching behavior | Returns the same `RadioBrowserService` instance for the remainder of the process lifetime |

Usage: `RadioRepository` can receive the fully constructed default service directly when it only needs the primary mirror. The lazy delegation means no network stack is touched until the property is actually read.

**Section sources**
- [RadioBrowserClient.kt:39-39](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L39-L39)

#### `fun serviceFor(baseUrl: String): RadioBrowserService`

| Attribute | Value |
| --- | --- |
| Visibility | `fun` (public) |
| Parameter | `baseUrl: String` — full HTTPS base URL ending with `/` |
| Return type | `RadioBrowserService` |
| Side effects | Creates and caches a new `Retrofit` + `RadioBrowserService` pair on first call per unique `baseUrl` |
| Thread safety | Provided by `ConcurrentHashMap.getOrPut` |

Inside the lambda, a `MediaType` is derived from `"application/json"`, a `Retrofit.Builder` is populated with the base URL, the JSON converter factory, and the shared client, and the service is materialized via `.create(RadioBrowserService::class.java)`. The result is stored in the `services` map keyed by `baseUrl`.

The method signature is intentionally generic so tests can substitute an alternative implementation: the constructor-level DI contract accepts `(String) -> RadioBrowserService` as a parameter with `RadioBrowserClient::serviceFor` as the default.

**Section sources**
- [RadioBrowserClient.kt:41-53](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L41-L53)
- [RadioRepository.kt:7-7](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L7)

#### `fun serverList(): List<String>`

| Attribute | Value |
| --- | --- |
| Visibility | `fun` (public) |
| Return type | `List<String>` — unmodifiable view of the internal `servers` list |
| Usage | Consumed by `RadioRepository` as the default mirror source |

Returns the `servers` list directly, giving `RadioRepository` a fixed ordering it relies upon: the primary mirror is index 0 and is tried first, with subsequent regional mirrors attempted on retryable failures.

**Section sources**
- [RadioBrowserClient.kt:11-16](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L16)
- [RadioBrowserClient.kt:57-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L57-L57)

### Constructor-Level Dependency Injection Contract

`RadioRepository` declares its dependencies as constructor parameters with sensible defaults that resolve back to `RadioBrowserClient`:

| Parameter | Type | Default | Effect |
| --- | --- | --- | --- |
| `servers` | `List<String>` | `RadioBrowserClient.serverList()` | Supplies the ordered mirror list. |
| `serviceFor` | `(String) -> RadioBrowserService` | `RadioBrowserClient::serviceFor` | Supplies the service factory closure. |

The default values mean production code constructs `RadioRepository` with no arguments and still gets full functionality. Test code overrides either or both parameters to point at an in-process `MockWebServer`. For example, `RadioBrowserClientTest` starts a `MockWebServer`, enqueues a `MockResponse`, and obtains a service through `RadioBrowserClient.serviceFor(server.url("/").toString())` to exercise real Retrofit/OkHttp plumbing without touching the network.

**Section sources**
- [RadioRepository.kt:7-9](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L9)
- [RadioBrowserClientTest.kt:31-41](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L31-L41)

### Mirror Rotation Flow

`RadioRepository.withFallback` implements mirror rotation. Its decision logic:

```mermaid
flowchart TD
    Start(["withFallback(block)"]) --> Init["lastError = null<br/>index i = 0"]
    Init --> Loop{"i < servers.size?"}
    Loop -->|"No"| ThrowErr["throw lastError ?: RuntimeException('Unknown error')"]
    Loop -->|"Yes"| GetSvc["svc = serviceFor(servers[i])"]
    GetSvc --> TryBlock["call block(svc)"]
    TryBlock --> Success{"Call succeeded?"}
    Success -->|"Yes"| ReturnResult["return result"]
    Success -->|"No"| CatchEx["capture e as lastError"]
    CatchEx --> CheckCancel{"e is CancellationException?"}
    CheckCancel -->|"Yes"| Propagate["rethrow immediately"]
    CheckCancel -->|"No"| Classify["isNetwork = e is IOException<br/>isServerError = e is HttpException && code >= 500"]
    Classify --> Decide{"isNetwork OR isServerError?"}
    Decide -->|"No"| BreakOut["break - stop trying other mirrors"]
    Decide -->|"Yes"| NextIdx["i++ and continue"]
    NextIdx --> Loop
    BreakOut --> Loop
    ReturnResult --> End(["Exit"])
    ThrowErr --> End
    Propagate --> End
```

**Diagram sources**
- [RadioRepository.kt:11-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L29)

Key behaviors worth highlighting:

- `CancellationException` is always rethrown without being treated as a retriable failure, preserving cancellation semantics for coroutine consumers.
- Only `IOException` (network errors) and `HttpException` with status `>= 500` (server errors) cause the loop to advance to the next mirror. A decoding error or a `4xx` error breaks out early because repeating the same payload against another mirror is pointless.
- After exhausting all attempts, the method throws the last captured exception, falling back to a `RuntimeException("Unknown error")` guard when nothing was recorded.

### Retrofit Service Interface

`RadioBrowserService` defines ten `suspend` endpoints covering search, top-vote, tags, by-tag, by-country, geo proximity, UUID lookup, and countries listing. Every endpoint returns a list of serializable models (`Station` or `Tag` or `Country`) and maps query/path parameters onto Retrofit annotations.

Notable pairing detail: `stationsByTag(tag, limit, offset)` and `stationsByTagPath(tag, tag, limit, offset)` are both available. The repository's `stationsByTag` attempts the query-parameter variant first and falls back to the path variant only on `Exception`, which guards against mirrors that handle the query parameter differently.

**Section sources**
- [RadioBrowserService.kt:6-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L6-L76)

### Test Strategy with MockWebServer

`RadioBrowserClientTest` demonstrates two things:

1. **End-to-end verification of the HTTP contract.** `requests identify the app and decode station fields` enqueues a JSON array containing a known shape including an extraneous `"unknown"` field, asserts the `GET` method, the expected path with query params, the `User-Agent` header, and decoded `station.id` and `station.urlResolved`.
2. **Instance sharing assertion.** `same base url reuses one service instance` asserts strict identity equality of two `serviceFor(...)` results obtained for the same base URL, confirming the `ConcurrentHashMap` cache works.

The setup/shutdown lifecycle starts a `MockWebServer` before each test and shuts it down afterwards, isolating requests between tests.

**Section sources**
- [RadioBrowserClientTest.kt:16-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L16-L48)

## Dependency Analysis

The dependency direction is strictly downward: UI/ViewModel → Repository → Client → Retrofit → OkHttp → Network. There is no feedback edge; `RadioBrowserClient` has no knowledge of `RadioRepository` or the UI tier.

```mermaid
graph LR
    VM["ViewModel / Screens"] --> RR["RadioRepository"]
    RR --> RBC["RadioBrowserClient"]
    RBC --> RBS["RadioBrowserService"]
    RBC --> MAP["services ConcurrentHashMap"]
    RBC --> RTB["Retrofit.Builder"]
    RTB --> RT["Retrofit"]
    RBC --> CK["OkHttpClient"]
    CK --> IP1["User-Agent Interceptor"]
    CK --> IP2["HttpLoggingInterceptor"]
    RT --> RBS
    CK --> NET["remote mirror"]
```

**Diagram sources**
- [RadioBrowserClient.kt:11-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L11-L57)
- [RadioRepository.kt:7-9](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L9)

Coupling observations:

- `RadioRepository` couples to `RadioBrowserClient` only through two function-typed parameters, making it trivially substitutable.
- `RadioBrowserClient` has no runtime dependency on `RadioRepository`; it is pure infrastructure.
- The only mutable shared state in `RadioBrowserClient` is the `services` map, guarded by a concurrent map.
- External libraries involved: OkHttp, Retrofit, kotlinx.serialization, and the kotlinx `Json` builder.

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Performance Considerations

Several properties drive performance:

- **Lazy OkHttp construction.** Because `client` uses `by lazy`, the builder and its interceptors are allocated on first access. In practice the first `serviceFor` call triggers both the client and the first Retrofit instance together, but never before a call occurs.
- **Interceptors are cheap but not free.** Adding an interceptor allocates an object and adds a callback into the chain. Keeping a single `OkHttpClient` means this allocation happens once rather than per `Retrofit` build.
- **`ignoreUnknownKeys` avoids exceptions.** Tolerating unknown keys prevents costly stack unwinding paths during deserialization of evolving APIs.
- **`ConcurrentHashMap.getOrPut` coalesces hot paths.** Once a service exists for a base URL, the `serviceFor` body does not execute; only the map lookup runs. This avoids rebuilding codec factories on every `withFallback` iteration when multiple mirrors succeed quickly.
- **Connection pooling.** A shared client allows TCP and TLS sessions to persist across calls, reducing latency for frequently queried mirrors such as the primary `all.api`.
- **Potential overhead:** Building a new `Retrofit` per distinct base URL is intentional but costs more than a cache hit. If mirror enumeration grows significantly, consider capping the number of simultaneous mirrors or warming only the most common ones.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Mirror Rotation Failures

**Symptom:** Calls hang or ultimately fail even though some mirrors are healthy.

**Likely causes and checks:**

1. **Non-retriable exceptions terminate the loop early.** A `4xx` `HttpException` or a decoding failure stops trying further mirrors. Inspect the caught exception type inside `withFallback` to determine whether a mirror-specific problem should be ignored.
2. **Mirror availability is geographic.** A mirror reachable globally (`all.api`) may work where regional mirrors cannot. Confirm connectivity for `de1.api`, `nl1.api`, and `at1.api`.
3. **`services` map stale entries.** Because the key is the full base URL, changing the trailing slash format would yield a separate cache entry. Ensure the same literal strings reach `serviceFor`.
4. **Fallback exhausts without recording.** If `block` is never invoked (impossible per current code), `lastError` stays null and `RuntimeException("Unknown error")` is thrown. Validate that `servers` is non-empty before use.

**Diagnostic approach:** enable `HttpLoggingInterceptor` in debug builds and inspect the full chain of retries.

**Section sources**
- [RadioRepository.kt:11-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L29)

### Logging Interceptor Verbose Output Leaking Credentials

**Symptom:** Sensitive values appear in log output.

**Cause:** `HttpLoggingInterceptor` prints the entire outbound request, including headers. Any authorization tokens, bearer credentials, or query parameters placed directly in the URL or header map will be written to logs.

**Mitigations:**

- Keep `Level.BASIC` rather than upgrading to `BODY` or `HEADERS`, which print more content.
- Never put secrets in request headers; prefer putting them in dedicated, masked fields.
- Disable the interceptor outside debug builds — it is already gated by `BuildConfig.DEBUG`, so verify the build variant that ships to production sets `DEBUG = false`.

**Section sources**
- [RadioBrowserClient.kt:29-35](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L29-L35)

### Retrofit Builder Overhead When Cache Is Bypassed

**Symptom:** Slow startup or CPU spikes when many distinct base URLs are requested rapidly.

**Cause:** Every distinct `baseUrl` bypasses the `services` map and constructs a fresh `Retrofit`, its `Json` converter factory, and an associated pipeline. Although `OkHttpClient` is shared, each `Retrofit` build rebuilds codec registration.

**Mitigations:**

- Always derive `baseUrl` from a canonical set of constants matching `servers` so hits land in the cache.
- Avoid constructing ad-hoc URLs with differing suffixes as map keys.
- Monitor the size of `services`; it grows linearly with distinct base URLs used during the process lifetime.

**Section sources**
- [RadioBrowserClient.kt:39-53](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L39-L53)

## Conclusion

`RadioBrowserClient` is a compact but strategically designed singleton that centralizes NetRadio's networking bootstrap. Its four mirrors form a resilient mirror list consumed by `RadioRepository`, whose `withFallback` policy rotates on network and 5xx failures while letting client-side and decoding errors break out immediately. The lazily constructed shared `OkHttpClient` supplies connection-pooling, DNS caching, and SSL session reuse, while the per-base-URL `ConcurrentHashMap` cache guarantees that each Retrofit pipeline — interceptors plus codec factory — is built exactly once. The constructor-level DI contract makes the whole subsystem trivially swappable for `MockWebServer`-based tests, and the `ignoreUnknownKeys = true` serializer choice keeps compatibility durable against server evolution. Together these pieces give NetRadio a predictable, testable, and high-performance data-plane entry point.

[No sources needed since this section summarizes without analyzing specific files]