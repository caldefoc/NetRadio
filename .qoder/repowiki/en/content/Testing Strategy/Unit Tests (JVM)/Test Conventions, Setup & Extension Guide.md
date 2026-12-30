# Test Conventions, Setup & Extension Guide

<cite>
**Referenced Files in This Document**
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [docs/TESTING.md](file://docs/TESTING.md)
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Run Surface and Report Locations](#run-surface-and-report-locations)
3. [Shared Setup Patterns Across Every Test Class](#shared-setup-patterns-across-every-test-class)
4. [Mocking Contract for the Data Layer](#mocking-contract-for-the-data-layer)
5. [Assertion Discipline](#assertion-discipline)
6. [Android Dependencies Worked Around by These Tests](#android-dependencies-worked-around-by-these-tests)
7. [Checklist for Adding a New Unit Test Class](#checklist-for-adding-a-new-unit-test-class)
8. [Known Coverage Gaps and Where to Look Instead](#known-coverage-gaps-and-where-to-look-instead)

## Introduction
This document is the single reference for operating and extending the JVM unit-test suite under `app/src/test/java/com/netradio/app`. It consolidates conventions that are already visible across the existing tests: Robolectric-based persistence tests, MockWebServer-backed HTTP tests, a shared DataStore isolation pattern using a randomly named per-test cache file, and a strict contract around the `FakeService` used by `RadioRepositoryTest`.

It also states what these tests cannot exercise — most notably playback and real network behaviour — so that maintainers do not spend time looking for JUnit classes that do not exist.

## Run Surface and Report Locations

Every test here runs on the host JVM through Gradle; no emulator or physical device is required.

| What | Command | Notes |
|---|---|---|
| Full suite | `./gradlew :app:testDebugUnitTest` | Executes all classes under `app/src/test/java`; the full application build is not needed. |
| Single class | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.store.SettingsStoreTest'` | The fully qualified class name is required because there are multiple packages. |
| Package filter | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.*'` | Matches every test class inside the data package (`StationTest`, `RadioBrowserClientTest`, `RadioRepositoryTest`). |
| One test method | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.RadioRepositoryTest.network failure*'` | Backtick-quoted description strings from test methods match exactly, including spaces. |

The following table maps every existing test class to its package and command surface.

| Test class | Invocation example |
|---|---|
| `com.netradio.app.data.StationTest` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.StationTest'` |
| `com.netradio.app.data.RadioBrowserClientTest` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.RadioBrowserClientTest'` |
| `com.netradio.app.data.RadioRepositoryTest` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.data.RadioRepositoryTest'` |
| `com.netradio.app.store.SettingsStoreTest` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.store.SettingsStoreTest'` |
| `com.netradio.app.store.UserDataBackupTest` | `./gradlew :app:testDebugUnitTest --tests 'com.netradio.app.store.UserDataBackupTest'` |

Reports are written by Gradle into the standard location after each run:

- HTML report — open `app/build/reports/tests/testDebugUnitTest/index.html` and navigate to a specific class.
- Per-test detail — `app/build/reports/tests/testDebugUnitTest/classes/<fully.qualified.ClassName>.html`.
- JUnit XML for CI — `app/build/test-results/testDebugUnitTest/*.xml`.

Because the suite is executed as `testDebugUnitTest`, the reports live under the `debug` variant directory even though no APK is installed. If a fresh HTML report is stale, re-run Gradle rather than opening a cached browser window.

```mermaid
flowchart LR
    Gradle["Gradle testDebugUnitTest task"] --> JVM["Host JVM with Robolectric, JUnit 4 and coroutines-test"]
    JVM --> StationTest["StationTest"]
    JVM --> ClientTest["RadioBrowserClientTest via MockWebServer"]
    JVM --> RepoTest["RadioRepositoryTest via FakeService"]
    JVM --> StoreTest["SettingsStoreTest"]
    JVM --> BackupTest["UserDataBackupTest"]
    Gradle --> Reports["app/build/reports/tests/testDebugUnitTest"]
    Gradle --> Results["app/build/test-results/testDebugUnitTest"]
```

**Section sources**
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [docs/TESTING.md:1-20](file://docs/TESTING.md#L1-L20)

## Shared Setup Patterns Across Every Test Class
Robolectric-based store tests share an identical four-step setup shape, and it is worth treating it as part of the API contract rather than repeated boilerplate.

| Step | Purpose | File evidence |
|---|---|---|
| Annotate the class with `@RunWith(RobolectricTestRunner::class)` | Gives the test a process-scoped Android `Context` without launching anything. | `SettingsStoreTest`, `UserDataBackupTest` |
| Obtain context through `ApplicationProvider.getApplicationContext()` | Returns the Robolectric-emulated `Context`, never a real app instance. | Both store test classes |
| Create `CoroutineScope(Dispatchers.IO + SupervisorJob())` in `@Before` and cancel it in `@After` | Each test gets a bounded scope whose cancellation does not escape. The `SupervisorJob` means one failing coroutine does not kill its sibling. | Both store test classes |
| Write every DataStore preference into a randomly-named per-test cache file instead of sharing process state | `File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")` followed by `PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })` and assignment into `SettingsStore.storeFactory = { store }` | `SettingsStoreTest.setUp()`, `UserDataBackupTest.setUp()` |

The canonical wiring order in `@Before` is therefore:

1. Allocate the isolated `CoroutineScope`.
2. Build the random cache file path under `context.cacheDir`.
3. Create the `PreferenceDataStore` bound to that file and the scope.
4. Replace `SettingsStore.storeFactory` with `{ store }` before any edit or read happens.

This matters because `SettingsStore` holds the store factory as an `internal` property keyed off `Context`:

```kotlin
object SettingsStore {
    internal var storeFactory: (Context) -> DataStore<Preferences> = { it.dataStore }
}
```

Tests that skip step 4 reuse whatever factory was assigned by a previous test in the same Gradle worker, which produces intermittent failures that look like randomisation but are actually ordering bugs. Conversely, always assign it in `setUp()` and leave `@After` focused on cancelling the scope only — never reset `storeFactory` unless a test genuinely needs to swap factories mid-run.

```mermaid
flowchart TD
    Start(["@Before setUp"]) --> Scope["scope = CoroutineScope(Dispatchers.IO + SupervisorJob())"]
    Scope --> File["file = File(context.cacheDir, UUID + .preferences_pb)"]
    File --> Store["store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })"]
    Store --> Wire["SettingsStore.storeFactory = { store }"]
    Wire --> Method["Test body executes against the isolated file"]
    Method --> After["@After tearDown(): scope.cancel()"]
    After --> End(["Process continues with next test"])
```

**Diagram sources**
- [SettingsStoreTest.kt:38-52](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L38-L52)
- [UserDataBackupTest.kt:38-52](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L38-L52)
- [SettingsStore.kt:20-22](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L22)

**Section sources**
- [SettingsStoreTest.kt:38-52](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L38-L52)
- [UserDataBackupTest.kt:38-52](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L38-L52)
- [SettingsStore.kt:20-22](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L22)

## Mocking Contract for the Data Layer
The repository depends on `RadioBrowserService`, not directly on Retrofit internals. That abstraction is what allows mirror failover to be verified deterministically, and it is documented here as a binding contract.

### FakeService shape
`RadioRepositoryTest` declares an explicit implementation of `RadioBrowserService` carrying a single configurable behaviour plus a call counter:

- Constructor parameter `behaviour: suspend () -> List<Station>` is invoked for every called method, so a helper can return identical stub results everywhere.
- Methods incrementing the counter are `searchStations`, `topStations`, `stationsByTag` and `stationsByTagPath`.
- Non-mirrored methods such as `getTags`, `stationsByCountryCode`, `stationsByCountry`, `stationsByGeo`, `stationsByUuid`, `getCountries` and `stationsByCountryFuzzy` currently return empty collections and intentionally do not count calls.
- The public counter is exposed as `var calls: Int` for assertion.

Every new service method added to `RadioBrowserService` must have a matching override in this inner class, otherwise the corresponding repository operation will not compile during test configuration. A pragmatic default is an empty collection and no `calls` increment unless that call is part of the success path being tested.

### Mirror-list construction via `serviceFor`
The repository accepts two constructor arguments:

- `servers: List<String>` — mirror base URLs.
- `serviceFor: (String) -> RadioBrowserService` — resolved per mirror URL during failover iteration.

The test helper converts positional services into the expected map:

```kotlin
private fun repository(vararg services: FakeService) = RadioRepository(
    servers = services.indices.map { "https://mirror$it.example/" },
    serviceFor = { base -> services[base.removePrefix("https://mirror").removeSuffix(".example/").toInt()] }
)
```

This means:

- The first fake service corresponds to `https://mirror0.example/`.
- The second corresponds to `https://mirror1.example/`.
- Mirroring the production order preserves the actual retry semantics exercised by `withFallback`.

**Important:** new repository tests must construct the repository through this constructor and explicitly supply `serviceFor`. Do not fall back on calling `RadioBrowserClient.serviceFor(base)` directly, because that function writes into a private `ConcurrentHashMap` shared by the `RadioBrowserClient` object. Reusing the client’s mirror list causes cross-test contamination and makes mock call counts unreliable — the same problem the randomised DataStore files were designed to avoid.

```mermaid
sequenceDiagram
    participant Test as "RadioRepositoryTest"
    participant Helper as "repository(vararg services)"
    participant Repo as "RadioRepository"
    participant Svc as "FakeService"
    Test->>Helper: repository(first, second)
    Helper->>Repo: constructors with mapped mirrors and serviceFor lambda
    Test->>Repo: topStations()
    Repo->>Svc: searchStations (mirror0)
    Svc-->>Repo: throws IOException
    Repo->>Svc: searchStations (mirror1)
    Svc-->>Repo: List<Station>
    Repo-->>Test: sanitized and de-duplicated stations
    Test->>Svc: assert calls counters equal the retry policy
```

**Diagram sources**
- [RadioRepositoryTest.kt:21-39](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L21-L39)
- [RadioRepository.kt:10-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L30)

The failover policy itself deserves emphasis, because it explains why test assertions must check both outcomes and call counts. `withFallback` stops immediately when it encounters a cancellation, a client error (`HttpException.code < 500`) or any exception that is neither `IOException` nor a server-side `HttpException` with code ≥ 500. Therefore:

| Error kind | Retry across mirrors? | Test must assert |
|---|---|---|
| `CancellationException` | No | Exception propagates unchanged; the next mirror's counter remains 0. |
| `IOException` or other transport error | Yes | Next mirror is contacted; last captured exception is rethrown. |
| `HttpException` with code ≥ 500 | Yes | Second mirror succeeds. |
| `HttpException` with code < 500 | No | First mirror's counter is 1 and the second is 0. |
| Final non-null error after every mirror fails | N/A | `error.message` equals the last mirror's failure because that is the deterministic value the loop keeps. |

The tag-query fallback is a separate layer: inside `stationsByTag`, a request falls back to `stationsByTagPath` *within the same mirror* before `withFallback` ever considers the next mirror. `RadioRepositoryTest.by-tag query falls back to the path form` verifies exactly this inner catch-and-retry path by overriding only that method.

**Section sources**
- [RadioRepositoryTest.kt:21-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L21-L122)
- [RadioRepository.kt:10-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L30)
- [RadioRepository.kt:70-90](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L70-L90)

## Assertion Discipline
The suite has established three clear rules.

**Prefer final persisted state over side-effect ordering.** When a DataStore flow is available, observe it synchronously inside the coroutine with `.first()` and assert the resulting value. `SettingsStoreTest` uses this consistently for favourites, recent entries, custom lists and the dark-theme flag, while `UserDataBackupTest` asserts on decoded export content and import result counts rather than the exact sequence of edits performed.

**For failover scenarios, assert both outcome and call counts.** Verifying only the returned station list would not detect accidental double-retries or skipped mirrors. The repository tests compare both names and the per-service `calls` counter, and the cancellation and last-error tests assert the thrown exception type plus whether the downstream mirror was ever reached.

**Use `assertThrows` for error cases and compare `error.message` only when the failure string is deterministic.** `UserDataBackupTest.import rejects files that are not a backup` asserts on `Exception::class.java` for malformed input without depending on the message text, because serialization exceptions can vary across versions. Only `last error is reported when every mirror fails` compares `error.message` to the literal second mirror message, since that is the exact branch under test.

A few practical implications follow:

| Situation | Recommended assertion style | Example source |
|---|---|---|
| Persisted favourites after a toggle | Observe `favourites(context).first()` | `SettingsStoreTest` |
| Top-stations ranking survives sanitisation | Compare the returned list, not the number of internal passes | `RadioRepositoryTest.top stations keep vote order` |
| Network cleanup on cancellation | Assert the exception is still `CancellationException` | `RadioRepositoryTest.cancellation is not swallowed or retried` |
| Deserialization rejection | Assert exception type only | `UserDataBackupTest.import rejects files that are not a backup` |
| Blank search should stay local | Assert empty result AND zero `calls` | `RadioRepositoryTest.blank search does not touch the network` |

```mermaid
flowchart TD
    Call["Test invokes repository or store operation"] --> Success{"Returned value?"}
    Success -->|"No"| Throw["Assert correct exception type with assertThrows"]
    Throw --> Message{"Message predictable?"}
    Message -->|"Yes"| Compare["Compare error.message"]
    Message -->|"No"| TypeOnly["Assert exception class only"]
    Success -->|"Yes"| State["Assert final persisted state through Flow.first()"]
    State --> Count{"Test involved a service?"}
    Count -->|"Yes"| Calls["Also verify service.calls counter"]
    Count -->|"No"| Done(["Finished"])
    Compare --> Done
    TypeOnly --> Done
    Calls --> Done
```

**Section sources**
- [RadioRepositoryTest.kt:41-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L41-L122)
- [SettingsStoreTest.kt:54-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L54-L97)
- [UserDataBackupTest.kt:97-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L97-L123)

## Android Dependencies Worked Around by These Tests
Each dependency is replaced by a lightweight substitute. Understanding the boundary helps explain why certain Android subsystems are absent from this suite.

| Dependency | Real role | Test replacement | Used by |
|---|---|---|---|
| Android `Context` / `SharedPreferences` / `DataStore` | Persistent user settings and legacy storage | Robolectric plus `PreferenceDataStoreFactory.create(..., produceFile = { ... })` bound to a unique cache file | `SettingsStore`, `UserDataBackup` |
| OkHttp networking | Outbound HTTP to radio-browser mirrors | `MockWebServer.enqueue` and `server.takeRequest()` | `RadioBrowserClient` |
| Coroutines dispatchers | Background execution model | `runTest` and a `CoroutineScope(Dispatchers.IO + SupervisorJob())` created per test | All asynchronous store and repository tests |
| Retrofit | Interface-driven JSON client | Injected through `RadioBrowserService`, constructed once per base URL via `RadioBrowserClient.serviceFor(baseUrl)` | `RadioRepository` |

Two consequences matter for maintainers:

1. **There is no real network.** `RadioBrowserClientTest` enqueues responses and inspects the generated request headers, including the `User-Agent` set to `NetRadio/1.0 (Android)`. Production mirror selection through `RadioBrowserClient.serverList()` is represented only by the mirror URLs passed into `RadioRepository`s constructor, never by DNS or connectivity checks.
2. **There is no UI thread scheduler work happening uncontrolled.** `runTest` advances synthetic time around each operation, and `Flow.first()` returns the eagerly emitted value from the observed `DataStore.data` flow rather than blocking indefinitely.

This suite deliberately does **not** contain unit tests for `PlayerManager` or `PlaybackService`. ExoPlayer instances and foreground Android services bind real platform resources and behave differently on emulators versus devices, which is why `docs/TESTING.md` records them as manual-only: playback, notifications and the system file picker are verified by hand before release. Compose-level verification of navigation and screen contents belongs to `app/src/androidTest`, not to this JVM suite.

```mermaid
graph TB
    subgraph "JVM test runtime"
        Runner["JUnit 4 runner"]
        Robo["Robolectric Context provider"]
        TestDispatch["coroutines-test dispatcher"]
        Mock["MockWebServer"]
        Stub["FakeService implementations"]
    end

    subgraph "Production code under test"
        Store["SettingsStore and UserDataBackup"]
        Repo["RadioRepository"]
        Client["RadioBrowserClient"]
    end

    subgraph "Stubbed platform APIs"
        DS["PreferenceDataStore on isolated file"]
        Retrofit["Retrofit built for MockWebServer URL"]
    end

    Runner --> Store
    Runner --> Repo
    Robo --> DS
    DS --> Store
    Store --> DS
    Repo --> Stub
    Repo --> Client
    Client --> Mock
    Client --> Retrofit
    TestDispatch --> Store
    TestDispatch --> Repo
```

**Diagram sources**
- [SettingsStoreTest.kt:1-52](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L52)
- [RadioRepositoryTest.kt:1-40](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L40)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)

**Section sources**
- [docs/TESTING.md:20-47](file://docs/TESTING.md#L20-L47)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [app/build.gradle.kts:100-116](file://app/build.gradle.kts#L100-L116)

## Checklist for Adding a New Unit Test Class
Follow these steps in order so a new test integrates smoothly with the existing suite and reporting surface.

1. **Choose the correct package.** Business logic belonging to network access and domain models goes in `com.netradio.app.data`; persistence logic touching `SettingsStore` goes in `com.netradio.app.store`. Keep naming consistent with `StationTest`, `RadioRepositoryTest`, `SettingsStoreTest` and `UserDataBackupTest`.
2. **Add a `testImplementation` dependency only if one is genuinely missing.** Most requirements are already covered: JUnit 4, `kotlinx-coroutines-test`, Robolectric, `androidx.test.core-ktx` and `okhttp3:mockwebserver` are declared in `app/build.gradle.kts`.
3. **Decide on Robolectric.** If the test needs an Android `Context`, DataStore, or preferences backed state, annotate the class with `@RunWith(RobolectricTestRunner::class)` and obtain the context through `ApplicationProvider.getApplicationContext()`. Otherwise, prefer a plain class without Robolectric — `StationTest` follows this rule and avoids unnecessary startup cost.
4. **Create an isolated coroutine scope in `@Before`.** Use `Dispatchers.IO + SupervisorJob()` and assign `scope` to a field so `@After` can cancel it cleanly. Do not use `testScope = TestScope()`, because the store tests deliberately use `Dispatchers.IO` and a bounded `SupervisorJob` to match production scheduling more closely.
5. **Write every DataStore preference into a randomly-named per-test file.** Construct the path with `UUID.randomUUID()` under `context.cacheDir`, create the `PreferenceDataStore` through `PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })`, and replace `SettingsStore.storeFactory` with that instance before any edit or observation occurs.
6. **Seed state through the DataStore edit API whenever possible**, or through the higher-level `SettingsStore` functions if testing migration behaviour. For repository-level tests, seed through a `FakeService` whose `behaviour` lambda returns the desired list rather than by mutating global state.
7. **Observe final persisted state.** Read through the relevant `Flow` with `.first()` or, for synchronous lists, capture and assert on the returned list. Prefer equality over string inspection wherever possible.
8. **Assert call counts for any service interaction.** A repository or client test is weak unless it confirms how many mirrors or service requests were made. At minimum, assert the successful mirror's counter and the rejected mirror's counter where applicable.
9. **Use backtick-quoted description strings for method names.** Every existing test uses the Kotlin identifier-style form, for example `` `network failure on one mirror moves to the next` ``. Matching on those descriptions is how `--tests` filters single methods, so inconsistent quoting makes targeting harder.
10. **Verify `@After` releases resources.** Cancel the `CoroutineScope` for Robolectric tests, shut down `MockWebServer` for HTTP tests, and never hold a snapshot reference to a `DataStore` beyond the test body.
11. **Place the output of failed runs in the standard location.** Check `app/build/reports/tests/testDebugUnitTest/classes/<YourClass>.html` and `app/build/test-results/testDebugUnitTest/` before filing an issue, since the failure stack trace is usually enough to locate the root cause.

```mermaid
flowchart LR
    Choice{"Needs Context<br/>or Preferences?"}
    Choice -->|"Yes"| Robo["Annotate with @RunWith(RobolectricTestRunner::class)"]
    Choice -->|"No"| Plain["Plain JUnit class, no Context"]
    Robo --> Before["@Before: scope, random file, store factory"]
    Plain --> Before2["@Before only if external resource needed"]
    Before --> Seed["Seed through edit API or FakeService"]
    Before2 --> Seed
    Seed --> Assert["Assert Flow.first() or returned list"]
    Assert --> ServiceCall{"Service involved?"}
    ServiceCall -->|"Yes"| Counts["Assert service.call counters"]
    ServiceCall -->|"No"| After["@After release resources"]
    Counts --> After
    After --> Report["Check app/build/reports/tests/testDebugUnitTest"]
```

**Section sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [SettingsStoreTest.kt:1-52](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L52)
- [RadioBrowserClientTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L20)
- [app/build.gradle.kts:100-116](file://app/build.gradle.kts#L100-L116)

## Known Coverage Gaps and Where to Look Instead

| Gap | Reason it is not automated | Where coverage exists instead |
|---|---|---|
| `PlayerManager` and `PlaybackService` | ExoPlayer and foreground services require realistic platform behavior that JVM tests and emulators cannot reliably reproduce. | Manual playback pass described in `docs/TESTING.md`. |
| Real mirror endpoints | Automation would depend on third-party availability and rate limits. | `RadioRepositoryTest` drives the same failover code through `FakeService`, and `RadioBrowserClientTest` validates request format over `MockWebServer`. |
| Visual regression | There is no screenshot comparison framework. | Color, branding and notification transitions are checked manually before release. |
| Real device permissions and MIUI quirks | Notification and background-start permissions vary by vendor. | Instrumentation tests in `app/src/androidTest/java/com/netradio/app` and the manual pass. |
| Repository decoding correctness without Retrofit | Retrofit serialisation is exercised through the client and repository integration tests rather than a dedicated decoder class. | `RadioBrowserClientTest` decodes the known fields and asserts ignored unknown fields, while `RadioRepositoryTest` asserts cleaned output shapes. |

For gaps involving composable screens and navigation — bottom bar destinations, Stations hub sections, settings branding and backup actions — consult the instrumentation-test document linked from the repository rather than adding them to this JVM suite. That separation keeps `testDebugUnitTest` fast and deterministic while leaving real-device interactions to `connectedDebugAndroidTest`.

**Section sources**
- [docs/TESTING.md:20-47](file://docs/TESTING.md#L20-L47)
- [RadioBrowserClientTest.kt:22-47](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L22-L47)