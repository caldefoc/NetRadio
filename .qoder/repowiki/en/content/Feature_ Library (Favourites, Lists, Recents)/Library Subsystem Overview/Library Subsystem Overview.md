# Library Subsystem Overview

<cite>
**Referenced Files in This Document**
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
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

The Library subsystem is the persistence and presentation layer for the three personal collections that NetRadio exposes to users: **Favourites**, **Custom Lists**, and **Recents**. It is intentionally thin — there is no dedicated Room database, and all user data is serialized as JSON inside a single `androidx.datastore.preferences` instance backed by two on-device files:

| File | Role |
| --- | --- |
| `settings` | Preferences with string-key / value pairs; holds FAV_JSON (favourites), RECENT_JSON (recents), CUSTOM_LISTS_JSON (custom lists), and `fav_set` (legacy id-only list). |
| `cache` | Used indirectly by DataStore internals and other caches in the app. |

The subsystem's public surface is the `SettingsStore` object, which exposes each collection as a reactive `Flow`. Screens observe these flows with `collectAsState`, map the raw persisted records back into `Station` objects, and render them as `LazyColumn` rows using the shared `StationListItem` composable. Mutation always goes through `SettingsStore` suspend functions, while playback coordination happens through `PlayerManager.playQueue()`.

This page is a parent overview; detailed behavior of each individual collection (Favourites, Custom Lists, Recents) is covered in its own child document.

## Project Structure

The Library subsystem spans three packages: `data` (the `Station` model and identity helper), `store` (persistence via DataStore), and `ui.screens` + `ui.components` (the Compose screens and the shared row component).

