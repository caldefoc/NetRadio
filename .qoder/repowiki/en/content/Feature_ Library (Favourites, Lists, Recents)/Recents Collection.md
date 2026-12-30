# Recents Collection

<cite>
**Referenced Files in This Document **
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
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

The Recents collection is a lightweight, last-played station history feature in NetRadio. It persists up to 20 entries so that a user can quickly re-open stations they have played before, even after the app is relaunched or the device is rebooted. Recents are stored as JSON inside an Android `DataStore` preferences file named `settings`, under the key `recent_json`. The feature is implemented entirely in terms of a serializable data class (`RecentEntry`), a small set of store operations (`recent`, `addRecent`, `setRecents`), and a Compose screen (`RecentsScreen`) that maps these persisted entries back into synthetic `Station` objects for rendering and playback.

The design purposefully treats recents as a *perceived* playlist rather than a first-class data model: entries survive across sessions, but their identity is derived from the source `Station` (via `favouriteKey()`), which means two different-looking streams sharing the same identity collapse into one entry. This keeps the list compact but also makes several edge-case behaviors visible to users — most notably, missing identifiers cause entries to be silently dropped rather than added.

## Project Structure

The Recents feature spans four modules of the application tree:

| Layer | File | Responsibility |
| --- | --- | --- |
| Data model | [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt) | Defines `Station` and its `favouriteKey()` identity function |
| Persistence | [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt) | Declares `RecentEntry`, persists the `recent_json` preference, and provides read/write ops |
| UI | [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt) | Renders the list, filters by name, and delegates playback |
| Playback integration | [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt) | Calls `SettingsStore.addRecent` on successful play |
| Backup & Restore | [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt) | Exports and imports recents with merge semantics |

```mermaid
graph TB
    subgraph "UI Layer"
        RecentsScreen["RecentsScreen<br/>maps RecentEntry -> Station"]
        StationListItem["StationListItem<br/>renders rows"]
    end

    subgraph "Playback Layer"
        PlayerManager["PlayerManager<br/>playQueue / play"]
    end

    subgraph "Persistence Layer"
        SettingsStore["SettingsStore<br/>RECENT_JSON / RecentEntry"]
        DataStore[("DataStore<br/>settings file")]
    end

    subgraph "Data Model"
        Station["Station"]
        FavoriteKey["Station.favouriteKey()"]
    end

    subgraph "Backup"
        UserDataBackup["UserDataBackup<br/>import/export"]
    end

    RecentsScreen --> PlayerManager
    RecentsScreen --> StationListItem
    RecentsScreen --> SettingsStore
    PlayerManager --> SettingsStore
    PlayerManager --> Station
    SettingsStore --> DataStore
    SettingsStore --> Station
    Station --> FavoriteKey
    UserDataBackup --> SettingsStore
```

**Diagram sources **
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Core Components

### RecentEntry — the persisted record

`RecentEntry` is declared as a Kotlin `@Serializable` data class inside `SettingsStore`. Its four fields carry just enough context to re-show the item without needing the full remote metadata:

| Field | Type | Nullable | Source on `Station` | Meaning |
| --- | --- | --- | --- | --- |
| `id` | `String` | no | `favouriteKey()` | Stable identity used for deduplication; must not be null |
| `name` | `String?` | yes | `Station.name` | Display name; may be null if unavailable |
| `favicon` | `String?` | yes | `Station.favicon` | Stream logo URL; may be null |
| `url` | `String?` | yes | `Station.urlResolved ?: Station.url` | Resolved playable URL; may be null |

Because `id` is non-nullable and is assigned the result of `station.favouriteKey()`, the identity contract of the recents list is anchored on `favouriteKey()`. When `favouriteKey()` returns `null` for a station, `addRecent` exits early and the station is never recorded at all — this is the single most important behavioral contract of the feature.

### favouriteKey() — the identity primitive

`favouriteKey()` lives in `Station.kt` alongside the `Station` data class. It resolves identity as follows: prefer `station.id`; otherwise prefer `station.name`; otherwise prefer `station.urlResolved`; otherwise fall back to `station.url`. If every option is null, the function returns `null`, signaling that the station has no stable identity.

This fallback chain is why custom URL-only streams can still appear in recents: when `id` and `name` are null, the URL itself becomes the identity. However, any station where `id`, `name`, `urlResolved`, and `url` are all null will be rejected by `addRecent` before it reaches the list.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview

The recents lifecycle has three cooperating phases: persistence writes triggered during playback, snapshot reads exposed as a `Flow`, and UI rendering backed by Compose state.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "RecentsScreen"
    participant PM as "PlayerManager"
    participant SS as "SettingsStore"
    participant DS as "DataStore<br/>settings file"

    User->>Screen: Tap a recent entry
    Screen->>PM: playQueue(ctx, filteredStations, index)
    PM->>PM: filter out blank URLs, resolve targetId
    PM->>PM: set media items, prepare(), play()
    PM->>SS: addRecent(ctx, current) [IO coroutine]
    SS->>DS: write RECENT_JSON (newest at index 0, cap 20)
    PM-->>Screen: _currentStation updated
    Note over SS,DS: List updates reactively via Flow
    Screen->>SS: recent(ctx)
    SS->>DS: read recent_json
    DS-->>SS: JSON string
    SS-->>Screen: List<RecentEntry>
    Screen->>Screen: map to synthetic Station, filter by name
```

**Diagram sources **
- [PlayerManager.kt:70-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L120)
- [SettingsStore.kt:120-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L120-L158)
- [RecentsScreen.kt:35-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L35-L77)

## Detailed Component Analysis

### SettingsStore.recent(context): Flow<List<RecentEntry>>

`SettingsStore.recent` returns a cold `Flow` that derives its values from the `DataStore.preferences` map under the `RECENT_JSON` key. The implementation is defensive:

- If the key is absent, it substitutes the literal `"[]"` string.
- It deserializes with `runCatching { Json.decodeFromString<List<RecentEntry>>(json) }`.
- On any malformed JSON (for example, a corrupted `recent_json` value), it falls back to `emptyList()`.

This means the recents screen is always safe to render: a damaged preferences file degrades to an empty list rather than crashing the UI.

| Aspect | Behavior |
| --- | --- |
| Return type | `Flow<List<RecentEntry>>` |
| Absent key | Returns empty list |
| Malformed JSON | Returns empty list |
| Update propagation | Reactive `Flow` via `data.map` |
| Error handling | `runCatching` + `getOrElse(emptyList())` |

**Section sources**
- [SettingsStore.kt:138-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L146)

### SettingsStore.addRecent(context, station): newest-first insertion with deduplication

`addRecent` is the primary mutation path for recents. Its logic proceeds in a strict order:

1. Compute `val id = station.favouriteKey()`. If null, **return immediately** — the station is not recorded. This is the guard that prevents identity-less stations from polluting the list.
2. Read the current JSON, defaulting to `"[]"`.
3. Deserialize into a mutable list, falling back to `emptyList()` on decode failure.
4. Remove any existing entry whose `id` matches the new id — this is the deduplication step.
5. Build a new `RecentEntry` with `id`, `station.name`, `station.favicon`, and `url = station.urlResolved ?: station.url`.
6. Insert at index 0 using `newList.add(0, ...)` — the newest-first policy.
7. Encode the first 20 entries via `.take(20)`.

The `.take(20)` truncation happens at write time, not at read time. The consequence is important and documented below in the troubleshooting section: if the list already contains 20 distinct ids, adding a brand-new id causes the oldest surviving entry to be dropped outright — the new entry does not push it down further because there is no further room.

```mermaid
flowchart TD
    Start(["addRecent(station)"]) --> Key{"station.favouriteKey()<br/>!= null?"}
    Key -->|No| ExitEarly["Return early - do not record"]
    Key -->|Yes| Read["Read recent_json,<br/>default []"]
    Read --> Decode["Decode to list,<br/>fallback []"]
    Decode --> Dedup["Remove any entry<br/>with matching id"]
    Dedup --> Url{"station.urlResolved<br/>present?"}
    Url -->|Yes| UseResolved["Use urlResolved"]
    Url -->|No| UseFallback["Use url fallback"]
    UseResolved --> Insert["Insert new RecentEntry<br/>at index 0"]
    UseFallback --> Insert
    Insert --> Cap["Take top 20 entries"]
    Cap --> Write["Write recent_json"]
    Write --> End(["Done"])
    ExitEarly --> End
