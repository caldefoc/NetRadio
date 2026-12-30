# Resilience and Networking Optimization

<cite>
**Referenced Files in This Document**
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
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

NetRadio’s network resilience layer provides stable access to radio-browser directory information even when one or more regional API mirrors are unavailable. Its two central components are `RadioBrowserClient`, which owns HTTP client configuration, the mirror list, and reusable Retrofit adapters, and `RadioRepository`, which performs ordered mirror failover and prepares normalized results for the application UI.

This layer optimizes both reliability and resource usage:

- Requests try configured mirrors sequentially rather than repeatedly attacking one host.
- Temporary transport problems and server-side errors allow a fallback attempt.
- Deterministic request or decoding failures stop immediately because retrying them elsewhere would usually repeat the same failure.
- One shared OkHttp client preserves connection pooling across adapters.
- Per-server Retrofit adapters are retained in a concurrent map for process lifetime.
- Debug builds identify NetRadio to the upstream service and enable concise network logging; release builds omit that interceptor entirely.
- Response metadata is trimmed, lowercased for comparison, deduplicated, and limited before it reaches rendering layers.

The design intentionally favors predictable low background cost over aggressive retry storms. It accepts the occasional delay caused by waiting for a slow mirror to time out instead of introducing a second-level disk cache.

## Project Structure

The relevant network code resides in the application’s data layer. `RadioRepository` represents the preferred data-access boundary, `RadioBrowserClient` owns networking resources, and `RadioBrowserService` declares typed endpoint contracts. Unit tests use mock infrastructure to verify failover ordering, error classification, identity headers, and adapter reuse without contacting the live API.

```mermaid
graph TB
    subgraph "Application Data Layer"
        Repository["RadioRepository"]
        Client["RadioBrowserClient"]
        Contract["RadioBrowserService"]
    end

    subgraph "Networking Libraries"
        OkHttp["OkHttpClient"]
        Retrofit["Retrofit"]
        Logging["HttpLoggingInterceptor"]
    end

    Repository -->|"Obtain service for selected mirror"| Client
    Client -->|"Build once per base URL"| Retrofit
    Client -->|"Share one instance"| OkHttp
    Client -->|"Debug-only BASIC interceptor"| Logging
    Client -->|"Create typed adapter"| Contract
```

**Diagram sources**
- [RadioBrowserClient.kt:10-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L57)
- [RadioRepository.kt:7-10](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L10)
- [RadioBrowserService.kt:7-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L75)

**Section sources**
- [RadioBrowserClient.kt:10-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L57)
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserService.kt:7-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L75)

## Core Components

### RadioBrowserClient

`RadioBrowserClient` is a singleton-like object responsible for:

- Maintaining the ordered mirror list.
- Configuring JSON deserialization so unknown upstream fields do not break decoding.
- Constructing one lazily initialized `OkHttpClient`.
- Installing an explicit `User-Agent: NetRadio/1.0 (Android)` header.
- Enabling `BASIC`-level `HttpLoggingInterceptor` only when `BuildConfig.DEBUG` is true.
- Storing one Retrofit service adapter per base URL in a `ConcurrentHashMap`.
- Returning the configured service list for repository injection and testing.

The default service property resolves against the first mirror, while callers such as the repository may obtain a service explicitly for another mirror. Repeated requests to the same base URL receive the identical adapter instance.

**Section sources**
- [RadioBrowserClient.kt:10-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L57)
- [RadioBrowserClientTest.kt:17-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L17-L46)

### RadioRepository

`RadioRepository` receives its mirror list and service factory through constructor parameters, using the production client values as defaults. This makes its failover behavior testable without altering global networking objects.

Its public query operations cover:

- Searching stations by name.
- Retrieving popular stations.
- Listing tags.
- Listing stations by tag, country code, or country name.
- Looking up stations by their identifiers.

