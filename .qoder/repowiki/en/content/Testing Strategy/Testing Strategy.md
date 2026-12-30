# Testing Strategy

<cite>
**Referenced Files in This Document**
- [TESTING.md](file://docs/TESTING.md)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [SanityTest.kt](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [build.gradle.kts](file://app/build.gradle.kts)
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
10. [Appendices](#appendices)

## Introduction

This testing strategy documents NetRadio’s automated tests and the manual validation work required before each release. The project is tested at three levels:

| Level | Command | Platform | Purpose |
|---|---|---|---|
| JVM unit tests | `./gradlew testDebugUnitTest` | Hosted Gradle worker | Validate business logic without a device. |
| Android instrumentation tests | `./gradlew connectedDebugAndroidTest` | Connected device or emulator | Launch the app through real activity infrastructure. |
| Manual pre-release pass | Device interaction | Physical device or stable emulator | Verify playback, notifications, system file picker, and real network behavior. |

The documented command set also supports `./gradlew test`, which runs both JVM unit tests and instrumented tests where an appropriate test harness is available. That combined run is useful for full verification but requires a device or emulator for the `androidTest` task.

The unit-test surface covers network client construction, repository mirror-failover, station identity, DataStore persistence, and backup import/export. Instrumentation tests launch the main activity on a real Android runtime and assert the bottom-bar destinations, navigation links, and Settings screen content.

**Section sources**
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Project Structure

Testing sources are divided by Gradle source set:

```mermaid
graph TB
    subgraph "JVM Unit Tests"
        UnitData["data<br/>Network client and repository"]
        UnitStore["store<br/>DataStore and backup"]
    end

    subgraph "Android Instrumentation Tests"
        San["SanityTest<br/>Instrumentation environment"]
        Ui["NetRadioUiTest<br/>Compose activity workflow"]
    end

    subgraph "Production Sources Under Test"
        Client["RadioBrowserClient"]
        Repository["RadioRepository"]
        Station["Station"]
        Settings["SettingsStore"]
        Backup["UserDataBackup"]
    end

    UnitData --> Client
    UnitData --> Repository
    UnitData --> Station
    UnitStore --> Settings
    UnitStore --> Backup
    San --> Client
    Ui --> Client
```

**Diagram sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)
- [SanityTest.kt:1-15](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L1-L15)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

### Source-set responsibilities

| Source set | Location | Runs on | Best suited for |
|---|---|---|---|
| Unit tests | `app/src/test/java` | Gradle JVM | Logic that must not depend on the network, Android UI, foreground service, or ExoPlayer. |
| Instrumentation tests | `app/src/androidTest/java` | Device or emulator process | Activity startup, Compose UI state, permissions, and interactions with the real Android framework. |

A unit test should remain fast and deterministic. If it needs Android resources or `SharedPreferences`-style storage, prefer Robolectric-backed `Context` and an isolated DataStore file, as `SettingsStoreTest` and `UserDataBackupTest` do. A UI test starts `MainActivity` and operates through Compose semantics rather than accessing production classes directly.

**Section sources**
- [build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

## Core Components

The tested production subsystems form one cohesive data path:

```mermaid
classDiagram
    class RadioBrowserClient {
        +List~String~ serverList()
        +serviceFor(baseUrl) RadioBrowserService
        +service RadioBrowserService
    }

    class RadioRepository {
        +servers List~String~
        +serviceFor function
        +topStations(limit) List~Station~
        +searchByName(query, limit) List~Station~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class Station {
        +id String?
        +name String?
        +url String?
        +urlResolved String?
        +favouriteKey() String?
    }

    class SettingsStore {
        +isDark(context) Flow~Boolean~
        +setDark(context, value) void
        +favouriteStations(context) Flow~List~Station~~
        +toggleFavourite(context, station) void
        +recent(context) Flow~List~RecentEntry~~
        +addRecent(context, station) void
        +customLists(context) Flow~List~CustomList~~
    }

    class UserDataBackup {
        +export(context) String
        +import(context, content) ImportResult
    }

    RadioRepository --> RadioBrowserClient : "obtains services per mirror"
    RadioRepository --> Station : "constructs and cleans"
    UserDataBackup --> SettingsStore : "reads and writes user data"
    SettingsStore --> Station : "uses favouriteKey and sameAs"
```

**Diagram sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### Unit-test responsibilities

| Responsibility | Verified by | Dependency workaround |
|---|---|---|
| HTTP request format and JSON decoding | `RadioBrowserClientTest` | `MockWebServer` replaces the live API. |
| Mirror failover, sorting, deduplication, blank-search shortcut | `RadioRepositoryTest` | `FakeService` implements `RadioBrowserService`; `IOException` and 5xx move to the next mirror; 4xx fails immediately. |
| Identity used for favourites and recents | `StationTest` | Pure Kotlin comparison against UUID, name, and resolved URL. |
| Legacy id-only favourite migration | `SettingsStoreTest` | Robolectric `Context` plus a temporary DataStore file. |
| Recent-ordering, deduplication, cap, lists | `SettingsStoreTest` | Custom test scope and isolated persistence. |
| Export/import round-trip and malformed-file rejection | `UserDataBackupTest` | Real DataStore persistence backed by Robolectric. |

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

## Architecture Overview

The test suites are layered so that each test exercises the narrowest behavior possible before moving to higher-level integration paths.

```mermaid
flowchart LR
    Mock["MockWebServer"] --> Client["RadioBrowserClient"]
    FakeService["FakeService"] --> Repository["RadioRepository"]
    RepoClean["station list clean"] --> CleanCheck["De-duplicate by normalized name"]
    SortCheck{"Top stations?"}
    CleanCheck --> SortNo["Keep vote order"]
    SortCheck -->|No| SortYes["Sort by name"]
    Robolectric["Robolectric Context"] --> DataStore["Isolated preferences_pb file"]
    DataStore --> Settings["SettingsStore"]
    Settings --> Backup["UserDataBackup"]
```

**Diagram sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

The JVM layer is independent of a device. Only the UI-layer tests require an Android runtime.

**Section sources**
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Detailed Component Analysis

### Network-client test surface: `RadioBrowserClientTest`

`RadioBrowserClientTest` validates Retrofit construction and HTTP contract using `MockWebServer`:

| Assertion | What it proves | Fixture or dependency |
|---|---|---|
| Request method is `GET` | Retrofit routes the top-stations call correctly. | Staged `MockResponse`. |
| Request path is `/json/stations/topvote?limit=5` | Base URL and annotated endpoints are combined correctly. | `server.url("/")`. |
| `User-Agent` equals `NetRadio/1.0 (Android)` | The interceptor sets the header requested by radio-browser.info. | Interceptor in `RadioBrowserClient`. |
| Unknown response fields are ignored | Unknown fields such as `unknown` do not break decoding. | `Json.ignoreUnknownKeys = true`. |
| `stationuuid`, `name`, and `url_resolved` are decoded | The serialization model matches the server payload. | Response body fixture. |
| Calls from the same base URL return the same service instance | One Retrofit instance is reused per mirror. | `ConcurrentHashMap` cache. |

Every test creates and shuts down its own server, so concurrent execution does not share staged responses.

```mermaid
sequenceDiagram
    participant Test as "RadioBrowserClientTest"
    participant Server as "MockWebServer"
    participant Client as "RadioBrowserClient"
    participant Retrofit as "Retrofit service"

    Test->>Server: start()
    Test->>Server: enqueue(MockResponse)
    Test->>Client: serviceFor(baseUrl)
    Client-->>Test: service instance
    Test->>Retrofit: topStations(limit = 5)
    Retrofit->>Server: GET /json/stations/topvote?limit=5<br/>User-Agent: NetRadio/1.0 (Android)
    Server-->>Retrofit: JSON array containing one station
    Retrofit-->>Test: decoded Station
    Test->>Server: takeRequest()
    Server-->>Test: captured request
    Test-->>Test: verify headers, path, and decoded fields
```

**Diagram sources**
- [RadioBrowserClientTest.kt:26-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L26-L48)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)

### Repository-failover test surface: `RadioRepositoryTest`

`RadioRepositoryTest` drives `RadioRepository` through an injected service factory. It deliberately avoids the real API and uses coroutine-local execution because the repository iterates mirrors sequentially.

| Scenario | Behavior verified | Exception or status observed |
|---|---|---|
| First mirror throws `IOException` | Repository requests the second mirror. | Returns `Second`. |
| First mirror returns HTTP 503 | Server error triggers failover. | Returns successful result. |
| First mirror returns HTTP 400 | Client error stops iteration. | Throws `HttpException`. |
| First mirror throws `CancellationException` | Cancellation is propagated and no other mirror is tried. | `CancellationException` propagates. |
| All mirrors fail | Last exception becomes the failure. | Second mirror's message is reported. |
| Popular stations | Returned in descending vote order. | Order is preserved. |
| Search | Names are sanitized, sorted, de-duplicated by lowercase name, and limited. | `Alpha`, `Zeta Radio`; original first entry survives. |
| Blank search | No service call is made. | Service calls remain `0`. |
| Tag query | The query form falls back to the path form when it throws. | Path fallback result is returned. |

```mermaid
flowchart TD
    Start(["withFallback"]) --> NextMirror["Select next mirror service"]
    NextMirror --> TryCall["Call requested endpoint"]
    TryCall --> Success{"Call returned successfully?"}
    Success -->|Yes| Return["Return result immediately"]
    Success -->|No| CheckType{"Exception type"}
    CheckType -->|CancellationException| Rethrow["Throw immediately without changing lastError"]
    CheckType -->|IOException or Http 5xx| UpdateLast["Record lastError and continue"]
    CheckType -->|Other error like 4xx| Stop["Break without continuing"]
    UpdateLast --> MoreMirrors{"More mirrors left?"}
    MoreMirrors -->|Yes| NextMirror
    MoreMirrors -->|No| Fail["Throw lastError"]
    Stop --> Fail
```

**Diagram sources**
- [RadioRepository.kt:11-38](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L38)
- [RadioRepositoryTest.kt:35-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L35-L122)

#### Failure-mode matrix

| Input | Retries remaining mirrors | Result |
|---|---:|---|
| `IOException` | Yes | Next mirror is attempted. |
| HTTP 5xx | Yes | Next mirror is attempted. |
| HTTP 4xx | No | Immediate failure. |
| JSON decode error | No | Treated as non-retryable because every mirror would fail identically. |
| `CancellationException` | No | Propagated upward immediately. |
| Final empty iteration | N/A | The most recent `lastError` is thrown. |

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### Station identity test surface: `StationTest`

`StationTest` asserts the ordering of `favouriteKey`, which determines whether two stations belong to the same favourite or recent entry.

| Case | Expected key | Reason |
|---|---|---|
| `id` is present | Directory UUID | Most stable match when the platform resolves a directory listing. |
| `name` only | Name | Useful for manually added streams identified by name. |
| Resolved URL only | Resolved URL | Preferred over raw stream URL when resolution is available. |
| Raw URL only | Raw URL | Final fallback when neither ID nor resolved URL exists. |
| All fields absent | `null` | No reliable identity is available. |

```mermaid
flowchart TD
    Key(["favouriteKey(station)"]) --> HasId{"Has non-null id?"}
    HasId -->|Yes| UseId["Use id"]
    HasId -->|No| HasName{"Has non-null name?"}
    HasName -->|Yes| UseName["Use name"]
    HasName -->|No| HasResolved{"Has urlResolved?"}
    HasResolved -->|Yes| UseResolved["Use urlResolved"]
    HasResolved -->|No| HasUrl{"Has url?"}
    HasUrl -->|Yes| UseUrl["Use url"]
    HasUrl -->|No| Null["Return null"]
```

**Diagram sources**
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)

