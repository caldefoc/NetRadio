# Custom Lists Collection

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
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
This document describes the **Custom Lists** collection used by the NetRadio application to let users organize radio stations into named, user-defined lists that persist across app launches. The feature is built on top of a DataStore-backed store module and surfaced through a dedicated Compose screen.

Custom Lists provide:
- A serializable data class for the list itself (identifier, display name, and its station items).
- Persistence under a single JSON key inside the `settings` DataStore file.
- Mutation APIs to create lists, add/remove stations from a specific list, and delete entire lists.
- Duplicate-safe station addition based on a private equality helper.
- A detail screen that renders each list's station rows using the same item component shared with Favourites, plus an extra remove-from-list action.
- Backup & Restore integration so imported lists merge with existing ones rather than replace them.

## Project Structure
The Custom Lists feature spans three layers:

- **Data layer**: `Station` data class plus the store module exposing custom lists via DataStore JSON.
- **UI composition layer**: the detail screen and the shared list-item row component.
- **Cross-cutting integration**: export/import via the backup object.

```mermaid
graph TB
    subgraph "UI Layer"
        LDS["ListDetailScreen"]
        SLI["StationListItem"]
        FS["FavouritesScreen"]
    end

    subgraph "Store Layer"
        SS["SettingsStore"]
    end

    subgraph "Data Layer"
        STN["Station"]
    end

    subgraph "Persistence"
        DS["DataStore 'settings' file<br/>key: custom_lists_json"]
    end

    LDS --> SS
    LDS --> SLI
    FS --> SLI
    SLI --> STN
    SS --> DS
    SS --> STN
```

**Diagram sources**
- [ListDetailScreen.kt:24-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L24-L77)
- [StationListItem.kt:24-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L24-L95)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Core Components
- **`SettingsStore.CustomList`** — the serializable data model representing one user list. It carries an `id`, a human-readable `name`, and a `stations` list defaulting to empty. It is declared alongside other stored models inside the store module.
- **`custom_lists_json` key** — the single string preference used by the store to serialize the full list of `CustomList` objects. All mutation methods read this key, decode it defensively into a mutable list, apply their change, and re-serialize it back.
- **Mutation APIs** — `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList`. Each one reads the current value, decodes with fallback to an empty list, applies a filter or copy transformation, and writes the new collection back.
- **Read API** — `customLists(context)` returns a `Flow<List<CustomList>>` backed by the DataStore; if the key is absent or the payload does not parse, it emits an empty list instead of throwing.
- **Equality rule** — a private extension on `Station` implements `sameAs(other)`, which considers two stations equal either by non-null id match or by matching URL and name when both are present. This powers duplicate guarding in add/remove.
- **`ListDetailScreen(listId, onPlay, onOpenDetail)`** — looks up the list by id, shows "List not found" when missing, renders the list name as a headline, then uses `itemsIndexed(list.stations)` to emit one `StationListItem` per entry. The list item receives the standard play/toggle-favourite/open-detail callbacks and an extra trailing `IconButton` for removal.

**Section sources**
- [SettingsStore.kt:84-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L84-L146)
- [ListDetailScreen.kt:24-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L24-L77)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview
Custom Lists sit between the persistence layer (DataStore preferences) and the UI layer (Compose screens). There is no separate repository abstraction; screens call the store functions directly.

```mermaid
graph LR
    A["ListDetailScreen<br/>reads flow + mutations"] --> B["SettingsStore<br/>customLists / mutate"]
    B --> C["DataStore 'settings'<br/>custom_lists_json"]
    D["User taps Add Station"] --> A
    E["User taps Remove"] --> A
    F["Import (UserDataBackup)"] --> B
```

**Diagram sources**
- [ListDetailScreen.kt:24-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L24-L77)
- [SettingsStore.kt:84-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L84-L146)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Detailed Component Analysis

