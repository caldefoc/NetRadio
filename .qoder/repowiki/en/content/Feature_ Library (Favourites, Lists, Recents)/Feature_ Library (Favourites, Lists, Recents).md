# Feature: Library (Favourites, Lists, Recents)

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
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
This document describes the Library subsystem of NetRadio, which persists three related collections of radio stations across app sessions: **Favourites**, **Custom Lists**, and **Recents**. The persistence layer is `SettingsStore`, which exposes each collection as a reactive `Flow` backed by AndroidX DataStore preferences. Each screen composes a `LazyColumn` of `StationListItem` rows with "action chips" (favourite chip, info chip, and optionally a remove-from-list chip).

The Library subsystem is intentionally stateless at its boundary: screens observe `Flow`s and mutate state only via explicit suspend functions on `SettingsStore`. This keeps UI consistent with data without shared mutable variables.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)

## Project Structure
The Library feature spans one persistence module (`store`) and four UI modules (`ui.screens`, `ui.components`).

```mermaid
graph TB
    subgraph "Persistence"
        SS["SettingsStore<br/>favouriteStations / customLists / recent"]
        SK["Station + favouriteKey()"]
    end
    subgraph "UI Screens"
        FS["FavouritesScreen"]
        LDS["ListDetailScreen"]
        RS["RecentsScreen"]
        SLI["StationListItem"]
    end
    subgraph "Playback"
        PM["PlayerManager.addRecent"]
    end
    subgraph "Backup"
        UB["UserDataBackup.export / import"]
    end

    FS --> SS
    LDS --> SS
    RS --> SS
    FS --> SLI
    LDS --> SLI
    RS --> SLI
    PM --> SS
    UB --> SS
    SS --> SK
```

**Diagram sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)

## Core Components
`SettingsStore` centralizes all persistence for the Library. Its responsibilities:

| Responsibility | API | Storage Key(s) | Return Type |
|---|---|---|---|
| Read favourites (full stations) | `favouriteStations(context)` | `fav_json` (modern), then fallback to `fav_set` (legacy) | `Flow<List<Station>>` |
| Read favourite keys only | `favourites(context)` | derived from above | `Flow<Set<String>>` |
| Write all favourites (migration-safe) | `setFavourites(context, stations)` | writes `fav_json`, deletes `fav_set` | `suspend void` |
| Toggle a single station | `toggleFavourite(context, station)` | writes `fav_json`, deletes `fav_set` | `suspend void` |
| Read custom lists | `customLists(context)` | `custom_lists_json` | `Flow<List<CustomList>>` |
| Append a custom list | `addCustomList(context, name, stations)` | `custom_lists_json` | `suspend void` |
| Delete a custom list | `deleteCustomList(context, listId)` | `custom_lists_json` | `suspend void` |
| Append station to a list | `addStationToList(context, listId, station)` | `custom_lists_json` | `suspend void` |
| Remove station from a list | `removeStationFromList(context, listId, station)` | `custom_lists_json` | `suspend void` |
| Read recents | `recent(context)` | `recent_json` | `Flow<List<RecentEntry>>` |
| Write all recents (capped) | `setRecents(context, entries)` | `recent_json` | `suspend void` |
| Append a recent | `addRecent(context, station)` | `recent_json` | `suspend void` |

The schema model types are nested inside `SettingsStore`:
- `RecentEntry(id: String, name: String?, favicon: String?, url: String?)`
- `CustomList(id: String, name: String, stations: List<Station> = emptyList())`

Station identity utilities live alongside the data type in `Station.kt`:
- `favouriteKey(): String?` returns, in priority order: `id` → `name` → `urlResolved` → `url`. Returns `null` if all are null — this short-circuits adds to Favourites/Recents.
- `sameAs(other): Boolean` compares first on non-null `id`, then falls back to `(url AND name)` pair equality. Null-id pairs never match because both ids must be non-null.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview
The Library follows a unidirectional data flow:

1. Screens read flows via `collectAsState(initial = ...)` so recomposition triggers automatically on any write.
2. Writes go through `edit { }` blocks on the DataStore, which atomically produce a new snapshot; the `data` flow emits it.
3. `SettingsStore.decodeFavourites` performs dual-schema reads: modern JSON array of `Station` objects first, legacy set-of-ids string second, stubbing each id into `Station(id = it, name = it)`.
4. Every write normalizes the storage by writing `fav_json` and deleting `fav_set`, so the next read always uses the modern path.

```mermaid
sequenceDiagram
    participant Screen as "Library Screen"
    participant Store as "SettingsStore"
    participant DS as "DataStore(Preferences)"

    Screen->>Store: collectAsState(favouriteStations(ctx))
    Store->>DS: data.map(prefs -> decodeFavourites(prefs))
    DS-->>Screen: initial empty list

    Note over Screen: user toggles favourite
    Screen->>Store: toggleFavourite(ctx, station)
    Store->>DS: edit { decodeFavourites() -> mutate -> encode fav_json, remove fav_set }
    DS-->>Screen: emit updated Flow
    Screen->>Store: collectAsState(favourites(ctx))
    Store->>DS: data.map(...) -> Set<key>
    DS-->>Screen: emit updated key set

    Note over Screen: ListDetailScreen also observes customLists, so toggling a favourite updates both screens instantly.
```

**Diagram sources**
- [SettingsStore.kt:24-90](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L24-L90)
- [FavouritesScreen.kt:62-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L62-L105)
- [ListDetailScreen.kt:32-76](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L32-L76)

## Detailed Component Analysis

### Favourites
**Stored keys**: `fav_json` (modern full `Station` array) and `fav_set` (legacy ids-only strings). The read path prefers `fav_json`; on miss it decodes `fav_set`.

**Reactive Flow returned**:
- `favouriteStations(context): Flow<List<Station>>` — canonical list of persisted stations.
- `favourites(context): Flow<Set<String>>` — convenience view of `favouriteKey()` values for quick presence checks.

**Screen composition**: `FavouritesScreen` composes `LazyColumn` over `StateFlow.results`. Each item renders a `StationListItem` with an `isFavourite` flag computed from `station.id/name/urlResolved/url` compared against the observed favourites key set. An optional search field filters results before rendering. On play, it calls `PlayerManager.playQueue` with the filtered list and the item index.

**Observable state**: `FavouritesUiState(results: List<Station>)` produced by `FavouritesViewModel.load(stations)`. The ViewModel runs an IO-bound refresh where it extracts valid UUIDs, calls `repository.stationsByUuids(uuids)`, and merges returned metadata over the stored stations. A `LaunchedEffect(favStations)` re-runs the refresh whenever the observable favourite list changes, ensuring stale or newly-added stations get metadata refreshed.

**Idempotency and identity resolution**: `toggleFavourite` resolves identity using `station.favouriteKey()`. It computes the current list, searches by matching `favouriteKey()` values, and either removes (if found) or appends the station. Removal is therefore idempotent — calling it again does nothing because the item is already absent. When the legacy `fav_set` contains IDs without names/URLs, `decodeFavourites` stubs them as `Station(id = it, name = it)`, so identity still matches on the id.

**Migration behaviour**: Writing via `setFavourites` or `toggleFavourite` encodes the list to `fav_json` and immediately removes `fav_set`. Subsequent reads take the fast modern path. This means a single write after first launch migrates everything in place. During the window between reading legacy data and writing the modern representation, the display may briefly show stub `Station(id=it, name=it)` objects until a full write-out occurs; this is harmless since id-based lookup still matches.

**UI removal side-effect**: Toggling a favourite off removes the entry from the observed `favouriteStations` flow. Because `FavouritesScreen` drives its ViewModel refresh through `LaunchedEffect(favStations)`, the list updates immediately. `ListDetailScreen` concurrently observes `favourites(ctx)`, so the favourite chip updates there too without extra wiring.

