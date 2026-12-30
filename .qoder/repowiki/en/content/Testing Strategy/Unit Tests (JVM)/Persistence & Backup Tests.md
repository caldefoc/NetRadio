# Persistence & Backup Tests

<cite>
**Referenced Files in This Document**
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [build.gradle.kts](file://app/build.gradle.kts)
- [TESTING.md](file://docs/TESTING.md)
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
This document describes the JVM unit tests under `app/src/test/java/com/netradio/app/store`. The two test classes — `SettingsStoreTest` and `UserDataBackupTest` — validate persistence and backup behaviour without a device by running on Robolectric and writing every persisted key into its own temporary file through a `PreferenceDataStoreFactory` instance. Each test isolates its cache directory so no cross-test leakage occurs, while the production code is driven exclusively through a substitutable store factory instead of a hard singleton.

The tests cover legacy-migration behaviour for favourites (id-only set migrated to JSON), recency ordering with deduplication and a hard cap, custom list identity-based matching, dark-theme default-and-persist semantics, and full round-trip import/export semantics including idempotence and malformed-import rejection.

## Project Structure
The relevant files sit inside the `test/java` source set for the app module:

```mermaid
graph TB
    subgraph "App Module"
        subgraph "src/main/java/com/netradio/app/store"
            SS["SettingsStore.kt"]
            UB["UserDataBackup.kt"]
        end
        subgraph "src/main/java/com/netradio/app/data"
            ST["Station.kt"]
        end
        subgraph "src/test/java/com/netradio/app/store"
            SST["SettingsStoreTest.kt"]
            UBT["UserDataBackupTest.kt"]
        end
    end
    SST --> SS
    SST --> ST
    UBT --> SS
    UBT --> UB
    UB --> SS
```

**Diagram sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

## Core Components
Two test classes are covered here:

- **`SettingsStoreTest`** — validates the `SettingsStore` data layer via flows and synchronous setters. It seeds DataStore keys directly through `store().edit`, then exercises the public API (`favourites`, `recent`, `customLists`, `toggleFavourite`, `addRecent`, `addCustomList`, `deleteCustomList`, `setDark`).
- **`UserDataBackupTest`** — validates `UserDataBackup` export/import. A private `backup(...)` helper serialises a `BackupData` object using `Json { encodeDefaults = true }`; this lets every test compose any subset of the model fields without touching the real store first.

Both classes share an identical bootstrap that is discussed below.

**Section sources**
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

## Architecture Overview
At runtime, the tests drive production code through a single indirection point: `SettingsStore.storeFactory`. In production it resolves the application-wide `dataStore("settings")`; in tests it is reassigned to return a freshly-created `PreferenceDataStore` backed by a unique per-test `File(context.cacheDir, "<uuid>.preferences_pb")`. Every public `SettingsStore` method funnels through this factory, so neither the production code nor the tests know which concrete `DataStore` they use.

```mermaid
flowchart TD
    Test["Test class setUp()"] --> Scope["Create CoroutineScope(IO + SupervisorJob)"]
    Scope --> Factory["PreferenceDataStoreFactory.create(scope, produceFile = { File(cacheDir, uuid.preferences_pb) })"]
    Factory --> Assign["SettingsStore.storeFactory = { store }"]
    Assign --> TestMethods["@Test methods call SettingsStore.*"]
    TestMethods --> Store["storeFactory(context) -> isolated DataStore"]
    Store --> Persist["Write / read Preferences via DataStore"]
    TestMethods --> Flow["Flow.first() assertions"]
```

**Diagram sources**
- [SettingsStore.kt:18-31](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L18-L31)
- [SettingsStoreTest.kt:24-38](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L24-L38)
- [UserDataBackupTest.kt:27-41](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L27-L41)

### Why the factory indirection exists
Production code uses `private val Context.dataStore by preferencesDataStore("settings")` and exposes only a single entry point, `internal var storeFactory: (Context) -> DataStore<Preferences>`, which defaults to that property. The reasons to prefer this over a bare singleton:

- **Testability** — each test gets an independent backing file, so no manual cleanup of shared state is needed.
- **Determinism** — a fresh store means zero leftover `fav_set`, `fav_json`, `recent_json`, `custom_lists_json`, or `dark` keys between tests.
- **Isolation** — parallel test execution cannot collide because UUID-named files are globally unique for the process.
- **Single production binding** — assignment happens exactly once (in application init, outside tests); tests only override it.

**Section sources**
- [SettingsStore.kt:14-31](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L14-L31)

## Detailed Component Analysis

### Shared Bootstrap Pattern (Both Test Classes)
Every test class repeats the same four lines in `setUp()`:

1. Resolve a non-null `Context` via `ApplicationProvider.getApplicationContext()` from `androidx.test.core.app`.
2. Create a `CoroutineScope(Dispatchers.IO + SupervisorJob())`.
3. Build a `PreferenceDataStore` with `PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb") })`.
4. Assign `SettingsStore.storeFactory = { store }` so both production and test code share the same resolved instance.

`tearDown()` cancels the scope via `scope.cancel()` so no background jobs outlive the test and the coroutine dispatcher resources are released promptly. Both classes also wrap individual tests in `runTest {}` from `kotlinx-coroutines-test`, which pins the dispatcher to `TestDispatcher` and guarantees that `Flow.first()` completes deterministically.

```mermaid
sequenceDiagram
    participant JUnit as "JUnit / Robolectric"
    participant Test as "SettingsStoreTest"
    participant Factory as "PreferenceDataStoreFactory"
    participant Store as "SettingsStore"
    JUnit->>Test: setUp()
    Test->>Test: CoroutineScope(IO + SupervisorJob())
    Test->>Factory: create(scope, produceFile = { File(cacheDir, uuid.preferences_pb) })
    Factory-->>Test: DataStore
    Test->>Store: storeFactory = { store }
    JUnit->>Test: @Test method
    Test->>Store: ...public method...
    Store->>Store: storeFactory(context)
    Store-->>Test: isolated DataStore operations
    JUnit->>Test: tearDown()
    Test->>Test: scope.cancel()
```

**Diagram sources**
- [SettingsStoreTest.kt:24-38](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L24-L38)
- [UserDataBackupTest.kt:27-41](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L27-L41)
- [SettingsStore.kt:18-31](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L18-L31)

**Section sources**
- [SettingsStoreTest.kt:24-38](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L24-L38)
- [UserDataBackupTest.kt:27-41](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L27-L41)

---

### SettingsStoreTest
`SettingsStoreTest` has five tests plus a private station constructor helper.

#### Private Helper `station(id, name = id ?: "Radio", url = "https://$id")`
Returns a `Station` whose identity is derived from `id`, falling back to the provided `name`, and a URL built from `https://` plus the identifier. When `id` is `null` (as used in the favourite-toggle tests), identity falls back to `name`/`url` because `Station.favouriteKey()` prefers the UUID-like `id`, then `name`, then `urlResolved`, then `url`.

#### Test 1 — `legacy id-only favourites decode and migrate on first write`
1. Pre-seeds the legacy `fav_set` key directly via `store().edit { stringSetPreferencesKey("fav_set") = {"a","b"} }`.
2. Reads it back via `SettingsStore.favourites(context).first()` and asserts the expected id set.
3. Calls `SettingsStore.toggleFavourite(context, station("a"))` — the first *write* path removes the legacy key after migration.
4. Asserts the remaining favourites contain only `"b"` via `favouriteStations(context).map { it.id }`.
5. Asserts the legacy `fav_set` key was removed from the underlying data store.

This validates that reading a legacy format still decodes, that writing performs migration, and that the old key never survives a write pass.

**Section sources**
- [SettingsStoreTest.kt:40-49](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L40-L49)
- [SettingsStore.kt:38-73](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L38-L73)

#### Test 2 — `toggling a favourite twice removes it`
Adds a station without an `id` (so identity is based on `name`/`url`) via `toggleFavourite`, verifies it appears in `favourites`, then toggles a `copy(favicon = ...)` version of the same station. Because identity is compared by key (not by `favicon`), the second toggle removes the entry and the set becomes empty. This confirms identity-based matching rather than object equality.

**Section sources**
- [SettingsStoreTest.kt:51-57](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L51-L57)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)

#### Test 3 — `recents keep the newest first, deduplicate and cap at twenty`
Inserts 25 distinct stations via `addRecent`, then re-inserts `"s10"`. Assertions verify: the resulting list length is exactly 20; the head element is `"s10"` (newest-first insertion at index 0); and there are no duplicate ids (`toSet().size == 20`). The underlying implementation filters duplicates by id before prepending, truncates at 20, and stores a stable `RecentEntry`.

**Section sources**
- [SettingsStoreTest.kt:59-66](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L59-L66)
- [SettingsStore.kt:130-157](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L130-L157)

#### Test 4 — `custom lists avoid duplicate stations and remove by identity`
1. Creates a list named `"Road trip"` and reads it back as the sole entry.
2. Adds the same station twice with different `tags` values — the first add succeeds, the second is discarded because `sameAs` matches on `id`, `url`, and `name`.
3. Removes the station using a version with a different `favicon`; removal succeeds because identity ignores `favicon`.
4. Deletes the list and asserts the collection is empty.

This exercises `addCustomList`, `addStationToList` (dedupe guard), `removeStationFromList` (identity match), and `deleteCustomList`.

**Section sources**
- [SettingsStoreTest.kt:68-78](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L68-L78)
- [SettingsStore.kt:88-129](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L88-L129)

#### Test 5 — `dark theme defaults to on and persists`
Asserts `isDark(context).first()` is `true` before any write (the `DARK` preference key's default), then calls `setDark(context, false)` and asserts the next flow value is `false`. Confirms both the default and persistence of the boolean preference.

**Section sources**
- [SettingsStoreTest.kt:80-85](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L80-L85)
- [SettingsStore.kt:32-37](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L32-L37)

#### Control-flow view of `toggleFavourite`
```mermaid
flowchart TD
    Start(["toggleFavourite(station)"]) --> Key["key = station.favouriteKey()"]
    Key --> HasKey{"key != null ?"}
    HasKey -->|No| ReturnEarly(["return (no-op)"])
    HasKey -->|Yes| Decode["decode fav_json"]
    Decode --> Index["indexOfFirst { favouriteKey() == key }"]
    Index --> Found{"index >= 0 ?"}
    Found -->|Yes| Remove["current.removeAt(index)"]
    Found -->|No| Add["current.add(station)"]
    Remove --> Write["write fav_json + remove fav_set"]
    Add --> Write
    Write --> End(["done"])
```

**Diagram sources**
- [SettingsStore.kt:68-73](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L68-L73)

**Section sources**
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)

---

### UserDataBackupTest
`UserDataBackupTest` has eight tests plus the `backup(...)` builder.

#### Builder `backup(favourites, recents, lists, dark)`
A convenience helper that constructs a `BackupData` with `exportedAt = 0L` and encodes it with `Json { encodeDefaults = true }`. This makes all nullable/default-typed fields present in the serialized JSON, which is important when importing into a store that expects them. All parameters default to empty collections except `dark`, which defaults to `null` so omitting it does not overwrite the current theme.

**Section sources**
- [UserDataBackupTest.kt:43-53](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L43-L53)
- [UserDataBackup.kt:12-19](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L12-L19)

#### Test 1 — `export contains everything the app stores for the user`
Seeds one favourite (`"a"`), one recent (`RecentEntry("a","a")`), a named custom list `"Jazz"` containing `"b"`, then calls `UserDataBackup.export(context)`, decodes the resulting JSON string back into `BackupData`, and asserts favourites, recents, the list name, and `darkTheme == true`. This is the canonical round-trip baseline.

**Section sources**
- [UserDataBackupTest.kt:55-67](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L55-L67)
- [UserDataBackup.kt:21-31](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L21-L31)

#### Test 2 — `import adds only what is missing and reports counts`
Pre-seeds favourite `"a"`, then imports a superset containing `"a"` and `"b"`. The returned `ImportResult.favourites` count is 1 (only the new station), and the live `favourites(context)` flow shows both `"a"` and `"b"`.

**Section sources**
- [UserDataBackupTest.kt:69-75](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L69-L75)
- [UserDataBackup.kt:33-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L33-L73)

#### Test 3 — `importing twice changes nothing`
Imports the same snapshot twice; the second call returns zero favourites and zero recents, proving idempotence. No new data is introduced and the existing set is preserved.

**Section sources**
- [UserDataBackupTest.kt:77-83](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L77-L83)

#### Test 4 — `import merges stations into a list with the same name`
Creates an existing list named `"Jazz"` containing `"a"`, then imports a list named `"jazz"` (lowercase) containing `"a"` and `"b"`. The merge is case-insensitive, so `result.lists` is 0 and `result.stationsInLists` is 1; only the genuinely new station `"b"` is added. The final list set is `{"a","b"}` with exactly one list present.

**Section sources**
- [UserDataBackupTest.kt:85-95](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L85-L95)

#### Test 5 — `import creates lists that do not exist yet`
Imports a completely new list named `"Rock"` with stations `"a"` and `"b"`. Asserts `lists == 1`, `stationsInLists == 2`, and the created list's name is `"Rock"`.

**Section sources**
- [UserDataBackupTest.kt:97-102](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L97-L102)

#### Test 6 — `import appends older recents after existing ones`
Starts with a `"new"` recent, then imports `"old1"` and `"old2"`. The resulting order is `["new", "old1", "old2"]` — the previously existing entry remains first and newly imported entries are appended. Truncation to 20 still applies via the `setRecents` path.

**Section sources**
- [UserDataBackupTest.kt:104-108](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L104-L108)

#### Test 7 — `import applies the theme when the backup has one`
Imports a snapshot where `dark = false`; since the bootstrap always starts in dark mode, asserting `isDark(context).first()` is `false` proves the flag was applied during import.

**Section sources**
- [UserDataBackupTest.kt:110-113](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L110-L113)

#### Test 8 — `import rejects files that are not a backup`
Wraps two invalid inputs in `runBlocking` and asserts they throw `Exception`: a malformed JSON literal `{not json` and a syntactically valid but structurally wrong JSON array `[1,2,3]` that cannot be decoded into `BackupData`.

**Section sources**
- [UserDataBackupTest.kt:115-118](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L115-L118)

#### Export sequence overview
```mermaid
sequenceDiagram
    participant T as "UserDataBackupTest"
    participant B as "UserDataBackup"
    participant S as "SettingsStore"
    participant DS as "DataStore"
    T->>B: export(context)
    B->>S: favouriteStations(context).first()
    S->>DS: read fav_json / fav_set
    DS-->>S: List<Station>
    S-->>B: List<Station>
    B->>S: recent(context).first()
    S->>DS: read recent_json
    DS-->>S: List<RecentEntry>
    S-->>B: List<RecentEntry>
    B->>S: customLists(context).first()
    S->>DS: read custom_lists_json
    DS-->>S: List<CustomList>
    S-->>B: List<CustomList>
    B->>S: isDark(context).first()
    S->>DS: read dark
    DS-->>S: Boolean
    S-->>B: Boolean
    B-->>T: JSON string
```

**Diagram sources**
- [UserDataBackup.kt:21-31](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L21-L31)
- [SettingsStore.kt:38-99](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L38-L99)

## Dependency Analysis
All dependencies come from the app module's Gradle file and the AndroidX/JetBrains libraries.

```mermaid
graph LR
    JUnit["junit:junit"] --> ST["SettingsStoreTest"]
    Robolectric["org.robolectric:robolectric"] --> ST
    Robolectric --> UT["UserDataBackupTest"]
    ATCore["androidx.test:core-ktx"] --> ST
    ATCore --> UT
    CTest["kotlinx-coroutines-test"] --> ST
    CTest --> UT
    DSTest["DataStore + Preferences (implementation)"] --> ST
    DSTest --> UT
    Ser["kotlinx-serialization-json"] --> UT
    Ser --> SS["SettingsStore"]
    Ser --> UB["UserDataBackup"]
    DS["androidx.datastore:datastore-preferences"] --> SS
    DS --> UB
```

**Diagram sources**
- [build.gradle.kts:96-116](file://app/build.gradle.kts#L96-L116)
- [SettingsStore.kt:1-15](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L15)
- [UserDataBackup.kt:1-8](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L8)

**Section sources**
- [build.gradle.kts:96-116](file://app/build.gradle.kts#L96-L116)

## Performance Considerations
- **Per-test file isolation** avoids expensive global teardown/cleanup; each test receives a single small Preferences protobuf file.
- **`CoroutineScope(IO + SupervisorJob())`** keeps I/O off the main thread and suppresses unhandled cancellations so a flaky test does not tear down another test's coroutine.
- **`Flow.first()`** short-circuits immediately after the first emission, so tests do not subscribe indefinitely — crucial in a JVM process with many fast tests.
- **JSON encode/decode** is lightweight for the tiny snapshots these tests exercise, but note the `json` instance in `UserDataBackup` sets `prettyPrint = true`, which increases payload size and parsing cost compared to compact encoding. If test volume grows, consider enabling a non-pretty variant in tests.
- **Deduplication and truncation** are O(n) scans over at most 20–25 elements, so complexity is negligible for current sizes.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues when extending these tests:

| Symptom | Likely cause | Resolution |
|---|---|---|
| Test sees data from a previous test | Missing `@Before` setup or a stale `storeFactory` reference | Ensure `setUp()` assigns `SettingsStore.storeFactory = { store }` with a new UUID filename and `tearDown()` calls `scope.cancel()`. |
| `Flow.first()` hangs forever | Dispatcher pinned by `runTest` did not receive emissions | Confirm the `CoroutineScope` passed into `PreferenceDataStoreFactory.create` is the same `scope` field cancelled in `tearDown()`. |
| Import throws `ClassCastException` / decode error | Wrong JSON shape for `BackupData` | Use the `backup(...)` helper instead of hand-writing JSON; `encodeDefaults = true` keeps nullable keys present. |
| Custom-list merge fails case-sensitively | Name comparison assumes locale-neutral equality | Merging uses `ignoreCase = true`; if you change the comparison logic, update both the production code and the `"jazz"` vs `"Jazz"` assertion. |
| Idempotence tests fail | Overwriting instead of merging | `import` only writes when `newFavs.isNotEmpty()` / `newRecents.isNotEmpty()`; adding an unconditional write breaks the "twice changes nothing" guarantee. |

**Section sources**
- [UserDataBackupTest.kt:43-118](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L43-L118)
- [UserDataBackup.kt:33-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L33-L73)

## Conclusion
`SettingsStoreTest` and `UserDataBackupTest` together provide deterministic, device-free coverage of NetRadio's local persistence and backup layers. The shared Robolectric bootstrap plus a substitutable `SettingsStore.storeFactory` make every test self-contained, while the `backup(...)` builder keeps import tests concise and focused on semantics such as idempotence, case-insensitive list merging, recent-appending order, theme propagation, and strict import validation. Extending either suite should follow the established patterns: seed the isolated file inside `@Before`, assert via `Flow.first()`, and — for backup tests — compose the `backup(...)` helper while checking both the returned `ImportResult` counters and the live `SettingsStore` flows.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Command Surface
Run the JVM unit tests (no device required):

| Goal | Command | Notes |
|---|---|---|
| Run all JVM unit tests | `./gradlew testDebugUnitTest` | Executes `SettingsStoreTest` and `UserDataBackupTest` on Robolectric. |
| Run only settings tests | `./gradlew testDebugUnitTest --tests "com.netradio.app.store.SettingsStoreTest"` | Targets the settings datastore behaviour. |
| Run only backup tests | `./gradlew testDebugUnitTest --tests "com.netradio.app.store.UserDataBackupTest"` | Exercises export/import. |
| Verbose output | append `-i` | Prints standard Gradle info. |

These commands are documented under the Unit tests section of the project testing guide.

**Section sources**
- [TESTING.md:7-28](file://docs/TESTING.md#L7-L28)

### Extension Guidance

**Adding a new `SettingsStore` test:**
1. Inside `setUp()`, the isolated file is already wired up. Seed any legacy or modern keys directly via `SettingsStore.storeFactory(context).edit { ... }` using `stringSetPreferencesKey` or `stringPreferencesKey`, or exercise the public API.
2. Wrap the test body in `runTest {}` so `Flow.first()` completes on the test dispatcher.
3. Assert against `SettingsStore.<flow>(context).first()` (e.g. `favourites`, `recent`, `customLists`, `isDark`) and/or the return values of suspend setters.
4. Leave `tearDown()` untouched — it cancels the scope automatically.

**Adding a new `UserDataBackup` test:**
1. Compose the snapshot via `backup(favourites = ..., recents = ..., lists = ..., dark = ...)`.
2. Call `UserDataBackup.import(context, text)` and inspect both the returned `ImportResult` counters (`favourites`, `recents`, `lists`, `stationsInLists`) and the live `SettingsStore` flows for the merged state.
3. For rejection cases, wrap the call in `runBlocking` and assert with `assertThrows(Exception::class.java)`.

**Section sources**
- [SettingsStoreTest.kt:24-38](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L24-L38)
- [UserDataBackupTest.kt:43-118](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L43-L118)
- [UserDataBackup.kt:33-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L33-L73)