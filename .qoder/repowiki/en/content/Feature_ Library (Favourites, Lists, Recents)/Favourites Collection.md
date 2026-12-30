# Favourites Collection

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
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
This document explains how the Favourites collection is stored, migrated, toggled, read from the UI, and refreshed with remote metadata. It focuses on:

- The DataStore layout under the `settings` preferences file.
- Dual-schema support and migration for legacy id-only favourites.
- Toggle semantics with `favouriteKey()`.
- Public read APIs as Kotlin Flows.
- UI behavior and background refresh strategy in `FavouritesScreen`.
- Common issues and how they are prevented or surfaced in code.
- Programmatic addition/removal patterns (by reference to methods, without embedding code).
- Backup & Restore integration for export/import.

## Project Structure
Relevant parts of the project used by this feature:

```mermaid
graph TB
  A["UI layer<br/>FavouritesScreen"] --> B["View model<br/>FavouritesViewModel (in FavouritesScreen.kt)"]
  B --> C["Repository<br/>RadioRepository"]
  A --> D["Persistence<br/>SettingsStore (DataStore 'settings')"]
  D --> E["Local storage<br/>fav_json (new)<br/>fav_set (legacy)"]
  A --> F["Playback<br/>PlayerManager.playQueue"]
  D --> G["Backup/Restore<br/>UserDataBackup"]
```

[No sources needed since this diagram shows conceptual workflow]

**Section sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

## Core Components
- Storage keys and schema
  - File: DataStore named "settings".
  - Keys:
    - fav_json: JSON array encoding full Station objects (new schema).
    - fav_set: Set of id strings (legacy schema; ids only).
- Identity key used across features
  - favouriteKey(): stable identity preferring id, then name, then resolved URL, then raw URL.
- Persistence APIs
  - favouriteStations(context): Flow<List<Station>> emitting current decoded list.
  - favourites(context): Flow<Set<String>> emitting the set of favouriteKeys derived from the above list.
  - toggleFavourite(context, station): add/remove a station atomically based on its favouriteKey().
- Migration logic
  - decodeFavourites(prefs): returns fav_json if present; otherwise migrates fav_set into stub Stations with id=name=the id string and returns them. Writes that migrate out happen when toggling/setting via the store API.
- UI
  - FavouritesScreen composable provides search filtering, rendering a LazyColumn of stations, empty state, play queue tap, toggle favourite chip, and open detail chevron.
  - FavouritesViewModel.load(stations) runs IO-side background task to fetch fresher metadata while preserving locally stored URLs.

**Section sources**
- [SettingsStore.kt:18-68](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L18-L68)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)

## Architecture Overview
End-to-end flow from UI to persistence and network refresh:

```mermaid
sequenceDiagram
  participant UI as "FavouritesScreen"
  participant VM as "FavouritesViewModel"
  participant Repo as "RadioRepository"
  participant Store as "SettingsStore"
  participant DS as "DataStore 'settings'"

  UI->>Store: collect favourites(ctx) / favouriteStations(ctx)
  Store-->>UI: emit current sets/lists
  UI->>VM: load(favStations) on LaunchedEffect change
  VM->>Repo: stationsByUuids(uuids filtered)
  Repo-->>VM: fresh metadata (best-effort)
  VM-->>UI: update results preserving local url
  UI->>Store: toggleFavourite(ctx, station)
  Store->>DS: edit { write fav_json; remove fav_set }
  DS-->>Store: success
  Store-->>UI: re-emitted flows propagate new list/state
```

**Diagram sources**
- [FavouritesScreen.kt:60-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L60-L105)
- [SettingsStore.kt:43-84](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L43-L84)
- [RadioRepository.kt:124-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L124-L136)

## Detailed Component Analysis

### Settings data layout and dual-schema migration
- Layout
  - fav_json: canonical serialized form holding List<Station>.
  - fav_set: legacy set of ids. Kept only to ensure continuity during upgrades.
- Migration behavior (on first read path)
  - If fav_json is missing, the fallback reads fav_set and maps each id to a stub Station with id = name = that id. These are returned so existing users immediately see their favourites. The caller-side write operations (toggleFavourite/setFavourites) always persist fav_json and remove fav_set to complete the migration.
- Why this matters
  - Ensures backward compatibility without data loss. Subsequent reads go straight to fav_json.