**Common bugs**:
- **Stale favourite chip in ListDetail**: If the favourite set is not re-collected (e.g. collected once outside recomposition scope), the chip stays stale. Collecting via `collectAsState` inside the composable avoids this.
- **Duplicated entries when station lacks a UUID**: `toggleFavourite` early-returns if `favouriteKey()` is `null`. A station with no id, name, or URL is silently skipped rather than added, so duplicates cannot arise from such stations.
- **Duplicate entry after manual edits**: Re-writing the whole list via `setFavourites` replaces content; use `toggleFavourite` for single-item atomicity.

```mermaid
flowchart TD
    Start(["toggleFavourite(station)"]) --> Resolve["Resolve key = station.favouriteKey()"]
    Resolve --> HasKey{"key != null?"}
    HasKey -->|No| Abort["Return without change"]
    HasKey -->|Yes| Decode["Decode current fav_json, fallback fav_set"]
    Decode --> Stub["Legacy fav_set entries become Station(id=name=id)"]
    Stub --> FindIndex["indexOfFirst { .favouriteKey() == key }"]
    FindIndex --> Found{"index >= 0?"}
    Found -->|Yes| Remove["RemoveAt(index)"]
    Found -->|No| Add["Add(station)"]
    Remove --> Encode["Encode fav_json"]
    Add --> Encode
    Encode --> Cleanup["prefs.remove(FAV_SET)"]
    Cleanup --> End(["Emit Flow update"])
```

**Diagram sources**
- [SettingsStore.kt:28-90](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L90)
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)

**Sequence diagram: adding a station to Favourites from discovery**

```mermaid
sequenceDiagram
    participant Discovery as "Discovery Screen"
    participant User as "User"
    participant FSScreen as "FavouritesScreen"
    participant Store as "SettingsStore"
    participant ViewMode as "FavouritesViewModel"

    Discovery->>User: "Tap Add to Favourites"
    User->>FSScreen: click on StationListItem (onToggleFavourite)
    FSScreen->>Store: toggleFavourite(ctx, station)
    Store->>Store: decodeFavourites() / mutate fav_json / remove fav_set
    Store-->>FSScreen: Flow emits updated list
    FSScreen->>ViewMode: LaunchedEffect(favStations) => load(favStations)
    ViewMode->>ViewMode: map uuids, repository.stationsByUuids(uuids)
    ViewMode-->>FSScreen: StateFlow result merged
```

**Diagram sources**
- [FavouritesScreen.kt:42-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L42-L105)
- [SettingsStore.kt:60-90](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L60-L90)

**Section sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [SettingsStore.kt:28-90](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L90)

### Custom Lists
**Stored keys**: `custom_lists_json` — a serialized array of `CustomList` items, each containing `id`, `name`, and `stations: List<Station>`.

**Reactive Flow returned**: `customLists(context): Flow<List<CustomList>>`. Defaults to `[]` on missing/null JSON and swallows decode errors via `runCatching { ... }.getOrElse { emptyList() }`.

**Create / Rename / Delete**:
- `addCustomList(context, name, stations)` generates a random `UUID` for the list id, deserializes the existing array (empty `[]` if absent), appends a new `CustomList`, and re-serializes.
- `deleteCustomList(context, listId)` deserializes, filters out the matching id, and re-serializes.
- Renaming is expressed as: delete the list with the old id and add a new list carrying the original `stations`. The id stays stable within a single transaction, but changing the name effectively creates a new identity; callers should store the `id` to later target it precisely.

**Appending stations and duplicate guard**: `addStationToList(context, listId, station)` finds the matching list and, if present, checks `cl.stations.any { it.sameAs(station) }` before appending. Stations equal under `sameAs` cannot be added twice to the same list. Two stations are considered equal if their non-null `id`s match, otherwise if both have non-null `url` and `name` fields and those match. A station with no `id` and no matching `url`+`name` can be added multiple times if another copy exists with different fields, so ensure a stable `id` on discovered stations.