The related `sameAs` helper compares IDs safely when both are non-null and otherwise treats two equal URLs and names as identical. Custom-list operations use this comparison rather than object reference equality.

**Section sources**
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:132-139](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L132-L139)

### Settings-store test surface: `SettingsStoreTest`

`SettingsStoreTest` initializes a Robolectric `Context`, creates a randomly named DataStore file, and installs that factory into `SettingsStore.storeFactory`. Because each test receives an isolated file, assertions on legacy keys remain deterministic.

| Verification | Persistence behavior tested |
|---|---|
| Legacy id-only favourites | The old `fav_set` string set is readable on load and removed after the first write to JSON. |
| Toggle twice | Adding then removing the same identity leaves the favourite collection empty. |
| Recents | Newest-first insertion, deduplication by recent-entry ID, and a hard cap of 20 entries. |
| Custom lists | Duplicate stations are skipped; removal is by identity; deleting a list removes it. |
| Dark theme | Default is `true`; the new value is observable and persisted. |

```mermaid
stateDiagram-v2
    [*] --> LegacyOnly
    LegacyOnly --> ReadLegacy : "load favourite set"
    ReadLegacy --> MigratedOnWrite : "first mutable write"
    MigratedOnWrite --> JsonPersistent : "write JSON, remove fav_set"
    JsonPersistent --> ToggleRemove : "add same identity"
    ToggleRemove --> JsonPersistent : "identity no longer present"
    JsonPersistent --> [*]
```

