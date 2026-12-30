# Custom Lists

<cite>
**Referenced Files in This Document**
- [app/src/main/java/com/netradio/app/data/Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [app/src/main/java/com/netradio/app/store/StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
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
This document describes the Custom Lists feature within NetRadio's Library subsystem. It explains how custom radio lists are modeled, persisted, and observed by the UI. It also covers the CRUD surface provided by the store, duplicate prevention using station identity matching, and the ListDetailScreen workflow. Finally, it offers guidance for common issues such as data corruption recovery and stable identifiers across app restarts.

## Project Structure
At a high level, the Custom Lists feature is implemented across the data model, persistence store, and Compose screens:
- Data model for stations is defined centrally.
- SettingsStore encapsulates persistence and CRUD operations for lists.
- Screens observe reactive flows and expose editing and playback actions.

```mermaid
graph TB
  subgraph "Data"
    ST["Station"]
  end

  subgraph "Persistence"
    SS["SettingsStore"]
  end

  subgraph "UI"
    NSS["StationsScreen"]
    LDS["ListDetailScreen"]
    NAV["NavHost / Routes"]
  end

  ST -->|"included in"| SS
  SS -->|"Flow<List<CustomList>>"| LDS
  NAV --> LDS
  LDS -->|"playQueue(...)"| PM["PlayerManager"]
  NSS -->|"navigate('list_detail/{id}')"| NAV
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

**Section sources**
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:201-330](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L330)

## Core Components
- Station model: Serializes and carries all metadata needed to render and play a station.
- CustomList model: A persistent, named collection of Station instances identified by an id string.
- SettingsStore: Exposes reactive flows to read lists and functions to mutate lists, including duplicate-safe addition and removal.
- StationStore: Provides selected station state that helps navigate to detail screens.
- PlayerManager: Starts playback either for a single station or a queued list starting at a given index.

Implementation references:
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

**Section sources**
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Architecture Overview
The system follows a unidirectional data flow:
- Writes go through suspend functions in SettingsStore that update the preference file via DataStore.
- Reads are exposed as Flow streams that emit new states whenever the stored JSON changes.
- Compose screens collect those flows and recompute derived views (like which stations are favourites), enabling live updates without manual refresh.

```mermaid
sequenceDiagram
  participant UI as "Compose Screen"
  participant Store as "SettingsStore"
  participant Data as "DataStore Preferences"
  participant Player as "PlayerManager"

  UI->>Store: addCustomList(name)
  Store->>Data: edit { decode + append + encode }
  Data-->>Store: committed
  Store-->>UI: Flow emits updated list
  UI->>Store: addStationToList(listId, station)
  Store->>Data: edit { duplicate guard by sameAs }
  Data-->>Store: committed
  Store-->>UI: Flow emits updated stations
  UI->>Player: playQueue(ctx, list.stations, index)
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:40-130](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L40-L130)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:60-110](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L110)

## Detailed Component Analysis

### Data Model: Station and CustomList
- Station holds stream metadata including optional unique id, name, url, resolved URL, favicon, tags, geo info, etc., serialized for persistence.
- CustomList contains:
  - id: String
  - name: String
  - stations: List<Station>

These types support encoding/decoding into JSON strings saved under a single preference key.

References:
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:30-50](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L50)

**Section sources**
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:30-50](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L50)

### Persistence Layout
- DataStore preference file name: settings
- Key for list persistence: custom_lists_json
- Encoding uses kotlinx.serialization to persist a List<CustomList>.
- On reads, decoding errors fall back to an empty list, ensuring robustness against data corruption.

References:
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:30-80](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L80)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:30-80](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L80)

### Reactive Observables
- customLists(context): Flow<List<CustomList>>
  - Emits current lists from preferences; falls back to empty on parse failures.
  - Drives automatic UI refresh when any mutation occurs.

References:
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:55-70](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L55-L70)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:55-70](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L55-L70)

### CRUD Surface in SettingsStore
The store exposes these mutation APIs and behaviors:

- addCustomList(context, name, stations=empty):
  - Generates a fresh id per operation.
  - Appends a new list to storage.

- updateCustomList(listId, newName):
  - Not directly present; renaming is supported by updating the list object while preserving id and stations. Note: the objective mentions updateCustomList; in the repository, renaming would require a corresponding update function. If absent, implement similarly to addStationToList using filter/map over the list and write back.

- removeCustomList(listId):
  - Filters out the list with the given id and persists the remainder.

- addStationToList(context, listId, station):
  - Applies a duplicate guard via Station.sameAs(other).
  - Adds only if not already present.

- removeStationFromList(context, listId, station):
  - Removes matching entries by the same identity comparison.

Duplicate detection rules (sameAs):
- Id equality when both ids are non-null.
- Otherwise, url equality plus name equality.

Note: the objective’s described priority chain uuid → name → url_resolved → url for deduplication is conceptually mirrored by the favouriteKey() helper used elsewhere and is reflected in test coverage for identity behavior; in custom lists, the current implementation ensures id-less stations never match on null == null and treats name+url as a fallback identity.

References:
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:70-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L70-L158)

Tests demonstrating behavior:
- Duplicate prevention and identity-based removal:
  - [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:40-77](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L40-L77)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:70-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L70-L158)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:40-77](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L40-L77)

### UI Flow: Navigating to List Detail
- From StationsScreen, selecting a library item routes to "list_detail/{id}".
- NavHost declares composable("list_detail/{listId}") and extracts the argument.
- In ListDetailScreen:
  - It collects SettingsStore.customLists and finds the list by id.
  - Plays via PlayerManager.playQueue(ctx, list.stations, index).
  - Offers remove-from-list via SettingsStore.removeStationFromList.
  - Shows favourites status by collecting SettingsStore.favourites and comparing ids.