All mirrored operations flow through `withFallback`. Search and location-oriented results pass through a cleanup operation before returning, whereas popular-station results retain their upstream vote ranking.

**Section sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)

### RadioBrowserService

`RadioBrowserService` is a Retrofit endpoint declaration rather than an implementation. Each method corresponds to a radio-browser JSON route, including name search, top votes, tags, tag queries, country filtering, geographic filtering, identifier lookup, and fuzzy country matching.

Keeping this contract independent of concrete hosts allows the repository to switch the underlying base URL while retaining the same typed interface.

**Section sources**
- [RadioBrowserService.kt:7-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L75)

## Architecture Overview

A repository query normally follows this sequence:

1. A screen or view model invokes a repository operation.
2. The repository checks whether immediate validation permits avoiding a network call.
3. `withFallback` obtains the adapter associated with the current mirror.
4. The typed Retrofit service issues a GET request using the shared OkHttp client.
5. On success, the repository cleans and returns normalized data.
6. On temporary or server-side failure, it advances to the next configured mirror.
7. On deterministic failure, cancellation, or exhaustion of all mirrors, it propagates the appropriate error.

```mermaid
sequenceDiagram
    participant App as "Application Consumer"
    participant Repo as "RadioRepository"
    participant Fallback as "withFallback"
    participant Client as "RadioBrowserClient"
    participant Adapter as "RadioBrowserService Adapter"
    participant Remote as "Configured Mirror"

    App->>Repo: Request stations or metadata
    Repo->>Fallback: Execute request block
    loop "Mirror list in configured order"
        Fallback->>Client: serviceFor(base URL)
        Client-->>Fallback: Cached or newly created adapter
        Fallback->>Adapter: Invoke endpoint method
        Adapter->>Remote: Send GET request
        alt "Request succeeds"
            Adapter-->>Fallback: Decoded response
            Fallback-->>Repo: Return response
        else "Temporary or server-side failure"
            Adapter-->>Fallback: Throw retryable error
            Fallback->>Fallback: Retain last error and continue
        else "Deterministic failure"
            Adapter-->>Fallback: Throw non-retryable error
            Fallback->>Fallback: Stop further mirrors
        end
    end
    Fallback-->>Repo: Error after exhaustion or short circuit
    Repo-->>App: Normalized result or propagated failure
```

**Diagram sources**
- [RadioRepository.kt:11-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L27)
- [RadioBrowserClient.kt:23-51](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L23-L51)
- [RadioBrowserService.kt:7-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L75)

## Detailed Component Analysis

### Mirror Failover Algorithm

`withFallback` iterates through the configured server list exactly once in its original order. For each entry, it obtains the corresponding service and attempts the caller-provided request block.

The error policy is deliberately selective:

| Observed outcome | Behavior | Rationale |
|---|---|---|
| Success | Return immediately | No remaining mirror needs evaluation |
| Coroutines cancellation | Re-throw immediately | Cancellation is intentional control flow, not a network condition |
| Network exception | Store and try next mirror | Timeout, disconnection, or unreachable host may succeed elsewhere |
| HTTP status 500 or greater | Store and try next mirror | Upstream service outage may affect only one regional host |
| Other HTTP status | Stop | Client error or incompatible response is usually request-specific |
| JSON decoding or mapping failure | Stop | Another healthy mirror returning the same contract is expected to fail identically |
| Empty valid list | Stop | An empty response is a successful deterministic result, not a reason to exhaust mirrors |
| All candidates fail | Throw last captured error | Preserve actionable diagnostic information from the most recent failure |

This implementation distinguishes resilience from indiscriminate retrying. Sequential traversal avoids hammering one host. It also prevents combinatorial retries that could multiply failed requests across nested callers, consume mobile bandwidth, wake the processor for repeated DNS or TLS work, and prolong foreground loading times.