### CustomList and Persistence Contract
The `CustomList` data class is annotated for serialization and is stored as a JSON array under `custom_lists_json`. The store exposes a `Flow` reader plus four suspend mutators. Every decoder is wrapped in `runCatching` so a malformed payload degrades to `emptyList()` rather than propagating an exception.

Key contracts:
- Reading: `customLists(context)` maps the DataStore preference to a decoded list.
- Writing: every mutator copies `list -> newList` using `map`/`filterNot`/`copy` and assigns the encoded string back to the key.
- Equality for station deduplication is implemented privately in the store and never exposed publicly.

**Section sources**
- [SettingsStore.kt:84-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L84-L146)

#### CustomList and Station Relationship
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

    class CustomList {
        +String id
        +String name
        +List~Station~ stations
    }

    CustomList --> Station : "contains many"
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:84-92](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L84-L92)

### Mutation API Deep Dive

#### Creating a List
`addCustomList(context, name, stations)` generates a random UUID string as the list identifier and appends a new `CustomList` at the end of the deserialized collection.

Flow summary:
1. Read `custom_lists_json` (default `"[]"`).
2. Decode into a `List<CustomList>` (fallback to `[]`).
3. Build `newList = list + CustomList(id = uuid, name, stations)`.
4. Encode and write back.

#### Deleting a List
`deleteCustomList(context, listId)` filters out the entry whose `id` equals the supplied id, then encodes the trimmed collection. If the id does not exist anywhere, the collection simply remains unchanged.

#### Adding a Station with Duplicate Guarding
`addStationToList(context, listId, station)` locates the list by id, and only when found checks whether any existing station matches the incoming one using the private `Station.sameAs(other)` predicate:

- Match if `id != null && id == other.id`; or
- Otherwise match if `url != null && url == other.url && name == other.name`.

If a match exists, the list is returned unmodified (`cl`) so no duplicate is inserted. If there is no match, a new copy with the station appended is emitted. Note that this function iterates *all* lists and touches only the matching one by id.

#### Removing a Station
`removeStationFromList(context, listId, station)` finds the target list by id and replaces its station collection with a filtered copy that excludes every station matching `sameAs(station)`. If the station is not present in that list, nothing changes.

```mermaid
flowchart TD
    Start(["addStationToList(listId, station)"]) --> Read["Decode custom_lists_json"]
    Read --> MapAll{"For each list"}
    MapAll -->|list.id == listId| Exists{"any station sameAs(station)?"}
    Exists -->|Yes| Keep["Emit original list (no-op)"]
    Exists -->|No| Append["Emit list.copy(stations + station)"]
    MapAll -->|different id| EmitOrig["Emit original list"]
    Keep --> Write["Encode back to prefs"]
    Append --> Write
    EmitOrig --> Write
    Write --> End(["done"])
```

**Diagram sources**
- [SettingsStore.kt:120-141](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L120-L141)
- [SettingsStore.kt:143-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L143-L146)

**Section sources**
- [SettingsStore.kt:94-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L94-L146)

### ListDetailScreen Behavior
`ListDetailScreen` accepts a `listId` and two optional callbacks: `onPlay(station)` and `onOpenDetail(station)`. Its layout logic:

1. Collects the `Flow<List<CustomList>>` and finds the entry whose `id == listId`.
2. If no entry matches, renders a single centered text showing "List not found".
3. Otherwise, renders the list name as a headline followed by a weight-bearing `LazyColumn`.
4. Iterates stations with `itemsIndexed`, computing the favourite state from the same id strategy used in the Favourites screen, and passes four callbacks to `StationListItem`:
   - `onPlay` invokes `PlayerManager.playQueue(ctx, list.stations, index)` before calling `onPlay(station)`.
   - `onToggleFavourite` calls `SettingsStore.toggleFavourite` inside a coroutine scope.
   - `onOpenDetail` forwards to the caller-provided callback.
   - `extraAction` supplies a trailing `IconButton` that calls `removeStationFromList(context, listId, station)`.

