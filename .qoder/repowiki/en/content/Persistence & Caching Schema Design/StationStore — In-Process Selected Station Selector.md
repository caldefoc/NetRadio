# StationStore — In-Process Selected Station Selector

<cite>
**Referenced Files in This Document**
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Purpose and Scope](#purpose-and-scope)
3. [Type Contract](#type-contract)
4. [Architecture Overview](#architecture-overview)
5. [Lifecycle Usage](#lifecycle-usage)
6. [Implementation Constraints](#implementation-constraints)
7. [Read and Write Usage Examples](#read-and-write-usage-examples)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)

## Introduction
`StationStore` is a lightweight, in-process selector for the currently opened station. It exists to share a `Station` value between unrelated screens where no navigation argument is used. Its purpose is narrow: expose one immutable read-only flow of the selected station and provide exactly one mutation entry point.

The object holds no I/O, performs no network calls, and does not persist data. Persistence is deliberately out of scope; it differs from favourites and recents, which are written to persistent storage elsewhere in the application.

## Purpose and Scope
| Aspect | Behavior |
|---|---|
| Ownership | Singleton Kotlin `object`, one instance per app process. |
| Storage | Current selection lives in heap memory only. Process death discards it. |
| Read access | Public immutable `StateFlow<Station?>`. |
| Write access | Single public function `select(station: Station)`. |
| Persistence | None. The selected station is not saved like favourites or recents. |
| Concurrency model | All mutations go through one entry point, making multi-screen races easy to reason about. |
| Lifecycle dependency | Tied to the host application process rather than any activity, fragment, view, or navigation state. |

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Type Contract
`StationStore` exposes three members with clearly separated responsibilities:

| Member | Kind | Runtime type | Mutation semantics |
|---|---|---|---|
| `_selected` | Private field | `MutableStateFlow<Station?>` | Holds the live selection, initialized to `null`. Accessible only within `com.netradio.app.store`. |
| `selected` | Public field | `StateFlow<Station?>` | Immutable view produced by `asStateFlow()`. Callers cannot write to it. |
| `select` | Public function | `Unit` | Overwrites `_selected.value` with the supplied non-null `Station`. This is the only allowed writer. |

Key design points:

- The internal mutable flow is package-private, so direct mutation is confined to the store module.
- External consumers receive an immutable `StateFlow`, so reads cannot be changed accidentally by other code.
- Only `select(station)` changes the stored value, keeping all writes auditable and centrally visible.

```mermaid
flowchart TD
    Caller["Caller component"] --> SelectCall["select(station)"]
    SelectCall --> InternalFlow["_selected = MutableStateFlow<Station?>"]
    InternalFlow --> FlowView["selected = StateFlow<Station?> via asStateFlow()"]
    Consumer["Consumer component"] --> FlowView
    FlowView --> Collect["collectAsState() produces current or latest non-null Station"]
```

**Diagram sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Architecture Overview
The store sits at the center of a small producer–consumer relationship:

- A screen that discovers or receives a station calls `StationStore.select(station)`.
- Any other screen reads `StationStore.selected`.
- Composable consumers observe the flow with `collectAsState()` so they react when a later write occurs.
- Because the flow is observed reactively, navigating away from the source screen keeps the value alive until another component writes again.

```mermaid
graph LR
    Store["StationStore"]
    Producer["Station list screen"]
    ConsumerA["Station detail screen"]
    ConsumerB["Another screen reading selection"]
    Flow["Immutable StateFlow<Station?>"]
    Mutator["select(Station)"]

    Producer --> Mutator
    Mutator --> Store
    Store --> Flow
    Flow --> ConsumerA
    Flow --> ConsumerB
```

**Diagram sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Lifecycle Usage
### Selecting a Station
When a user chooses a station, the originating screen should call the single public mutator:

1. Obtain the chosen `Station`.
2. Call `StationStore.select(station)`.
3. Rely on downstream components observing `selected` instead of pushing the value through navigation arguments unless needed.

The value then becomes available to every active observer of `StationStore.selected`.

### Reading the Selection
Composables should collect the public flow and let Jetpack Compose manage lifecycle:

1. Collect `StationStore.selected` using `collectAsState()`.
2. Use the emitted `Station?`.
3. Guard against `null` before accessing fields such as `name`, `url`, or `favicon`.

The existing detail screen demonstrates this pattern: it collects `StationStore.selected`, converts it to a local variable, and returns early if the value is still `null`. That early return prevents a composition crash while still honoring later emission once another screen has selected a station.

```mermaid
sequenceDiagram
    participant List as "List Screen"
    participant Store as "StationStore"
    participant Detail as "Detail Screen"
    participant Flow as "selected StateFlow"

    List->>Store: select(station)
    Store->>Flow: overwrite value with station
    Detail->>Flow: collectAsState()
    Flow-->>Detail: null initially, then station
    Note over Detail: On null, render nothing or a safe default.<br/>On non-null, display station details.
```

**Diagram sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [StationDetailScreen.kt:24-34](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L24-L34)
- [NetRadioApp.kt:61-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L61-L145)

## Implementation Constraints
### Memory and persistence
The selected station is stored only in process heap memory. If the Android process dies, the selected value is gone. This is intentional: `StationStore` is not responsible for preserving user choices across restarts. Persisted concerns such as favourites and recents belong elsewhere.

### Single writer rule
Only `select(station)` can change the stored selection. No other exported member writes to the internal `MutableStateFlow`. Consumers must not use reflection or internal package access to mutate the value. This constraint makes race conditions across screens predictable because every write originates from one function.

### Null handling
The initial and reset value is `null`. Screens may be composed before any call to `select`. Consumers must therefore treat the collected value as nullable. A typical guard is to return early from a composable body when the value is `null`, rather than forcing unwrapping.

### Recreation behavior
Holding a static or long-lived reference to the underlying flow without collecting it will not update your UI after later calls to `select`. Always keep the `StateFlow` observation inside a Composable or coroutine scope bound to the relevant lifecycle.

## Read and Write Usage Examples
This section describes usage patterns rather than embedding implementation details.

### Write usage
- From a list or search screen, take the clicked `Station`.
- Call `StationStore.select(station)`.
- Optionally navigate to the detail screen afterward, passing an action that plays the same station.

The selected value remains available after navigation because the store survives screen transitions.

### Read usage
In a composable:

1. Collect `StationStore.selected` with `collectAsState()`.
2. Assign the resulting nullable `Station?` to a local variable.
3. Return early if the variable is `null`.
4. Access `name`, `urlResolved`, `country`, `tags`, `bitrate`, `codec`, and similar fields only after the null check.

The detail screen follows this structure and uses the collected station to display metadata, start playback, toggle favourites, and build share content.

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [StationDetailScreen.kt:24-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L24-L78)

## Troubleshooting Guide
| Symptom | Likely cause | Resolution |
|---|---|---|
| Detail screen renders nothing immediately | `StationStore.selected` was `null` when first collected | Guard against `null`. The value may arrive later when another screen calls `select`. |
| Detail screen crashes on missing station | Direct or forced unwrapping of `null` | Keep the null check around the whole station-dependent UI body. |
| Screen does not update after selecting another station | Reference captured without observing the flow | Observe `selected` with `collectAsState()` inside the affected Composable. |
| Value disappears after app restart | Default process-heap-only lifecycle of the store | Treat the selected station as transient. Persist only deliberate user choices elsewhere. |
| Unexpected concurrent writes | Multiple callers modifying state outside `select` | Keep all mutations through `StationStore.select(station)` only. |
| Navigation argument mismatch | Relying on the wrong channel for shared state | Use `StationStore` only when no dedicated navigation argument exists. Prefer routing arguments for values that also describe destination identity. |

[No sources needed since this table summarizes behavioral guidance]

## Conclusion
`StationStore` is intentionally minimal. Its responsibility is to hold one in-process `Station?` and expose a safely wrapped, immutable read plus exactly one write. Observers react through `collectAsState()`, which allows multiple unrelated screens to remain consistent even after navigation.

The trade-off is explicit: the selector is not persisted. Developers should treat its value as transient during the lifetime of the current process, guard against `null` results, and always observe the flow rather than rely on a stale reference. For durable user selections, the application already provides separate persistence mechanisms such as favourites and recents.

[No sources needed since this section summarizes previously documented behavior]