```mermaid
flowchart TD
    StartNode["Begin withFallback(block)"] --> NextMirror{"Next configured mirror available?"}
    NextMirror -->|"No"| ThrowLast["Throw last captured error"]
    NextMirror -->|"Yes"| GetService["Resolve service for base URL"]
    GetService --> TryBlock["Execute request block"]
    TryBlock --> Outcome{"Outcome"}
    Outcome -->|"Success"| ReturnResult["Return decoded result"]
    Outcome -->|"Cancellation"| Rethrow["Rethrow cancellation"]
    Outcome -->|"Network exception or HTTP status at least 500"| SaveError["Save last error"]
    SaveError --> NextMirror
    Outcome -->|"Other exception or deterministic failure"| BreakLoop["Stop iterating mirrors"]
    BreakLoop --> ThrowLast
    ThrowLast --> EndNode["Exit withFailure"]
    ReturnResult --> EndNode
    Rethrow --> EndNode
```

**Diagram sources**
- [RadioRepository.kt:11-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L27)

Unit coverage confirms that an `IOException` moves to the next mirror, a 503 response does the same, a 400 response does not, cancellation escapes unchanged, and the final failure message survives when every configured mirror fails.

**Section sources**
- [RadioRepository.kt:11-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L27)
- [RadioRepositoryTest.kt:50-105](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L50-L105)

### Per-Server Retrofit Adapter Cache

The adapter cache is a `ConcurrentHashMap` whose key is the complete base URL string used for a Retrofit instance. Lookup uses atomic insertion-on-absence semantics, allowing parallel access without replacing an existing adapter under normal map operations.

```mermaid
flowchart TD
    Request["serviceFor(baseUrl) called"] --> Lookup["Look up base URL in ConcurrentHashMap"]
    Lookup --> Exists{"Adapter already exists?"}
    Exists -->|"Yes"| Reuse["Return exact cached adapter"]
    Exists -->|"No"| Build["Build Retrofit instance"]
    Build --> Configure["Set base URL, JSON converter,<br/>and shared OkHttp client"]
    Configure --> Create["Create RadioBrowserService adapter"]
    Create --> Insert["Store adapter under base URL key"]
    Insert --> ReturnAdapter["Return adapter"]
    Reuse --> ReturnAdapter
```

**Diagram sources**
- [RadioBrowserClient.kt:44-54](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L44-L54)
- [RadioBrowserClientTest.kt:42-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L42-L46)

Adapters are never explicitly removed during runtime. This keeps Retrofit adapter instances and their shared connection-pool relationships alive for the process lifetime. Because the four configured mirrors produce at most four adapters, the bounded runtime set is small. However, if the server list becomes configurable at runtime or accumulates many unique base URLs, memory grows linearly with the number of distinct mirrors. The map has no eviction callback, expiration age, maximum-size policy, or clear operation.

The cache is keyed by full URL rather than hostname, so changing protocol, host, port, or path prefix creates a separate entry. Tests verify exact instance reuse for the same base URL.

**Section sources**
- [RadioBrowserClient.kt:44-54](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L44-L54)
- [RadioBrowserClientTest.kt:42-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L42-L46)

### OkHttp Construction and Release Logging Removal

One `OkHttpClient` is created lazily and reused by every generated Retrofit adapter. Before dispatch, an application interceptor adds the required identification header:

- Header name: `User-Agent`
- Header value: `NetRadio/1.0 (Android)`

This satisfies upstream client identification requirements while clearly attributing application traffic. The unit test verifies that outgoing requests carry exactly this header and decode representative station fields despite encountering an unknown response field.

When `BuildConfig.DEBUG` is true, a `BASIC`-level logging interceptor is added. In release builds, that interceptor is omitted during client construction. This removes logging serialization, formatting, filtering decisions, console output, and related allocation costs from every request. Although `BASIC` logs less detail than body-level logging, it still runs on a hot network path; compile-time exclusion in release is therefore more efficient than leaving it installed and merely disabling output at runtime.

