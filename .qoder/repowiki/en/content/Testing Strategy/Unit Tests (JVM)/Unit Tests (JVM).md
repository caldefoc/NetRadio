# Unit Tests (JVM)

<cite>
**Referenced Files in This Document**
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [build.gradle.kts](file://app/build.gradle.kts)
- [TESTING.md](file://docs/TESTING.md)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components Under Test](#core-components-under-test)
4. [Architecture Overview](#architecture-overview)
5. [Detailed Component Analysis](#detailed-component-analysis)
6. [Dependency Analysis](#dependency-analysis)
7. [Performance Considerations](#performance-considerations)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)
10. [Appendices](#appendices)

## Introduction

NetRadio is an Android internet radio player that consumes a third-party directory API. Its reliability depends on two things: correctly modelling each station, and robustly retrying failed mirrors while preserving user data. The JVM unit-test surface under `app/src/test/java` exists precisely to defend those two areas.

These tests run entirely off the device via Gradle (`./gradlew testDebugUnitTest`). They require **no emulator, no physical device, and no network access**. Each file targets one narrow piece of business logic:

| Area | Test class | Why it matters |
|---|---|---|
| Station identity | `StationTest` | Guarantees favourites / recents never collide between two stations with different UUIDs but the same name. |
| Network client | `RadioBrowserClientTest` | Guarantees the real protocol (path + headers) never drifts; uses MockWebServer so the real API is never touched. |
| Mirror failover | `RadioRepositoryTest` | Guards the single most fragile branch of the app — what happens when every mirror is down. |
| Local storage | `SettingsStoreTest` | Guards the migration path from a legacy string-set format to JSON-stored Station objects. |
| Backup | `UserDataBackupTest` | Guards import round-trips, merging rules and rejection of malformed payloads. |

Because these are plain-JUnit Kotlin tests they start in milliseconds and leave deterministic artifacts behind, making them the primary regression net for the application's core behaviour.

**Section sources**
- [TESTING.md:1-25](file://docs/TESTING.md#L1-L25)

## Project Structure

The JVM tests mirror the production package layout under `app/src/test/java/com/netradio/app`, split into two folders that correspond to the two layers they exercise.

```mermaid
graph TB
    subgraph "Production source"
        ST["Station.kt"]
        RBC["RadioBrowserClient.kt"]
        RBS["RadioBrowserService.kt"]
        RRC["RadioRepository.kt"]
        SES["SettingsStore.kt"]
        UDB["UserDataBackup.kt"]
    end

    subgraph "JVM test source - app/src/test/java"
        SUT["data/StationTest.kt"]
        RBT["data/RadioBrowserClientTest.kt"]
        RRT["data/RadioRepositoryTest.kt"]
        SST["store/SettingsStoreTest.kt"]
        UBT["store/UserDataBackupTest.kt"]
    end

    subgraph "External runtime fixtures"
        MWS["MockWebServer"]
        RL["Robolectric"]
        DS["PreferenceDataStoreFactory"]
    end

    SUT --> ST
    RBT --> RBC
    RRT --> RRC
    RRT --> RBS
    RRT --> ST
    SST --> SES
    UBT --> SES
    UBT --> UDB
    RBT --> MWS
    SST --> RL
    SST --> DS
    UBT --> RL
    UBT --> DS
```

**Diagram sources**
- [build.gradle.kts:104-116](file://app/build.gradle.kts#L104-L116)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

The build script enables the crucial options that make these tests work on a plain JVM: `unitTests.isIncludeAndroidResources = true` allows `preferencesDataStore` to locate its resources, and the `testImplementation` block adds JUnit 4, coroutines-test, Robolectric, androidx.test.core-ktx and MockWebServer. Nothing here pulls in instrumentation or an emulator requirement.

**Section sources**
- [build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

## Core Components Under Test

The five test classes form a dependency chain: `Station` is pure data used by every other layer, `RadioBrowserClient` builds Retrofit clients from it, `RadioRepository` composes multiple services over it, and both `SettingsStore` and `UserDataBackup` serialize it. Understanding this order explains why the tests are structured the way they are.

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
        +service(baseUrl) RadioBrowserService
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }

    class RadioRepository {
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(code, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class SettingsStore {
        +isDark(context) Flow~Boolean~
        +setDark(context, value) void
        +favourites(context) Flow~Set~String~~
        +toggleFavourite(context, station) void
        +recent(context) Flow~List~RecentEntry~~
        +addRecent(context, station) void
        +customLists(context) Flow~List~CustomList~~
        +addCustomList(context, name, stations) void
        +removeStationFromList(context, listId, station) void
        +deleteCustomList(context, listId) void
    }

    class UserDataBackup {
        +export(context) String
        +import(context, content) ImportResult
    }

    RadioRepository --> RadioBrowserService : "delegates"
    RadioBrowserClient --> RadioBrowserService : "creates"
    UserDataBackup --> SettingsStore : "reads and writes"
    RadioRepository --> Station : "produces"
    SettingsStore --> Station : "serialises"
    RadioBrowserClient --> Station : "deserialises"
    RadioBrowserService --> Station : "returns"
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

Each test class exercises exactly one boundary of this graph. The following sections describe what each one verifies, which mock or fixture strategy it uses, and which Android dependency it works around.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Detailed Component Analysis

### StationTest — favourite key resolution priority

`StationTest` is the smallest and most important test in the suite because `favouriteKey()` is the identity predicate that everything else — favourites, recents, custom lists, backups — is built on.

It asserts a four-level priority chain for the resulting key:

1. A non-null `id` wins immediately.
2. Otherwise a non-null `name` wins.
3. Otherwise `urlResolved` wins.
4. Otherwise `url` wins.
5. If all are null, the whole expression returns `null`.

The second test case drives cases 2 through 5 in sequence using a mix of named construction, `urlResolved` population, bare `url`, and a fully empty constructor, then asserts the final `null` return directly instead of relying on a string comparison against `null`.

**Why this is a regression net.** A caller that forgets the `null` branch silently throws a `NullPointerException`; a caller that assumes `id` always exists will write duplicates into the backup payload. Asserting each stage of the priority separately means any reordering of the Elvis chain is caught.

**Section sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)

### RadioBrowserClientTest — in-process HTTP contract verification

This class owns a `MockWebServer` instance created in `@Before` and shut down in `@After`, so each test gets an isolated port with no contention.

Two behaviours are verified:

- **Request shape:** after enqueuing a single JSON array response containing a known set of fields plus an extra `unknown` field, the test calls `topStations(5)` and asserts the recorded request has method `GET`, path `/json/stations/topvote?limit=5` and header `User-Agent: NetRadio/1.0 (Android)`. It then decodes `station.id` and `station.urlResolved` to prove mapping to the renamed `stationuuid` and `url_resolved` fields.
- **Instance reuse:** calling `serviceFor(base)` twice with the same base URL returns object identities that pass `===`.

The `unknown` field assertion is significant: `RadioBrowserClient` constructs its `Json` with `ignoreUnknownKeys = true`, and the API freely adds new metadata. Without this check, a future server response with unexpected fields would silently be ignored at deserialization time rather than surfacing as a parse failure.

Note also that `User-Agent` is attached through an OkHttp interceptor added inside the lazily-initialised `OkHttpClient`, not through the Retrofit `baseUrl` call. That is why verifying the header on `request` is the only reliable way to test it.

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioBrowserClient.kt:20-56](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L20-L56)

### RadioRepositoryTest — the full mirror-failover algorithm

This is the largest and most elaborate test class. It defines a private `FakeService` implementing all 11 methods of `RadioBrowserService`; nine of them delegate to a `suspend () -> List<Station>` behaviour lambda that the test can override per instance, while `getTags`, `stationsByCountryCode`, `stationsByCountry`, `stationsByGeo`, `stationsByUuid`, `getCountries` and `stationsByCountryFuzzy` simply return empty collections because they are not exercised by the paths under test. Two tracking hooks exist: a `calls` counter incremented in `searchStations`, `topStations`, `stationsByTag` and `stationsByTagPath`, and an injected `serviceFor` function that maps a generated `https://mirrorN.example/` base URL back to the corresponding fake.

A helper `http(code)` wraps the supplied code in a Retrofit `HttpException` backed by an empty JSON body so that status-code checking works identically to a real 5xx reply.

The repository is constructed with a distinct base URL per service and the corresponding `serviceFor` mapping, which isolates the *selection* logic from Retrofit's real singleton cache without touching the network.

The test matrix then drives the algorithm along five orthogonal axes:

| Scenario | Setup | What is asserted |
|---|---|---|
| Network failure moves on | First service throws `IOException`, second succeeds | Result equals the second mirror's stations; each service was called exactly once. |
| Server error moves on | First service throws `HttpException(503)`, second succeeds | Result equals the second mirror's stations. |
| Client error stops | First service throws `HttpException(400)` | Exception propagates unchanged; first service called once, second never called. |
| Cancellation escapes | First service throws `CancellationException` | Exception propagated; second service never called. |
| Every mirror fails | Both services throw `IOException` | The exception thrown by the last mirror surfaces. |
| Vote order preserved | Single service returns Zeta, Alpha, Mid | Order matches the input exactly; sorting is deliberately skipped for top stations. |
| Search sorted and sanitised | Service returns `#Zeta Radio` and `-Alpha` | Names become `Alpha` then `Zeta Radio` — leading non-alphanumeric tokens dropped, ASCII sort applied. |
| Stream deduplication | Three entries share stream `u`, two have overlapping names | Only one entry per unique lower-cased trimmed name survives, keeping the first occurrence's id. |
| Blank short-circuit | Query is blank whitespace | Empty result returned with zero service calls — the network is never hit. |
| Tag query path fallback | Service throws `IOException` on `stationsByTag`, another implementation is wrapped in a delegating proxy for `stationsByTagPath` | Fallback call succeeds and the path-form result is returned. |

The vote-order and deduplication cases together justify the `clean(sort = false)` parameter passed from `topStations`: the same de-duplication logic is intentionally applied to search results but must preserve ranking for popular lists.

The cancellation and 400 cases are worth highlighting individually. Propagating `CancellationException` out of the retry loop is required for coroutine-based UI cancellation to reach the screen instantly; swallowing it would cause a cancelled search to continue hammering mirrors. Treating a 4xx as fatal is equally important — a malformed tag or an unknown station identifier will never be fixed by switching mirrors, and retrying wastes time.

**Sequence diagram — the failover decision flow**

```mermaid
flowchart TD
    Start([topStations called]) --> Init["withFallback begins, lastError = null"]
    Init --> LoopStart{"More servers?"}
    LoopStart -->|No| ThrowLast["throw lastError"]
    LoopStart -->|Yes| CallSvc["call service block(svc)"]
    CallSvc --> TryBlock{"Exception?"}
    TryBlock -->|None| ReturnOk(["Return list"])
    TryBlock -->|CancellationException| Propagate(["throw CancellationException"])
    TryBlock -->|IOException| SaveError["save lastError<br/>retry next server"]
    TryBlock -->|HttpException >= 500| SaveError
    TryBlock -->|HttpClient/Decode Error| StopLoop["break loop"]
    StopLoop --> ThrowLast
    SaveError --> LoopStart
    ThrowLast --> End([fail])
    ReturnOk --> End
```

**Diagram sources**
- [RadioRepositoryTest.kt:28-75](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L28-L75)
- [RadioRepository.kt:11-35](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L35)

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### SettingsStoreTest — Robolectric-backed DataStore verification

`SettingsStoreTest` is annotated with `@RunWith(RobolectricTestRunner::class)`, which boots a shadowed Android framework so `Context`, `SharedPreferences`-style APIs and the Android resource system work on the JVM.

Its setup creates a `CoroutineScope` bound to `Dispatchers.IO`, picks a random filename under `context.cacheDir`, builds a fresh `PreferenceDataStoreFactory` backed by that file, and assigns it into the internal `SettingsStore.storeFactory` property. Because `storeFactory` is `internal var`, production code keeps using the `preferencesDataStore` delegate while tests substitute an isolated, crash-safe store. Teardown cancels the scope so coroutines do not leak across test methods.

Five scenarios are covered:

- **Legacy migration on first write.** A `fav_set` string-set containing `"a"` and `"b"` is written directly through the DataStore edit API (bypassing `SettingsStore`, which is how a real app would arrive here). Reading through `favourites()` then returns the migrated ids, and writing `a` again causes `b` to remain and the raw `fav_set` key to be deleted. This validates the two-step migration encoded in `decodeFavourites`: prefer the JSON key when present, fall back to id-only strings otherwise, and strip the old format out whenever anything is written.
- **Idempotent toggle.** Toggling a custom station with a generated name adds it; toggling the same station with a modified `favicon` removes it, proving equality is computed by `favouriteKey()` rather than reference equality on the `Station`.
- **Recents ordering and cap.** Adding twenty-five stations, then inserting `s10` again, yields exactly twenty entries with `s10` first, and all twenty ids are distinct — confirming the `take(20)` truncation applies before and after deduplication.
- **Duplicate guard and identity removal.** Adding the same URL/name station twice leaves one entry; removing it with a differently-typed copy still finds it because `sameAs` compares by id when available and by (url, name) otherwise; deleting the list empties it.
- **Dark theme default.** The first read asserts `true` without any prior write, matching the `?: true` default in `isDark`.

A subtle but deliberate correctness detail is that the test uses a random file name for every test. Since the tests in this package execute in parallel on a local Gradle run, sharing one `settings.preferences_pb` would corrupt state between tests; randomness makes each run self-contained.

**Section sources**
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [SettingsStore.kt:18-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L18-L158)

### UserDataBackupTest — encode/decode round-trips and merge semantics

Also annotated with `@RunWith(RobolectricTestRunner::class)` and using the same Robolectric + `PreferencesDataStoreFactory` pattern as `SettingsStoreTest`, this class additionally sets up the same isolated `storeFactory` in its `@Before` so that `UserDataBackup.export()` reads real stores populated by the tests.

A private `backup(...)` helper produces the exact JSON wire shape by building a `BackupData` with `encodeDefaults = true`, which is important: the exported file must contain `darkTheme` even when it is `null` or when lists/recents are empty, otherwise the reader cannot distinguish "not present" from "present but empty".

Ten round-trip and merge behaviours are asserted:

- **Full export coverage.** After setting a favourite, a recent entry and a custom list, exporting and decoding back in the same test reproduces favourite ids, recent ids, the list name and the dark flag. This proves `export` reads all four persistence buckets.
- **Import adds only what is missing.** When the store already contains `"a"`, importing a payload containing both `"a"` and `"b"` reports `favourites = 1` and leaves the store containing only the merged set — the existing entry is never duplicated.
- **Idempotence.** Importing the identical snapshot twice reports zero additions the second time and leaves the store unchanged.
- **Same-name list merge.** A pre-existing list named `"Jazz"` merges imported stations from a differently-named `CustomList` whose `other-device-id` does not match; the count report reflects the number of newly-added stations rather than the number of lists.
- **List creation.** Importing a list that does not exist locally creates it and reports both `lists` and `stationsInLists`.
- **Older recents append after newer ones.** Existing recent entries stay at the front while imported older entries are appended; the overall cap of twenty is respected.
- **Theme application.** Importing a backup with `darkTheme = false` flips the persisted preference.
- **Malformed payload rejection.** A non-JSON string and an empty-array JSON payload both raise exceptions rather than corrupting the store, because `decodeFromString` fails fast when the root element is not a `BackupData`.

The merge logic is the hardest part to verify. Rather than asserting implementation details, the test reads back through the public `SettingsStore` flows — `favouriteStations()`, `recent()`, `customLists()` — which is why the two store tests should always be kept in sync if the schema changes.

**Sequence diagram — import merge policy**

```mermaid
flowchart TD
    Start([import(content)]) --> Decode["decodeFromString&lt;BackupData&gt;"]
    Decode --> DecodeOK{"Decoded?"}
    DecodeOK -->|No| Reject["throw Exception"]
    DecodeOK -->|Yes| LoadExisting["load existing favs, recents, lists"]
    LoadExisting --> FavFilter["filter favourites by favouriteKey"]
    FavFilter --> FavSet{"Any new favourites?"}
    FavSet -->|Yes| SetFavs["setFavourites(existing + new)"]
    FavSet -->|No| RecentsBranch
    SetFavs --> RecentsBranch["filter recents by id"]
    RecentsBranch --> RecentsSet{"Any new recents?"}
    RecentsSet -->|Yes| SetRecents["setRecents((existing + new).take(20))"]
    RecentsSet -->|No| ListsLoop
    SetRecents --> ListsLoop["for each imported CustomList"]
    ListsLoop --> Match{"List by name exists?"}
    Match -->|No| AddList["addCustomList(name, stations)<br/>listsAdded++, stationsAdded += n"]
    Match -->|Yes| Merge["find stations by favouriteKey<br/>addStationToList per missing<br/>stationsAdded += m"]
    AddList --> NextList{"More lists?"}
    Merge --> NextList
    NextList -->|Yes| ListsLoop
    NextList -->|No| Theme{"darkTheme present?"}
    Theme -->|Yes| ApplyTheme["setDark(darkTheme)"]
    Theme -->|No| Done
    ApplyTheme --> Done(["return ImportResult"])
    Reject --> Done
```

**Diagram sources**
- [UserDataBackupTest.kt:38-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L38-L123)
- [UserDataBackup.kt:17-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L17-L73)

**Section sources**
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Dependency Analysis

The test dependencies are deliberately minimal. Every external library needed for JVM testing lives in the `testImplementation` block, and none of them transitively require an instrumentation runner or an emulator.

```mermaid
graph TB
    subgraph "JUnit runtime"
        JUNIT["junit:junit:4.13.2"]
    end

    subgraph "Coroutines testing"
        KCT["kotlinx-coroutines-test:1.7.3"]
    end

    subgraph "Android shadowing"
        RL["org.robolectric:robolectric:4.11.1"]
        ATC["androidx.test:core-ktx:1.5.0"]
    end

    subgraph "HTTP mocking"
        MWS["com.squareup.okhttp3:mockwebserver:4.12.0"]
    end

    JUNIT --> KCT
    ATC --> RL
```

**Diagram sources**
- [build.gradle.kts:104-116](file://app/build.gradle.kts#L104-L116)

The table below summarises which tests depend on which libraries and why.

| Test class | Android dependency worked around | Fixture or mock strategy |
|---|---|---|
| `StationTest` | None — pure Kotlin/JVM. | Direct `Station` construction. |
| `RadioBrowserClientTest` | None for the HTTP path; relies on `MockWebServer` instead of OkHttp's real stack. | In-process `MockWebServer` started and stopped per test; a single enqueue per request. |
| `RadioRepositoryTest` | None — the entire `RadioBrowserService` tree is replaced. | Private `FakeService` implementing all 11 interface methods, driven by a per-call behaviour lambda; `HttpException` hand-constructed with a code. |
| `SettingsStoreTest` | `Context` and `PreferenceDataStoreFactory` require a shadowed Android environment. | `@RunWith(RobolectricTestRunner)`, isolated file name per test assigned into `SettingsStore.storeFactory`. |
| `UserDataBackupTest` | Same as `SettingsStoreTest`; additionally needs `SettingsStore.storeFactory` wired for `export`. | Identical Robolectric bootstrap plus a shared `backup(...)` helper that produces canonical JSON. |

The most important architectural point about these tests is how cleanly they invert the network boundary. `RadioRepository` takes both a `servers: List<String>` and a `serviceFor: (String) -> RadioBrowserService` parameter, giving tests an escape hatch that bypasses Retrofit's `ConcurrentHashMap` caching entirely. Similarly, `SettingsStore` exposes `storeFactory` as an `internal var` keyed from `Context`, which lets tests substitute any `DataStore` implementation. These two properties are the only things that make the rest of the suite possible.

**Section sources**
- [RadioRepository.kt:7-12](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L12)
- [SettingsStore.kt:19-21](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L21)
- [build.gradle.kts:104-116](file://app/build.gradle.kts#L104-L116)

## Performance Considerations

All five test classes are designed to complete in well under a second and scale linearly with their own statement count:

- `StationTest` performs no I/O and runs synchronously.
- `RadioBrowserClientTest` allocates one `MockWebServer` per method and shuts it down immediately; there is no thread pool or connection pool involved.
- `RadioRepositoryTest` runs each scenario sequentially within a single `runTest` dispatcher and measures call counts rather than timing, so flakiness from slow mirrors is impossible.
- `SettingsStoreTest` and `UserDataBackupTest` use Robolectric's shadowed filesystem, so each test writes a small protobuf preferences file to an in-process cache directory. No real Disk I/O occurs.

If you add further tests keep this profile in mind. Avoid `Thread.sleep` or unbounded loops, avoid reading `Dispatchers.Main`, and prefer asserting final state over polling a `Flow` for a transition — both `SettingsStoreTest` and `UserDataBackupTest` achieve this by awaiting `first()` on a flow or inspecting the returned `ImportResult` counters instead of observing events over time.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common failure modes and how to diagnose them.

| Symptom | Likely cause | Resolution |
|---|---|---|
| `IllegalStateException: No context provided` or similar when instantiating a `Context`-using test class. | Robolectric was not running, or the class lacks `@RunWith(RobolectricTestRunner::class)`. | Add the runner annotation; both `SettingsStoreTest` and `UserDataBackupTest` already include it. |
| Duplicate writes to the settings file when tests run concurrently. | Shared `settings.preferences_pb` path across tests. | Generate a random file name per test as both existing classes do. |
| Tests pass locally but hang or fail on CI. | Coroutines dispatching onto the platform scheduler rather than the test dispatcher. | Wrap the test body in `runTest` from `kotlinx.coroutines.test`; every async test in this suite already does. |
| `FileNotFoundException` for an Android resource while running a DataStore test. | `unitTests.isIncludeAndroidResources` missing from the `android` block. | It is already enabled in `app/build.gradle.kts`. |
| `RadioRepositoryTest` assertions about call counts flip-flop. | `serviceFor` mapping wrong relative to the `servers` list ordering. | Verify the index derived from the base URL still points at the intended fake. |
| `RadioBrowserClientTest` reporting the wrong path. | Request recorded before `enqueue` settled. | Always call `server.takeRequest()` after the service call completes inside the same coroutine. |
| Malformed JSON import appearing to succeed. | Payload parsed into a non-`BackupData` type at the top level. | The test asserts `assertThrows(Exception::class.java)` on both a stray `{...}` string and an `[1,2,3]` array; keep these checks if the payload schema ever changes. |

**Section sources**
- [build.gradle.kts:88-92](file://app/build.gradle.kts#L88-L92)
- [SettingsStoreTest.kt:27-37](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L27-L37)
- [RadioBrowserClientTest.kt:22-37](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L22-L37)
- [UserDataBackupTest.kt:115-122](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L115-L122)

## Conclusion

The JVM unit-test surface under `app/src/test/java` is compact — five files covering roughly 25 test methods — but it covers the entire critical path of the application with strict separation of concerns. `StationTest` anchors identity semantics, `RadioBrowserClientTest` pins the network contract with a mock server, `RadioRepositoryTest` exhaustively validates mirror failover and result shaping, and the two store-level tests protect migration, persistence invariants and backup round-trips against a shadowed Android context.

The recurring discipline across the suite is worth repeating: inject a fake `RadioBrowserService` factory instead of hitting a real mirror, initialise Robolectric before touching `DataStore`, isolate file-backed state per test method, and assert observable result state rather than timings. Following that pattern for any new test class keeps the suite fast, deterministic and genuinely regress-free.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Commands to run the suite

The tests are standard Gradle JVM tasks and need no Android SDK toolchain beyond compile-time stubs.

| Task | Runs | Notes |
|---|---|---|
| `./gradlew testDebugUnitTest` | All five test classes | Combined output for every variant of `debug`; fastest option. |
| `./gradlew :app:testDebugUnitTest --tests "*StationTest"` | One class | Useful for iterating on a single area. |
| `./gradlew :app:testDebugUnitTest --tests "*RadioRepositoryTest*" --info` | Repository tests | `--info` reveals which mirror iteration triggered a catch. |
| `./gradlew testDebugUnitTest` | Full suite | Aggregated HTML report produced automatically. |

### Where reports land

After a successful run, Gradle writes the combined test report to:

- `app/build/reports/tests/testDebugUnitTest/index.html` — single-page summary.
- `app/build/reports/tests/testDebugUnitTest/classes/` — one folder per test class, with per-method outcomes.
- `app/build/reports/tests/testDebugUnitTest/packages/` — grouped by the `data` and `store` packages.
- `app/build/reports/tests/testDebugUnitTest/index.txt` — machine-readable summary for automation.

Because the task is named `testDebugUnitTest`, the `debug` build type selects the debug manifest where logging interception is enabled, but that does not affect JVM tests — the class names are sufficient.

[No sources needed since this section references convention rather than source files]

### Guidance for adding a new unit test

Follow the conventions established by the existing classes:

1. **Place the file in the matching package subtree.** A test for a `data.*` class belongs under `src/test/java/com/netradio/app/data`; a test for a `store.*` class belongs under `src/test/java/com/netradio/app/store`.
2. **Never construct a real `RadioRepository` without a fake service factory.** Copy the pattern from `RadioRepositoryTest`: provide both a `servers` list and a `serviceFor` lambda that returns your fake, so Retrofit's global singleton cache is bypassed.
3. **Keep `FakeService` minimal.** Implement the eleven `RadioBrowserService` methods; only the ones the new path actually invokes need meaningful behaviour, the rest may safely return empty collections.
4. **Use `MockWebServer` for any path involving Retrofit itself**, as shown in `RadioBrowserClientTest`, and assert the recorded request's method, path, and headers rather than only the decoded response.
5. **Boot Robolectric before touching `DataStore`.** Add `@RunWith(RobolectricTestRunner::class)` to the class, create a `CoroutineScope(Dispatchers.IO + SupervisorJob())`, allocate a random file under `context.cacheDir`, build a `PreferenceDataStoreFactory` with it, and assign it to `SettingsStore.storeFactory` in `@Before`. Cancel the scope in `@After`.
6. **Assert resulting state, not timing.** Read flows with `.first()`, inspect returned `ImportResult` counters, or assert list contents. Do not poll or sleep waiting for a side effect.
7. **Keep fixtures deterministic.** Use named construction helpers like the existing `station(...)` functions and the `backup(...)` helper rather than embedding ad-hoc JSON strings, so schema changes surface in compilation rather than at runtime.
8. **Add a row to the testing table** in `docs/TESTING.md` describing the new area, the class name and what it covers, so the documentation stays current with the code.

[No sources needed since this section describes conventions referenced throughout the document]