```mermaid
flowchart TD
  Start(["decodeFavourites(prefs)"]) --> HasJson{"fav_json present?"}
  HasJson -->|Yes| DecodeJson["Decode List<Station> from fav_json"]
  HasJson -->|No| ReadLegacy["Read fav_set"]
  ReadLegacy --> MapStub["Map ids to Station(id=id, name=id)"]
  DecodeJson --> ReturnList["Return List<Station>"]
  MapStub --> ReturnList
  ReturnList --> CallerWrite{"Caller persists?"}
  CallerWrite -->|toggleFavourite/setFavourites| WriteNew["Write fav_json and remove fav_set"]
  CallerWrite -->|Read-only| Done["Use stubs for display"]
```

**Diagram sources**
- [SettingsStore.kt:43-68](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L43-L68)

**Section sources**
- [SettingsStore.kt:26-68](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L26-L68)
- [SettingsStoreTest.kt:28-52](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L28-L52)

### SettingsStore.toggleFavourite(context, station)
Behavioral contract:
- Compute favouriteKey(). If null (station lacks both UUID and usable URL/name), short-circuit and do nothing.
- Load current list (migration-aware) into a mutable copy.
- Check for an existing entry by comparing favouriteKey(); if found, remove it; otherwise append the given station.
- Re-encode fav_json and remove fav_set in the same atomic edit.
- Flows (favouriteStations/favourites) automatically re-emit after the edit.

```mermaid
flowchart TD
  Enter(["toggleFavourite(station)"]) --> Key["key = station.favouriteKey()"]
  Key --> NullCheck{"key == null?"}
  NullCheck -->|Yes| Exit("Exit (no-op)")
  NullCheck -->|No| Load["Load current favourites"]
  Load --> FindIdx["Find index by matching favouriteKey()"]
  FindIdx --> Exists{"Found?"}
  Exists -->|Yes| Remove["Remove item at index"]
  Exists -->|No| Append["Append station"]
  Remove --> Persist["Persist fav_json; remove fav_set"]
  Append --> Persist
  Persist --> End(["Return"])
```

**Diagram sources**
- [SettingsStore.kt:69-84](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L84)
- [Station.kt:18-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L18-L22)

**Section sources**
- [SettingsStore.kt:69-84](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L84)

### Public read APIs
- favouriteStations(context): Flow<List<Station>>
  - Decodes using dual-schema aware decoder; emits live updates from DataStore.
- favourites(context): Flow<Set<String>>
  - Derives the set of favouriteKey() values from favouriteStations(...). Useful for highlighting or fast membership checks.

**Section sources**
- [SettingsStore.kt:58-68](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L58-L68)

### FavouritesScreen composable
Key behaviors implemented in the screen:
- Search field filters visible items by station.name (case-insensitive contains).
- LazyColumn renders the station rows. When the list is empty, it shows the message "No favourites yet".
- Row actions:
  - Tap row: PlayerManager.playQueue(ctx, filtered, index) plays the entire filtered queue starting at the tapped item.
  - Favourite chip: invokes SettingsStore.toggleFavourite(ctx, station) inside a coroutine scope.
  - Chevron: opens StationDetailScreen via onOpenDetail callback.
- View-model refresh:
  - LaunchedEffect keyed by favStations triggers vm.load(favStations). This ensures stale lists are avoided after removals/additions.
  - Background task:
    - Collects IDs that look like a valid Radio Browser UUID by checking for exactly four hyphens.
    - Calls repository.stationsByUuids(uuids).
    - Merges fresh metadata where available, but preserves the locally stored stream URL to avoid losing working playback links.

```mermaid
classDiagram
  class FavouritesViewModel {
    +load(stations)
  }
  class FavouritesScreen {
    +onPlay(station)
    +onOpenDetail(station)
  }
  class SettingsStore {
    +favouriteStations(ctx)
    +favourites(ctx)
    +toggleFavourite(ctx, station)
  }
  class RadioRepository {
    +stationsByUuids(uuids)
  }

  FavouritesScreen --> FavouritesViewModel : "ui.collectAsState()"
  FavouritesScreen --> SettingsStore : "flows/toggle"
  FavouritesViewModel --> RadioRepository : "refresh metadata"
```

**Diagram sources**
- [FavouritesScreen.kt:32-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L32-L105)
- [SettingsStore.kt:58-84](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L58-L84)
- [RadioRepository.kt:124-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L124-L136)

**Section sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)