**Diagram sources**
- [SettingsStoreTest.kt:40-64](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L40-L64)
- [SettingsStore.kt:40-69](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L40-L69)

**Section sources**
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

### Backup test surface: `UserDataBackupTest`

`UserDataBackupTest` builds serialized backup payloads and rounds them through `export` and `import`. The production JSON formatter enables default encoding, pretty-print formatting, and unknown-key tolerance.

| Verification | Expected result |
|---|---|
| Export | Favourites, recents, custom lists, and dark-theme value are serialized. |
| Import adds missing items | Existing favourites are retained; new ones are appended. |
| Import is idempotent | A second import adds zero favourites and zero recents. |
| Same-name lists merge | Stations are merged by identity while preserving only what was missing. |
| New lists are created | A list name that does not exist is added once. |
| Older recents append | Existing recent stays first; imported older items follow. |
| Theme transfer | `darkTheme` sets the persistent setting when present. |
| Malformed input | Non-JSON and incompatible JSON structures throw exceptions instead of partially modifying state. |

```mermaid
flowchart TD
    Parse["Decode BackupData"] --> Favs{"Missing favourites exist?"}
    Favs -->|Yes| AddFavs["Set combined favourites"]
    Favs -->|No| SkipFavs["Keep existing"]
    AddFavs --> Recents{"Missing recents exist?"}
    SkipFavs --> Recents
    Recents -->|Yes| Append["Combine then cap at 20"]
    Recents -->|No| Lists["Process custom lists"]
    Append --> Lists
    Lists --> Found{"List name already exists?"}
    Found -->|Yes| MergeStations["Add stations missing by identity"]
    Found -->|No| CreateList["Create new list"]
    MergeStations --> Theme{"Backup has darkTheme?"}
    CreateList --> Theme
    Theme -->|Yes| ApplyTheme["Apply theme"]
    Theme -->|No| Done["Return ImportResult"]
    ApplyTheme --> Done
```