**Section sources**
- [RadioBrowserClient.kt:23-42](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L23-L42)
- [RadioBrowserClientTest.kt:17-35](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L17-L35)

### Result Sanitization Pipeline

The repository applies a normalization pass to station lists:

1. Leading non-alphanumeric characters are removed from names and tags. This handles values beginning with symbols such as punctuation or spaces.
2. Names are limited to 75 characters and tags to 100 characters. Limits prevent unusually long upstream metadata from inflating rendering costs.
3. Name comparison is trimmed and lowercased. Duplicate detection therefore ignores harmless casing differences.
4. `distinctBy` retains the first entry for each normalized name. This reflects the upstream convention that a station may appear once per stream, allowing the earliest returned representation to remain visible.
5. Most station lists are sorted alphabetically by name.
6. Popular-station results skip alphabetical sorting to preserve vote-based ranking.
7. Blank searches return immediately without performing network work or failover.

Duplicate elimination depends on response shape. Radio browser directories can contain multiple records for the same logical station, often representing different streams or feeds. Deduplication removes every additional record whose normalized name matches an earlier entry, so it renders the first occurrence only. The repository stores no telemetry counter, and the repository does not record a fixed production percentage. The correct interpretation is dynamic: eliminated rows equal the number of post-sanitization name collisions, commonly driven by repeated stream listings. A single-list example proves the mechanism retains `"Jazz FM"` and discards its differently formatted case-and-whitespace variant while preserving unrelated stations.

```mermaid
flowchart TD
    Input["Upstream station list"] --> TrimNames["Trim and length-limit names"]
    TrimNames --> TrimTags["Trim and length-limit tags"]
    TrimTags --> Normalize["Normalize comparison name:<br/>trim and lowercase"]
    Normalize --> Deduplicate["Keep first record per normalized name"]
    Deduplicate --> SortDecision{"Preserve supplied ranking?"}
    SortDecision -->|"Popular stations"| PreserveOrder["Retain vote order"]
    SortDecision -->|"Search, tag, and country results"| Alphabetical["Sort by normalized name"]
    PreserveOrder --> Output["Render-ready list"]
    Alphabetical --> Output
```

**Diagram sources**
- [RadioRepository.kt:29-66](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L29-L66)
- [RadioRepositoryTest.kt:107-121](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L107-L121)

**Section sources**
- [RadioRepository.kt:29-66](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L29-L66)
- [RadioRepositoryTest.kt:107-121](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L107-L121)

## Dependency Analysis

`RadioRepository` depends on `RadioBrowserClient` through injectable defaults. The client depends on the shared OkHttp runtime, the kotlinx.serialization converter, and the `RadioBrowserService` contract. The service contract itself has no repository dependency, preventing inversion of the data flow.

Tests introduce controlled fakes that implement the service interface. This isolates failover logic from live mirrors, lets assertions count calls per mirror, and demonstrates that a 4xx response does not reach later adapters. The client test supplies a `MockWebServer` URL into the same production factory, exercising adapter creation and request-header construction without duplicating client setup.

```mermaid
graph LR
    Repo["RadioRepository"] --> Client["RadioBrowserClient"]
    Repo --> ServiceContract["RadioBrowserService"]
    Client --> ServiceContract
    Client --> OkHttp["Shared OkHttp Client"]
    Client --> Converter["Kotlinx Serialization Converter"]
    RepoTest["RadioRepository Test Fake"] -.implements.-> ServiceContract
    RepoTest --> Repo
    ClientTest["RadioBrowser Client Mock Web Server"] --> Client
```

**Diagram sources**
- [RadioRepository.kt:7-10](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L10)
- [RadioBrowserClient.kt:10-22](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L22)
- [RadioBrowserClient.kt:44-54](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L44-L54)
- [RadioRepositoryTest.kt:14-48](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L14-L48)
- [RadioBrowserClientTest.kt:17-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L17-L46)

