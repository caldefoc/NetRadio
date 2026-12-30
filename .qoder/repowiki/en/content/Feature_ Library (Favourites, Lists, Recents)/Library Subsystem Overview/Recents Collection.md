# Recents Collection

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [README.md](file://README.md)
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

The **Recents collection** is NetRadio's "listening history" — a locally stored, ordered list of the last twenty stations the user has played. It is one of the three persistent user data sets owned by the `store` layer alongside Favourites and custom lists.

This document explains how recents are mutated, persisted, displayed, and cleaned up:

- `addRecent(station)` in `SettingsStore` is the **sole mutating entry point**.
- The `recent_json` preference key inside the `settings` DataStore holds the serialized list of `RecentEntry` records.
- `RecentsScreen` collects a `Flow<List<RecentEntry>>`, renders a reverse-chronological `LazyColumn`, and offers per-row play and delete actions.
- Deletion of a single recent record never touches Favourites or custom lists; clearing all recents goes through `SettingsStore.setRecents(context, emptyList())`.

The canonical writer is `PlayerManager`: whenever playback completes or seeks a new item, it asynchronously persists the newly-played station through `SettingsStore.addRecent(...)`. No screen writes recents directly, which prevents concurrent write races across the app.

## Project Structure

The Recents feature spans four packages plus shared types. The table below maps each concern to its file.

| Concern | File | Responsibility |
| --- | --- | --- |
| Player mutation | `PlayerManager.kt` | Calls `SettingsStore.addRecent(...)` after starting/stopping playback |
| Persistence + producer | `SettingsStore.kt` | Defines `RecentEntry`, serializes to `recent_json`, exposes `recent()` Flow |
| UI collection | `RecentsScreen.kt` | Collects `recent()`, builds a reversed `LazyColumn` of `StationListItem` rows |
| List row widget | `StationListItem.kt` | Rendered card with play, favourite toggle, and detail info icon |
| Station identity | `Station.kt` | Provides `favouriteKey()` used as stable id for deduplication |
| Backup round trip | `UserDataBackup.kt` | Exports/imports `RecentEntry` alongside favourites and lists |

```mermaid
graph TB
    subgraph "playback"
        PM["PlayerManager<br/>play / playQueue"]
    end

    subgraph "store"
        SS["SettingsStore<br/>addRecent / setRecents / recent"]
        DS["DataStore<br/>preferences 'settings'"]
    end

    subgraph "ui"
        RS["RecentsScreen"]
        SLI["StationListItem"]
    end

    subgraph "data"
        ST["Station<br/>favouriteKey()"]
    end

    subgraph "backup"
        UD["UserDataBackup"]
    end

    PM --> SS
    SS --> DS
    RS --> SS
    RS --> SLI
    SS --> ST
    UD --> SS
```

**Diagram sources**
- [PlayerManager.kt:80-140](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L140)
- [SettingsStore.kt:80-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L80-L155)
- [RecentsScreen.kt:33-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L33-L77)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)

## Core Components

### `RecentEntry` — the persisted record

`RecentEntry` is a Kotlin `@Serializable` data class declared inside `SettingsStore`. Its fields are:

| Field | Type | Nullable | Purpose |
| --- | --- | --- | --- |
| `id` | `String` | no | Stable identity; always populated from `station.favouriteKey()` |
| `name` | `String?` | yes | Human-readable display name |
| `favicon` | `String?` | yes | URL of the station artwork, rendered by the thumbnail in `StationListItem` |
| `url` | `String?` | yes | Stream address; for recents this is resolved from `station.urlResolved ?: station.url` |

The `id` field doubles as the ordering basis because entries are inserted at index 0, so later indices correspond to older plays. Note that the documented requirement mentions a timestamp for sorting — the current implementation does not store an explicit timestamp; chronological order is enforced purely by position in the list (index 0 = newest).

**Section sources**
- [SettingsStore.kt:80-83](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L80-L83)

### `addRecent` — the sole mutating entry point

`addRecent(context, station)` performs the full mutation logic inside a single `store(context).edit { }` block:

1. Resolve the stable `id` via `station.favouriteKey()`; return early if `null` (a station with no identity cannot be recorded).
2. Read the existing JSON blob from `prefs[RECENT_JSON]`; default to `"[]"` and fall back to `emptyList()` on decode errors.
3. Filter out any existing entry whose `id` equals the incoming `id` — this removes prior occurrences of the same station before insertion.
4. Build a new `RecentEntry` using the resolved `url` (`station.urlResolved ?: station.url`) and insert it at **index 0**, making the newest station first.
5. Write back `Json.encodeToString(newList.take(20))`, truncating the list to the last twenty entries.

