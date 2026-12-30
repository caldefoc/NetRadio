# Persistence & Caching Schema Design

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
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

## Introduction

NetRadio has no relational database and does not write structured SQL tables. Its user-facing state is persisted through Android DataStore preference files, while short-lived discovery results are cached in a separate file. This document describes:

- The durable `settings` file for user preferences, favourites, recents, custom lists, and theme selection.
- The ephemeral `cache` file for popularity results, tag listings, and recent search history.
- The JSON-blob strategy used to store structured lists inside single string preference entries.
- The legacy migration rule from the id-only favourite set to the current `List<Station>` payload.
- The in-memory helpers that expose these stores as reactive flows.
- Backup serialization shape, retention policy, cache invalidation expectations, and a schema-extension workflow.

The two preference files are created lazily by their own module-level extensions. Because they use different DataStore names, they remain physically independent even though both rely on the same underlying preference format.

## Project Structure

The persistence layer lives under `store`, and its models depend on `data`. Screens observe `Flow<T>` outputs from `SettingsStore` or `CacheStore`; they never call Retrofit directly unless data is missing or stale. `StationStore` provides process-scoped reactive state but writes nothing permanently.

```mermaid
graph TB
    subgraph "Durable Store"
        SettingsFile["settings<br/>JSON blobs + primitive keys"]
        SettingsStore["SettingsStore<br/>favourites, recents,<br/>custom lists, dark"]
    end

    subgraph "Ephemeral Store"
        CacheFile["cache<br/>popular, tags, search history"]
        CacheStore["CacheStore<br/>popular_json,<br/>tags_json, search_history_json"]
    end

    subgraph "Process State"
        StationStore["StationStore<br/>selected station"]
    end

    subgraph "Models"
        Station["Station"]
        Tag["Tag"]
        Recent["RecentEntry"]
        CustomList["CustomList"]
    end

    SettingsStore --> SettingsFile
    CacheStore --> CacheFile
    UserDataBackup --> SettingsStore
    BackupData --> SettingsStore
    BackupData --> Recent
    BackupData --> CustomList
    BackupData --> Station
    SettingsStore --> Station
    SettingsStore --> Recent
    SettingsStore --> CustomList
    CacheStore --> Station
    CacheStore --> Tag
```