**Section sources**
- [RadioRepository.kt:7-10](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L10)
- [RadioBrowserClient.kt:10-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L57)
- [RadioBrowserService.kt:7-75](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L75)

## Performance Considerations

### Bandwidth and CPU Protection

Sequential failover bounds each operation to one attempt per configured mirror. It does not perform fan-out requests, background probing, exponential backoff, or nested retries. Consequently, a sustained upstream problem increases total latency only until all mirrors fail, rather than generating repeated bursts against already-known-failing hosts.

The repository’s early exit for invalid input further protects bandwidth. A blank search returns an empty list before calling any service, and an empty identifier list behaves similarly. These guards prevent avoidable DNS resolution, TLS negotiation, and server processing.

### Connection Pool Lifetime

Because adapters and the OkHttp client remain alive for process lifetime, established connections may remain eligible for reuse between repository queries. This reduces connection establishment and TLS handshake overhead. It also means sockets can become stale after device sleep or prolonged inactivity; OkHttp generally validates and recovers from stale pooled connections, but the initial attempt may encounter a transient failure before establishing a fresh connection.

### Adapter Memory Growth

Every new unique base URL creates one adapter permanently for the process lifetime. With the current static list of four mirrors, growth is negligible. If a future feature discovers or accepts arbitrary mirrors at runtime, the current map requires an explicit lifecycle policy: removal when a mirror is disabled, bounded LRU eviction, expiration, or process restart. No such mechanism exists today.

### Release Build Cost

Excluding `HttpLoggingInterceptor` from release clients removes per-request logging overhead from the critical path. Keep this compile-time branch intact when changing client construction. Do not move debug-only interceptor registration into a routine that executes repeatedly unless it also maintains a strict build-mode guard.

### Disk-Cache Trade-off

The implementation does not maintain a second-level disk cache. A slow or stalled mirror can delay the operation until a timeout occurs, after which another mirror may respond successfully. Adding persistent caching could reduce those delays for repeated queries, but it introduces disk storage, invalidation, consistency, encryption, and background-write complexity. The chosen approach keeps the resilience layer lightweight while accepting occasional latency and eliminating duplicate rows before UI work begins.

[No sources needed since this section synthesizes implementation behavior and discusses design trade-offs]

## Troubleshooting Guide

### Slow or Unresponsive Mirrors

1. Check whether several mirrors appear consecutively in the configured order.
2. Confirm which server was active by inspecting `okhttp3` logs in debug builds.
3. Verify whether delays occur during connection establishment, TLS negotiation, or response transfer.
4. Measure whether only one mirror reports high elapsed time.
5. If a particular region consistently underperforms, move it toward the end of the list rather than removing it entirely.

Do not introduce blind retries around repository calls. Retry amplification would contradict the failover policy and increase bandwidth consumption.

### Stale Connections After Device Sleep

If failures occur primarily after the device has been idle:

- Reproduce the issue while observing whether the first request encounters a transport exception.
- Confirm that fallback succeeds on a following mirror.
- Review the final thrown `IOException` message when all configured mirrors fail.
- Compare Android Studio Network Profiler traces to identify connection reuse and recovery patterns.

The adapter cache intentionally remains resident to preserve pooling, so occasional stale-connection handling is part of the expected runtime profile.

### Diagnostics Commands and Tools

Use Android Studio Logcat with filters such as:

- Package filter: `com.netradio.app`
- Message/tag filter: `okhttp3`
- Optional request-related filter: `Retrofit-Adapter`

In debug builds, the `BASIC` interceptor emits concise request and response metadata. In release builds, the absence of `okhttp3` output is expected because the interceptor is never added.

To measure transferred payload sizes, read response metadata through the Retrofit response headers when working with response-capable call paths. Current suspend endpoint methods decode directly into typed models, so direct header access may require temporarily wrapping or adapting the request at a diagnostic seam. Network Profiler is preferable for validating overall bytes sent and received.