```mermaid
graph TB
    subgraph "data"
        Station["Station.favouriteKey()"]
    end
    subgraph "store"
        SettingsStore["SettingsStore<br/>DataStore Preferences"]
        StationStore["StationStore<br/>selected station state"]
    end
    subgraph "ui.screens"
        FavScreen["FavouritesScreen"]
        RecentScreen["RecentsScreen"]
        ListDetailScreen["ListDetailScreen"]
    end
    subgraph "ui.components"
        StationListItem["StationListItem"]
    end
    subgraph "player"
        PlayerManager["PlayerManager<br/>playQueue / play"]
    end

    Station --> SettingsStore
    Station --> PlayerManager
    SettingsStore --> FavScreen
    SettingsStore --> RecentScreen
    SettingsStore --> ListDetailScreen
    FavScreen --> StationListItem
    RecentScreen --> StationListItem
    ListDetailScreen --> StationListItem
    FavScreen --> PlayerManager
    RecentScreen --> PlayerManager
    ListDetailScreen --> PlayerManager
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Core Components

### The Station Identity Model (`Station`)

The `Station` data class is the central entity shared across discovery, player, and library layers. Its `@SerialName` annotations map directly to the RadioBrowser API fields. Beyond serialization, it carries an extension function `favouriteKey()` that produces a stable, deterministic identity used to match stations across the three collections.

The identity resolution order is:

1. `station.id` (the UUID from RadioBrowser, e.g. `"stationuuid"`)
2. `station.name`
3. `station.urlResolved`
4. `station.url`

This cascade means a saved stream can be re-associated even if the upstream URL changes, as long as a more specific key earlier in the chain still matches. A station with a null or empty key simply returns `null`, which screens treat as "not favouriteable".

| Field | Source annotation | Meaning |
| --- | --- | --- |
| `id` | `stationuuid` | RadioBrowser UUID; primary identity candidate |
| `name` | `name` | Stream name; fallback identity |
| `url` | `url` | Original upstream URL |
| `urlResolved` | `url_resolved` | Resolved CDN/stream URL; preferred over raw `url` |
| `favicon` | `favicon` | Artwork URI |
| `country` | `country` | Country code |
| `tags` | `tags` | Genre tags |

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### Persistence Layer (`SettingsStore`)

`SettingsStore` is a Kotlin `object` holding all persisted Library state. It uses `preferencesDataStore("settings")` and a swappable `storeFactory` so tests can point at their own file. It defines three top-level collections plus a legacy migration path for favourites.

| Collection | Persisted Key | Type | Read Flow | Mutate Function |
| --- | --- | --- | --- | --- |
| Favourites | `fav_json` | `List<Station>` | `favouriteStations(ctx)` | `setFavourites(ctx, stations)` |
| Favourites ids | `fav_set` | `Set<String>` | (legacy, removed after first write) | (migrated out) |
| Recents | `recent_json` | `List<RecentEntry>` | `recent(ctx)` | `addRecent(ctx, station)`, `setRecents(ctx, entries)` |
| Custom Lists | `custom_lists_json` | `List<CustomList>` | `customLists(ctx)` | `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList` |

Key behaviors:

- **Reactive reads**: Every `*(...): Flow<T>` wraps `store(context).data.map { ... }`, so UI recomposition happens automatically on any change.
- **Decoding resilience**: All JSON reads are wrapped in `runCatching { ... }.getOrElse { emptyList() }`, so corrupt preferences degrade gracefully rather than crashing.
- **Legacy migration**: If `fav_json` is absent, `decodeFavourites` falls back to `fav_set`, mapping each stored id to a minimal `Station(id = it, name = it)`. On every subsequent write, `fav_set` is removed so it never resurfaces.
- **Equality for custom lists**: `Station.sameAs(other)` compares only when both `id` values are non-null, otherwise falling back to `url && name` comparison. IDs are compared *only* when both are non-null, so two id-less stations never match on `null == null`.
- **Recents cap**: Both `addRecent` and `setRecents` truncate to 20 entries, keeping recency bounded.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

### Shared Row Component (`StationListItem`)

`StationListItem` is the reusable visual primitive consumed by every Library screen. It renders a `Card` containing a Material `ListItem` with:

- Leading: favicon image loaded asynchronously via Coil, falling back to the launcher icon.
- Headline: station name (or `"Unknown"`), ellipsized after one line.
- Supporting: country and tags combined.
- Trailing: favourite toggle icon (filled vs outlined) and an info icon; plus an optional `extraAction` slot used by the custom-list detail view to render a delete button per station.

The `isFavourite` flag controls icon selection and tinting — the component itself does not know about storage, which keeps it pure and testable.

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)

### Playback Coordination (`PlayerManager`)

`PlayerManager` is the single source of truth for media playback. For Library integration the relevant operations are:

- `playQueue(context, stations, startIndex)`: filters out stations without a usable URL, resolves the starting station by matching `(id ?: urlResolved ?: url ?: name)`, builds `MediaItem`s with title and artwork metadata, then starts the `PlaybackService` foreground service. After a successful start it enqueues `SettingsStore.addRecent(context, current)` on a background coroutine — this is how playing a station from any Library screen automatically books it into Recents.
- `play(context, station)`: plays a single station and similarly adds it to Recents.
- Exposes `currentStation`, `isPlaying`, `nowPlaying`, and `error` as `StateFlow`s consumed by the Now Playing screen.

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Architecture Overview

The Library subsystem follows a unidirectional data flow: **store → flow → state → render**. Screens never reach into DataStore keys directly; they call typed methods on `SettingsStore`, which emits `Flow`s that `collectAsState` turns into Compose `State`.

```mermaid
flowchart TD
    User["User taps StationListItem"] --> Screen["Library Screen<br/>Favourites / Recents / ListDetail"]
    Screen --> Compute["Compute favId per row<br/>from id / name / urlResolved / url"]
    Compute --> Compare{"Is favId in favourites set?"}
    Compare -->|"Yes"| IsFavTrue["isFavourite = true"]
    Compare -->|"No"| IsFavFalse["isFavourite = false"]
    Screen --> Play["onPlay → PlayerManager.playQueue(ctx, list, index)"]
    Screen --> Toggle["onToggleFavourite → SettingsStore.toggleFavourite(ctx, station)"]
    Screen --> Detail["onOpenDetail → open StationDetail"]
    Toggle --> Persist["Write fav_json (JSON blob)"]
    Persist --> Emit["Emit new Flow<List<Station>>"]
    Emit --> Recompose["Screens re-collectAsState and re-render"]
    Play --> Queue["Build MediaItems and seekTo"]
    Queue --> Service["Start PlaybackService"]
    Service --> AddRecent["SettingsStore.addRecent(ctx, current)"]
    AddRecent --> PersistRecent["Write recent_json (cap 20)"]
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