```

**Diagram sources **
- [SettingsStore.kt:150-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L150-L158)

#### Key behavioral guarantees verified by tests

The test `recents keep the newest first, deduplicate and cap at twenty` exercises the exact sequence described above: it adds 25 distinct stations, then re-adds one already present, and asserts that the resulting list has exactly 20 elements, that the head element's id is `"s10"` (the one re-added), and that all 20 ids are unique.

| Assertion | Expected outcome |
| --- | --- |
| Size | 20 |
| Head id | `"s10"` (last-added id) |
| Unique count | 20 (no duplicates) |

**Section sources**
- [SettingsStore.kt:150-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L150-L158)
- [SettingsStoreTest.kt:56-63](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L56-L63)

### SettingsStore.setRecents(context, entries)

`setRecents` is the bulk-write counterpart of `addRecent`. It encodes the supplied list and applies `.take(20)` before writing to `RECENT_JSON`. This is the canonical way for backup import to replace or extend recents deterministically: the caller passes whatever combination it has assembled, and the store enforces the hard cap.

| Parameter | Type | Notes |
| --- | --- | --- |
| `context` | `Context` | Used to obtain the `DataStore` instance |
| `entries` | `List<RecentEntry>` | Arbitrary length; truncated to 20 on disk |

`setRecents` is intentionally lower-level than `addRecent`: it does not compute `favouriteKey()` and does not deduplicate. Deduplication is expected to happen at the call site — for example, in the import logic shown next.

**Section sources**
- [SettingsStore.kt:147-150](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L147-L150)

### RecentsScreen: mapping RecentEntry to synthetic Station

`RecentsScreen` is a single Composable that drives the entire recents experience. It collects three pieces of reactive state:

- `recents` from `SettingsStore.recent(ctx)` via `collectAsState(initial = emptyList())`.
- `favs` from `SettingsStore.favourites(ctx)` so each row can show whether it is a favourite.
- A local `searchQuery` string managed with `mutableStateOf`.

The critical mapping is performed inside a `remember(recents.value)` block, producing `stations` — synthetic `Station` objects built from `it.id`, `it.name`, `it.favicon`, and `urlResolved = it.url`. Because `RecentEntry.url` was populated by `station.urlResolved ?: station.url`, this synthetic station carries a fully resolved playable URL downstream into `PlayerManager`.

Filtering is applied immediately after mapping: if `searchQuery` is blank, the full list is used; otherwise only entries whose `name` contains the query case-insensitively are kept. The filtered list is passed to `PlayerManager.playQueue(ctx, filteredStations, index)`, where `index` is the position of the tapped row within the *filtered* sequence.

Favourite detection uses `station.id ?: station.name ?: station.urlResolved ?: station.url` as the lookup key against the collected favourite ids — mirroring `favouriteKey()`'s resolution order without calling it directly.

| Concern | Implementation detail |
| --- | --- |
| State collection | `collectAsState` on `recent` and `favourites` flows |
| Mapping | `remember(recents.value) { ... }` produces synthetic `Station`s |
| Filtering | `contains(searchQuery, ignoreCase = true)` on `name` |
| Playback | `PlayerManager.playQueue(ctx, filteredStations, index)` |
| Favourite toggle | `SettingsStore.toggleFavourite(ctx, station)` inside a coroutine scope |
| Detail navigation | `onOpenDetail(station)` callback |

```mermaid
flowchart TD
    Collect["Collect recents Flow"] --> Map["Map each RecentEntry<br/>to synthetic Station"]
    Map --> Filter["Filter by searchQuery on name"]
    Filter --> Render["Render LazyColumn rows"]
    Render --> Play{"Tapped row?"}
    Play -->|Yes| Queue["playQueue(filteredStations, index)"]
    Play -->|No| Toggle{"Toggle favourite?"}
    Toggle -->|Yes| Fav["toggleFavourite(station)"]
    Toggle -->|No| Detail{"Open detail?"}
    Detail -->|Yes| Open["onOpenDetail(station)"]
    Detail -->|No| Render
    Fav --> Render