Confirm failover isolation by checking Network Profiler timelines:

- Failed mirror requests should appear individually.
- Only the selected successful mirror should contribute its meaningful payload.
- Subsequent mirrors should not execute after success.
- A 4xx response should terminate iteration.
- Multiple 500-class responses should result in fallback until a mirror succeeds.

These tool observations supplement—not replace—the repository tests for failover ordering and error classification.

### Adding or Reordering Mirrors

Mirrors are defined centrally in the client’s ordered list. To favor faster hosts:

1. Place the fastest reliable host first.
2. Prefer a stable primary mirror ahead of regional alternatives.
3. Keep backup mirrors after it.
4. Preserve trailing slashes where existing entries follow that format, because Retrofit interprets base URLs relative to the supplied path.
5. Run the client and repository tests after changes.
6. Observe failover in a debug build and confirm that requests reach the expected host in order.

Adding a mirror automatically creates at most one additional adapter in the runtime map. Removing an entry currently does not remove its adapter, so a long-running process still retains adapters created for previously configured URLs until process death.

### Endpoint Path Regression

The tag lookup operation first uses a query-form endpoint and falls back inside the request block to a path-form endpoint on a local exception. This fallback concerns API route compatibility rather than selecting a different server. It operates within the already-selected service; therefore, it does not violate the rule against retrying deterministic cross-mirror failures.

**Section sources**
- [RadioBrowserClient.kt:10-15](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L15)
- [RadioBrowserClient.kt:23-54](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L23-L54)
- [RadioRepository.kt:11-27](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L27)
- [RadioRepository.kt:68-73](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L68-L73)

## Conclusion

NetRadio’s resilience layer balances availability, predictable latency, bandwidth restraint, and memory stability. Ordered mirror traversal turns regional failures into recoverable events without turning them into retry storms. Selective error classification prevents wasted requests for deterministic conditions, while cancellation remains transparent.

The shared OkHttp client and permanent per-server adapter cache minimize repeated setup cost. Debug-only logging adds observability without imposing that cost in release builds. The sanitization pipeline reduces rendering workload by truncating oversized metadata and collapsing equivalent station identities.

The principal maintenance considerations are runtime mirror churn—because adapters are never evicted—and diagnosing stalls caused by slow or stale mirrors. For most deployments, prioritizing a fast primary mirror and maintaining reliable backups offers the strongest practical optimization. Introducing a disk cache should only be reconsidered when product requirements justify the additional storage, synchronization, and invalidation complexity.

[No sources needed since this section summarizes documented implementation behavior]

## Appendices

### Failover Verification Matrix

| Scenario | Expected action |
|---|---|
| First mirror throws a network exception | Try second mirror |
| First mirror returns 500 or above | Try second mirror |
| First mirror returns 400 | Propagate failure without attempting second mirror |
| Caller coroutine is cancelled | Propagate cancellation without retry |
| Every mirror fails | Throw the last captured error |
| Successful first mirror | Ignore remaining mirrors |
| Search name contains blank whitespace | Return empty list without a request |
| Two station names differ only in case or surrounding whitespace | Keep first normalized record |
| Top-station response is supplied in vote order | Preserve that order |
| Same adapter requested twice | Receive identical cached instance |

### Operational Checklist

- Run repository unit tests whenever failover conditions change.
- Run client tests whenever headers, converters, or adapter caching change.
- Capture `okhttp3` logs only while validating debug behavior.
- Inspect Network Profiler for unexpected duplicate payloads or retry fan-out.
- Monitor memory when mirroring becomes dynamically configurable.
- Favor latency-sensitive reliable mirrors first while retaining backup endpoints.
- Do not add blanket retries above `RadioRepository`; its classification logic already controls fallback.
- Reassess disk caching only when measured latency affects meaningful user interactions.

[No sources needed since this appendix consolidates behavior verified by cited components]