Because `itemsIndexed(list.stations)` indexes the in-memory snapshot of stations, the removed row disappears on the next recomposition once the underlying flow emits the updated list.

```mermaid
sequenceDiagram
    participant U as "User"
    participant LDS as "ListDetailScreen"
    participant SS as "SettingsStore"
    participant PM as "PlayerManager"
    participant DS as "DataStore"

    U->>LDS: Open list detail (listId)
    LDS->>SS: customLists(ctx) Flow
    SS-->>LDS: List<C> including target
    LDS->>LDS: find { it.id == listId }

    alt list found
        LDS->>LDS: render headline + itemsIndexed(list.stations)
        U->>LDS: Tap play
        LDS->>PM: playQueue(ctx, list.stations, index)
        LDS->>U: onPlay(station)
    else list missing
        LDS->>LDS: show "List not found"
    end
```

**Diagram sources**
- [ListDetailScreen.kt:24-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L24-L77)
- [SettingsStore.kt:94-107](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L94-L107)

**Section sources**
- [ListDetailScreen.kt:24-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L24-L77)

### Shared Item Rendering with StationListItem
Both Favourites and custom lists reuse `StationListItem`, which draws a card containing a leading image, headline, supporting content, and a trailing row. The trailing row conditionally renders `extraAction` first, then the favourite toggle icon, then the info button. This design lets custom lists add a remove-from-list button without duplicating the entire row implementation. The Favourites screen omits `extraAction`, while `ListDetailScreen` provides it.

```mermaid
sequenceDiagram
    participant LDS as "ListDetailScreen"
    participant SLI as "StationListItem"
    participant SS as "SettingsStore"

    LDS->>SLI: StationListItem(station, isFav, onPlay, onToggle, onOpenDetail, extraAction)
    LDS->>SS: removeStationFromList(ctx, listId, station)
    SS-->>LDS: Flow emits updated list
    LDS->>SLI: Re-render with updated stations
```

**Diagram sources**
- [StationListItem.kt:24-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L24-L95)
- [ListDetailScreen.kt:52-75](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L52-L75)
- [FavouritesScreen.kt:70-98](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L70-L98)

**Section sources**
- [StationListItem.kt:24-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L24-L95)
- [FavouritesScreen.kt:70-98](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L70-L98)

### Backup & Restore Integration
The `UserDataBackup` object exports and imports favourites, recents, and custom lists through the same `SettingsStore` APIs. For custom lists:

- During **export**, `customLists(context).first()` is captured verbatim.
- During **import**, each imported list is looked up by name (case-insensitive) among the device's existing lists.
  - If no list with the same name exists, the imported list is added in full via `addCustomList`.
  - If a list with the same name already exists, the import adds only the stations from the imported list that do not already belong to the existing list, using `favouriteKey()` deduplication against the destination set. Imported stations are then added one-by-one through `addStationToList`.

The net effect: same-named lists merge their stations, duplicates are skipped, and no lists are deleted.

```mermaid
flowchart TD
    Import(["import(content)"]) --> Decode["Decode BackupData"]
    Decode --> Existing["Load existing customLists"]
    Existing --> Loop{"for each imported list"}
    Loop -->|no list with same name| AddList["addCustomList(name, stations)"]
    Loop -->|matching list found| FindNew["present = existing.stations.favouriteKey()"]
    FindNew --> Filter["toAdd = stations.filterNot in present"]
    Filter --> AddStations{"for each station in toAdd"}
    AddStations -->|station| AddOne["addStationToList(existing.id, station)"]
    AddStations --> Done["return ImportResult"]
```

**Diagram sources**
- [UserDataBackup.kt:42-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L42-L73)
- [SettingsStore.kt:94-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L94-L146)

**Section sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Dependency Analysis
Custom Lists depend on:

- `kotlinx.serialization` for JSON encoding/decoding of `Station` and `CustomList`.
- `androidx.datastore.preferences` for the keyed preference storage behind a typed `Flow`.
- `compose.material3` components in the UI layer.
- `player.PlayerManager.playQueue` invoked when playing from the detail screen.