**Diagram sources**
- [UserDataBackupTest.kt:38-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L38-L123)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

### Instrumentation test surface

#### SanityTest

`SanityTest` verifies only the instrumentation plumbing. It compares the build-time application identifier with the package name exposed by the instrumentation runner. This confirms that the test process targets the expected APK before more expensive screens are launched.

Because this test performs no activity creation or permission change, it can be used to validate ABI and test-runner configuration independently of the full UI suite.

#### NetRadioUiTest

`NetRadioUiTest` wraps `createAndroidComposeRule<MainActivity>` inside a `RuleChain` that grants notification and MIUI `appop` permissions before activity launch.

```mermaid
sequenceDiagram
    participant Runner as "AndroidJUnit4"
    participant Rule as "RuleChain"
    participant Permission as "devicePermissions"
    participant System as "pm + appops"
    participant App as "MainActivity"

    Runner->>Rule: evaluate()
    Rule->>Permission: evaluate(base)
    Permission->>System: pm grant POST_NOTIFICATIONS on Android 13+
    Permission->>System: appops set 10021 allow
    Permission->>App: create and launch
    App-->>Permission: activity started
    Permission-->>Runner: rules complete
```

**Diagram sources**
- [NetRadioUiTest.kt:27-52](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L27-L52)

##### Android 13+ notification permission

The test explicitly grants `POST_NOTIFICATIONS` on Android 13 and later. Without this grant, notification-dependent components may appear inconsistent under automation. The granted state belongs to the installed package; it persists across test invocations but is reset when the package is reinstalled, which is why the test itself performs the grant.

##### MIUI `appop` requirement

Xiaomi’s MIUI denies activity launches initiated from an instrumented process unless the background-start app-op `10021` is allowed. The test grants this op unconditionally and waits for the `"Playing"` label as a readiness signal. CI devices running MIUI typically need this step included exactly as shown, rather than relying on a one-time manual device setup.

##### Assertions

| Test | Initial action | Assertions |
|---|---|---|
| `bottomBarShowsEveryDestination` | Wait for ready UI | Bottom bar contains Playing, Stations, Search, Favourites, Recents, Settings. |
| `stationsScreenLinksToEverySection` | Tap Stations | Popular, Country, Genres, Favourites, Recents, Add by URL are displayed. |
| `settingsShowsBrandingAndBackupActions` | Tap Settings | CaldeFoc branding, Backup section, Export, Import, and Create New List are displayed. |