Because everything happens inside one `edit {}` lambda, the read → transform → write cycle is transactional with respect to other `edit` calls on the same DataStore instance.

**Section sources**
- [SettingsStore.kt:145-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L155)
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)

### `setRecents` — bulk replacement endpoint

`setRecents(context, entries)` overwrites the entire list, then applies `.take(20)` during serialization. This is the correct call for clearing all recents: passing `emptyList()` results in an empty persisted array, and `import` uses the same helper when merging imported entries while respecting the cap.

Note: there is **no separate `clearRecents()`** helper in `SettingsStore`; the documented bulk-clear path is achieved via `setRecents(context, emptyList())`, which `UserDataBackup.import` also relies on.

**Section sources**
- [SettingsStore.kt:140-143](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L143)
- [UserDataBackup.kt:52-57](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L52-L57)

### `recent` — the Flow producer

`recent(context): Flow<List<RecentEntry>>` returns a flow backed by `store(context).data.map { ... }`. For every emissions change in the DataStore preference, it reads `prefs[RECENT_JSON]` (defaulting to `"[]"`) and decodes it into `List<RecentEntry>`. Any decode error is swallowed and yields `emptyList()`, making the UI resilient against corrupted persistence.

**Section sources**
- [SettingsStore.kt:138-139](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L139)

## Architecture Overview

The end-to-end lifecycle of a recently-played station flows through the player, the store, the datastore, and back up through Compose state.

```mermaid
sequenceDiagram
    participant User as "User"
    participant PM as "PlayerManager"
    participant SS as "SettingsStore"
    participant DS as "DataStore ('settings')"
    participant RS as "RecentsScreen"
    participant UI as "LazyColumn rows"

    User->>PM: play(station)
    PM->>PM: ensurePlayer + prepare + play
    PM->>SS: addRecent(context, station) [IO dispatcher]
    SS->>DS: edit { RECENT_JSON = encode(...) }
    DS-->>RS: data emits List<RecentEntry>
    RS->>RS: map RecentEntry -> Station
    RS->>UI: LazyColumn itemsIndexed(filteredStations)
    User->>UI: tap row
    UI->>PM: playQueue(ctx, filteredStations, index)
    PM->>SS: addRecent(context, station) [again, dedupes]
```

**Diagram sources**
- [PlayerManager.kt:80-118](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L118)
- [SettingsStore.kt:145-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L155)
- [RecentsScreen.kt:33-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L33-L77)

### Why `PlayerManager` is the canonical writer

`PlayerManager.play(context, station)` and `PlayerManager.playQueue(context, stations, startIndex)` both launch `SettingsStore.addRecent(context, station)` on `Dispatchers.IO`. These two methods are the only call sites in the application that persist recents. Screens such as `NowPlayingScreen` or `FavouritesScreen` never write recents — they only invoke playback APIs. This centralization matters because:

- If a screen wrote recents directly, concurrent taps from multiple UI paths could interleave edits, leading to duplicate or lost entries.
- Wrapping the write in a coroutine off the main dispatcher avoids blocking the UI thread during IO.
- Because deduplication (`filterNot { it.id == id }`) runs at the boundary, repeated rapid plays of the same station collapse into a single top-of-list entry.

**Section sources**
- [PlayerManager.kt:80-118](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L118)

## Detailed Component Analysis

### `addRecent` Mutation Flow

The following flowchart traces the exact decision points inside `addRecent`:

```mermaid
flowchart TD
    Start(["addRecent(context, station)"]) --> GetId["id = station.favouriteKey()"]
    GetId --> IdValid{"id != null?"}
    IdValid -->|No| Abort["return (do nothing)"]
    IdValid -->|Yes| ReadPrefs["read prefs[RECENT_JSON], default []"]
    ReadPrefs --> Decode["decode to List<RecentEntry>"]
    Decode --> FilterDups["filterNot { it.id == id }"]
    FilterDups --> NewEntry["new RecentEntry(id, name, favicon, url)"]
    NewEntry --> InsertHead["list.add(0, newEntry)"]
    InsertHead --> Truncate["list.take(20)"]
    Truncate --> Encode["encode to JSON"]
    Encode --> Commit["write to prefs[RECENT_JSON]"]
    Commit --> End(["done"])
```