**Diagram sources**
- [SettingsStore.kt:16-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L16-L158)
- [CacheStore.kt:14-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [UserDataBackup.kt:10-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L73)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Core Components

### Durable Settings Store

`SettingsStore` owns the `settings` preference file. It stores four kinds of data:

| Setting key | Raw type | Purpose | Default value | Retention behavior |
|---|---|---|---|---|
| `settings.dark` | Boolean | Enables dark UI mode across screens. | `true` when read; `false` after explicit deactivation. | Persists across process restarts and app reinstalls only if the user profile survives. Tests assert the default is enabled until changed. |
| `settings.fav_set` | Set\<String\> | Legacy identifier-only favourite collection. | Absent on fresh installs. Present after upgrades from older builds. Deleted during the first subsequent write operation. | Read for backward compatibility. Not written by the application’s current path except briefly before deletion. |
| `settings.fav_json` | JSON string serialized as `List<Station>` | Current favourite station payload. | Empty list when absent. | Grows on add, shrinks on remove, capped implicitly by which stations exist. |
| `settings.recent_json` | JSON string serialized as `List<RecentEntry>` | Recently opened stations, newest first. | Empty list when absent. | Trimmed to the 20 most recent entries on every write. |
| `settings.custom_lists_json` | JSON string serialized as `List<CustomList>` | User-defined collections with nested station arrays. | Empty array when absent. | Full replacement write after each change; duplicate stations within one list are rejected by identity comparison. |

Favourite and recent storage deliberately use a `Json.encodeToString` blob rather than many small primitive entries. A full `Station` contains at least an optional UUID, display name, stream URL, resolved URL, favicon URL, tag metadata, country, bitrate, codec, and geographic coordinates. Storing those fields individually would create dozens of schema keys and duplicate network-origin values. Serializing once also keeps favourite order stable.

The migration rule works as follows:

1. `decodeFavourites` reads `fav_json` first.
2. If present, it decodes the JSON list into real `Station` objects.
3. Decoding failures produce an empty list rather than throwing up to callers.
4. If `fav_json` is absent, it falls back to `fav_set` and maps each identifier into a stub `Station(id = it, name = it)`.
5. `setFavourites` and `toggleFavourite` then write populated `fav_json` and remove `fav_set`.
6. Because migration completes synchronously during a normal write, repeated writes no longer touch the legacy key, making the transition safe against concurrent edits.

#### Migration Flow

```mermaid
flowchart TD
    Start(["Read favourite list"]) --> JsonPresent{"fav_json present?"}
    JsonPresent -->|Yes| Decode["Decode List<Station>"]
    Decode --> DecodeOk{"Decoded successfully?"}
    DecodeOk -->|Yes| ReturnStations["Return parsed stations"]
    DecodeOk -->|No| EmptyList["Return empty list"]
    JsonPresent -->|No| LegacySet{"fav_set present?"}
    LegacySet -->|Yes| MapStub["Map each id to Station(id, name)"]
    LegacySet -->|No| EmptyList
    MapStub --> WritePath["Write fav_json, delete fav_set"]
    WritePath --> ReturnStations
    EmptyList --> ReturnStations
```

**Diagram sources**
- [SettingsStore.kt:39-53](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L39-L53)

**Section sources**
- [SettingsStore.kt:39-53](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L39-L53)
- [SettingsStore.kt:55-80](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L55-L80)
- [SettingsStore.kt:148-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L148-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStoreTest.kt:57-65](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L57-L65)

### Ephemeral Cache Store

`CacheStore` owns the separate `cache` preference file. It holds three structured collections plus recent search queries:

| Cache key | Type | Default | Purpose |
|---|---|---|---|
| `cache.popular_json` | JSON string serialized as `List<Station>` | Empty list | Top-voted stations returned in original server ranking without re-sorting. Cached so the `topStations` API call is not repeated every screen launch. |
| `cache.tags_json` | JSON string serialized as `List<Tag>` | Empty list | Genre/tag catalogue retained so browsing by genre does not require a fresh tag request on every visit. |
| `cache.search_history_json` | JSON string serialized as `List<String>` | Empty list | Distinct recent search terms, newest first, truncated to 20. Used to populate quick-search suggestions locally. |

None of these caches enforce an explicit TTL. They survive process death because DataStore persists them, but the repository treats them as hints rather than guarantees. A new launch should therefore still call the network layer, merge fresh results, and overwrite the corresponding cache key when appropriate.

The reason popularity and tag lists are cached is demand reduction. NetRadio supports several servers and uses failover logic. Fetching a curated top-station list, a tag catalogue, or thousands of per-tag stations repeatedly produces unnecessary network traffic and latency. Local caching allows screens to render immediately while preserving optimistic network refresh paths.

### In-Memory Selected Station

`StationStore.selected` is an in-process `MutableStateFlow<Station?>` exposed as an immutable `StateFlow<Station?>`. It is not written to disk. Its responsibility is to hold the currently opened station so unrelated screens can observe selection without receiving a complete object graph over navigation or a full ViewModel event bus. The flow starts as `null`, and any screen owning playback or detail view updates can emit a selected station through `select(station)`.

Because it uses plain Kotlin object state, it is lost whenever the Android process exits. That is intentional: the “currently open station” is session state, whereas favourites, recents, theme, and custom lists are user decisions worth surviving restarts.

## Architecture Overview

The system separates durability by lifecycle and intent:

- Long-lived user decisions go to `SettingsStore.settings`.
- Costly-but-not-personal discovery payloads go to `CacheStore.cache`.
- Per-session navigation state remains in `StationStore`.

Backup serialization crosses the boundary by reading every durable setting through existing `Flow` methods and emitting a single `BackupData` structure. The backup itself is intentionally more flexible than the live stores: it ignores unknown keys and enables defaults so future importers tolerate extra exported fields.

```mermaid
sequenceDiagram
    participant Screen as "UI Screen"
    participant SS as "SettingsStore"
    participant CS as "CacheStore"
    participant Repo as "RadioRepository"
    participant Disk as "DataStore Files"

    Screen->>SS: favouriteStations(context)
    SS->>Disk: read fav_json or fav_set
    SS-->>Screen: Flow<List<Station>>

    Screen->>CS: popular(context)
    CS->>Disk: read popular_json
    CS-->>Screen: Flow<List<Station>>

    Screen->>Repo: topStations(limit)
    Repo->>Repo: try primary mirror then fallback
    Repo-->>Screen: sorted or ranked stations
    Screen->>CS: setPopular(context, stations)
    CS->>Disk: overwrite popular_json

    Screen->>SS: setDark(context, value)
    SS->>Disk: persist settings.dark
```

**Diagram sources**
- [SettingsStore.kt:28-53](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L53)
- [CacheStore.kt:20-40](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L20-L40)
- [RadioRepository.kt:11-40](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L40)

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [UserDataBackup.kt:10-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L73)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Detailed Component Analysis

### Storage Keys and Types

| Scope | Internal key constant | File | Public type after decode | Default when absent | Notes |
|---|---|---|---|---|---|
| Durable | `DARK` | `settings` | Boolean flow | `true` | Primitive boolean, simplest possible durable flag. |
| Durable | `FAV_SET` | `settings` | Set\<String\> | Empty set after migration | Legacy identifier list. Deleted after first successful modern write. |
| Durable | `FAV_JSON` | `settings` | List\<Station\> flow | Empty list | Current favourite payload. Includes all serializable `Station` attributes. |
| Durable | `RECENT_JSON` | `settings` | List\<RecentEntry\> flow | Empty list | Ordered newest-first; truncated to 20 on insert and write. |
| Durable | `CUSTOM_LISTS_JSON` | `settings` | List\<CustomList\> flow | Empty list | Nested lists of stations identified by stable UUID. |
| Ephemeral | `POPULAR_JSON` | `cache` | List\<Station\> flow | Empty list | Population list from the streaming directory. |
| Ephemeral | `TAGS_JSON` | `cache` | List\<Tag\> flow | Empty list | Genres with their reported station counts. |
| Ephemeral | `SEARCH_HISTORY_JSON` | `cache` | List\<String\> flow | Empty list | Search keywords deduplicated and truncated to 20. |

Each list key uses `stringPreferencesKey` and stores a UTF-8 JSON string produced by a shared `kotlinx.serialization.json.Json` instance. Every `Flow` getter wraps `prefs[key] ?: "[]"` before decoding, so null preferences always become empty collections.

#### Stored JSON Structures

| Model | Source class | Serialized content |
|---|---|---|
| `Station` | `com.netradio.app.data.Station` | Optional UUID, name, stream URL, resolved URL, favicon, tags, country, bitrate, codec, latitude, longitude. |
| `RecentEntry` | `com.netradio.app.store.SettingsStore.RecentEntry` | Stable id, display name, favicon, resolved URL. All nullable except the outer list item. |
| `CustomList` | `com.netradio.app.store.SettingsStore.CustomList` | Random UUID, human-readable name, array of embedded `Station` entries. |
| `Tag` | `com.netradio.app.data.Tag` | Genre name and reported station count. |
| `BackupData` | `com.netradio.app.store.UserDataBackup.BackupData` | App name, schema version, export timestamp, favourites, recents, custom lists, and optional theme flag. |

#### Sample Backup Fragment

A valid export begins with object-shaped metadata followed by lists of the same structures the app reads. The fragment below shows the conceptual layout without embedding literal program code:

```json
{
  "app": "NetRadio",
  "version": 1,
  "exportedAt": 1701000000000,
  "favourites": [
    {
      "stationuuid": "a1b2c3",
      "name": "Example Station",
      "url": "https://example/stream.mp3",
      "url_resolved": "https://example/stream.mp3",
      "favicon": "https://example/logo.png",
      "tags": "Jazz,Live",
      "country": "US"
    }
  ],
  "recents": [
    {
      "id": "a1b2c3",
      "name": "Example Station",
      "url": "https://example/stream.mp3"
    }
  ],
  "customLists": [
    {
      "id": "8f4ab2e1-4430-4a7f-a0e6-e87602153abc",
      "name": "Road trip",
      "stations": []
    }
  ],
  "darkTheme": true
}
```

Export includes everything `SettingsStore` persists except raw temporary cache contents. Import is additive and merges by identity, so importing twice cannot erase user data.

**Section sources**
- [SettingsStore.kt:22-33](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L22-L33)
- [SettingsStore.kt:82-103](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L82-L103)
- [SettingsStore.kt:148-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L148-L158)
- [CacheStore.kt:17-24](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L17-L24)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [UserDataBackup.kt:10-26](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L26)
- [UserDataBackup.kt:28-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L28-L73)

### Serialization and Flow Wrappers

Every Flow getter returns data parsed inside `map`. This means:

- The initial value comes from the already-materialized latest preferences snapshot.
- Decoding is isolated from the emission lambda’s caller.
- `runCatching { ... }.getOrElse { emptyList() }` turns a malformed JSON blob into an empty collection instead of crashing the observing composable or ViewModel.

This pattern appears consistently for:

- Favourite stations.
- Custom list collection.
- Individual list mutation operations.
- Recent entries.
- Popular stations.
- Tag catalogue.
- Recent search history.

Because decoding happens downstream from the preference source, a corrupted blob degrades silently while still keeping the observable chain alive. Only explicit write operations, such as backup import, allow decoding exceptions to escape to the caller.

#### Deserialization Decision Path

```mermaid
flowchart TD
    Read(["Preferences value available"]) --> NullCheck{"Value is null?"}
    NullCheck -->|Yes| Default["Use empty JSON list/array"]
    NullCheck -->|No| Decode["Call kotlinx.serialization decoder"]
    Default --> EmitEmpty["Emit empty collection"]
    Decode --> DecodeOk{"Decodes successfully?"}
    DecodeOk -->|Yes| EmitItems["Emit typed collection"]
    DecodeOk -->|No| LogSilently["Catch failure"]
    LogSilently --> EmitEmpty
```

**Diagram sources**
- [SettingsStore.kt:41-51](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L41-L51)
- [SettingsStore.kt:105-114](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L105-L114)
- [SettingsStore.kt:149-154](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L149-L154)
- [CacheStore.kt:25-32](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L25-L32)
- [CacheStore.kt:39-45](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L39-L45)
- [CacheStore.kt:48-53](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L48-L53)

### Backup Data Model

`UserDataBackup` defines a schema-annotated wrapper containing six user-data categories and two metadata fields. The `Json` instance used for import/export sets `ignoreUnknownKeys = true`, `encodeDefaults = true`, and `prettyPrint = true`. Ignoring unknown keys is important for forward compatibility: exporting from a newer app build will not fail when imported by an older schema reader.

Import merges using these identity rules:

- Favourites are deduplicated by `Station.favouriteKey()`.
- Recents are deduplicated by entry id and appended after existing recents before trimming to 20.
- Custom lists are matched case-insensitively by name.
- Duplicate stations inside a matching list are added only once.
- Missing lists are created.
- A present `darkTheme` field updates the durable theme setting.
- The return value reports how many items were genuinely new.

The test suite confirms that importing the same backup twice changes nothing, merges existing lists by name, creates missing lists, appends older recents behind newer ones, and rejects malformed backup content.

**Section sources**
- [UserDataBackup.kt:10-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L73)
- [UserDataBackupTest.kt:28-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L28-L123)

### Station Identity Rules

`Station.favouriteKey()` determines which records represent the same logical station. It chooses, in order:

1. `stationuuid`
2. `name`
3. `url_resolved`
4. `url`

If none exists, the key is `null` and operations that depend on identity can skip or ignore the entry. Two stations are considered equal for custom-list deduplication when either their non-null ids match, or both have identical resolved or fallback URLs together with identical names.

| Scenario | Matching strategy |
|---|---|
| Both stations have a UUID | Match on UUID alone. |
| Name-only stations | Match on name. |
| Custom-stream stations | Match on resolved URL, falling back to original URL, then name. |
| Both stations are fully anonymous and unequal | Never matches. |
| One station has an id and the other does not | Does not match even if URLs or names happen to overlap. |

These rules matter because they control favourite deduplication, recent-entry removal, and custom-list insertion.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:151-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L151-L158)