### Backup & Restore child
Export/import integrates cleanly with the Favourites stack:
- Export serializes the current favourites (full Station objects) along with recents and custom lists, using pretty-printed JSON.
- Import merges imported favourites into what already exists on device by computing favouriteKey() deduplication; no data is removed. Then the merged list is written back via setFavourites (which also removes any legacy fav_set).

```mermaid
flowchart TD
  Export["UserDataBackup.export()"] --> Snapshot["Snapshot favouriteStations(recents,customLists,darkTheme)"]
  Snapshot --> Encode["Pretty JSON encode BackupData"]
  Import["UserDataBackup.import(content)"] --> Decode["Decode BackupData"]
  Decode --> MergeFavs["Compute new favourites not already present by favouriteKey()"]
  MergeFavs --> Persist["setFavourites(existing + new); writes fav_json; removes fav_set"]
```

**Diagram sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [SettingsStore.kt:58-68](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L58-L68)

**Section sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### Programmatic add/remove (guidance)
To manipulate favourites programmatically:
- Add a favourite: call toggleFavourite(context, station). Since the operation is idempotent by favouriteKey(), adding twice leaves one entry; adding then removing yields zero.
- Remove a favourite: call toggleFavourite(context, station) again.
- Replace the entire list: use setFavourites(context, stations). This writes fav_json and removes legacy fav_set.

These calls trigger the flows, so observers (e.g., the FavouritesScreen) will re-render automatically.

**Section sources**
- [SettingsStore.kt:69-84](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L69-L84)
- [SettingsStoreTest.kt:54-76](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L54-L76)

## Dependency Analysis
Coupling points related to Favourites:
- UI depends on SettingsStore flows and invokes PlayerManager.playQueue for playback.
- View model depends on RadioRepository.stationsByUuids for optional metadata refresh.
- Backups depend on SettingsStore for reading/writing collections.

```mermaid
graph LR
  FS["FavouritesScreen"] --> SS["SettingsStore"]
  FSM["FavouritesViewModel (in screen)"] --> RR["RadioRepository"]
  FS --> PM["PlayerManager.playQueue"]
  UD["UserDataBackup"] --> SS
```

**Diagram sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [RadioRepository.kt:124-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L124-L136)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [FavouritesScreen.kt:80-105](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L80-L105)
- [RadioRepository.kt:124-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L124-L136)

## Performance Considerations
- Background refresh uses a single batched request through stationsByUuids after filtering for UUID-like ids. This reduces overfetching and keeps UI responsive by running on Dispatchers.IO.
- Preserving the locally stored stream URL avoids unnecessary re-resolution and prevents playback regressions when remote metadata differs or fails.
- Atomic edits (write fav_json, remove fav_set) minimize disk churn and keep schema consistent.

## Troubleshooting Guide
Common issues and mitigation observed in code:
- Stale list after removing an item
  - Mitigation: LaunchedEffect(favStations) drives view-model reload, which re-evaluates the UI list whenever the persisted collection changes.
- Duplicate entries appearing
  - Cause: When a station has neither UUID nor resolvable URL, it falls back through favouriteKey() to name/url; multiple identical local entries can collide on the same favouriteKey() value, causing unexpected duplicates during import/merge scenarios.
  - Guidance: Ensure stations carry a non-null id or a unique urlResolved before favoriting.
- Silent no-op when toggling
  - Cause: toggleFavourite short-circuits when favouriteKey() returns null (i.e., no id, name, resolved URL, or raw URL).
  - Expected behavior: By design; provide a valid identity field before expecting a toggle to persist.
- Legacy-only installs
  - Behavior: If fav_json is missing, decodeFavourites() returns stubbed stations from fav_set so users see existing favourites; subsequent writes complete the migration to fav_json and clear fav_set.

**Section sources**
- [SettingsStore.kt:43-84](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L43-L84)
- [Station.kt:18-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L18-L22)
- [FavouritesScreen.kt:74-94](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L74-L94)

## Conclusion
The Favourites collection is designed for durability and user continuity:
- A modern JSON schema (fav_json) stores rich Station objects, while a legacy id-only schema (fav_set) is transparently supported and cleaned up on first write.
- favouriteKey() provides a pragmatic identity that tolerates partial station data, enabling favorites for custom streams while accepting documented edge cases.
- The UI is reactive and resilient: immediate re-renders via DataStore flows, background metadata refresh without sacrificing playable URLs, and predictable queue playback.
- Backup/Restore harmonizes with these APIs to merge safely and avoid duplication.