**Diagram sources**
- [SettingsStore.kt:145-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L155)

#### Key observations about the mutation logic

- **Ordering rule**: insertion at index 0 makes the newest station the first element of the stored list. When `RecentsScreen` renders this list as-is, the visual order is newest-first, i.e. reverse-chronological.
- **Cap rule**: `newList.take(20)` guarantees at most 20 entries survive after every write.
- **Deduplication rule**: `filterNot { it.id == id }` removes any previous occurrence *before* re-insertion, so playing the same station twice produces exactly one entry at the head.
- **Identity resolution**: `Station.favouriteKey()` returns `id ?: name ?: urlResolved ?: url`. Two distinct stations can share an identity if their names and URLs coincide, in which case they will be treated as duplicates — this is intentional and mirrors the behaviour of the favourites list.

**Section sources**
- [SettingsStore.kt:145-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L155)
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)

### `RecentsScreen` — collection and rendering

`RecentsScreen` is a `@Composable` that drives the recents view. Its responsibilities:

| Step | Code location | Behaviour |
| --- | --- | --- |
| Collect recents | `SettingsStore.recent(ctx).collectAsState(initial = emptyList())` | Reactive stream of `List<RecentEntry>` |
| Collect favourites | `SettingsStore.favourites(ctx).collectAsState(initial = emptySet())` | For marking already-favourited stations |
| Map to `Station` | `remember(recents.value) { recents.value.map { ... } }` | Converts `RecentEntry` back into `Station` for UI reuse |
| Filter by search | `if (searchQuery.isBlank()) stations else filter { name.contains(...) }` | Simple case-insensitive name search |
| Render list | `LazyColumn { itemsIndexed(...) }` | Reverse-chronological because source list is newest-first |
| Play action | `PlayerManager.playQueue(ctx, filteredStations, index)` | Plays the station at that index |
| Toggle favourite | `SettingsStore.toggleFavourite(ctx, station)` | Mutates the *favourites* list only |
| Open detail | `onOpenDetail(station)` | Delegates to navigation callback |

The row itself is `StationListItem`, which renders a `Card` containing a `ListItem` with headline, supporting content, leading artwork (`AsyncImage` of the favicon), and trailing buttons: a favourite toggle and an info/detail icon. A play action is wired through the card's `clickable` modifier.

Important: the screen does **not** implement a per-row "delete this recent" button. Deleting individual recents is not exposed by the current UI surface; bulk clearing goes through `SettingsStore.setRecents(...)`, typically triggered from Settings or backup import logic.

**Section sources**
- [RecentsScreen.kt:33-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L33-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)

### Class diagram of the storage model

```mermaid
classDiagram
    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
        +String tags
        +String country
        +Int bitrate
        +String codec
        +Double geoLat
        +Double geoLong
        +favouriteKey() String?
        +sameAs(other) Boolean
    }

    class RecentEntry {
        +String id
        +String name
        +String favicon
        +String url
    }

    class CustomList {
        +String id
        +String name
        +List~Station~ stations
    }

    class SettingsStore {
        +recent(context) Flow~List~RecentEntry~~
        +setRecents(context, entries) void
        +addRecent(context, station) void
        +favouriteStations(context) Flow~List~Station~~
        +toggleFavourite(context, station) void
        +customLists(context) Flow~List~CustomList~~
        +addCustomList(context, name, stations) void
        +deleteCustomList(context, listId) void
        +addStationToList(context, listId, station) void
        +removeStationFromList(context, listId, station) void
    }

    class PlayerManager {
        +play(context, station) void
        +playQueue(context, stations, startIndex) void
        +stop(context) void
        +togglePlayPause() void
    }

    SettingsStore o--> RecentEntry : "stores"
    SettingsStore o--> Station : "serializes"
    SettingsStore o--> CustomList : "stores"
    PlayerManager ..> SettingsStore : "writes recents"
    RecentEntry --> Station : "derived from"
```