### Sequence: A Station Flows From Discovery Into the Library

The following sequence shows the full path from a discovered station being favourited, including the resulting update to Recents via `PlayerManager`.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "FavouritesScreen"
    participant Store as "SettingsStore"
    participant DS as "DataStore<br/>settings"
    participant Player as "PlayerManager"
    participant Service as "PlaybackService"

    User->>Screen: Tap favourite chip
    Screen->>Store: toggleFavourite(ctx, station)
    Store->>Store: decodeFavourites(prefs) -> Mutable List
    Store->>Store: indexOfFirst(favouriteKey())
    alt Station already in favourites
        Store->>Store: removeAt(index)
    else Station not in favourites
        Store->>Store: add(station)
    end
    Store->>DS: edit { fav_json = JSON.encodeToString(list) }
    Store->>DS: remove(FAV_SET)
    Note over Store,DS: fav_json written, legacy fav_set pruned
    Store-->>Screen: Flow<List<Station>> emission
    Screen->>Screen: collectAsState updates favs set
    Screen->>Store: favourites(ctx) re-emits Set<String>
    Screen->>Screen: Re-render LazyColumn with updated chips

    User->>Screen: Tap row to play
    Screen->>Player: playQueue(ctx, filtered, index)
    Player->>Player: filter stations with usable url
    Player->>Player: resolve targetId by id/urlResolved/url/name
    Player->>Player: setMediaItems + prepare + seekTo
    Player->>Service: startForegroundService(Intent)
    Player->>Store: addRecent(ctx, current) on IO scope
    Store->>DS: write recent_json (dedupe + take 20)
    Store-->>Player: emit new recent list
```

**Diagram sources**
- [FavouritesScreen.kt:70-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L70-L106)
- [SettingsStore.kt:74-100](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L74-L100)
- [SettingsStore.kt:150-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L150-L158)
- [PlayerManager.kt:70-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L120)

**Section sources**
- [FavouritesScreen.kt:70-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L70-L106)
- [RecentsScreen.kt:30-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L30-L77)
- [ListDetailScreen.kt:25-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L25-L77)
- [PlayerManager.kt:70-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L120)

## Detailed Component Analysis

### FavouritesScreen

`FavouritesScreen` observes two flows simultaneously:

- `SettingsStore.favouriteStations(ctx)` → `List<Station>` (the full persisted items).
- `SettingsStore.favourites(ctx)` → `Set<String>` of favourite keys, used only for chip state.

It also runs a `FavouritesViewModel` that enriches each stored `Station` by fetching fresh metadata from the RadioBrowser API using `stationsByUuids(...)`, keyed by `id` where present. This matters because the API refreshes metadata that was omitted at save time (e.g., country/tags). The enriched result replaces the stored item but never mutates it.

A local search query filters the displayed results by `name` (case-insensitive substring match). Each row computes `favId = station.id ?: station.name ?: station.urlResolved ?: station.url` and checks membership in the `favs` set before passing `isFavourite` to `StationListItem`.

**Section sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)

### RecentsScreen

`RecentsScreen` is deliberately lightweight: it maps the persisted `List<RecentEntry>` back into `Station` objects, rebuilding with `id`, `name`, `favicon`, and `urlResolved = url`. Filtering and row rendering follow the same pattern as `FavouritesScreen`, and the `favId` computation is identical. Playback calls `PlayerManager.playQueue(ctx, filteredStations, index)` directly.

Because recency is capped at 20 entries and is authored by `PlayerManager` during play, this screen acts primarily as a read-only history — mutations come from outside the screen.

**Section sources**
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)

### ListDetailScreen

`ListDetailScreen` renders a single named `CustomList` selected by `listId`. It finds the matching `CustomList` from `SettingsStore.customLists(ctx)` and, if missing, renders a "List not found" message. Per-station rows receive an `extraAction` slot used to render a delete button that calls `SettingsStore.removeStationFromList(ctx, listId, station)`. Playback uses `PlayerManager.playQueue(ctx, list.stations, index)`.

**Section sources**
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)

### Common Pattern Summary

All three screens share the exact same row-state recipe:

```text
favId = station.id ?: station.name ?: station.urlResolved ?: station.url
isFav = favId != null && favs.contains(favId)
```

where `favs` is produced by `SettingsStore.favourites(ctx)` and observed via `collectAsState(initial = emptySet())`. This pattern guarantees that the favourite chip state is consistent across collections regardless of which fields survived serialization for a given station.

```mermaid
flowchart TD
    Entry(["StationListItem entry"]) --> Id["Resolve favId:<br/>id ?: name ?: urlResolved ?: url"]
    Id --> NullCheck{"favId != null?"}
    NullCheck -->|"No"| NotFav["isFavourite = false"]
    NullCheck -->|"Yes"| Contains{"favs.contains(favId)?"}
    Contains -->|"Yes"| FavTrue["isFavourite = true"]
    Contains -->|"No"| FavFalse["isFavourite = false"]
    FavTrue --> Render["Render filled Favorite icon<br/>with primary tint"]
    FavFalse --> RenderOutline["Render outlined FavoriteBorder<br/>with onSurfaceVariant tint"]
    NotFav --> RenderOutline
