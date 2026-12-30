# SettingsStore — Durable Schema, Migration & Identity

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [spec.txt](file://spec.txt)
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
`SettingsStore` is the durable persistence layer for user preferences in NetRadio. It uses Jetpack `DataStore` with a `preferences_pb` file named `settings` to store:

- Dark theme selection.
- Favourite stations with a dual-schema migration from an id-only set to JSON.
- A recent history of recently played stations.
- Multiple custom station lists.

The stored payload is serialized through Kotlinx Serialization. The schema tolerates corrupted or partial files and prefers stable identity values so that duplicates and stale entries can be detected and removed safely.

**Section sources**
- [SettingsStore.kt:10-27](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L10-L27)
- [spec.txt:1-62](file://spec.txt#L1-L62)

## Project Structure
The relevant source lives under the app module’s main source set, while verification contracts live in its unit test source set.

```mermaid
graph TB
    App["NetRadio Android App"] --> StoreFile["preferences.pb<br/>named settings"]
    App --> SettingsStore
    SettingsStore --> DataStore["androidx.datastore.preferences.core.DataStore"]
    SettingsStore --> StationSchema["Station serializable schema"]
    SettingsStore --> Payloads["RecentEntry<br/>CustomList"]
    Tests["SettingsStoreTest"] --> SettingsStore
    Tests --> DataStore
```

**Diagram sources**
- [SettingsStore.kt:10-27](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L10-L27)
- [SettingsStore.kt:29-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L29-L158)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStoreTest.kt:38-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L38-L97)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L11-L158)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)

## Core Components
`SettingsStore` exposes read flows and write operations for four areas of preference state:

| Feature | Reader flow or operation | Writer operation | Persistence key |
|---|---|---|---|
| Dark theme | `isDark(context): Flow<Boolean>` | `setDark(context, Boolean)` | `dark` |
| Favourites (modern) | `favouriteStations(context): Flow<List<Station>>` | `setFavourites(context, List<Station>)` | `fav_json` |
| Favourites (legacy) | Not directly exposed; consumed by the migration | Removed automatically by any modern write | `fav_set` |
| Recent history | `recent(context): Flow<List<RecentEntry>>` | `setRecents(context, List<RecentEntry>)`, `addRecent(context, Station)` | `recent_json` |
| Custom lists | `customLists(context): Flow<List<CustomList>>` | `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList` | `custom_lists_json` |

### Key reference table

| Key | DataStore type | Type written/read | Default value | Purpose | Primary writer | Primary reader |
|---|---|---|---:|---|---|---|
| `dark` | booleanPreferencesKey | Boolean | `true` | Enables dark mode until explicitly changed | `setDark` | `isDark` |
| `fav_set` | stringSetPreferencesKey | Set<String> of station ids only | None (legacy entry only) | Legacy favourite representation retained during migration | Deprecated as input; removed on first modern write | Only inside `decodeFavourites` fallback path |
| `fav_json` | stringPreferencesKey | JSON array of `Station` | Empty list after parse failure | Current favourite payload | `setFavourites`, `toggleFavourite` | `favouriteStations` via `decodeFavourites` |
| `recent_json` | stringPreferencesKey | JSON array of `RecentEntry` | Empty list after parse failure | Ordered recency buffer capped at 20 items | `setRecents`, `addRecent` | `recent` |
| `custom_lists_json` | stringPreferencesKey | JSON array of `CustomList` | Empty list after parse failure | User-created station collections | Add/remove/list operations | `customLists` |

**Section sources**
- [SettingsStore.kt:10-27](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L10-L27)
- [SettingsStore.kt:31-48](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L31-L48)
- [SettingsStore.kt:77-106](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L77-L106)
- [SettingsStore.kt:108-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L108-L158)

## Architecture Overview
The storage pipeline transforms application objects into nullable-safe JSON and reads them back through guarded deserialization.

```mermaid
flowchart TD
    Caller["App feature"] --> Api["SettingsStore API"]
    Api --> ReadFlow["Flow.map over DataStore.data"]
    Api --> WriteOp["DataStore.edit block"]
    WriteOp --> Encode["Kotlinx Serialization encodeToString"]
    Encode --> File["settings preferences.pb"]
    ReadFlow --> Decode["runCatching decodeFromString"]
    Decode --> SafeValue{"Serialization succeeded?"}
    SafeValue -->|Yes| Value["Valid typed collection"]
    SafeValue -->|No| EmptyFallback["Empty list or empty set"]
    EmptyFallback --> Caller
    Value --> Caller
```

**Diagram sources**
- [SettingsStore.kt:29-48](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L29-L48)
- [SettingsStore.kt:69-106](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L106)
- [SettingsStore.kt:108-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L108-L158)

## Detailed Component Analysis