### Network and Cache Coordination

The cache is lightweight and intentionally cheap to rebuild. When refreshing popularity or tag data, the app should continue routing requests through `RadioRepository`, which automatically fails over among configured servers and strips leading punctuation from display strings before deduplicating and sorting where appropriate. Once fresh data arrives, screens write it to the matching cache key. This design reduces repeated Remote Browser calls while preserving the ability to recover from server-side ordering and catalogue changes.

Popularity and tag lists are cached specifically to reduce API demand. Each request may trigger mirror rotation, HTTP retries, JSON parsing, and list normalization. Browsing genres or reopening the popularity screen should not repeat that cost. Search history, by contrast, is local and cheap, but still bounded at 20 entries so it does not grow without limit.

**Section sources**
- [RadioRepository.kt:11-40](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L40)
- [RadioRepository.kt:42-63](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L42-L63)
- [RadioRepository.kt:74-83](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L74-L83)
- [CacheStore.kt:26-37](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L26-L37)
- [CacheStore.kt:46-59](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L46-L59)

## Dependency Analysis

```mermaid
graph LR
    Station["Station"] --> SettingsStore["SettingsStore"]
    Station --> CacheStore["CacheStore"]
    Station --> UserDataBackup["UserDataBackup"]
    Tag --> CacheStore
    RecentEntry --> UserDataBackup
    CustomList --> UserDataBackup
    CustomList --> SettingsStore
    RadioRepository["RadioRepository"] --> Station
    RadioRepository --> Tag
    StationStore["StationStore"] --> Station
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

Coupling is deliberately asymmetric. Stores depend on domain models but screens see only typed flows and suspending mutators. `RadioRepository` depends on `Station` and `Tag` but has no knowledge of DataStore. `UserDataBackup` depends on the public surface of `SettingsStore` instead of reaching directly into preference keys, which makes tests replaceable via the `storeFactory` override.

## Performance Considerations

The current approach is efficient for typical mobile usage:

- Preference reads are fast because each key is small, and JSON blobs avoid many cross-boundary getters.
- Lists use a single mutable edit block per mutation, preventing intermediate snapshots.
- Recent lists cap at 20 entries, bounding serialization cost.
- Search history deduplicates before truncation.
- Favourite and custom-list mutations decode only the affected blob and rewrite it atomically.

Potential improvements belong outside this schema document and include:

- Measuring JSON size growth as users accumulate large custom lists.
- Trimming very long `Station` fields at write time, since some radio directories transmit oversized descriptions.
- Moving frequently mutated fields closer to primitives when a list grows past thousands of items.
- Optionally tagging cache entries with timestamps so expensive entries expire without rebuilding on every launch.
- Sharing a single `Json` configuration where performance-sensitive loops need strict parsing behavior.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Deserialization Crashes When a Field Is Renamed

Renaming or removing a `@SerialName` property in `Station`, `RecentEntry`, or `CustomList` breaks deserialization of previously saved JSON. `Flow` wrappers catch decode errors and emit empty collections, so the app usually survives and shows empty favourites, recents, or lists. However:

- Import and export use the explicit backup `Json` instance, which does not swallow exceptions.
- Malformed or incompatible imports throw instead of degrading.
- A sudden empty favourites list after renaming a field is expected behavior, not a bug in the UI.

Resolution steps:

1. Keep `@SerialName` stable when changing field names.
2. Add deprecated fields temporarily alongside renamed ones during a release cycle.
3. Preserve `ignoreUnknownKeys` only for the import path; do not enable lenient parsing on normal reads.
4. Update both `SettingsStoreTest` and `UserDataBackupTest` when the persisted shape changes.

### Partial Reads on Corrupted Files

Corruption usually looks like partial JSON because of interrupted writes or filesystem failure. `SettingsStore` handles common cases defensively, but `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList`, and `recent` all decode first and fall back to `[]`. This means a partially overwritten blob becomes empty rather than corrupting the whole collection.

When users report disappearing custom lists or recents after an unexpected shutdown:

- Treat the stored blob as best-effort.
- Do not attempt manual editing of the `settings` file, as malformed JSON discards the affected list.
- Recover user-visible data through backup import if an export existed.
- Verify that every mutation performs a complete replacement write rather than appending to an existing string.

### Unexpected Defaults After Fresh Install

After installation on a clean device:

- Dark theme reads as `true` until the user explicitly disables it.
- All list-based flows return empty collections because `fav_set`, `fav_json`, `recent_json`, and `custom_lists_json` start absent.
- Cache flows return empty lists because no network result has been written yet.
- Migration only touches `fav_set` when it exists. A fresh install therefore never removes anything.

If tests or production behavior suddenly assumes light mode, remember that the default is dark. If users expect no favourites to exist, confirm that no older legacy `fav_set` file survived app uninstall or cloud restoration.

### Recommended Schema Extension Procedure

Adding a new persisted field should follow the established contract:

1. Extend the relevant serializable model if the value is structured.
2. Use `stringPreferencesKey("new_key")` in `SettingsStore` for a durable JSON blob, or `booleanPreferencesKey`, `intPreferencesKey`, or similar for primitives.
3. Expose a `Flow` getter that parses JSON inside `Flow.map` and falls back to the natural empty value.
4. Implement the suspend writer to encode and assign the single key.
5. Update `SettingsStoreTest` so the new key participates in round-trip verification.
6. Add a corresponding case in `UserDataBackupTest`, either by including the field in the constructed backup JSON and asserting preservation.
7. If the field is not part of the export payload, document that decision explicitly.
8. For backwards-compatibility migrations, perform the oldest-format check inside `decodeNewCollection`, then write the new form and drop the old key exactly once.

**Section sources**
- [SettingsStore.kt:22-33](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L22-L33)
- [SettingsStore.kt:39-53](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L39-L53)
- [SettingsStore.kt:105-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L105-L146)
- [SettingsStoreTest.kt:41-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L41-L97)
- [UserDataBackupTest.kt:28-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L28-L123)
- [UserDataBackup.kt:18-20](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L18-L20)

## Conclusion

NetRadio’s persistence model is simple by design. Durable user data resides in `settings`, ephemeral discovery results reside in `cache`, and per-session selection remains in memory. Large structured collections share one JSON string per category to avoid excessive preference keys, and every Flow consumer handles corruption gracefully.

The migration from `fav_set` to `fav_json` demonstrates the intended evolution path: preserve legacy data, convert once during normal write activity, write the canonical payload, and delete the obsolete key. New schema additions should reuse this exact pattern—stable JSON representation, defensive Flow decoding, a deterministic writer, and coverage in both the settings store test and the backup round-trip test. With careful field-name discipline and additive import semantics, the schema can evolve without risking existing user data.