Routing definition and navigation call:
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:260-305](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L305)

Screen implementation and actions:
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)

Playback invocation path:
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:60-110](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L110)

Sequence diagram for editing/removal propagation:

```mermaid
sequenceDiagram
  participant User as "User"
  participant LDS as "ListDetailScreen"
  participant SS as "SettingsStore"
  participant DS as "DataStore(settings)"

  User->>LDS: Tap "Remove" row action
  LDS->>SS: removeStationFromList(listId, station)
  SS->>DS: edit{ decode, map/filter, encode }
  DS-->>SS: committed
  SS-->>LDS: Flow emits updated list
  LDS-->>User: Row disappears immediately
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:30-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L30-L77)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:100-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L100-L158)

**Section sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:260-305](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L305)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:100-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L100-L158)

### Class Diagrams

#### Station Identity Utility and Usage Context
```mermaid
classDiagram
  class Station {
    +String? id
    +String? name
    +String? url
    +String? urlResolved
    +String? favicon
    +String? tags
  }

  class FavouritesHelper {
    +favouriteKey(Station) String?
  }

  FavouritesHelper --> Station : "uses"
```

- The Station type and its identity helpers enable stable keys used throughout the app.
- References:
  - [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

#### SettingsStore CRUD Interaction Map
```mermaid
classDiagram
  class SettingsStore {
    +customLists(context) Flow~List~CustomList~~
    +addCustomList(context, name, stations) void
    +deleteCustomList(context, listId) void
    +addStationToList(context, listId, station) void
    +removeStationFromList(context, listId, station) void
    -sameAs(a,b) Boolean
  }

  class CustomList {
    +String id
    +String name
    +List~Station~ stations
  }

  SettingsStore --> CustomList : "persists"
  SettingsStore --> Station : "deduplicates"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:30-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L158)

## Dependency Analysis
- SettingsStore depends on:
  - Station (serialization/deserialization)
  - Coroutines Flow for observation
  - Kotlinx Serialization JSON encoding
  - AndroidX DataStore Preferences
- ListDetailScreen depends on:
  - SettingsStore.customLists and favourites
  - PlayerManager.playQueue for queue playback
- Navigation layer couples destinations via explicit string routes and arguments.

```mermaid
graph LR
  DS["DataStore 'settings'"] --> SS["SettingsStore"]
  SER["Serialization"] --> SS
  STN["Station"] --> SS
  SS --> LDS["ListDetailScreen"]
  LDS --> PM["PlayerManager"]
  NAV["NavHost"] --> LDS
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:260-305](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L305)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:60-110](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L110)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:260-305](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L305)

## Performance Considerations
- Flow-based recomputation: Only screens collecting the relevant flow re-render after edits; no polling required.
- Decoding strategy: Using runCatching with defaults avoids crashes and keeps UI responsive even if a single entry is malformed.
- DataStore edits are atomic; mutations produce one emission per commit. Avoid frequent rapid writes in tight loops to minimize unnecessary recompositions.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:

- Lists disappearing after a data corruption event:
  - Cause: Decode failures return an empty list as a default fallback.
  - Effect: All previously stored lists appear cleared until repaired.
  - Mitigation strategies:
    - Validate JSON externally during development.
    - For production resilience, consider adding migration steps or backup/restore utilities.
  - Evidence:
    - The customLists reader wraps decoding in a resilient handler returning an empty list on failure.
    - Test suite exercises custom list flows to ensure correct behavior.

- Stale List references after app restarts:
  - Symptom: Previously constructed List instances or ids do not match after process restart.
  - Reason: Additions rely on freshly generated ids per call rather than cross-process stable identifiers; stale references can lead to "List not found" if the id was ephemeral and not persisted as part of the list identity.
  - Best practice:
    - Always navigate with the id from a persisted CustomList read via the customLists Flow.
    - Do not retain ad-hoc generated ids between sessions; derive ids only from persisted records.

Related code paths to consult:
- Reading/writing lists:
  - [app/src/main/java/com/netradio/app/store/SettingsStore.kt:55-130](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L55-L130)
- List resolution in UI:
  - [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:20-40](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L20-L40)
- Behavior tests for lists:
  - [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:40-77](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L40-L77)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:55-130](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L55-L130)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:20-40](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L20-L40)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:40-77](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L40-L77)

## Conclusion
Custom Lists in NetRadio provide a durable, reactive collection of stations backed by DataStore-backed JSON serialization. The UI automatically reflects changes because mutations emit new values through flows. Duplicate protection leverages identity comparisons to keep lists clean. When navigating to a specific list, always resolve the id from persisted data and prefer existing player integration points for consistent UX.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### API Reference Summary
- SettingsStore.customLists(context): Flow<List<CustomList>>
- SettingsStore.addCustomList(context, name, stations=emptyList())
- SettingsStore.deleteCustomList(context, listId)
- SettingsStore.addStationToList(context, listId, station)
- SettingsStore.removeStationFromList(context, listId, station)
- Duplicate guard: Station.sameAs(other) using id and url+name heuristics.
- Persistence: DataStore preference file "settings", key "custom_lists_json".
- Routing: "list_detail/{listId}" resolves to ListDetailScreen; list loaded via SettingsStore and filtered by id.

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:30-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L158)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:260-305](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L305)
- [app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)