```

**Diagram sources**
- [FavouritesScreen.kt:90-100](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L90-L100)
- [RecentsScreen.kt:55-65](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L55-L65)
- [ListDetailScreen.kt:50-60](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L50-L60)
- [StationListItem.kt:60-90](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L60-L90)

### Class Relationships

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
        +favouriteStations(context) Flow~List~Station~~
        +favourites(context) Flow~Set~String~~
        +toggleFavourite(context, station)
        +customLists(context) Flow~List~CustomList~~
        +addCustomList(context, name, stations)
        +deleteCustomList(context, listId)
        +addStationToList(context, listId, station)
        +removeStationFromList(context, listId, station)
        +recent(context) Flow~List~RecentEntry~~
        +addRecent(context, station)
        +setRecents(context, entries)
        +sameAs(other) Boolean
    }

    class FavouritesScreen {
        +onPlay(Station)
        +onOpenDetail(Station)
    }

    class RecentsScreen {
        +onPlay(Station)
        +onOpenDetail(Station)
    }

    class ListDetailScreen {
        +onPlay(Station)
        +onOpenDetail(Station)
    }

    class StationListItem {
        +station : Station
        +isFavourite : Boolean
        +onPlay()
        +onToggleFavourite()
        +onOpenDetail()
        +extraAction : Composable?
    }

    class PlayerManager {
        +playQueue(context, stations, startIndex)
        +play(context, station)
        +currentStation : StateFlow~Station?~
        +isPlaying : StateFlow~Boolean~
    }

    SettingsStore --> Station : "serializes & deserializes"
    SettingsStore --> RecentEntry : "wraps"
    SettingsStore --> CustomList : "contains"
    FavouritesScreen --> SettingsStore : "observes & mutates"
    RecentsScreen --> SettingsStore : "observes"
    ListDetailScreen --> SettingsStore : "observes & mutates"
    StationListItem --> Station : "displays"
    FavouritesScreen --> PlayerManager : "playQueue"
    RecentsScreen --> PlayerManager : "playQueue"
    ListDetailScreen --> PlayerManager : "playQueue"
    PlayerManager --> SettingsStore : "addRecent"
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Dependency Analysis

The Library subsystem has a small, acyclic dependency graph. Storage depends only on the `Station` model; screens depend on both store and component; player depends on store only to book recents.

```mermaid
graph LR
    Station["Station (model)"]
    SettingsStore["SettingsStore (storage)"]
    StationListItem["StationListItem (UI)"]
    FavScreen["FavouritesScreen"]
    RecentScreen["RecentsScreen"]
    ListDetailScreen["ListDetailScreen"]
    PlayerManager["PlayerManager"]

    Station --> SettingsStore
    Station --> StationListItem
    SettingsStore --> FavScreen
    SettingsStore --> RecentScreen
    SettingsStore --> ListDetailScreen
    StationListItem --> FavScreen
    StationListItem --> RecentScreen
    StationListItem --> ListDetailScreen
    PlayerManager --> FavScreen
    PlayerManager --> RecentScreen
    PlayerManager --> ListDetailScreen
    PlayerManager --> SettingsStore
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Performance Considerations