There are no circular dependencies: the UI layer calls into the store, and the store depends only on the data class and DataStore APIs. The duplicate guard is intentionally internal to the store module.

```mermaid
graph LR
    STN["Station.kt"] --> SS["SettingsStore.kt"]
    SS --> LDS["ListDetailScreen.kt"]
    SS --> SLI["StationListItem.kt"]
    SS --> UB["UserDataBackup.kt"]
    LDS --> SLI
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## Performance Considerations
- **Defensive decoding** — every mutator and reader wraps the JSON decode in `runCatching { ... }.getOrElse { emptyList() }`, so a corrupted payload degrades gracefully without crashing the UI.
- **Small collection scans** — `addStationToList` maps over all lists for each mutation and then scans the target list's stations for equality checks. These are O(n · m) where n is the number of lists and m is the number of stations in the matched list. For typical personal playlists this is negligible; a very large list would make these operations linear in its size.
- **Flow-based reactive updates** — reading from `customLists(context)` returns a Flow backed by DataStore, so the screen automatically redraws after mutations without polling.
- **`collectAsState(initial = emptyList())`** ensures the UI has a stable initial value even before the first emission.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### "List not found" appears immediately
- Cause: `listId` passed to `ListDetailScreen` does not match any stored `CustomList.id`.
- What happens internally: `lists.value.find { it.id == listId }` returns `null`, triggering the early branch that renders "List not found".
- Action: confirm that navigation carries a valid persisted id, e.g. one produced earlier by `addCustomList`.

### Corrupt data does not crash the screen
- Mechanism: JSON decode failures fall back to `emptyList()`, so both `customLists` and every mutator continue safely with an empty collection.
- Symptom after corruption: the list view may appear empty until the invalid preference value is removed or overwritten by a valid write.

### A station cannot be added twice
- Mechanism: `addStationToList` refuses to append when any station in the target list satisfies `sameAs(station)`.
- Identity rules: two stations are considered equal if either their ids are non-null and equal, or their urls and names are all non-null and pairwise equal.
- Result: callers do not need to check existence themselves; the store is authoritative for uniqueness within a list.

### Removing a station removes the row
- Mechanism: `removeStationFromList` filters out any station matching `sameAs(station)`. The screen recomposes from the updated Flow emission, removing the corresponding row.

### Orphaned references elsewhere
- Deleting a list removes its entry from the persisted collection, but any other place still holding a reference to that `CustomList` will keep pointing at the in-memory object. Screens look up by id at display time, so stale ids simply yield "List not found".

**Section sources**
- [ListDetailScreen.kt:34-44](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L34-L44)
- [SettingsStore.kt:94-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L94-L146)

## Conclusion
The Custom Lists feature is a compact, well-bounded capability: a serializable data class persisted as JSON under a single DataStore key, a small set of defensive mutation APIs with an internal equality helper, and a detail screen that reuses the shared list-item component and augments it with a removal action. Its design emphasizes resilience (graceful degradation on bad data), immutability-style transformations (copy/filter/map), and simplicity (direct store access from the UI). Cross-import via `UserDataBackup` merges same-named lists and skips duplicate stations, so repeated imports remain idempotent.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### API Surface Summary
- `fun customLists(context: Context): Flow<List<CustomList>>` — reads and watches the collection.
- `suspend fun addCustomList(context, name, stations)` — creates a list with a generated id.
- `suspend fun deleteCustomList(context, listId)` — removes a list by id.
- `suspend fun addStationToList(context, listId, station)` — adds a station if it is not already present.
- `suspend fun removeStationFromList(context, listId, station)` — removes a matching station.
- `@Serializable data class CustomList(val id: String, val name: String, val stations: List<Station> = emptyList())`
- `private fun Station.sameAs(other: Station): Boolean` — equality rule used for deduplication.

**Section sources**
- [SettingsStore.kt:84-146](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L84-L146)