These assertions intentionally do not modify favourites, custom lists, or theme on the target device.

**Section sources**
- [SanityTest.kt:1-15](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L1-L15)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

## Dependency Analysis

Unit tests depend on JUnit, Kotlin coroutines test utilities, Robolectric, and MockWebServer. Instrumentation tests depend on AndroidX test runners, Compose UI test, and the application’s debug manifest.

```mermaid
graph TB
    subgraph "testCompile"
        JUnit["junit:junit"]
        CoroutinesTest["kotlinx-coroutines-test"]
        Robolectric["org.robolectric:robolectric"]
        CoreKtx["androidx.test:core-ktx"]
        MockWeb["okhttp3:mockwebserver"]
    end

    subgraph "androidTestCompile"
        JUnitExt["androidx.test.ext:junit"]
        Runner["androidx.test:runner"]
        Rules["androidx.test:rules"]
        ComposeTest["compose-ui-test-junit4"]
    end

    subgraph "Produced artifacts"
        DebugApk["debug APK"]
        TestApk["instrumentation APK"]
    end

    JUnit --> DebugApk
    CoroutinesTest --> DebugApk
    Robolectric --> DebugApk
    CoreKtx --> DebugApk
    MockWeb --> DebugApk
    JUnitExt --> TestApk
    Runner --> TestApk
    Rules --> TestApk
    ComposeTest --> TestApk
```