### Stored types and their schemas
The store serializes three payload types. All are Kotlinx `@Serializable`.

#### Station
| Field name | JSON name | Nullable default | Purpose |
|---|---|---:|---|
| `id` | `stationuuid` | `null` | Stable network identifier when available |
| `name` | `name` | `null` | Human-readable station name |
| `url` | `url` | `null` | Original stream URL |
| `urlResolved` | `url_resolved` | `null` | Resolved stream URL used when available |
| `favicon` | `favicon` | `null` | Optional logo or artwork URL |
| `tags` | `tags` | `null` | Optional tag metadata |
| `country` | `country` | `null` | Optional location metadata |
| `bitrate` | `bitrate` | `null` | Optional bitrate metadata |
| `codec` | `codec` | `null` | Optional codec metadata |
| `geoLat` | `geo_lat` | `null` | Optional latitude coordinate |
| `geoLong` | `geo_long` | `null` | Optional longitude coordinate |

This class is also used for favourites and custom-list payloads. Because every field is nullable with a null default, it can tolerate sparse remote data without failing serialization.

#### RecentEntry
| Field name | Nullable default | Purpose |
|---|---:|---|
| `id` | Required | Must be non-null because this entry represents an insertable item |
| `name` | `String? = null` | Optional display name preserved from the originating `Station` |
| `favicon` | `String? = null` | Optional image reference from the originating `Station` |
| `url` | `String? = null` | Optional resolved or original URL captured at add time |

#### CustomList
| Field name | Nullable default | Purpose |
|---|---|---|
| `id` | Required | Unique list identifier generated per list creation |
| `name` | Required | Human-readable label shown to the user |
| `stations` | `emptyList()` | Ordered sequence of unique `Station` objects |

**Section sources**
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStore.kt:69-74](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L74)
- [SettingsStore.kt:77-79](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L77-L79)

### Dual-schema migration for favourites
`fav_set` contained only strings representing station identifiers. Modern code persists JSON using `fav_json`. The migration strategy is:

1. On every read, try decoding `fav_json`.
2. If `fav_json` is absent or fails to decode, fall back to `fav_set`.
3. For each legacy string, construct `Station(id = it, name = it)`.
4. Any write through `setFavourites` or `toggleFavourite`:
   - Writes the new JSON payload.
   - Removes the legacy `fav_set` key immediately.

Because the legacy key is cleared inside every write block, repeated writes perform no further remapping, making the migration idempotent.

```mermaid
sequenceDiagram
    participant Reader as "Consumer"
    participant Store as "SettingsStore"
    participant DataStore as "DataStore.read"
    participant Legacy as "Legacy fav_set"
    participant Json as "Modern fav_json"

    Reader->>Store: favouriteStations(context)
    Store->>DataStore: read current Preferences
    DataStore-->>Store: prefs map
    alt fav_json present and valid
        Store->>Json: decode String to List<Station>
        Json-->>Store: List<Station>
    else fav_json missing or invalid
        Store->>Legacy: read id strings
        Legacy-->>Store: Set<String>?
        Store->>Store: create Station(id = id, name = id)
    end
    Store-->>Reader: Flow of List<Station>

    Note over Reader,Store: First successful setFavourite or setFavourites clears fav_set
```

**Diagram sources**
- [SettingsStore.kt:29-48](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L29-L48)
- [SettingsStore.kt:49-52](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L49-L52)
- [SettingsStore.kt:63-67](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L63-L67)

### Identity resolution chain
Identity determines whether two stations represent the same logical entry. Three locations interact:

1. `Station.favouriteKey()` returns the first non-null of:
   - `id`
   - `name`
   - `urlResolved`
   - `url`
   
   It returns `null` when all fields are absent, which causes `toggleFavourite` and `addRecent` to skip silently.

2. The public `favourites(context)` flow calls `station.favouriteKey()` on every station and filters out `null` keys before building the returned `Set<String>`.

3. Private identity comparison for custom lists uses `sameAs`:
   ```kotlin
   (id != null && id == other.id) ||
       (url != null && url == other.url && name == other.name)
   ```
   Two stations without an id never match solely because both ids are null.

```mermaid
flowchart TD
    StationA["Station A"] --> KeyA["favouriteKey()"]
    StationB["Station B"] --> KeyB["favouriteKey()"]
    KeyA --> CompareEqual{"Keys equal?"}
    KeyB --> CompareEqual
    CompareEqual -->|Yes| TreatSame["Treat as same station"]
    CompareEqual -->|No| TreatDifferent["Treat as different station"]

    StationA --> SameAs["sameAs(other)"]
    StationB --> SameAs
    SameAs --> CheckId{"Both have equal non-null id?"}
    CheckId -->|Yes| Match["Match"]
    CheckId -->|No| CheckUrlName{"Both have equal url AND name?"}
    CheckUrlName -->|Yes| Match
    CheckUrlName -->|No| NoMatch["No match"]
```