**Removing stations**: `removeStationFromList(context, listId, station)` mirrors the append logic but filters out matching stations via `filterNot { it.sameAs(station) }`.

**List display and actions**: `ListDetailScreen(listId, onPlay, onOpenDetail)` collects `customLists` and looks up the list by `listId`. If not found it shows "List not found". Each row renders a `StationListItem` with an `extraAction` slot providing a delete button that calls `removeStationFromList`. Play invokes `PlayerManager.playQueue` over `list.stations`. The favourite chip reflects `SettingsStore.favourites(ctx)` and calls `toggleFavourite` on tap — this removal is immediate and also visible in `FavouritesScreen` since both observe the same Flow.

**Common bugs**:
- **Stale list after deletion**: If a caller caches `customLists.value` outside the Compose scope, the UI will not reflect deletions. Always collect `customLists(context).collectAsState(...)` inside the composable.
- **Duplicates when station lacks a UUID**: Without a stable `id`, two copies of the same stream may pass `sameAs` unless their `url` and `name` also match exactly. Prefer stations obtained from the network (which carry `stationuuid`).
- **Lost list content on corruption**: A malformed JSON string yields an empty list because of `runCatching { ... }.getOrElse { emptyList() }`. Importing restores content (see Backup & Restore).

```mermaid
classDiagram
    class CustomList {
        +String id
        +String name
        +List~Station~ stations
    }
    class RecentEntry {
        +String id
        +String name
        +String favicon
        +String url
    }
    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
    }
    class SettingsStore {
        <<object>>
        +customLists(ctx) Flow~List~CustomList~~
        +addCustomList(ctx,name,stations)
        +deleteCustomList(ctx,listId)
        +addStationToList(ctx,listId,station)
        +removeStationFromList(ctx,listId,station)
        +recent(ctx) Flow~List~RecentEntry~~
        +addRecent(ctx,station)
        +favouriteStations(ctx) Flow~List~Station~~
        +toggleFavourite(ctx,station)
    }
    CustomList --> Station : "contains"
    SettingsStore --> Station : "persists"
    SettingsStore --> CustomList : "persists"
    SettingsStore --> RecentEntry : "persists"
```