**Diagram sources**
- [build.gradle.kts:97-116](file://app/build.gradle.kts#L97-L116)

### Gradle dependencies relevant to testing

| Dependency | Configuration | Use in tests |
|---|---|---|
| `junit:junit` | `testImplementation` | Base test framework. |
| `kotlinx-coroutines-test` | `testImplementation` | Coroutine scheduling and `runTest` support. |
| `org.robolectric:robolectric` | `testImplementation` | Robolectric test runner and simulated Android context. |
| `androidx.test:core-ktx` | `testImplementation` | `ApplicationProvider.getApplicationContext()`. |
| `com.squareup.okhttp3:mockwebserver` | `testImplementation` | Staged HTTP responses for `RadioBrowserClientTest`. |
| `androidx.compose.ui:ui-test-junit4` | `androidTestImplementation` | Compose semantics and action API. |
| `androidx.test.ext:junit` | `androidTestImplementation` | Android test extensions. |

**Section sources**
- [build.gradle.kts:97-116](file://app/build.gradle.kts#L97-L116)

## Performance Considerations

Keep these performance characteristics in mind when adding or extending tests:

| Test characteristic | Impact | Recommendation |
|---|---|---|
| `MockWebServer` | Lifecycle creation and shutdown per test | Keep tests focused; avoid sharing servers between cases. |
| DataStore initialization | File I/O occurs in Robolectric mode | Create one store per test and cancel its coroutine scope. |
| Repository mirror loop | Sequential service calls | Construct fake services with predictable responses instead of sleeping. |
| UI readiness wait | `waitUntil(15_000)` | Avoid unnecessary waiting elsewhere; prefer stable semantic nodes. |
| Combined run | Executes both JVM and device tests | Run only the failing subset during active development. |
| Emulator churn | Cold start dominates UI-suite duration | Reuse the emulator; do not reinstall the app between sequential runs. |

Prefer explicit state assertions over timing assumptions wherever possible. When timing cannot be avoided, make the timeout deliberate rather than implicit.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Unit tests fail with missing Android resources

The module enables `unitTests.isIncludeAndroidResources = true`, which allows Robolectric tests to access generated resources. If a new test begins requiring resources, add the resource under `main/res` and ensure the class is loaded inside a Robolectric-aware context.

### DataStore tests interfere with each other

Always construct a uniquely named `.preferences_pb` file under `cacheDir` and install it through `SettingsStore.storeFactory` before any read operation. Both `SettingsStoreTest` and `UserDataBackupTest` follow this pattern.

### Instrumentation cannot start the activity on Xiaomi devices

MIUI blocks activity launches initiated by instrumentation unless app-op `10021` is permitted. `NetRadioUiTest` handles this internally. In CI, avoid resetting or clearing app permissions between tests if that changes the op state.

### Notification tests behave differently across Android versions

The `POST_NOTIFICATIONS` grant is only applied when `Build.VERSION.SDK_INT >= TIRAMISU`. On older platforms, permission checks follow different policies and will not apply this explicit grant.

### Backups fail with `DecodingException`-style errors

`UserDataBackup.import` rejects malformed JSON or incorrect structure rather than silently producing partial data. Use the two assertion paths in `UserDataBackupTest` — invalid JSON text and valid-but-incompatible JSON — as templates when adding negative-path coverage.

**Section sources**
- [build.gradle.kts:76-80](file://app/build.gradle.kts#L76-L80)
- [SettingsStoreTest.kt:34-45](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L34-L45)
- [NetRadioUiTest.kt:33-52](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L33-L52)
- [UserDataBackupTest.kt:117-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L117-L123)

## Conclusion

NetRadio’s current automated testing strategy is intentionally conservative and clear about its boundaries.

- Unit tests cover network client construction, repository failover, station identity, persistence, and backup safety.
- Instrumentation tests confirm that the app launches, the bottom-bar destinations render, and Settings content is reachable.
- Playback, notifications, system file picker selection, real network endpoints, screenshot regression, concurrency stress, and negative-path picker behavior remain outside automation.

New tests should extend the existing patterns: inject a fake `RadioBrowserService` factory, isolate DataStore files, initialize Robolectric before accessing Android storage, and assert resulting application state rather than race on timing. Manual validation remains essential for the parts of the application that bind to ExoPlayer and foreground services.

**Section sources**
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Appendices

### Command reference

| Command | Scope | Notes |
|---|---|---|
| `./gradlew testDebugUnitTest` | JVM unit tests | Fast; no device required. |
| `./gradlew connectedDebugAndroidTest` | Instrumentation tests | Requires a connected device or running emulator. |
| `./gradlew test` | Combined JVM and instrumented tests | Useful for pre-release verification but slower. |

Report locations produced by these commands are Gradle test reports beneath the Gradle build output tree. The standard Gradle convention places JVM test reports under the module’s `build/reports/tests/testDebugUnitTest` area and Android test reports under `build/reports/androidTests`. Inspect those directories when a device log is unavailable.

### Pre-release manual checklist

| Area | Steps | Why automation cannot fully cover it |
|---|---|---|
| Cold start | Splash logo blends into the background; the app lands on Now Playing; the notification permission prompt appears once on Android 13+. | Startup animation and OS permission dialogs vary by device. |
| Browse | Popular loads in vote order; tag, country, and search results load; a recent search list grows. | Real API responses include pagination and normalization details. |
| Playback | Tap a station: audio starts; mini-player appears; home keeps playback alive; Stop hides the service; resume restores notification. | ExoPlayer and the media session depend on the audio framework and device capabilities. |
| Notifications | Notification contains play/pause/stop controls and responds to them. | Foreground-service lifecycle and channel behavior differ across vendors. |
| Favourites and lists | Add, play, remove, rename, and delete lists and favourite entries. | State transitions depend on both the UI and persistence layers. |
| Backup | Export saves `netradio-backup.json`; deletion survives import; random text produces a clear error. | End-to-end file handling and restore side effects need real data. |
| Theme | Toggle Dark; colours, status-bar icons, and mini-player update; restart preserves the choice. | Theme propagation touches multiple UI trees and resources. |
| Rotation | Rotate all tabs to landscape and verify labels. | Compose recomposition under rotation varies by screen density. |

### Safe extension guidelines

1. Inject a fake `RadioBrowserService` factory when testing repository callers; never route repository tests through `MockWebServer`.
2. Initialize Robolectric before reading or writing to `SharedPreferences`-backed storage.
3. Replace a single global factory instance with a per-test file, as both store-backed test classes currently do.
4. Assert resulting collections, keys, sizes, and ordering rather than asserting thread-sleep durations.
5. Cover both success and failure paths, especially malformed backup inputs and blank-input shortcuts.
6. Place network-independent logic under `src/test` and UI-driven behavior under `src/androidTest`.
7. Treat `PlayerManager` and `PlaybackService` as manual coverage until they can be wrapped behind device-agnostic interfaces suitable for emulation.
8. Consider adding a separate negative-path suite for the file picker once file-picker mocking is available without coupling the test to a specific launcher URI.

**Section sources**
- [RadioRepositoryTest.kt:13-34](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L13-L34)
- [SettingsStoreTest.kt:24-45](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L24-L45)
- [UserDataBackupTest.kt:24-45](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L24-L45)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)