- **Deferred JSON decoding**: All reads wrap JSON deserialization in `runCatching` so a single corrupted preference record cannot kill the whole list. This trades a tiny amount of extra work per frame for robustness.
- **Flow granularity**: Reading `favouriteStations` (full `List<Station>`) alongside `favourites` (a small `Set<String>`) means two flow chains are launched. Since sets are much smaller than lists, the per-row comparison is cheap.
- **Computation hoisting**: In `RecentsScreen` the mapping from `RecentEntry` to `Station` is wrapped in `remember(recents.value)`, avoiding recomputation on unrelated recompositions.
- **Cap at 20 recents**: Prevents unbounded growth of the `recent_json` blob and keeps list rendering fast.
- **Background mutation**: `PlayerManager` writes recents on `Dispatchers.IO` so UI remains responsive during I/O.
- **Enrichment off the critical path**: `FavouritesViewModel` performs network enrichment on a dedicated coroutine; the main store remains purely local.
- **Identity stability**: Because `favouriteKey()` is deterministic, toggling a favourite is O(n) list lookup against a small persisted list — fine given the expected collection sizes.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely Cause | Resolution Path |
| --- | --- | --- |
| Favourite chip does not flip back to "saved" | Station has a null `favouriteKey()` (all four identity fields empty) | Ensure at least one of `id`, `name`, `urlResolved`, `url` is populated; check `Station.favouriteKey()` return |
| Custom list behaves oddly after import | Legacy `fav_set` still present | Writing via `setFavourites` / `toggleFavourite` removes `fav_set`; ensure paths go through `SettingsStore` rather than raw preferences |
| A station appears twice in a custom list | Equality relies on `sameAs`; duplicates with different field combinations are treated as distinct | Use `removeStationFromList` with the exact station instance; equality compares `id` (if both non-null) or `url && name` |
| Recents grows beyond expectations | Multiple concurrent `addRecent` calls before truncation | Truncation is applied on every write (`take(20)`); verify the caller passes a deduplicated list |
| Favourites lose country/tags after reboot | Saved JSON omits fields not captured at save time | `FavouritesViewModel.load` refreshes metadata via `repository.stationsByUuids(uuids)` keyed by `id` |
| Tapping play yields "Stream unavailable" | No usable URL in the station | `playQueue` filters stations where `urlResolved`/`url` is blank; validate the station's URL fields before enqueueing |

**Section sources**
- [SettingsStore.kt:40-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L40-L158)
- [PlayerManager.kt:70-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L70-L120)
- [FavouritesScreen.kt:30-60](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L30-L60)

## Conclusion

The Library subsystem is a compact, flow-driven persistence layer built on `androidx.datastore.preferences`. Three collections — Favourites, Custom Lists, and Recents — share a single persisted file layout and a single identity contract defined in `Station.favouriteKey()`. Screens uniformly observe typed `Flow` s through `collectAsState`, compute `favId` per row from the `id → name → urlResolved → url` cascade, compare it against the `favourites()` set, and render a consistent `StationListItem` with play/favourite/info actions. Mutation flows exclusively through `SettingsStore`, while playback coordination is delegated to `PlayerManager`, which also auto-books played stations into Recents. This separation keeps the Library pages focused on display and mutation, leaving streaming details to the player layer.

[No sources needed since this section summarizes without analyzing specific files]