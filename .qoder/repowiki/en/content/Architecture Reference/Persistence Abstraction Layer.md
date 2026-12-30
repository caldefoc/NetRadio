# Persistence Abstraction Layer

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [build.gradle.kts](file://app/build.gradle.kts)
- [README.md](file://README.md)
</cite>

## Table of Contents

1. [Design Rationale](#design-rationale)
2. [Project Structure](#project-structure)
3. [Persistence Facade: SettingsStore](#persistence-facade-settingsstore)
4. [Cache Store](#cache-store)
5. [In-Process Selection State: StationStore](#in-process-selection-state-stationstore)
6. [Mutation Transaction Shape](#mutation-transaction-shape)
7. [Identity and Duplicate Resolution](#identity-and-duplicate-resolution)
8. [Migration and Dual Schema](#migration-and-dual-schema)
9. [Import Export Surface](#import-export-surface)
10. [Reference Key Registry](#reference-key-registry)
11. [Dependency Analysis](#dependency-analysis)
12. [Testing Strategy for the Persistence Layer](#testing-strategy-for-the-persistence-layer)
13. [Performance Considerations](#performance-considerations)
14. [Troubleshooting Guide](#troubleshooting-guide)
15. [Conclusion](#conclusion)

## Design Rationale

NetRadio deliberately does not use a relational database or Room. The project's technology stack declares `DataStore Preferences` with JSON blobs as the storage layer, and its README describes the architecture as a single module where `data/` performs directory queries, `store/` owns every persisted concern, `player/` and `playback/` manage playback, and `ui/` renders the interface.

This choice is appropriate to NetRadio's actual data shape:

| Concern | Relational fit | DataStore preference fit |
|---|---|---|
| One Boolean UI preference (`DARK`) | Possible but heavier than needed | Native `booleanPreferencesKey` |
| Small ordered collections under a few hundred items | Requires tables, indices, migration scripts | Compact JSON list per key |
| External network objects that change shape over time | Needs schema versioning or migrations | JSON with unknown-key tolerance during decoding |
| Per-screen cache lists | Normalized table plus lookup logic | Single blob keyed by purpose |
| In-process selection state | Must never be written across processes | Not persisted at all |

The result is two small DataStore preference files instead of a schema: `settings`, which holds user-facing persistence, and `cache`, which holds recoverable transient screen material. The distinction matters because `cache` can be regenerated from the radio-browser directory when it becomes stale, whereas `settings` represents the user's library.

[No sources needed since this section states project policy rather than analyzing code]

## Project Structure

The persistence abstraction lives entirely under `app/src/main/java/com/netradio/app/store`, with three collaborators:

```mermaid
graph TB
    subgraph "App module"
        subgraph "store"
            SS["SettingsStore<br/>User persistence"]
            CS["CacheStore<br/>Screen cache"]
            STS["StationStore<br/>In-process selection"]
            UDB["UserDataBackup<br/>Export / Import"]
        end
        subgraph "data"
            STA["Station<br/>Network model"]
        end
        subgraph "Android runtime"
            DS["DataStore Preferences<br/>settings file"]
            CPS["DataStore Preferences<br/>cache file"]
        end
    end

    UDB --> SS
    SS --> STA
    SS --> DS
    CS --> DS
    CS --> STA
    STS --> STA
```

**Diagram sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

Both DataStore files are created lazily through Kotlin delegates attached to `Context`, keeping the store objects free of explicit lifecycle wiring:

- `settings` — private extension delegate on `Context`, used exclusively by `SettingsStore`.
- `cache` — private extension delegate on `Context`, used exclusively by `CacheStore`.

Neither factory exposes the underlying `DataStore` object directly. Callers receive either a `Flow` snapshot of the latest value or a suspending API that schedules one atomic write. This is what keeps the two stores distinct from a general-purpose preferences helper: they describe application intent rather than arbitrary keys.

**Section sources**
- [SettingsStore.kt:15-20](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L15-L20)
- [CacheStore.kt:11-16](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L11-L16)

## Persistence Facade: SettingsStore

`SettingsStore` is the canonical persistence facade. Every read returns a cold `Flow` so the caller observes changes from any source, while every mutation accepts the Android `Context` and applies an atomic `edit { ... }` block.

### Public surface

| Method | Return type | Persistence scope | Purpose |
|---|---|---|---|
| `isDark` | `Flow<Boolean>` | `dark` key | Current theme setting with default enabled |
| `setDark` | `suspend fun` | `dark` key | Persist theme toggle |
| `favouriteStations` | `Flow<List<Station>>` | `fav_json`, fallback `fav_set` | Decoded favourite stations |
| `favourites` | `Flow<Set<String>>` | Derived | Non-null `favouriteKey()` values only |
| `setFavourites` | `suspend fun` | `fav_json`; removes `fav_set` | Full replacement of favourites |
| `toggleFavourite` | `suspend fun` | `fav_json`; removes `fav_set` | Add or remove one station by identity |
| `customLists` | `Flow<List<CustomList>>` | `custom_lists_json` | User-created custom lists |
| `addCustomList` | `suspend fun` | `custom_lists_json` | Create a new list |
| `deleteCustomList` | `suspend fun` | `custom_lists_json` | Remove a list by id |
| `addStationToList` | `suspend fun` | `custom_lists_json` | Add a station with duplicate guard |
| `removeStationFromList` | `suspend fun` | `custom_lists_json` | Remove a station by identity |
| `recent` | `Flow<List<RecentEntry>>` | `recent_json` | Last played entries |
| `setRecents` | `suspend fun` | `recent_json` | Replace recents after trimming to 20 |
| `addRecent` | `suspend fun` | `recent_json` | Prepend, deduplicate by `id`, cap at 20 |

### Type hierarchy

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
        +sameAs(other) Boolean
    }

    class RecentEntry {
        +String id
        +String? name
        +String? favicon
        +String? url
    }

    class CustomList {
        +String id
        +String name
        +List~Station~ stations
    }

    class SettingsStore {
        +storeFactory(context) DataStore
        +isDark(context) Flow~Boolean~
        +setDark(context, value)
        +favouriteStations(context) Flow~List~Station~~
        +favourites(context) Flow~Set~String~~
        +setFavourites(context, stations)
        +toggleFavourite(context, station)
        +customLists(context) Flow~List~CustomList~~
        +addCustomList(context, name, stations)
        +deleteCustomList(context, listId)
        +addStationToList(context, listId, station)
        +removeStationFromList(context, listId, station)
        +recent(context) Flow~List~RecentEntry~~
        +setRecents(context, entries)
        +addRecent(context, station)
        -decodeFavourites(prefs) List~Station~
        -sameAs(station, other) Boolean
    }

    SettingsStore --> Station : "serializes and decodes"
    SettingsStore --> RecentEntry : "persists"
    SettingsStore --> CustomList : "persists"
    Station --> Station : "sameAs identity match"
```

**Diagram sources**
- [SettingsStore.kt:37-152](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L37-L152)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### Default behavior

The dark theme defaults to `true`. Reads never throw for missing keys because each `Flow` branch uses the safe null-coalescing operator or `getOrElse { emptyList() }`. A failed JSON parse therefore degrades to an empty list rather than surfacing a parsing exception into the compose layer.

**Section sources**
- [SettingsStore.kt:19-41](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L41)
- [SettingsStore.kt:79-115](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L79-L115)
- [SettingsStore.kt:117-152](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L117-L152)

## Cache Store

`CacheStore` models a second DataStore file named `cache`. It differs from `SettingsStore` in an important way: the values there represent network-derived snapshots that may become obsolete. Its methods exist to avoid recomputation between navigation events, not to survive a complete data reset without a network pass.

| Key | Value type | Purpose |
|---|---|---|
| `popular_json` | `List<Station>` | Most recent popular station list |
| `tags_json` | `List<Tag>` | Most recent tag list |
| `search_history_json` | `List<String>` | Recent search queries |

Every `CacheStore` read follows the same defensive pattern: take the stored JSON string, substitute `"[]"` when absent, decode to the expected generic list, and return `emptyList()` if decoding fails. This prevents a malformed cache entry from breaking a screen that depends on it.

`addRecentSearch` is also length-bounded. It prepends the query, removes duplicates through `distinct()`, and truncates to 20 entries. Blank input is rejected before opening a transaction, avoiding writes for invalid queries.

```mermaid
flowchart TD
    Start(["addRecentSearch(query)"]) --> Blank{"Query blank?"}
    Blank -->|Yes| ReturnEarly["Return without writing"]
    Blank -->|No| OpenTxn["Open cache transaction"]
    OpenTxn --> Read["Read or default search_history_json"]
    Read --> Decode["Decode current list"]
    Decode --> Build["Prepend query then distinct"]
    Build --> Cap["Truncate to twenty"]
    Cap --> Write["Write encoded list"]
    Write --> End(["Return"])
    ReturnEarly --> End
```

**Diagram sources**
- [CacheStore.kt:31-54](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L31-L54)

**Section sources**
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

## In-Process Selection State: StationStore

`StationStore` is intentionally not persisted. It exposes a private `MutableStateFlow<Station?>` wrapped as a public immutable `StateFlow<Station?>`, plus a single `select(station)` mutator.

This is deliberately separate from `SettingsStore.recent` because selection describes *which station the user is currently holding* inside the running process, not *what the user has chosen long term*. Persisting selection would make cross-process state difficult to reason about and would not survive process death in a predictable way. Long-term intent, by contrast, belongs in `SettingsStore`:

- Selected station → `StationStore.selected`.
- Preferred theme → `DARK`.
- Owned stations → `FAV_JSON`.
- Recently accessed stations → `RECENT_JSON`.
- Organized groups → `CUSTOM_LISTS_JSON`.

```mermaid
stateDiagram-v2
    [*] --> Empty
    Empty --> Selected : "select(station)"
    Selected --> Selected : "select(newer station)"
    Selected --> Empty : "select(null or navigation clears holder"
    Empty --> Empty : "selected remains null"
```

[No diagram sources needed because this diagram expresses selected-State semantics rather than concrete source paths]

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Mutation Transaction Shape

Every mutation in both persistence layers shares one contract:

1. Open a DataStore transaction with `store(context).edit { prefs -> ... }`.
2. Read the stored JSON string for the relevant key.
3. Replace missing JSON with a safe default.
4. Decode to a Kotlin collection.
5. Apply append, remove, replace, or truncate.
6. Re-encode the full collection.
7. Write it back to the same key.
8. For favourite mutations, also delete the legacy `fav_set` key.

For operations that do not require a current-value read — `setDark`, `setFavourites`, and `CacheStore.setPopular` / `setTags` — the body contains no decode step; it simply serializes the argument list.

```mermaid
sequenceDiagram
    participant Caller as "Call site"
    participant Store as "SettingsStore"
    participant DS as "DataStore transaction"
    participant Json as "kotlinx.serialization"

    Caller->>Store: addStationToList(listId, station)
    Store->>DS: edit { }
    DS-->>Store: mutable Preferences map
    Store->>Store: read CUSTOM_LISTS_JSON or "[]"
    Store->>Json: decode to List~CustomList~
    Json-->>Store: decoded list
    Store->>Store: find target list by id
    Store->>Store: compare stations using sameAs
    Store->>Json: encode full modified list
    Json-->>Store: JSON string
    Store->>DS: write CUSTOM_LISTS_JSON
    DS-->>Caller: transaction committed
```

**Diagram sources**
- [SettingsStore.kt:102-115](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L102-L115)

A practical consequence of this shape is that each write re-decodes and re-encodes the entire preference value. With small collections such as favourites, recents, custom lists, and caches this is fast, but it also means:

- No concurrent edits are interleaved by DataStore — the transaction boundaries enforce consistency.
- There is no partial-update index; replacing a large array always reallocates the whole structure.
- `setFavourites` and `setRecents` provide cheap replacements when the caller already owns the final list, avoiding a read-modify-write for bulk imports.

**Section sources**
- [SettingsStore.kt:43-152](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L43-L152)
- [CacheStore.kt:18-54](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L18-L54)

## Identity and Duplicate Resolution

Two equality rules govern every mutation that touches stations:

### `favouriteKey()`

`station.favouriteKey()` returns the stable identity used for favourites and recents. It prefers `id`, then `name`, then `urlResolved`, then `url`. If none of these resolve, the function returns `null`.

Returning `null` has specific behavioural consequences:

- `toggleFavourite` returns early without touching persistence.
- `addRecent` returns early without writing the history entry.
- `favourites` drops the entry from the derived `Set<String>` while `favouriteStations` still yields the `Station` object.

This design permits pure URL-only streams whose stability relies on their `url` field rather than a remote UUID.

### `sameAs(other)`

The private `Station.sameAs(other)` rule compares ids first, but only when **both** are non-null. Two id-less stations cannot collide merely because both have a null id. When ids do not match, it compares `url` and `name`, requiring both `url` fields to be non-null.

```mermaid
flowchart TD
    A["sameAs(a, b)"] --> B{"a.id != null<br/>and<br/>a.id == b.id"}
    B -->|Yes| True["Equal"]
    B -->|No| C{"a.url != null<br/>and<br/>a.url == b.url"}
    C -->|No| False["Not equal"]
    C -->|Yes| D{"a.name == b.name"}
    D -->|Yes| True
    D -->|No| False
```

**Diagram sources**
- [SettingsStore.kt:117-121](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L117-L121)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)

### Where each rule applies

| Operation | Rule applied | Effect of mismatch |
|---|---|---|
| `favouriteStations` | `favouriteKey()` | Null-key entries appear in `favouriteStations` but not in `favourites` |
| `setFavourites` | None | Full replacement |
| `toggleFavourite` | `favouriteKey()` | Entry added or removed by identity |
| `addRecent` | `favouriteKey()` | Entry omitted when null; existing duplicate removed by `id` |
| `addStationToList` | `sameAs` | Equal entry is skipped |
| `removeStationFromList` | `sameAs` | Matching entry is removed |
| `import` merging | `favouriteKey()` | Already-present favs are skipped |

**Section sources**
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [SettingsStore.kt:44-121](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L44-L121)

## Migration and Dual Schema

Favourites use two keys across versions:

- `fav_set` — legacy schema. Only station identifiers were stored as a `stringSetPreferencesKey`. Name and stream metadata were never written.
- `fav_json` — current schema. Stores a full serialized `List<Station>`.

There is no persistent flag recording migration completion. Instead, `decodeFavourites` inspects the live preference set at every read:

1. If `fav_json` exists, attempt JSON decoding. On failure, return an empty list rather than throwing.
2. Otherwise, fall back to `fav_set` and map each identifier to `Station(id = it, name = it)`.
3. `toggleFavourite` and `setFavourites` then serialize the modern format and explicitly remove the legacy key.

Consequently, the legacy values remain readable until the next successful favourite mutate. After that mutation, `fav_set` is deleted and future reads reach only `fav_json`.

```mermaid
flowchart TD
    Start(["decodeFavourites(prefs)"]) --> HasJson{"fav_json present?"}
    HasJson -->|Yes| DecodeJson["Decode List~Station~"]
    DecodeJson --> OkJson{"Decoding succeeded?"}
    OkJson -->|Yes| ReturnModern["Return decoded stations"]
    OkJson -->|No| ReturnEmpty1["Return empty list"]
    HasJson -->|No| HasSet{"fav_set present?"}
    HasSet -->|Yes| MakeStubs["Create Station(id=it, name=it)"]
    MakeStubs --> ReturnLegacy["Return stub stations"]
    HasSet -->|No| ReturnEmpty2["Return empty list"]
```

**Diagram sources**
- [SettingsStore.kt:37-42](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L37-L42)
- [SettingsStore.kt:44-57](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L44-L57)

Two consequences follow from this design:

- `fav_set` content is effectively irreversible once migrated, because the original mapping between id and human-readable name was lost at import time from the radio-browser directory.
- Corruption limited to `fav_json` silently restores an empty favourite list. It cannot corrupt the legacy path unless the migration has already run and erased `fav_set`.

The test suite validates this path explicitly: it injects raw `fav_set` data, confirms the legacy decode works, triggers a mutation, verifies the surviving item, and asserts that `fav_set` is gone.

**Section sources**
- [SettingsStore.kt:37-42](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L37-L42)
- [SettingsStoreTest.kt:41-50](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L41-L50)

## Import Export Surface

`UserDataBackup` composes `SettingsStore` rather than reimplementing persistence. Its own serialization strategy deliberately tolerates older exported files: `ignoreUnknownKeys = true` lets newer fields coexist with older exports, while `encodeDefaults = true` stabilizes output.

| Field | Source store | Merge rule |
|---|---|---|
| `favourites` | `favouriteStations` | Skip entries whose `favouriteKey()` already exists |
| `recents` | `recent` | Concatenate, skip by `RecentEntry.id`, truncate to 20 |
| `customLists` | `customLists` | Skip lists whose lowercase `name` already exists |
| list stations | `addStationToList` | Skip entries whose `favouriteKey()` already exists in that list |
| `darkTheme` | `isDark` | Replaced outright |

`ImportResult` reports how many favourites, recents, lists, and individual stations were actually added. Nothing in the import path deletes existing local data.

**Section sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Reference Key Registry

| Store | Key constant | Preference type | Default | Purpose |
|---|---|---|---|---|
| `SettingsStore` | `DARK` | `booleanPreferencesKey("dark")` | `true` | Active theme toggle |
| `SettingsStore` | `FAV_SET` | `stringSetPreferencesKey("fav_set")` | absent | Legacy id-only favourites; removed after first migration write |
| `SettingsStore` | `FAV_JSON` | `stringPreferencesKey("fav_json")` | absent | Serialized `List<Station>` |
| `SettingsStore` | `RECENT_JSON` | `stringPreferencesKey("recent_json")` | `"[]"` | Serialized `List<RecentEntry>`, newest-first, capped at 20 |
| `SettingsStore` | `CUSTOM_LISTS_JSON` | `stringPreferencesKey("custom_lists_json")` | `"[]"` | Serialized `List<CustomList>` |
| `CacheStore` | `POPULAR_JSON` | `stringPreferencesKey("popular_json")` | `"[]"` | Cached popular stations |
| `CacheStore` | `TAGS_JSON` | `stringPreferencesKey("tags_json")` | `"[]"` | Cached tag list |
| `CacheStore` | `SEARCH_HISTORY_JSON` | `stringPreferencesKey("search_history_json")` | `"[]"` | Cached search queries, capped at 20 |

The `settings` file contains only `DARK`, `FAV_SET`, `FAV_JSON`, `RECENT_JSON`, and `CUSTOM_LISTS_JSON`. `fav_set` is never part of the public JSON schema and is removed after its first successful migration write, so it must not be assumed stable. All remaining `settings` keys hold strings that are immediately decoded through `runCatching { Json.decodeFromString(...) }.getOrElse { default }`, making them resilient against accidental corruption.

`StationStore` does not correspond to any preference key because it holds only a `StateFlow<Station?>` visible to the owning application process.

[No additional sources needed beyond those already cited for the preceding sections]

## Dependency Analysis

At runtime, the persistence layers depend only on three things:

- Android's `DataStore Preferences` runtime.
- KotlinX serialization for JSON encoding and decoding.
- The `Station` network model plus `favouriteKey()`.

There is no room-model, SQL driver, migration runner, cursor adapter, or ORM dependency in this package.

```mermaid
graph LR
    subgraph "External libraries"
        DP["androidx.datastore:datastore-preferences"]
        JS["kotlinx-serialization-json"]
    end

    subgraph "store"
        SS["SettingsStore"]
        CS["CacheStore"]
        STS["StationStore"]
    end

    subgraph "data"
        STA["Station"]
    end

    SS --> DP
    SS --> JS
    SS --> STA
    CS --> DP
    CS --> JS
    CS --> STA
    STS -.->|"no storage dependency"| STA
```

**Diagram sources**
- [SettingsStore.kt:1-14](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L14)
- [CacheStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L12)
- [StationStore.kt:1-6](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L6)

The build script confirms this boundary. The unit-test configuration enables Compose resources for Robolectric tests, and the dependencies declare `androidx.datastore:datastore-preferences:1.0.0` and `org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3`. Room and JDBC are absent from the dependency graph.

**Section sources**
- [build.gradle.kts:95-116](file://app/build.gradle.kts#L95-L116)
- [SettingsStore.kt:1-14](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L14)

## Testing Strategy for the Persistence Layer

Tests cannot safely share a real `preferences_pb` file while exercising asynchronous `DataStore` flows, so `SettingsStore.storeFactory` is designed as an internal swappable factory. The test setup constructs an isolated file under `context.cacheDir` using `PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })` and installs it through `storeFactory`.

This design produces three guarantees:

| Guarantee | Mechanism |
|---|---|
| Tests do not interfere with each other | Random filename per test class instance |
| No app-wide `DataStore` retention | Factory replaces the default `Context.dataStore` delegate |
| Coroutine cancellation remains controlled | Test-scoped `CoroutineScope` with `SupervisorJob` is cancelled in `@After` |

The test suite includes focused cases for:

- Legacy `fav_set` decode and migration removal.
- Toggling the same station twice.
- Recents insertion order, `id` deduplication, and hard cap at 20.
- Custom-list duplicate elimination through `sameAs` and identity-based removal.
- Dark theme defaulting to enabled and persisting.

Because `favouriteStations`, `favourites`, `customLists`, `recent`, and `isDark` all return `Flow`, the tests observe through `Flow.first()` and assert the terminal emitted value. Because mutations suspend, assertions run inside `runTest`.

```mermaid
sequenceDiagram
    participant Runner as "Robolectric test"
    participant File as "Random preferences_pb file"
    participant Factory as "SettingsStore.storeFactory"
    participant Store as "SettingsStore"
    participant Flow as "Flow emission"

    Runner->>File: create isolated file
    Runner->>Factory: install PreferenceDataStore for that file
    Runner->>Store: toggleFavourite(station)
    Store->>Factory: read current file
    Factory-->>Store: parsed prefs
    Store->>File: overwrite fav_json, remove fav_set
    Runner->>Store: favouriteStations(context)
    Store-->>Runner: Flow emission
    Flow-->>Runner: first decoded station list
```

**Diagram sources**
- [SettingsStoreTest.kt:26-39](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L26-L39)
- [SettingsStore.kt:17-20](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L17-L20)

To extend this approach to another store, keep the same pattern: accept a context, expose its factory or file supplier, and supply a temporary file in setup. `CacheStore` is not yet swapped in tests, so any new cache tests should create a separate `Context` cache delegate rather than assuming isolation.

**Section sources**
- [SettingsStoreTest.kt:26-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L26-L97)

## Performance Considerations

All stores perform O(1) lookups for simple keys but O(n) work for list operations because they traverse or re-encode the whole collection.

| Operation | Time complexity | Dominant cost |
|---|---|---|
| Theme read or write | O(1) | Boolean preference access |
| Favourite read | O(n) | JSON decode plus optional legacy scan |
| Toggle favourite | O(n) | Decode, linear scan for identity, re-encode |
| Custom list CRUD | O(n) across lists plus O(m) within the target list | Linear list scan and full re-encode |
| Add recent | O(n) | Filter, prepend, trim, re-encode |
| Popular/tags/read-cache | O(n) | Single JSON decode |

For typical NetRadio sizes this is acceptable, but callers should prefer the batch setters when they already hold the final list. Bulk favourite updates through `import` use `setFavourites` after filtering existing keys, so no station needs to be decoded twice across iterations. Similarly, importing recents builds one combined collection before calling `setRecents`, applying the size cap once instead of per insertion.

JSON decoding is wrapped in `runCatching`, so malformed data degrades gracefully rather than cancelling downstream flow collectors. That means a corrupted entry shows an empty list instead of crashing the screen, but it also hides corruption from normal monitoring paths. Operators who need visibility should instrument the `first()` calls made during export or restore.

Coroutines run on the application dispatcher through `DataStore`, so heavy synchronous decoding happens off the main thread. Still, synchronizing multiple `addRecent` or `addStationToList` calls sequentially will serialize N decode/write pairs. For import scenarios, construct the final list first and use the replacement functions.

[No additional sources needed because the listed properties follow directly from the previously analyzed mutation implementations]

## Troubleshooting Guide

| Symptom | Likely cause | Where to inspect |
|---|---|---|
| Favourites appear after upgrade but disappear after toggling one | Legacy `fav_set` was read once, then replaced by `fav_json` during the same `toggleFavourite` call | `decodeFavourites` and the legacy fallback branch |
| A favourite appears under `favouriteStations` but not under `favourites` | The entry returned `null` from `favouriteKey()` | `favourites` flow mapping and `station.favouriteKey()` |
| Duplicate entries appear in a custom list | Both matching stations have non-equal ids and mismatched `url`+`name`, or one id is null | `addStationToList` identity check |
| Removing a station did not remove it | Incoming `station` differed enough in `url`, `name`, or id to fail `sameAs` | `removeStationFromList` filter condition |
| Recents contain more than 20 entries | An alternative writer bypassed `addRecent` and wrote directly to `recent_json` | `recent` decoder and `setRecents` capping |
| A recents entry was skipped despite being added | Another entry shared the same `RecentEntry.id` | `addRecent` deduplication branch |
| Screen shows an empty cache list | Network load failed or previous decode produced invalid JSON | `CacheStore` `runCatching` fallbacks |
| Unit tests affect each other or crash | Missing isolated `storeFactory` installation or uncanceled `CoroutineScope` | Test `setUp` and `tearDown` |

If a persisted value becomes unparseable, the immediate recovery path is to clear the app's settings data. This removes all three JSON blobs plus the legacy set, restoring the default empty library and enabling clean writes from then on. Backup-driven restore remains available for devices carrying the same export format.

**Section sources**
- [SettingsStore.kt:37-152](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L37-L152)
- [CacheStore.kt:18-54](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L18-L54)
- [SettingsStoreTest.kt:26-39](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L26-L39)

## Conclusion

NetRadio's persistence layer is a thin, purposeful abstraction: two DataStore preference files plus one in-memory selection state. `SettingsStore` acts as the single authoritative facade for durable user data — theme, favourites, recents, and custom lists — while `CacheStore` provides lightweight recoverable screen material and `StationStore` holds only the currently selected station.

The absence of SQL simplifies maintenance dramatically for a small-data application, at the cost of accepting linear-per-mutation work and JSON-level durability. The dual-schema favourite read avoids a rigid migration table by inspecting the live preference state, migrating implicitly on first successful mutate. Identity resolution is centralized through `favouriteKey()` for global keys and `sameAs()` for structural equality within lists. Finally, the internal `storeFactory` hook gives tests reliable isolation without requiring architectural changes around persistence.

Together these choices produce a persistence layer whose contracts are easy to document, test, and extend — provided new contributors preserve the transactional read-modify-write shape, keep identity rules consistent, and treat the `cache` file as regenerable rather than irrevocable user data.

[No sources needed since this section summarizes conclusions rather than analyzing additional code]