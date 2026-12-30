# Favourites Collection

<cite>
**Referenced Files in This Document **
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [User  DataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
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
The Favourites collection is NetRadio’s Library subsystem for persisting and displaying saved stations. It uses a single Kotlin object, `SettingsStore`, as the source of truth. Two Compose-based read paths expose collections:
- `favouriteStations(context): Flow<List<Station>>` returns fully persisted station objects.
- `favourites(context): Flow<Set<String>>` derives stable identifiers for quick membership checks.

The screen consumes these flows with `collectAsState` and renders a `LazyColumn` of rows through `StationListItem`. Each row computes an active favourite identity by falling back from `station.id` through `station.name`, `station.urlResolved`, and finally `station.url`.

A dual-schema migration preserves older installations that only stored ids. On first read, legacy ids are mapped to stub stations; on first write, the full JSON schema is written out and the legacy set is deleted.

## Project Structure
The relevant implementation lives under three layers:
- Data model and store layer: `Station` and `SettingsStore`.
- UI layer: `FavouritesScreen`, `StationListItem`, and navigation glue in `NetRadioApp`.
- Playback integration: `PlayerManager` and `PlaybackService`.

```mermaid
graph TB
    subgraph "UI"
        FS["FavouritesScreen"]
        SLI["StationListItem"]
        NRG["NetRadioApp navigation"]
    end

    subgraph "Domain Store"
        SS["SettingsStore"]
        ST["Station"]
    end

    subgraph "Playback"
        PM["PlayerManager"]
        PS["PlaybackService"]
    end

    FS -->|"observe Flow"| SS
    FS -->|"compute favourite chip"| ST
    SLI -->|"toggle callback"| SS
    FS -->|"play queue"| PM
    PM -->|"start service"| PS
    NRG -->|"station_detail route"| FS
```

**Diagram sources **
- [FavouritesScreen.kt:40-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L40-L106)
- [SettingsStore.kt:28-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L75)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [PlayerManager.kt:65-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L65-L124)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [NetRadioApp.kt:314-431](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L314-L431)

## Core Components
- **Station**: Serialisable data model with stable fields such as `id`, `name`, `url`, and `urlResolved`. The top-level extension `favouriteKey()` returns the same identity string used throughout the app.
- **SettingsStore**: Holds all persistence logic for favourites, recents, custom lists, and theme settings. It exposes both list and id-set flows, plus a stateless mutation function for toggling entries.
- **FavouritesViewModel**: Wraps repository metadata refresh around stored station ids so displayed stations can carry updated metadata while preserving original streaming URLs.
- **FavouritesScreen**: Owns Compose state for the search query, subscribes to both flow streams, and drives lazy rendering and user actions.
- **StationListItem**: Renders each row and exposes play, detail, and favourite-toggle callbacks without owning business logic.
- **PlayerManager**: Starts media playback and the foreground playback service. Play actions also record the entry into recents.
- **PlaybackService**: Manages the ongoing notification, player lifecycle, and idle shutdown.

**Section sources**
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [SettingsStore.kt:28-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L75)
- [FavouritesScreen.kt:40-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L40-L106)
- [StationListItem.kt:27-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L27-L95)
- [PlayerManager.kt:65-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L65-L182)

## Architecture Overview
The favourites pipeline connects persistence, reactive observation, and rendering into one clean cycle.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "FavouritesScreen"
    participant Store as "SettingsStore"
    participant DS as "DataStore Preferences"
    participant VM as "FavouritesViewModel"
    participant Repo as "RadioRepository"
    participant Player as "PlayerManager"

    User->>Screen: Tap favourite chip
    Screen->>Store: toggleFavourite(context, station)
    Store->>DS: Read current favourites
    Store->>Store: Add or remove Station by favouriteKey()
    Store->>DS: Write fav_json and clear fav_set
    DS-->>Store: New preference snapshot
    Store-->>Screen: Flow emission (favourites, favouriteStations)
    Screen->>VM: load(favouriteStations)
    VM->>Repo: Refresh metadata by uuid when available
    Repo-->>VM: Updated station records
    VM-->>Screen: Updated results StateFlow
    Screen->>Screen: Recompose LazyColumn rows

    User->>Screen: Tap play action
    Screen->>Player: playQueue(context, filtered, index)
    Player->>Player: Build MediaItem queue
    Player->>Player: Start PlaybackService
    Player-->>Screen: Update currentStation, nowPlaying, error states
```

**Diagram sources **
- [FavouritesScreen.kt:62-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L62-L105)
- [SettingsStore.kt:46-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L46-L75)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [PlayerManager.kt:65-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L65-L124)

## Detailed Component Analysis

### Persistence: SettingsStore and StationId Identity
`SettingsStore` uses two persistent keys:
- `fav_set`: legacy identifier-only set.
- `fav_json`: current full `Station` JSON array.

On read, `decodeFavourites` prefers `fav_json` and falls back to mapping every legacy string id to `Station(id = it, name = it)`. A write path — including `setFavourites` and `toggleFavourite` — writes the new `fav_json` value and removes `fav_set`, keeping exactly one schema in use after migration.

Identity resolution is centralized:
- `Station.favouriteKey()` defines the preferred id chain: `id`, then `name`, then `urlResolved`, then `url`.
- `favourites()` maps each station to its non-null favourite key and returns a deduplicated set.
- Removal and equality comparisons additionally support URL-based stations through `Station.sameAs(other)`, which compares ids first, and otherwise requires both a shared url and matching name.

```mermaid
flowchart TD
    ReadStart(["Decode favourites"]) --> HasJson{"fav_json present?"}
    HasJson -->|Yes| DecodeList["Deserialize List<Station>"]
    DecodeList --> ListOk{"Decoding successful?"}
    ListOk -->|No| FallbackLegacy["Fall back to fav_set"]
    ListOk -->|Yes| ReturnList(["Return decoded list"])

    HasJson -->|No| FallbackLegacy
    FallbackLegacy --> LegacyPresent{"fav_set present?"}
    LegacyPresent -->|Yes| StubMap["Create Station(id=id, name=id)"]
    StubMap --> ReturnStub(["Return stub list"])
    LegacyPresent -->|No| EmptyList(["Return empty list"])
```

**Diagram sources **
- [SettingsStore.kt:42-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L42-L75)
- [Station.kt:20-22](file://app/src/src/main/java/com/netradio/app/data/Station.kt#L20-L22)

**Section sources**
- [SettingsStore.kt:28-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L28-L75)
- [SettingsStore.kt:132-141](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L132-L141)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)

#### Mutation Contract
- `toggleFavourite(context, station)` computes `favouriteKey()` first. If the key is null, the call returns immediately without mutating storage.
- It reads the current station list, removes the existing entry by key when found, or appends the incoming station.
- The whole operation writes `fav_json` and deletes `fav_set`. Calling the method on an already-unfavoured station performs lookup, finds no match, and inserts — producing idempotent add-or-remove behaviour relative to the computed key.

Tests verify legacy decoding, removal after toggle, duplicate resistance for URL-based entries, and that `fav_set` disappears after a write.

**Section sources**
- [SettingsStore.kt:59-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L59-L75)
- [SettingsStoreTest.kt:49-67](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L49-L67)

### Flow Observation in FavouritesScreen
The screen collects two flows:
- `favourites(context)` becomes a `Set<String>` of favourite keys.
- `favouriteStations(context)` becomes `List<Station>`.

Every time the underlying preferences change, `collectAsState` recomposes the content. The ViewModel loads metadata separately and merges refreshed results back over stored items.

Each row computes `favId = station.id ?: station.name ?: station.urlResolved ?: station.url` and passes `isFavourite = favId != null && favs.contains(favId)` into `StationListItem`. That expression is identical to `Station.favouriteKey()`, so rows remain visually consistent even when repository updates replace the original station object.

```mermaid
flowchart LR
    FlowA["SettingsStore.favourites Flow"] --> CollectA["collectAsState -> Set<String>"]
    FlowB["SettingsStore.favouriteStations Flow"] --> CollectB["collectAsState -> List<Station>"]
    CollectB --> LoadVm["FavouritesViewModel.load(...)"]
    LoadVm --> UiState["FavouritesUiState.results"]
    CollectA --> RowCheck["Row computes favId and membership"]
    UiState --> RowRender["LazyColumn of StationListItem"]
```

**Diagram sources **
- [FavouritesScreen.kt:40-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L40-L105)
- [SettingsStore.kt:46-51](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L46-L51)

**Section sources**
- [FavouritesScreen.kt:40-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L40-L105)
- [SettingsStore.kt:46-51](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L46-L51)

### Rendering: StationListItem Rows
`StationListItem` owns row layout and exposes five actions:
- Play the station or queue at the requested index.
- Toggle favourite status.
- Open the detail screen.
- Optional extra trailing action provided by the caller.
- Display of favourite icon tint, title, supporting metadata, and favicon loading.

The favourite chip reflects `isFavourite` directly, so correct identity computation in the parent remains the critical contract.

**Section sources**
- [StationListItem.kt:27-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L27-L95)

### Navigation and Play Integration
Navigation routes pass the target station downstream rather than embedding a raw id segment. The application registers a `"station_detail"` route, and screens navigate by calling `navController.navigate("station_detail")` alongside their intent station object.

Play actions follow two patterns:
- Single-station play uses `PlayerManager.play(context, station)`.
- Column-wide play uses `PlayerManager.playQueue(context, filtered, index)`, letting the selected row become the initial playback index.

Both operations update `currentStation`, `nowPlaying`, and error state. When successful, they also record the entry into recents through `SettingsStore.addRecent`.

**Section sources**
- [FavouritesScreen.kt:86-104](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L86-L104)
- [PlayerManager.kt:65-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L65-L124)
- [PlayerManager.kt:126-155](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L126-L155)
- [NetRadioApp.kt:419-431](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L419-L431)

### Mini-Player Overlay Integration
Playback runs through `PlayerManager` and is backed by `PlaybackService`. `PlayerManager.ensurePlayer` creates a singleton ExoPlayer instance and publishes:
- `currentStation`
- `isPlaying`
- `nowPlaying`
- `error`

`PlaybackService` builds a `PlayerNotificationManager`, keeps the process alive until idle, and forwards stop, previous, and next actions. The mini-player overlay observes those flows and calls back into `PlayerManager.togglePlayPause`, `stop`, or item selection as needed.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "play or playQueue"
    Preparing --> Playing : "prepare and play"
    Playing --> Paused : "togglePlayPause()"
    Paused --> Playing : "togglePlayPause()"
    Playing --> Idle : "idle listener or stop"
    Paused --> Idle : "stop()"
    Idle --> Error : "no valid stream"
    Error --> Idle : "retry or stop"
```

**Diagram sources **
- [PlayerManager.kt:28-64](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L28-L64)
- [PlayerManager.kt:65-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L65-L124)
- [PlaybackService.kt:13-26](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L13-L26)
- [PlaybackService.kt:37-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L37-L97)

## Dependency Analysis
The favourite system has intentionally small coupling:
- UI depends on `SettingsStore` flows and row component callbacks.
- Storage does not depend on Compose or Android runtime details beyond `Context` and `DataStore`.
- Playback depends on `Station` but never mutates favourites; recents recording is a separate side effect.
- Backup utilities read `favouriteStations` so they always see the migrated form.

```mermaid
graph LR
    ST["Station"] --> SS["SettingsStore"]
    SS --> FS["FavouritesScreen"]
    SS --> GRS["Genre and other screens"]
    SS --> LDD["ListDetailScreen"]
    SS --> NPS["NowPlayingScreen"]
    SS --> RSS["RecentsScreen"]
    SS --> SDS["StationDetailScreen"]
    FS --> SLI["StationListItem"]
    FS --> PM["PlayerManager"]
    PM --> PS["PlaybackService"]
    DBU["UserDataBackup"] --> SS
```

**Diagram sources **
- [SettingsStore.kt:46-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L46-L75)
- [FavouritesScreen.kt:40-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L40-L105)
- [StationListItem.kt:27-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L27-L95)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [User  DataBackup.kt:30-41](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L30-L41)

## Performance Considerations
- Flow subscriptions should be scoped to composition. `collectAsState` automatically cancels observers when the composable leaves the composition.
- Filtering in the column is local and cheap: it iterates the already-emitted result list against the search query.
- The id lookup during toggle scans the current list once. For typical user favourite counts this is acceptable, but very large custom favourite sets would benefit from an indexed lookup keyed by `favouriteKey()`.
- Metadata refresh runs on `Dispatchers.IO` and merges by id, avoiding unnecessary reconstruction of station rows.
- Avoid holding additional copies of the full station list outside Compose state to reduce redundant recompositions.
- The legacy fallback creates stub stations on each read; this occurs only when the full JSON schema is absent. The schema is written once after any write operation.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Stations disappear after first migration
**Symptom:** A station appears missing from the favourites list on the first app launch after upgrade.

**Cause:** Legacy storage contained only string ids. The fallback reader creates stub stations with no `url` or `urlResolved`. If the stored id differs from the station's later `name`, `uuid`, or resolved url, `favouriteKey()` produces a different identity and membership checks fail.

**Resolution strategy:**
1. Preserve and compare the original legacy id alongside the restored json entry.
2. Match legacy ids to known station metadata before deleting them from `fav_set`.
3. Rehydrate `url` and `urlResolved` whenever the server response contains them instead of leaving stubs.
4. Run a one-time migration pass that replaces stub stations using a registry built from discovered uuids or previously seen urls.

Related code areas:
- Legacy decode path and stub creation: `decodeFavourites`.
- Identity computation: `Station.favouriteKey()`.
- Toggle behavior that clears `fav_set`: `toggleFavourite`.
- Tests verifying migration cleanup: `legacy id-only favourites decode and migrate on first write`.

**Section sources**
- [SettingsStore.kt:42-75](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L42-L75)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [SettingsStoreTest.kt:49-55](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L49-L55)

### Duplicate favourite entries caused by null uuid
**Symptom:** Two rows appear as separate favourites even though they refer to the same stream.

**Cause:** When `station.uuid` is null, identity falls back to `name`, then to resolved url, then to raw url. Two objects with equal names but different urls have different keys. Conversely, if `favouriteKey()` is null for some reason, rows cannot be recognised as favourites at all.

**Resolution strategy:**
- Always ensure a non-null `favouriteKey()` for persisted items.
- Use `Station.sameAs(...)` identity when mutating nested collections and prefer comparing canonical fields consistently.
- Normalize incoming stations so a custom-url station records a stable `urlResolved` field.
- Unit tests verify that toggling twice returns to an empty set, confirming idempotence across repeated mutations.

**Section sources**
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [SettingsStore.kt:132-141](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L132-L141)
- [SettingsStoreTest.kt:57-67](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L57-L67)

### Toggle appears to do nothing
**Cause:** `toggleFavourite` returns early when `station.favouriteKey()` is null.

**Resolution:** Validate the incoming `Station` before mutation and log or display a warning when the required identity fields are absent. Prefer passing station instances produced by repository methods that populate at least one usable identity field.

**Section sources**
- [SettingsStore.kt:59-61](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L59-L61)
- [Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)

## Conclusion
NetRadio’s favourites system keeps one authoritative data source inside `SettingsStore` and lets Compose observe it through stable flows. `favouriteStations` provides full station objects, while `favourites` provides a lightweight membership set derived from `Station.favouriteKey()`. `FavouritesScreen` observes both and renders a lazy list where each row’s favourite chip is decided by the same identity expression. Legacy installations are supported by reading id-only entries and writing full JSON on first mutation. Migration gaps and null identities are the primary operational risks, and addressing them through id preservation, normalization, and test coverage keeps the feature reliable across upgrades.