**Diagram sources**
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStore.kt:21](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L21)
- [SettingsStore.kt:50](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L50)
- [SettingsStore.kt:153-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L153-L158)

**Section sources**
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStore.kt:49-67](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L49-L67)
- [SettingsStore.kt:153-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L153-L158)

### Retention semantics for recents and custom lists

#### Recent history retention
- A recent entry is created from the nearest available resolution of the URL: `station.urlResolved ?: station.url`.
- Before insertion, all existing entries whose `id` matches the incoming station’s `favouriteKey()` are filtered out.
- The deduplicated entry is inserted at position zero so newest becomes first.
- The persisted list is truncated with `take(20)` on every write.
- `setRecents` also truncates its input through `entries.take(20)`.

```mermaid
flowchart TD
    Add(["addRecent(station)"]) --> Resolve["Resolve key from favouriteKey()"]
    Resolve --> KeyOk{"Key non-null?"}
    KeyOk -->|No| ReturnEarly(["Return without changing data"])
    KeyOk -->|Yes| Load["Load current recent list"]
    Load --> Deduplicate["Remove existing entries with matching id"]
    Deduplicate --> InsertFirst["Insert new RecentEntry at index 0"]
    InsertFirst --> Cap["Apply take(20)"]
    Cap --> Persist["Write trimmed list as JSON"]
```

**Diagram sources**
- [SettingsStore.kt:147-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L147-L158)
- [SettingsStore.kt:138-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L146)

#### Custom list duplication guard
When adding a station to a custom list, the store checks `cl.stations.any { it.sameAs(station) }`. If the station already exists by identity, it is not appended. Removing removes every element matched by `sameAs`. This behavior makes duplicate prevention symmetric with removal.

**Section sources**
- [SettingsStore.kt:119-151](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L119-L151)
- [SettingsStore.kt:147-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L147-L158)

### Backup schema overview
Although the backup file is produced by another module, `SettingsStore` defines the exact data shapes referenced by it. A typical exported fragment therefore contains four top-level groups:

- `favourites`: array of `Station` elements.
- `recents`: array of `RecentEntry` elements.
- `customLists`: array of `CustomList` elements.
- `darkTheme`: Boolean value derived from `isDark`.

```mermaid
erDiagram
  NETRADIO_BACKUP {
    array favourites
    array recents
    array customLists
    boolean darkTheme
  }

  STATION {
    string stationuuid
    string name
    string url
    string url_resolved
    string favicon
    string tags
    string country
    int bitrate
    string codec
    double geo_lat
    double geo_long
  }

  RECENT_ENTRY {
    string id
    string name
    string favicon
    string url
  }

  CUSTOM_LIST {
    string id
    string name
    array stations
  }

  NETRADIO_BACKUP ||--o{ STATION : "favourites"
  NETRADIO_BACKUP ||--o{ RECENT_ENTRY : "recents"
  NETRADIO_BACKUP ||--o{ CUSTOM_LIST : "customLists"
  CUSTOM_LIST ||--o{ STATION : "stations"
```

**Diagram sources**
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStore.kt:69-74](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L74)
- [SettingsStore.kt:77-79](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L77-L79)

### Test-driven contract surface
Four concrete unit tests define expected behavior:

| Test contract | Verified rule |
|---|---|
| Legacy favourites decode and migrate on first write | An initial `fav_set` can be read as favourite ids, and toggling once materializes JSON while removing `fav_set`. |
| Toggling a favorite twice removes it | Adding and toggling the same identity again empties that identity from favourites. |
| Recents keep newest first, deduplicate and cap at twenty | Twenty-five inserts plus one repeated id still yield exactly twenty distinct entries with the latest id first. |
| Custom lists avoid duplicate stations and remove by identity | Duplicate addition keeps one item, removal by a differently constructed equivalent object succeeds, and deleting the list empties the collection. |
| Dark theme defaults to on and persists | The initial dark value is true, and a subsequent false value survives as a second read. |

These tests confirm that the schema tolerates legacy formats, respects `null`-safe identity, applies retention limits, and has intentional non-obvious defaults such as dark theme being enabled by default.

**Section sources**
- [SettingsStoreTest.kt:44-96](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L44-L96)

## Dependency Analysis

```mermaid
classDiagram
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

    class Station {
        +string id
        +string name
        +string url
        +string urlResolved
        +string favicon
        +string tags
        +string country
        +int bitrate
        +string codec
        +double geoLat
        +double geoLong
        +favouriteKey() String
    }

    class RecentEntry {
        +string id
        +string name
        +string favicon
        +string url
    }

    class CustomList {
        +string id
        +string name
        +List~Station~ stations
    }

    SettingsStore --> Station : "serializes and compares"
    SettingsStore --> RecentEntry : "serializes and retains"
    SettingsStore --> CustomList : "serializes containers"
    CustomList o--> Station : "holds stations"
```

