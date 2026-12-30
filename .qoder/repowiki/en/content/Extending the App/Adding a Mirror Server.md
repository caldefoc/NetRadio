# Adding a Mirror Server

<cite>
**Referenced Files in This Document**
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [README.md](file://README.md)
</cite>

## Table of Contents

1. [Introduction](#introduction)
2. [Where the Failover Pool Lives](#where-the-failover-pool-lives)
3. [Change Exactly One List](#change-exactly-one-list)
4. [Failover Contract and Ordering](#failover-contract-and-ordering)
5. [Per-Server Retrofit Caching](#per-server-retrofit-caching)
6. [User-Agent Header and Debug Interceptor](#user-agent-header-and-debug-interceptor)
7. [Pre-Flight Verification Before Enabling a Mirror](#pre-flight-verification-before-enabling-a-mirror)
8. [Updating RadioRepositoryTest for an Extra Mirror](#updating-radiorepositorytest-for-an-extra-mirror)
9. [Verification Steps](#verification-steps)

## Introduction

NetRadio discovers radio stations through the community radio-browser.info directory. Instead of calling one hard-coded host, it maintains an ordered pool of mirrors and tries them sequentially until one responds successfully.

The failover mechanism is intentionally narrow:

- The mirror list is defined in exactly one place.
- The first server is used eagerly by the shared `service` property.
- `RadioRepository.withFallback` walks the remaining servers only after a recoverable error.
- Deterministic client errors (for example HTTP 4xx) stop the loop immediately because retrying them would not change the result.
- Every request carries the standard `User-Agent: NetRadio/1.0 (Android)` header that the directory requests clients to include.

This document explains how to add a new mirror without changing any call site in the application.

[No sources needed since this section provides general context rather than analyzing specific code lines]

## Where the Failover Pool Lives

The authoritative failover order is the immutable `servers` list inside the `RadioBrowserClient` object.

```mermaid
flowchart TD
    Caller["Calling Code"] --> ServiceProperty["service: serviceFor(servers.first())"]
    RepoCall["withFallback(block)"] --> FirstMirror["First mirror via serviceFor(servers.first())"]
    FirstMirror --> NetworkOrServerError{"IOException or<br/>HttpException ≥ 500?"}
    NetworkOrServerError --> |"Yes"| NextMirror["Next mirror in servers list"]
    NextMirror --> NetworkOrServerError
    NetworkOrServerError --> |"No"| Success["Return result immediately"]
    NetworkOrServerError --> |"All mirrors failed"| ThrowLast["Throw last recorded error"]
```

**Diagram sources**
- [RadioBrowserClient.kt:12-16](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L16)
- [RadioBrowserClient.kt:36-37](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L36-L37)
- [RadioRepository.kt:14-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L29)

**Section sources**
- [RadioBrowserClient.kt:12-16](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L16)
- [RadioRepository.kt:14-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L29)

The list contains base URLs ending with a trailing slash, because they are passed directly as Retrofit `baseUrl`. Each entry is treated as an independent endpoint; no path joining occurs at this level.

Current entries establish the intended sequence: an aggregator endpoint followed by region-specific mirrors. A new mirror should be appended to the bottom of this block.

## Change Exactly One List

To enable a new mirror, edit only the private `servers` definition. Add the new URL as the final element and retain its trailing slash:

- File: `app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt`
- Block: `private val servers = listOf(...)`

The required style is one HTTPS base URL per list item with a trailing slash. Do not modify other parameters, constructor overrides, repository calls, or test fixtures unless you are also adjusting their mirror expectations.

After saving, the build uses the expanded list everywhere:

| Consumer | How it reads the list |
|---|---|
| Shared `service` property | Calls `serviceFor(servers.first())`, so the first mirror remains the primary candidate. |
| `withFallback` loop | Iterates from index zero through the end of the same list. |
| `serverList()` diagnostic helper | Returns the complete current list for inspection and tests. |
| Existing `ConcurrentHashMap` instances | Remain unaffected; keys already present are reused unchanged. |

Because the dictionary is keyed by base URL, registering a new URL does not rebuild Retrofit objects for previously requested hosts.

**Section sources**
- [RadioBrowserClient.kt:12-16](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L16)
- [RadioBrowserClient.kt:36-47](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L36-L47)
- [RadioBrowserClient.kt:57-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L57-L58)

## Failover Contract and Ordering

Every public network method in `RadioRepository` eventually invokes `withFallback`:

- Search by name.
- Top stations.
- Tag list.
- Stations by tag, including its path-based fallback.
- Stations by country code and country name.
- Fuzzy country search.
- Station lookup by UUIDs.

Inside `withFallback`, each mirror is tried in list order. After catching an exception, the method decides whether to continue:

| Error type | Continuation behavior | Reasoning |
|---|---|---|
| `CancellationException` | Retained and rethrown | Coroutine cancellation must never be swallowed. |
| `java.io.IOException` | Try next mirror | Represents transport-level failure, so another host may succeed. |
| `HttpException` with code ≥ 500 | Try next mirror | Indicates server-side failure that a healthy node can handle. |
| `HttpException` below 500 | Stop immediately | Client errors indicate invalid input or access restrictions that will not change on another mirror. |
| Any other exception | Stop immediately | Decoding or configuration errors are unlikely to resolve by switching hosts. |

If every mirror fails, the method throws the most recently recorded exception. If nothing was ever attempted, it throws a runtime exception indicating the unknown condition.

```mermaid
flowchart TD
    Start(["withFallback entry"]) --> ForEachMirror["Iterate through servers"]
    ForEachMirror --> Call["serviceFor(base).invoke(block)"]
    Call --> Result{"Method returns normally?"}
    Result --> |"Yes"| Return["Return value"]
    Result --> |"No"| Kind{"Which exception?"}
    Kind --> |"CancellationException"| ReThrow["Re-throw without looping"]
    Kind --> |"IOException"| Record["Record error and continue"]
    Kind --> |"HttpException ≥ 500"| Record
    Kind --> |"Other or HttpException < 500"| StopLoop["Break out of loop"]
    Record --> MoreMirrors{"More mirrors left?"}
    MoreMirrors --> |"Yes"| ForEachMirror
    MoreMirrors --> |"No"| ThrowLast["Throw last recorded error"]
    StopLoop --> ThrowLast
```

**Diagram sources**
- [RadioRepository.kt:14-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L29)

A practical consequence of ordering matters: when adding an additional fallback mirror, keep it last. Production mirrors should generally run before deliberately experimental or regional endpoints, because early success avoids additional network round trips.

**Section sources**
- [RadioRepository.kt:14-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L29)
- [RadioRepository.kt:39-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L39-L136)

## Per-Server Retrofit Caching

For each distinct base URL, `RadioBrowserClient` builds one `Retrofit` instance and caches the resulting `RadioBrowserService` in a concurrent hash map. The cache key is the raw base URL string.

```mermaid
classDiagram
    class RadioBrowserClient {
        -List~String~ servers
        -OkHttpClient client
        -ConcurrentHashMap~String,RadioBrowserService~ services
        +service: RadioBrowserService
        +serviceFor(baseUrl): RadioBrowserService
        +serverList(): List~String~
    }

    class RadioRepository {
        -List~String~ servers
        -serviceFor: Function
        +withFallback(block)
        +searchByName()
        +topStations()
        +tags()
        +stationsByTag()
        +stationsByCountry()
        +stationsByCountryName()
        +stationsByUuids()
    }

    class RadioBrowserService {
        <<interface>>
        +searchStations()
        +topStations()
        +getTags()
        +stationsByTag()
        +stationsByTagPath()
        +stationsByCountryCode()
        +stationsByCountry()
        +stationsByGeo()
        +stationsByUuid()
        +getCountries()
        +stationsByCountryFuzzy()
    }

    RadioBrowserClient --> RadioBrowserService : "builds and caches"
    RadioRepository --> RadioBrowserClient : "uses serverList and serviceFor"
    RadioRepository ..> RadioBrowserService : "delegates API calls"
```

**Diagram sources**
- [RadioBrowserClient.kt:12-47](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L47)
- [RadioRepository.kt:7-9](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L9)
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)

Adding a new mirror has three effects worth stating clearly:

1. The existing dictionary contents remain unchanged.
2. Requests made before the change do not switch hosts automatically.
3. Once a request includes the new base URL, Retrofit constructs one service instance for that exact key and stores it thereafter.

The shared `client` field is a lazily constructed `OkHttpClient` configured once, then reused across every cached service. That is why the `User-Agent` interceptor and, in debug builds, the logging interceptor appear in only one place.

**Section sources**
- [RadioBrowserClient.kt:22-34](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L22-L34)
- [RadioBrowserClient.kt:36-47](file://app/src/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L36-L47)

## User-Agent Header and Debug Interceptor

Every outgoing request includes the `User-Agent` header produced by an OkHttp interceptor applied during client construction. Its value is `NetRadio/1.0 (Android)`. This satisfies the radio-browser.info convention that clients identify themselves.

During development, if `BuildConfig.DEBUG` is true, the same client additionally registers an `HttpLoggingInterceptor` at `Level.BASIC`. This reveals full request and response metadata without requiring the caller to pass a separate client into each service call.

| Build flavor | Behavior |
|---|---|
| Debug | Adds `User-Agent` plus `Level.BASIC` HTTP logging. |
| Release | Adds only the `User-Agent` header; no response body logging. |
| Unit test using a mock web server | Receives the normal `User-Agent` and can assert it. |
| Unit test using injected `FakeService` | Does not use the shared client; verify identity with `RadioBrowserClientTest` instead. |

**Section sources**
- [RadioBrowserClient.kt:22-34](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L22-L34)
- [RadioBrowserClientTest.kt:31-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L31-L46)

## Pre-Flight Verification Before Enabling a Mirror

Do not blindly promote an untested endpoint. Validate reachability against the base URL before placing it in production order.

A minimal verification flow is:

1. Confirm the base URL starts with `https` and ends with `/`.
2. Send a small GET request such as `/json/stations/topvote?limit=1`.
3. Accept only responses with status codes below 500.
4. Parse the JSON response as station data.
5. Confirm the response body contains at least one recognizable station identifier.
6. Confirm the response carries a reasonable `User-Agent` expectation if inspecting captured traffic.
7. Measure latency separately from connectivity; a reachable but slow host should generally sit later in the pool.

If debugging over HTTP traffic, enable the debug build to observe the request line, headers, status, and response payload at `Level.BASIC`. For release verification, rely on successful parsing and the observable outcome rather than response-body logging.

You can also use the exposed diagnostic helper during development or diagnostics:

- `RadioBrowserClient.serverList()` returns the complete ordered pool currently compiled into the module.

This helper makes the ordering contract explicit without copying the list elsewhere.

**Section sources**
- [RadioBrowserClient.kt:12-16](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L16)
- [RadioBrowserClient.kt:57-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L57-L58)
- [RadioBrowserClientTest.kt:31-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L31-L46)

## Updating RadioRepositoryTest for an Extra Mirror

Existing tests verify the failover policy rather than the literal number of mirrors. They are built around three policies that your extra mirror must preserve:

| Test case | Current assumption | What to confirm after adding a mirror |
|---|---|---|
| Network failure moves to the next mirror | Primary throws `IOException`; second succeeds | All tested paths still attempt the first mirror and then continue. |
| Server error moves to the next mirror | Primary throws HTTP 503; second succeeds | The fallback target receives the request. |
| Client error stops iteration | Primary throws HTTP 400 | Only the first mirror is called. |
| Cancellation is not retried | Primary throws `CancellationException` | The secondary service is never invoked. |
| Last error is reported when every mirror fails | Both throw; last message wins | Adding a fourth mirror preserves “last exception wins.” |

The test factory creates fake services in position order and derives base URLs from those positions:

- Base URL format: `https://mirrorN.example/` where `N` is the array index.
- Index extraction removes the `https://mirror` prefix and `.example/` suffix, then converts the remainder to an integer.
- Because `RadioRepository` accepts both a custom `servers` list and a custom `serviceFor` mapper, the injected services do not touch real network code.

When inserting an extra mirror into a failing-path test, assign it either:

- Another failing fake service to extend the “all mirrors failed” scenario, or
- A second successful fake service if testing intermediate retries.

Do not assume only two elements exist. Extend assertions proportionally whenever a new mirror becomes part of the failure chain under test. The same applies to the primary-success scenario if the primary is changed for that test case.

A representative verification pattern follows:

1. Inject one failing mirror and one working mirror.
2. Run a query that routes through `withFallback`.
3. Assert the working mirror received at least one call.
4. Assert the failing mirror’s call count reflects the retry policy.
5. Repeat for HTTP 5xx, HTTP 4xx, and complete failure scenarios.

```mermaid
sequenceDiagram
    participant Test as "RadioRepositoryTest"
    participant Repository as "RadioRepository"
    participant Factory as "serviceFor injector"
    participant Primary as "FakeService primary"
    participant Fallback as "FakeService fallback"

    Test->>Repository: topStations()
    Repository->>Factory: serviceFor("https://mirror0.example/")
    Factory-->>Repository: Primary
    Repository->>Primary: topStations(limit)
    Primary-->>Repository: IOException or HttpException ≥ 500
    Repository->>Factory: serviceFor("https://mirror1.example/")
    Factory-->>Repository: Fallback
    Repository->>Fallback: topStations(limit)
    Fallback-->>Repository: Station list
    Repository-->>Test: Cleaned station names
```

**Diagram sources**
- [RadioRepositoryTest.kt:34-42](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L34-L42)
- [RadioRepositoryTest.kt:44-66](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L44-L66)
- [RadioRepository.kt:14-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L29)

**Section sources**
- [RadioRepositoryTest.kt:7-32](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L7-L32)
- [RadioRepositoryTest.kt:44-66](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L44-L66)
- [RadioRepositoryTest.kt:86-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L86-L122)

## Verification Steps

### Step 1: Add the mirror

Append the trailing-slash base URL to the `servers` list in `RadioBrowserClient.kt`. Confirm the list retains its previous order and that every entry begins with `https` and ends with `/`.

### Step 2: Verify unit coverage

Run the JVM unit tests without a device. At minimum:

- `./gradlew testDebugUnitTest`

Existing failures mean the failover contract changed unexpectedly. Add an assertion covering the new mirror when it participates in an explicitly failing-path test suite. If only successful discovery changes and all existing contracts hold, leave positional assertions untouched.

### Step 3: Confirm mirror identity and caching behavior

Use `RadioBrowserClientTest` to validate that:

- The `User-Agent` header equals `NetRadio/1.0 (Android)`.
- Request paths match expected query strings.
- Two `serviceFor` calls with the same base URL return the identical service instance.

These checks prove that changing the pool cannot silently create multiple per-host clients.

### Step 4: Confirm failover ordering programmatically

Add or update `RadioRepositoryTest` cases so that:

- A primary returning a 5xx results in a successful call to the fallback target.
- A primary returning 4xx never reaches the second mirror.
- Every mirror throwing causes the final recorded exception to be thrown.
- Cancellation propagates before any fallback is attempted.

### Step 5: Manual confirmation of the normal path

Install a debug build and browse a screen that loads popular stations or searches a common station name. Observe that the primary mirror responds without visible degradation. Confirm that logs show the expected host and `NetRadio/1.0 (Android)` header when running against a controlled endpoint or log-enabled capture.

### Step 6: Manual confirmation of the degraded path

There are two practical ways to validate failover:

| Approach | Method | Risk |
|---|---|---|
| Temporary test override | Replace `serverList()` or inject services through the repository constructor during testing. | Safe and repeatable. |
| Controlled primary failure | Use a local endpoint or staging proxy that returns a transport error or HTTP 5xx for one call, then restores the normal response. | Requires careful isolation; avoid breaking unrelated requests. |

Confirm that the UI continues loading from the next mirror and that only recoverable failures trigger the transition. A 4xx response should surface the original error without attempting additional mirrors.

### Step 7: Final checklist

- [ ] New URL is appended to the `servers` list.
- [ ] Trailing slash is preserved.
- [ ] Ordered pool still places stable production mirrors ahead of experimental ones.
- [ ] `RadioBrowserClientTest` still validates identity and caching.
- [ ] `RadioRepositoryTest` covers normal operation and the updated failover chain.
- [ ] Debug build shows correct `User-Agent` and optional BASIC HTTP logs.
- [ ] Normal browsing path reaches the intended primary host.
- [ ] Degraded path falls back to the intended secondary host.
- [ ] 4xx and decoding errors do not walk the remaining mirrors.

**Section sources**
- [RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [RadioRepositoryTest.kt:7-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L7-L122)
- [RadioBrowserClientTest.kt:7-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L7-L48)
- [README.md:62-77](file://README.md#L62-L77)