**Diagram sources**
- [SettingsStore.kt:92-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L92-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [SettingsStore.kt:92-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L92-L158)

### Recents
**Stored keys**: `recent_json` — a serialized array of `RecentEntry`.

**Reactive Flow returned**: `recent(context): Flow<List<RecentEntry>>`. Defaults to `[]` and ignores decode failures.

**Insertion rules**:
- `addRecent(context, station)` computes `id = station.favouriteKey() ?: return` — stations with no resolvable identity are rejected entirely (no duplicate can be inserted from such a station).
- It deserializes the existing list, removes any existing entry whose `id` matches the new station id (deduplication), prepends a brand-new `RecentEntry(id, name, favicon, url)` using `station.urlResolved ?: station.url`, and truncates the result to 20 elements with `.take(20)`.
- The net effect is newest-first insertion capped at 20, dropping entries from the **tail**, not the head. This is why the oldest entry vanishes rather than the newest being discarded.

**Display and mapping**: `RecentsScreen` collects `recent(ctx)`, maps each `RecentEntry` back into a `Station` (id, name, favicon, `urlResolved = url`), applies an optional search filter, and renders a `LazyColumn` of `StationListItem` rows. The favourite chip observes `SettingsStore.favourites(ctx)` and calls `toggleFavourite`. Playing calls `PlayerManager.playQueue` over the filtered list.

**Write-out path**: `PlayerManager.play(...)` and `playQueue(...)` both schedule `SettingsStore.addRecent(context, station)` on a background `Dispatchers.IO` scope, keeping playback responsive while still recording history.

**Common bugs**:
- **Missing entry when station has no UUID**: Because `addRecent` early-returns on a null `favouriteKey()`, playing a station without a resolvable id leaves the recents list unchanged. Ensure discovery-provided stations include `stationuuid`.
- **Unexpected duplicates**: Deduplication is by `RecentEntry.id`. If two different stations somehow share the same id (e.g. a custom URL reused as id), they collide. Stable ids prevent this.
- **Oldest entry dropped**: Truncation is applied to the tail after prepend, so the least-recent station is removed. This is by design, not a bug.

```mermaid
flowchart TD
    Start(["addRecent(station)"]) --> ResolveId["id = station.favouriteKey()"]
    ResolveId --> IdOk{"id != null?"}
    IdOk -->|No| Abort["Return without change"]
    IdOk -->|Yes| Decode["Decode recent_json (default [])"]
    Decode --> Filter["list.filterNot { it.id == id }"]
    Filter --> Prepend["Add(0, RecentEntry(id, name, favicon, urlResolved?url))"]
    Prepend --> Cap["take(20) - truncate tail"]
    Cap --> Save["Encode recent_json"]
    Save --> End(["Emit Flow update"])
```

**Diagram sources**
- [SettingsStore.kt:140-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L158)

**Sequence diagram: adding a station to Recents from PlayerManager**

```mermaid
sequenceDiagram
    participant Player as "PlayerManager.play(...)"
    participant Store as "SettingsStore"
    participant DS as "DataStore(Preferences)"
    participant RS as "RecentsScreen"

    Player->>Store: addRecent(ctx, station) [IO coroutine]
    Store->>Store: favouriteKey() -> recent_entry with urlResolved
    Store->>DS: edit { filterNot by id -> prepend at 0 -> take(20) }
    DS-->>RS: Flow emits updated RecentEntry list
    RS->>Store: collectAsState(recent(ctx))
    Store->>DS: data.map(decode)
    DS-->>RS: render LazyColumn rows
```

**Diagram sources**
- [PlayerManager.kt:96-134](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L96-L134)
- [SettingsStore.kt:140-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L158)
- [RecentsScreen.kt:30-76](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L30-L76)

## Dependency Analysis
The Library subsystem sits at the intersection of three concerns: UI composition, player-driven history tracking, and backup/export.

```mermaid
graph LR
    StationData["Station + favouriteKey()"]
    SS["SettingsStore"]
    FS["FavouritesScreen"]
    LDS["ListDetailScreen"]
    RS["RecentsScreen"]
    PM["PlayerManager"]
    UB["UserDataBackup"]

    FS --> SS
    LDS --> SS
    RS --> SS
    PM --> SS
    UB --> SS
    SS --> StationData
    FS -.->|"reads favouriteStations"| FS
    LDS -.->|"reads customLists, favourites"| LDS
    RS -.->|"reads recent, favourites"| RS
```

**Diagram sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## Performance Considerations
- **Reactive flows avoid polling**: Each screen observes a single `Flow`; DataStore coalesces consecutive writes into one emission, so rapid toggles do not trigger a recomposition storm.
- **Metadata refresh is scoped**: `FavouritesViewModel.load` runs on `Dispatchers.IO` and only fetches metadata for stations that expose a valid UUID, reducing unnecessary network calls.
- **Cap enforcement is cheap**: `recent(...).take(20)` operates on an already-sized-in-memory list, so hard-capping the recents list is O(n) per write with a small constant.
- **JSON parsing on every read**: `decodeFavourites`, `customLists`, and `recent` parse JSON on each flow emission. Because emissions are infrequent (only on mutation) and payloads are bounded (max 20 recents, reasonable number of favourites/lists), overhead is negligible; however, avoid wrapping these in tight loops.
- **Identity computation cost**: `favouriteKey()` and `sameAs` perform only string comparisons, O(1), so filtering/deduplication remains efficient even with hundreds of entries.

## Troubleshooting Guide
| Symptom | Likely Cause | Fix |
|---|---|---|
| Favourite chip never toggles in `ListDetailScreen` | `favourites(ctx)` collected once outside compose scope | Move `collectAsState` inside the composable body |
| Removed item reappears in `FavouritesScreen` | `LaunchedEffect(favStations)` dependency did not update | Ensure `favStations` comes from the same store instance passed to the ViewModel |
| Duplicate entries in a Custom List | Station had no stable `id` and `sameAs` matched on a partial url/name pair | Use discovery-provided stations carrying `stationuuid` |
| "List not found" in `ListDetailScreen` | The persisted list was deleted while the navigation parameter still points to it | Navigate away or handle gracefully (already shown) |
| Recents missing entries | Station lacked a resolvable `favouriteKey()` | Verify `station.uuid`, `name`, and URL fields exist |
| Custom Lists disappear after corruption | Malformed `custom_lists_json` | Import from a backup (see below) |
| Legacy entries look like "unknown" URLs in Favourites | Still seeing the transient `fav_set` stubs before first write-out | Perform any write (toggle/set) to flush the modern format |

**Migration note**: Any write path (`toggleFavourite`, `setFavourites`) normalizes storage by erasing `fav_set`. If you encounter a device that never wrote favours, manually clearing `settings.preferences.xml`'s `fav_set` key forces a clean re-read path.

**Section sources**
- [SettingsStore.kt:28-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L158)
- [FavouritesScreen.kt:42-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L42-L105)
- [ListDetailScreen.kt:32-76](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L32-L76)
- [RecentsScreen.kt:30-76](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L30-L76)

## Conclusion
The Library subsystem provides a consistent, reactive persistence layer for radio stations across three complementary views. `SettingsStore` exposes `Flow`s keyed by clear preference keys, enforces stable identity through `Station.favouriteKey()` and `sameAs`, and keeps the UI thin by delegating all mutations to suspend functions. The migration from the legacy `fav_set` to the modern `fav_json` format happens transparently on the first write, with `Station(id = it, name = it)` stubs guaranteeing identity continuity. Screens consistently compose a `LazyColumn` of `StationListItem` rows with action chips, making the feature visually coherent. Understanding the exact insertion caps (20 recents, newest-first, tail truncation) and the idem potency of `toggleFavourite` prevents the most common stale/duplicate bugs.

## Appendices

### Stored Keys Reference

| Key | Type | Written By | Read By | Notes |
|---|---|---|---|---|
| `fav_json` | string (JSON array of `Station`) | `setFavourites`, `toggleFavourite` | `favouriteStations` | Modern schema; preferential read |
| `fav_set` | string set (id-only strings) | (legacy, no longer written) | `favouriteStations` (fallback) | Deleted on every write; read-stubs into `Station(id=name=id)` |
| `custom_lists_json` | string (JSON array of `CustomList`) | `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList` | `customLists` | Default `[]`; error-tolerant decode |
| `recent_json` | string (JSON array of `RecentEntry`) | `setRecents`, `addRecent` | `recent` | Capped at 20; newest-first |

**Section sources**
- [SettingsStore.kt:22-30](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L22-L30)
- [SettingsStore.kt:60-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L60-L158)

### Backup & Restore Integration
`UserDataBackup` exports and imports the entire Library surface:

- **Export** gathers `favouriteStations(context)`, `recent(context)`, `customLists(context)`, and `isDark(context)` via `.first()`, wraps them in `BackupData(app, version, exportedAt, ...)`, and serializes to a pretty-printed JSON string.
- **Import** decodes the payload and **merges** into existing data without deleting anything:
  - Favourites: keys already present (via `favouriteKey()`) are skipped; new ones are appended and written back via `setFavourites`.
  - Recents: entries with an existing `id` are skipped; new ones are appended and capped to 20 via `setRecents`.
  - Custom Lists: if no list matches the incoming name (case-insensitive), a brand-new list is added; otherwise duplicate stations are skipped using `favouriteKey()` membership, and only novel stations are appended via `addStationToList`.
  - Optional `darkTheme` is restored via `setDark`.

Import returns an `ImportResult(newFavs, newRecents, listsAdded, stationsInLists)` summarizing what was actually merged.

**Section sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [SettingsStore.kt:60-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L60-L158)