**Diagram sources**
- [SettingsStore.kt:80-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L80-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

### Persistence details under `recent_json`

The `recent_json` preference key is declared as a `stringPreferencesKey` named `RECENT_JSON`. Its value is the JSON string produced by `Json.encodeToString(List<RecentEntry>)`. On read, the raw string is passed to `Json.decodeFromString<List<RecentEntry>>()`. The entire `SettingsStore` class is backed by a DataStore instance created via `preferencesDataStore("settings")`, meaning the blob lives in the `settings` preference file.

A subtle but important detail: `RecentEntry` stores `id` as non-nullable, whereas `Station.id` is nullable. `addRecent` guarantees `id` is non-null by guarding on `station.favouriteKey() ?: return`, so the persisted type is safe even though `Station.id` may be `null` at runtime.

```mermaid
flowchart LR
    SS["SettingsStore.RECENT_JSON"] -- "read" --> Decode["Json.decodeFromString&lt;List&lt;RecentEntry&gt;&gt;"]
    Decode --> Flow["Flow&lt;List&lt;RecentEntry&gt;&gt;"]
    Flow --> RS["RecentsScreen.collectAsState"]
    SS -- "write" --> Encode["Json.encodeToString(newList.take(20))"]
    Add["addRecent(...)"] --> Encode
    Set["setRecents(...)"] --> Encode
```

**Diagram sources**
- [SettingsStore.kt:14-24](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L14-L24)
- [SettingsStore.kt:138-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L155)

### Backup integration

`UserDataBackup.BackupData` includes a `recents: List<SettingsStore.RecentEntry>` field. Export calls `SettingsStore.recent(context).first()` to snapshot the list, and import merges incoming recents by rejecting any `RecentEntry` whose `id` already exists in the local list, then caps the union with `.take(20)` before calling `SettingsStore.setRecents(context, ...)`. This means recents participate fully in the import/export lifecycle without affecting Favourites or custom lists.

**Section sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Dependency Analysis

The recents subsystem depends on several external mechanisms. The table below summarises them.

| Dependency | Consumed by | Usage |
| --- | --- | --- |
| `androidx.datastore.preferences.core` | `SettingsStore` | Preferences keys and `edit {}` transactions |
| `kotlinx.serialization.json.Json` | `SettingsStore`, `UserDataBackup` | Round-tripping `RecentEntry` and `CustomList` |
| `kotlinx.coroutines.flow.Flow` | `SettingsStore` | Reactive `recent()` producer |
| `kotlinx.coroutines.*` | `PlayerManager` | `Dispatchers.IO` + `CoroutineScope` for async persistence |
| `com.netradio.app.data.Station` | `PlayerManager`, `SettingsStore`, `RecentsScreen`, `UserDataBackup` | Input entity and identity via `favouriteKey()` |
| `androidx.media3` | `PlayerManager` | Playback triggers the mutation |
| `coil.compose.AsyncImage` | `StationListItem`, `RecentsScreen` | Artwork rendering from `favicon` |

```mermaid
graph LR
    Media3["Media3 ExoPlayer"] --> PM["PlayerManager"]
    PM --> SS["SettingsStore"]
    SS --> DS["DataStore Preferences"]
    SS --> Json["kotlinx.serialization"]
    SS --> Flow["kotlinx.coroutines.flow"]
    RS["RecentsScreen"] --> SS
    RS --> Coil["Coil AsyncImage"]
    RS --> SLI["StationListItem"]
    UD["UserDataBackup"] --> SS
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)

### Coupling and cohesion

- `SettingsStore` owns all persistence of recents, so cohesion is high for that concern. However, `SettingsStore` also owns favourites and custom lists, making it somewhat broad — a common trade-off for small apps.
- `PlayerManager` is the only caller of `SettingsStore.addRecent`, giving a clean single-write contract despite `SettingsStore` being a global object.
- `RecentsScreen` depends on `SettingsStore` directly rather than going through a ViewModel; this keeps the dependency graph shallow but couples the UI to the store layer.
- There is no circular dependency between these modules.

## Performance Considerations

- **List operations are O(n)**: `filterNot` and `indexOfFirst` scan the whole list. With a hard cap of 20 elements this is trivial and incurs negligible cost per call.
- **Serialization cost**: Every `addRecent` call encodes and decodes the whole JSON array. At ~20 small objects this is fast, but frequent short bursts of plays still pay the cost each time.
- **Transaction scope**: All mutations wrap the read-transform-write in a single `edit {}` block, so concurrent edits queue safely. Each edit is flushed to disk by the DataStore implementation, which batches writes internally.
- **UI recomposition**: `collectAsState` subscribes to the DataStore `Flow`, so a new emit triggers recomposition of `RecentsScreen` and lazy rendering of only visible items via `LazyColumn`.
- **Thumbnail decoding**: `StationListItem` loads favicons via Coil; `RecentsScreen` passes the `RecentEntry.url` as `favicon` for rows, so each row may trigger network/image decoding. Caching handles repeated lookups.

## Troubleshooting Guide

### Recents become empty after a crash (uncommitted transactions)

DataStore writes are transactional within a single `edit {}` block, but the operating system may truncate or not flush the preference file if the process is killed mid-write. If the file is left partially written, the next `data` emission will fail to parse the blob, and `runCatching { Json.decodeFromString(...) }.getOrElse { emptyList() }` silently returns `[]`, leaving the recents view empty.

Workarounds:
- Rely on the import/export mechanism: export before migration or device transfer, then re-import to repopulate from a good snapshot.
- Keep the `import(...)` merge strategy in mind — it filters duplicates by `id`, so re-importing a previously-exported set restores the list safely.

**Section sources**
- [SettingsStore.kt:138-143](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L143)
- [UserDataBackup.kt:20-58](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L20-L58)

### Recents contain entries whose streams are no longer available

There is **no stream availability check** anywhere in the recents path. `addRecent` captures whatever `urlResolved ?: url` was available at the moment of play and stores it; it never probes the network, verifies the URI, or checks whether the server still responds. Consequently, a recently played station whose upstream has gone offline will remain visible in the recents list. When the user taps the row, `PlayerManager.playQueue` attempts to build a `MediaItem` and sets `player.error` to `"Stream unavailable"` if the media cannot be prepared. The recents row itself still renders normally.

Related caveats:
- A station with a `null` `favouriteKey()` is rejected entirely by `addRecent`, so truly anonymous stations never enter the list.
- Because identity is derived from `id ?: name ?: urlResolved ?: url`, two stations sharing the same identity will collide; replacing one with another having the same derived key silently replaces the record instead of adding a second one.

**Section sources**
- [SettingsStore.kt:145-155](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L145-L155)
- [PlayerManager.kt:44-57](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L44-L57)
- [PlayerManager.kt:80-118](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L118)

### Clearing all recents

There is no dedicated `clearRecents()` helper. The supported bulk-clear pattern is:

`SettingsStore.setRecents(context, emptyList())`

This overwrites `recent_json` with `encodeToString([])` (capped to 20, which is still empty), and every active `recent()` consumer immediately observes an empty list. The backup import path uses the same helper internally when merging new recents on top of existing ones.

**Section sources**
- [SettingsStore.kt:140-143](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L143)
- [UserDataBackup.kt:52-57](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L52-L57)

### Per-row delete semantics

Deleting a specific recent record should remove **only** that entry from the recents list and must never affect Favourites or custom lists. In practice, the current `RecentsScreen` does not expose a delete control on the row; the favourite toggle shown by `StationListItem` mutates the `FAV_JSON` key exclusively. To perform a scoped delete today, use `setRecents` with the list minus the targeted entry. This separation of concerns — recents versus favourites vs. custom lists — is guaranteed by the fact that each is backed by a distinct preference key (`recent_json`, `fav_json`, `custom_lists_json`).

**Section sources**
- [RecentsScreen.kt:33-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L33-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [SettingsStore.kt:20-24](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L24)

## Conclusion

The Recents collection is a compact, well-scoped subsystem:

- `addRecent` in `SettingsStore` is the single, transactional writer, applying the ordering rule (insert at index 0), deduplication rule (remove prior matches by `id`), and cap rule (`take(20)`) in one `edit {}` block.
- Persistence is a simple `recent_json` JSON blob in the `settings` DataStore, typed as `List<RecentEntry>`.
- `RecentsScreen` collects the `Flow<List<RecentEntry>>` and renders it as a reverse-chronological `LazyColumn` of `StationListItem` rows; the per-row favourite toggle mutates favourites only.
- `PlayerManager` is the canonical writer, launching the persist call on `Dispatchers.IO` from the playback completion path, which eliminates concurrent write races across screens.
- Known limitations are transparent: no stream availability verification occurs, recents can hold stale entries, and crashes with unflushed transactions may leave the list empty — recoverable via import/export.

Together these pieces deliver the "listening history" capability described in the project spec ("Show recently played stations", "Listening History"), while keeping the code surface small enough for a single-module Android app.

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [spec.txt:1-62](file://spec.txt#L1-L62)