**Diagram sources**
- [SettingsStore.kt:10-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L10-L158)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStore.kt:69-79](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L79)

### External dependencies
- Jetpack `DataStore` provides the typed preference store.
- `PreferenceDataStoreFactory` enables replacing the backing file during testing.
- Kotlinx Serialization handles `@Serializable` model encoding and decoding.
- `Flow` wraps every reader so callers observe persistent changes instead of stale snapshots.

**Section sources**
- [SettingsStore.kt:1-9](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L9)
- [SettingsStoreTest.kt:1-14](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L14)
- [SettingsStoreTest.kt:38-43](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L38-L43)

## Performance Considerations
- Each write performs an `edit` block containing optional decode-and-filter logic. This is acceptable because preference edits are small and run off the main thread, but frequent batching is more efficient than calling each mutation repeatedly.
- Recent-history filtering scans and rebuilds the entire list even though most updates touch only the first position. For larger histories, preserving a secondary structure keyed by id could reduce work, although the enforced 20-item limit currently bounds this cost tightly.
- Every `custom_lists_json` write decodes the full list before mutation. As custom lists grow, consider indexing by `list.id` to avoid scanning unrelated lists.
- Migration work runs on read, but legacy mapping stops after the first successful modern write because `fav_set` is removed immediately. Long-lived installations should therefore incur migration overhead only once.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely cause | Recommended fix |
|---|---|---|
| Deserialization crash when a new field is added to `Station` | A new required field without a default causes `decodeFromString` to throw. | Keep newly added `Station` properties optional with explicit null defaults. Use existing `@SerialName` mappings and validate downstream rather than at parse time. |
| Partial or unexpected data after a corrupted `settings` file | Corrupted JSON bypassed normal parsing. | Reading paths already wrap decode calls with `runCatching` and return `emptyList()` or the empty-string sentinel, so corruption degrades to defaults instead of crashing. Restore a previous `netradio-backup.json` if the current file became structurally damaged. |
| Dark theme unexpectedly stays on after a fresh install | The `dark` key defaults to `true`. | Call `setDark(context, false)` when the user chooses light mode. Do not assume the default is off. |
| Unexpected default values after installing the app | Missing keys cause `?:` fallbacks. | Explicitly document and preserve intended defaults such as `true` for dark theme, empty collections for favourites/recents/custom lists, and `null` fields on `Station`. |
| Favourites appear but do not migrate | Migration happens only when `fav_json` is absent and a modern write occurs. | Ensure at least one `setFavourites` or `toggleFavourite` call executes, and verify that the legacy `fav_set` key disappears afterward. |
| Duplicate stations in a custom list | Addition skipped the identity check. | Use `addStationToList`, which checks `sameAs` before appending. Confirm the incoming `Station` supplies either `id` or both `url` and `name` so `sameAs` can identify equality. |
| Recent items not reordered correctly | New entry must be added at index zero and then truncated. | Always use `addRecent`; it removes the matching id first, prepends the new entry, and caps the result at 20. `setRecents` also applies `take(20)`. |
| Toggle does nothing for a station | `favouriteKey()` returned `null` | Provide at least one identity value among `id`, `name`, `urlResolved`, or `url`. |
| Unit tests affecting each other | All tests share the default DataStore factory | Use `storeFactory` swapping with `PreferenceDataStoreFactory.create(scope = scope, produceFile = {...})`, as demonstrated by the existing test setup. |

**Section sources**
- [SettingsStore.kt:29-48](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L29-L48)
- [SettingsStore.kt:82-106](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L82-L106)
- [SettingsStore.kt:119-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L119-L158)
- [SettingsStoreTest.kt:38-43](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L38-L43)

## Conclusion
`SettingsStore` is a compact, schema-aware preference layer. Its design combines three durable goals:

- **Robustness**: Optional fields and `runCatching` parsing prevent crashes when files contain legacy, incomplete, or partially corrupted data.
- **Safe evolution**: The `fav_set` to `fav_json` migration reads the old format without breaking modern reads and materializes the new format on the first successful write.
- **Deterministic identity**: `favouriteKey()` provides a consistent primary key, while `sameAs` ensures custom-list duplication guards operate on semantic station equality rather than arbitrary object references.

Existing unit tests should remain the authoritative contract for these behaviors. Any change to keys, defaults, payload types, retention, or migration rules must update those tests and preserve backward-compatible read behavior.

[No sources needed since this section summarizes without analyzing specific files]