```

**Diagram sources **
- [RecentsScreen.kt:35-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L35-L77)

**Section sources**
- [RecentsScreen.kt:35-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L35-L77)

### PlayerManager: keeping the list live

`PlayerManager` is responsible for actual media playback and for mutating the recents list. Both public playback entry points schedule a background update to settings:

- `playQueue(context, stations, startIndex)` filters out stations without any usable URL, resolves the target index, builds `MediaItem`s with title and artwork, prepares the player, seeks to the start index, and finally launches a coroutine on `Dispatchers.IO` that calls `SettingsStore.addRecent(context, current)`.
- `play(context, station)` performs a simplified single-station setup and likewise schedules `SettingsStore.addRecent(context, station)` in an IO coroutine.

The update is launched asynchronously *after* the player has been prepared and started, so a slow preferences write cannot block the first frame of playback. If the current station is null, nothing is written — meaning a failed playback attempt leaves the list untouched.

| Method | Triggers recents update? | Condition |
| --- | --- | --- |
| `playQueue` | Yes | `current != null` |
| `play` | Yes | Always, inside IO coroutine |

```mermaid
sequenceDiagram
    participant PM as "PlayerManager"
    participant P as "ExoPlayer"
    participant SS as "SettingsStore"
    participant DS as "DataStore"

    PM->>P: setMediaItems(items)
    PM->>P: prepare()
    PM->>P: seekTo(startFiltered, 0L)
    PM->>P: play()
    PM->>SS: addRecent(context, current)
    SS->>DS: edit { RECENT_JSON = json(list.take(20)) }
    DS-->>SS: done
    SS-->>PM: done
    Note over PM,DS: Asynchronous; playback continues immediately
```

**Diagram sources **
- [PlayerManager.kt:70-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L120)

**Section sources**
- [PlayerManager.kt:70-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L120)
- [PlayerManager.kt:121-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L121-L145)

### Field Mapping Table: RecentEntry ← Station

The following table documents exactly how each field of the persisted `RecentEntry` originates from the source `Station`. This is the reference for anyone inspecting serialized recents or auditing migration/backup behavior.

| `RecentEntry` field | Type | Derived from | Value rule |
| --- | --- | --- | --- |
| `id` | `String` | `Station.favouriteKey()` | `id ?? name ?? urlResolved ?? url`; entry rejected if null |
| `name` | `String?` | `Station.name` | May be null |
| `favicon` | `String?` | `Station.favicon` | May be null |
| `url` | `String?` | `Station.urlResolved ?: Station.url` | Resolved URL preferred over raw URL; both nullable |

The `url` field deserves special attention: when a `Station` is first recorded, `urlResolved` is used; when the same station is later looked up from recents, the stored `url` becomes `urlResolved`. This indirection is what allows the synthetic `Station` produced by `RecentsScreen` to behave correctly downstream even though the original `Station` may have had only a bare `url`.

| Source field on `Station` | Consumed by | Notes |
| --- | --- | --- |
| `id` | `favouriteKey()` | Primary identity |
| `name` | `favouriteKey()` + `RecentEntry.name` | Identity tiebreaker and display |
| `url` | `favouriteKey()` + `RecentEntry.url` | Final fallback identity and URL |
| `urlResolved` | `favouriteKey()` + `RecentEntry.url` | Preferred playable URL |
| `favicon` | `RecentEntry.favicon` | Optional logo |

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:150-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L150-L158)

## Dependency Analysis

The recents feature depends on several internal contracts that are easy to misread because they are small and scattered.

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
        +Flow~List~RecentEntry~~ recent(context)
        +void addRecent(context, station)
        +void setRecents(context, entries)
        +Flow~Set~String~~ favourites(context)
        +void toggleFavourite(context, station)
    }

    class PlayerManager {
        +void playQueue(context, stations, startIndex)
        +void play(context, station)
    }

    class RecentsScreen {
        +void onPlay(station)
        +void onOpenDetail(station)
    }

    class UserDataBackup {
        +string export(context)
        +ImportResult import(context, content)
    }

    Station --> RecentEntry : "favouriteKey() drives id"
    SettingsStore --> Station : "reads name/favicon/url"
    SettingsStore --> RecentEntry : "persists"
    PlayerManager --> SettingsStore : "addRecent"
    RecentsScreen --> SettingsStore : "recent()"
    RecentsScreen --> PlayerManager : "playQueue"
    UserDataBackup --> SettingsStore : "recent/setRecents/favourites"
```

**Diagram sources **
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### Coupling notes

- `SettingsStore` holds the only authoritative copy of recents. Neither `RecentsScreen` nor `PlayerManager` caches the list themselves — they both go through `recent(ctx)`.
- `Station.favouriteKey()` is the single source of truth for identity. Any change to its fallback order changes recents deduplication behavior.
- `RecentsScreen` constructs synthetic `Station` instances rather than consuming `RecentEntry` directly in the rest of the UI, which decouples the presentation layer from the serialization format.
- `UserDataBackup` references `SettingsStore.RecentEntry` and `SettingsStore.CustomList` types directly, coupling the backup module to the store's nested types.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Performance Considerations

The recents path is deliberately light, but several characteristics matter when reasoning about scalability:

| Area | Characteristic | Impact |
| --- | --- | --- |
| Storage backend | Preferences protobuf via `DataStore` | Small payload (~few KB), incremental writes via `edit {}` |
| List size hard cap | 20 entries max | Constant maximum memory footprint |
| Deserialization cost | Full list decoded on every `recent()` subscription | Negligible for ≤ 20 entries |
| Deduplication | Linear scan of the whole list per `addRecent` | O(n) in number of saved entries; trivially cheap at n ≤ 20 |
| Truncation | `.take(20)` at write time | No read-time filtering required |
| Async update | `SettingsStore.addRecent` runs on `Dispatchers.IO` | Never blocks the main thread or playback startup |

The only potentially surprising cost is that `addRecent` reads the entire list on every write to perform deduplication. For a cap of 20 this is effectively constant time, but increasing the cap proportionally increases the per-write cost of the linear scan.

## Troubleshooting Guide

### Recents disappear for stations with no UUID/name/resolved-url/fallback-url

**Symptom**: Playing a station leaves no trace in Recents.

**Cause**: `favouriteKey()` returns `null` when `Station.id`, `Station.name`, `Station.urlResolved`, and `Station.url` are all null. `addRecent` checks `val id = station.favouriteKey() ?: return` and bails out before touching storage.

**Resolution**: Ensure the incoming `Station` has at least one of those four fields populated. If you control the network response, populate either the standard `stationuuid` field or provide a meaningful `name` or `url`.

**Section sources**
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)
- [SettingsStore.kt:150-151](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L150-L151)

### Entries with the same id collapse into one on next add

**Symptom**: Playing the same station twice in a row does not create two rows; the row simply moves to the top.

**Cause**: `addRecent` removes any existing entry with the same `id` before inserting the new one at index 0. The operation is therefore idempotent per identity.

**Resolution**: This is intended. If you need multiple entries for the same logical station, they must differ in identity — for example, a custom URL stream that differs in its `url` value.

**Section sources**
- [SettingsStore.kt:154-156](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L154-L156)

### The cap of 20 means older entries can drop immediately

**Symptom**: After collecting 20 distinct stations, adding the 21st does not push anything out gradually; instead, the newest takes slot 0 and the oldest surviving entry at slot 19 is evicted entirely — no intermediate shift past the visible window occurs because there is no room beyond slot 19.

**Cause**: `newList.take(20)` discards everything at and after index 20 on every write.

**Resolution**: Understand that the cap is enforced at write time. To preserve history longer, reduce churn by playing the same stations repeatedly (deduplication keeps them in place) rather than cycling through many distinct ones.

**Section sources**
- [SettingsStore.kt:157-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L157-L158)
- [SettingsStoreTest.kt:56-63](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L56-L63)

### Corrupted recent_json degrades gracefully

**Symptom**: An unexpected JSON string appears in `recent_json` (e.g., partial write).

**Cause**: `runCatching { Json.decodeFromString(...) }.getOrElse { emptyList() }` catches any parse failure and returns an empty list.

**Resolution**: No action required. The UI stays responsive and shows an empty recents list until a successful write repairs the value.

**Section sources**
- [SettingsStore.kt:138-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L146)

## Conclusion

The Recents collection is a compact, well-bounded persistence feature built on four simple primitives:

- `RecentEntry` — a serializable record carrying `id`, `name`, `favicon`, and `url`, with `id` anchoring identity.
- `SettingsStore.recent` — a resilient `Flow` that defaults absent or corrupt data to an empty list.
- `SettingsStore.addRecent` — newest-first insertion with deduplication on `id`, an early-return guard for stations with no identity, and a hard cap of 20 entries.
- `RecentsScreen` — maps `RecentEntry` back into synthetic `Station` objects, filters by `name`, and plays via `PlayerManager.playQueue`.

The cross-cutting contract is that `Station.favouriteKey()` is the identity oracle, and anything that mutates playback should call `SettingsStore.addRecent` on success. The backup-and-restore module consumes and emits recents through `SettingsStore.recent` and `SettingsStore.setRecents`, merging by `id` and re-applying the cap on import. Understanding the ordering (newest at index 0), the deduplication rule (by `id`), and the immediate tail truncation at 20 explains essentially every observed behavior of the feature, including its most common user-facing surprises around missing identities and capped lists.