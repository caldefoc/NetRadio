# Navigation Graph, Routes & Deep Links

<cite>
**Referenced Files in This Document **
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [strings.xml](file://app/src/main/res/values/strings.xml)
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

This document describes the declarative navigation layer implemented by `NetRadioApp` — the composable that owns the `NavHost`, the bottom navigation bar, and the dynamic `TopAppBar` title. Everything a user sees when switching tabs, drilling into a list or tag, and opening a station detail page is orchestrated from this single file.

The design philosophy is that `RootDestination` is the *single source of truth* for the bottom-bar tabs: each entry carries both its navigation route string and its string resource (`labelRes`). The toolbar also consults the same enum to resolve titles for root-level tabs, while nested routes use hard-coded branches.

A key behavioral detail is that not every tab behaves the same. Clicking `Stations` resets the back stack so the main stations list is always shown fresh, whereas all other tabs preserve scroll position, search query, and deep-back state by retaining navigation state across clicks.

[No sources needed since this section provides an introduction without analyzing specific files]

## Project Structure

The navigation layer lives entirely in `app/src/main/java/com/netradio/app/ui/NetRadioApp.kt`. Supporting types used during navigation are in the same package: `MainActivity.kt` (the Compose host), `StationStore.kt` (shared selection state passed between screens instead of URL arguments), and `strings.xml` (string resources referenced via `R.string.*`).

```mermaid
graph TB
    subgraph "Navigation Host"
        MR["MainActivity<br/>setContent"]
        NRA["NetRadioApp<br/>NavHost + BottomBar + TopAppBar"]
        RH["RootDestination<br/>enum"]
    end

    subgraph "Bottom-Bar Tabs (6)"
        RNP["now_playing<br/>NowPlayingScreen"]
        RS["stations<br/>StationsScreen"]
        RSC["search<br/>SearchScreen"]
        RF["favourites_root<br/>FavouritesScreen"]
        RC["recents_root<br/>RecentsScreen"]
        RT["settings<br/>SettingsScreen"]
    end

    subgraph "Nested Non-Root Routes (10)"
        NP["popular"]
        CO["country"]
        GE["genres"]
        TG["tag/{tag}"]
        FV["favourites"]
        RE["recents"]
        AU["add_by_url"]
        SD["station_detail"]
        LD["list_detail/{listId}"]
    end

    MR --> NRA
    NRA --> RH
    NRA --> RNP
    NRA --> RS
    NRA --> RSC
    NRA --> RF
    NRA --> RC
    NRA --> RT
    RS --> NP
    RS --> CO
    RS --> GE
    RS --> FV
    RS --> RE
    RS --> AU
    GE --> TG
    RT --> LD
    RNP --> SD
    RSC --> SD
    RS --> SD
    RF --> SD
    RC --> SD
    LD --> SD
```

**Diagram sources **
- [NetRadioApp.kt:88-438](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L88-L438)

**Section sources**
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)

## Core Components

### RootDestination enum

`RootDestination` declares six bottom-bar destinations. Each entry is constructed with two parameters:

| Enum Entry | `route` String | `labelRes` (string resource) | Renders | Belongs in Bottom Bar? |
| --- | --- | --- | --- | --- |
| `NowPlaying` | `now_playing` | `R.string.nav_now_playing` | `NowPlayingScreen` | Yes |
| `Stations` | `stations` | `R.string.nav_stations` | `StationsScreen` | Yes |
| `Search` | `search` | `R.string.nav_search` | `SearchScreen` | Yes |
| `Favourites` | `favourites_root` | `R.string.nav_favourites` | `FavouritesScreen` | Yes |
| `Recents` | `recents_root` | `R.string.nav_recents` | `RecentsScreen` | Yes |
| `Settings` | `settings` | `R.string.nav_settings` | `SettingsScreen` | Yes |

The `route` values `favourites_root` and `recents_root` deliberately differ from the nested non-root routes `favourites` and `recents`. This separation means the toolbar resolver can distinguish "I am at the root favourites tab" from "I navigated here from Stations > Favourites", which matters for title resolution.

The `destinations` list inside `NetRadioApp` mirrors the enum exactly, so there is only one place to add a new tab.

**Section sources**
- [NetRadioApp.kt:88-125](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L88-L125)
- [strings.xml:1-12](file://app/src/main/res/values/strings.xml#L1-L12)

### NavHost and start destination

The `NavHost` is configured with `startDestination = RootDestination.NowPlaying.route`, so the app always lands on the Now Playing screen first. The `Scaffold.padding` from the bottom bar and top bar is passed through via `Modifier.padding(padding)`.

Because no `deepLinks` block is declared anywhere in this `NavHost`, the application does **not** currently support direct deep links. If deep-link support were added later, it would require:

1. Adding a `<data android:scheme="netradio" android:host="detail" android:pathPrefix="/station" />` intent filter in `AndroidManifest.xml` for `MainActivity`.
2. Declaring a corresponding `composable(...)` route (e.g. `"detail/{id}"`) with a `deepLink` builder argument.
3. Wiring the incoming intent in `MainActivity.onCreate` using `intent.data?.takeIf { it.scheme == "netradio" } ?: Uri.EMPTY` and passing it to a `NavHost.startDeepLink`/launch parameter.

None of these exist today, so any comment about deep-link intent handling is documented as explicitly absent.

**Section sources**
- [NetRadioApp.kt:355-438](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L355-L438)
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)

### Route table

Every route registered in the `NavHost` is summarized below. Note that several destinations are registered twice under different names (for example `favourites` and `recents` appear both as root tabs and as nested routes); both map to the same composables.

| Route Pattern | Rendered Composable | Arguments | Bottom Bar? |
| --- | --- | --- | --- |
| `now_playing` | `NowPlayingScreen` | none (uses `StationStore.select`) | Yes |
| `stations` | `StationsScreen` | none | Yes |
| `search` | `SearchScreen` | none (uses `StationStore.select`) | Yes |
| `favourites_root` | `FavouritesScreen` | none | Yes |
| `recents_root` | `RecentsScreen` | none | Yes |
| `settings` | `SettingsScreen` | none (provides `onOpenList`) | Yes |
| `popular` | `PopularStationsScreen` | none | No |
| `country` | `CountryStationsScreen` | none | No |
| `genres` | `GenresScreen` | none (provides `onSelect` → `tag/{tag}`) | No |
| `tag/{tag}` | `TagStationsScreen` | `tag` | No |
| `favourites` | `FavouritesScreen` | none | No |
| `recents` | `RecentsScreen` | none | No |
| `add_by_url` | `AddByUrlScreen` | none | No |
| `station_detail` | `StationDetailScreen` | none (uses `StationStore.select`) | No |
| `list_detail/{listId}` | `ListDetailScreen` | `listId` | No |

Two distinct patterns for data sharing appear here:

- **Shared state pattern**: `StationStore.select(station)` is called before navigating to `station_detail`. The detail screen consumes `StationStore.selected` rather than reading a URL argument.
- **Path argument pattern**: `list_detail/{listId}` and `tag/{tag}` pass real path segments read from `backStackEntry.arguments.getString(...)`.

**Section sources**
- [NetRadioApp.kt:355-438](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L355-L438)

## Architecture Overview

The navigation architecture follows a clean three-layer model:

1. **Declaration layer** — `RootDestination` and the `destinations` list declare what exists.
2. **Orchestration layer** — `NetRadioApp` builds the `Scaffold` with `TopAppBar`, `NavigationBar`, and `NavHost`. It owns click handlers, label/title resolution, and state retention policy.
3. **State layer** — `StationStore` is a process-wide singleton `object` holding the currently selected `Station` as a `StateFlow`, enabling cross-screen communication without polluting URLs.

```mermaid
classDiagram
    class RootDestination {
        +String route
        +int labelRes
    }
    class NetRadioApp {
        +destinations : List~RootDestination~
        +navController
        +resolveTitle(destination) String
    }
    class StationStore {
        -MutableStateFlow~Station?~ _selected
        +StateFlow~Station?~ selected
        +select(station) void
    }
    class NavHost {
        +startDestination
        +composable(route, content)
    }
    class NavDestination {
        +hierarchy
        +route
        +arguments
    }

    NetRadioApp --> RootDestination : "reads"
    NetRadioApp --> NavHost : "owns"
    NetRadioApp --> StationStore : "select()/read"
    NavHost --> NavDestination : "builds entries"
    NavDestination --> RootDestination : "matches hierarchy"
```

**Diagram sources **
- [NetRadioApp.kt:88-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L88-L444)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Detailed Component Analysis

### Tab click behaviour and state retention strategy

The bottom bar iterates over `destinations` and renders a `NavigationBarItem` per entry. The `onClick` handler implements two strategies:

- **`Stations`**: uses `popUpTo(navController.graph.findStartDestination().id) { saveState = false }`, `launchSingleTop = true`, and `restoreState = false`. This clears any accumulated sub-navigation history and starts fresh, guaranteeing the user always lands on the stations main list.
- **All other tabs**: use `popUpTo(...){ saveState = true }`, `launchSingleTop = true`, and `restoreState = true`. Scroll position, search queries, and other composition state survive repeated clicks on the same tab.

The choice of strategy is intentional. A user returning to the home stations view should see a clean slate; a user returning to now playing, search, favourites, recents, or settings should resume exactly where they left off.

```mermaid
flowchart TD
    Start(["NavigationBarItem.onClick"]) --> WhichTab{"dest == RootDestination.Stations?"}
    WhichTab -->|Yes| ClearStack["popUpTo(start).saveState=false<br/>launchSingleTop=true<br/>restoreState=false"]
    WhichTab -->|No| KeepState["popUpTo(start).saveState=true<br/>launchSingleTop=true<br/>restoreState=true"]
    ClearStack --> Navigate["navController.navigate(dest.route)"]
    KeepState --> Navigate
    Navigate --> End(["Back stack updated"])
```

**Diagram sources **
- [NetRadioApp.kt:276-310](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L276-L310)

#### Why `launchSingleTop = true` matters

`launchSingleTop` prevents duplicate back-stack entries for the same route. Without it, navigating to `now_playing` from the now-playing screen again would push a second identical entry onto the back stack, causing `Back` navigation to visit a stale (often empty or reconstructed) instance of the screen. With it, the existing entry is reused, so no extra frame is composed and no duplicated state object appears.

When it is omitted, the symptom is typically a visible "jump" or a flicker on `Back` because the system unwinds through a second, fresh instance rather than returning to the live one.

**Section sources**
- [NetRadioApp.kt:276-310](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L276-L310)

### Shared-state pattern for station detail navigation

Three entry points navigate to `station_detail`: `NowPlayingScreen`, `SearchScreen`, and any list screen (`StationsScreen`, `FavouritesScreen`, `RecentsScreen`, `ListDetailScreen`). All of them follow the same two-step sequence:

1. Call `StationStore.select(station)` to publish the chosen station into process-wide state.
2. Call `navController.navigate("station_detail")` with **no arguments**.

`StationStore` is a Kotlin `object` exposing a `MutableStateFlow<Station?>` and a `select(station)` mutator, making it ideal for lightweight, globally observable selection state. The detail screen reads `StationStore.selected` rather than parsing `arguments`.

```mermaid
sequenceDiagram
    participant Screen as "Source Screen"
    participant Store as "StationStore"
    participant NC as "NavController"
    participant Detail as "StationDetailScreen"

    Screen->>Store: select(station)
    Store-->>Screen: StateFlow updated
    Screen->>NC: navigate("station_detail")
    NC->>NC: find matching composable
    NC->>Detail: compose with no args
    Detail->>Store: collect selected
    Store-->>Detail: current station
```

**Diagram sources **
- [NetRadioApp.kt:360-373](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L373)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

**Section sources**
- [NetRadioApp.kt:360-373](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L373)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

### Path argument pattern and URLEncoder round-trip

Two routes carry path segments that must be decoded on the receiver side:

- `list_detail/{listId}` is reached from `SettingsScreen.onOpenList(listId)` via `navController.navigate("list_detail/$listId")`. The receiver reads `backStackEntry.arguments?.getString("listId")`.
- `tag/{tag}` is reached from `GenresScreen.onSelect(tag)` via `URLEncoder.encode(tag, StandardCharsets.UTF_8)`. The receiver decodes with `URLDecoder.decode(tag, "UTF-8")`.

The encode/decode pair is required because URI path segments cannot contain arbitrary characters (spaces, `&`, `+`, etc.). Encoding at the call site and decoding at the receive site ensures a correct round-trip even for multi-word genres.

```mermaid
sequenceDiagram
    participant Genres as "GenresScreen"
    participant Nav as "NavController"
    participant Tag as "TagStationsScreen"

    Genres->>Gen: URLEncoder.encode(tag, UTF-8)
    Gen->>Nav: navigate("tag/" + encoded)
    Nav->>Tag: compose backStackEntry
    Tag->>Nav: backStackEntry.arguments.getString("tag")
    Nav-->>Tag: raw encoded value
    Tag->>Tag: URLDecoder.decode(value, UTF-8)
    Tag-->>User: original genre text
```

**Diagram sources **
- [NetRadioApp.kt:396-413](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L396-L413)

**Section sources**
- [NetRadioApp.kt:386-394](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L386-L394)
- [NetRadioApp.kt:396-413](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L396-L413)

### TopAppBar dynamic title resolution

The `TopAppBar` computes its title in a single `when` block keyed on `currentDestination?.route`. The logic order is important and must be preserved:

1. **Known root routes**: maps `now_playing` to `R.string.title_now_playing`.
2. **Known non-root routes**: maps `popular`, `country`, `genres`, `favourites`, `recents`, `add_by_url`, `station_detail`, `list_detail/{listId}`, and `tag/{tag}` to human-readable labels. For `tag/{tag}`, the route segment is decoded with `URLDecoder.decode` before display.
3. **Fallback**: if none of the above matches, it resolves the label via `currentLabelRes`, which was previously computed by walking the back-stack entry's `hierarchy` against `RootDestination` values.

The fallback is powered by the private extension function `NavDestination?.isTopDestinationInHierarchy(destination)`, which checks whether `destination.route` exists anywhere in `this.hierarchy`. Because `hierarchy` reflects the full stack (including nested routes pushed on top of a root tab), a destination like `list_detail/{listId}` sitting atop `favourites_root` correctly resolves to the `favourites` tab label.

```mermaid
flowchart TD
    Start(["TopAppBar title computation"]) --> Entry["backStackEntry.destination"]
    Entry --> Route{"route matches known branch?"}
    Route -->|now_playing| TNP["title_now_playing"]
    Route -->|popular/country/genres/favourites/recents/add_by_url/station_detail/list_detail/{listId}| Fixed["Hard-coded string"]
    Route -->|tag/{tag}| Decode["URLDecoder.decode(routeSegment)"]
    Route -->|no match| Hierarchy["Scan hierarchy for RootDestination<br/>and read labelRes"]
    Hierarchy --> Fallback["stringResource(labelRes)"]
    TNP --> Render["TopAppBar title"]
    Fixed --> Render
    Decode --> Render
    Fallback --> Render
```

**Diagram sources **
- [NetRadioApp.kt:126-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L126-L200)
- [NetRadioApp.kt:442-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L442-L444)

#### Extending the toolbar

Adding a new nested route requires updating **two places**:

- The `when` block in the toolbar title resolver so the route maps to a readable title.
- The `RootDestination` enum **only if** the new route should also appear as a bottom-bar tab. Omitting the enum update will leave the toolbar showing `nav_now_playing` for that tab.

**Section sources**
- [NetRadioApp.kt:126-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L126-L200)
- [NetRadioApp.kt:442-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L442-L444)
- [strings.xml:3-9](file://app/src/main/res/values/strings.xml#L3-L9)

### End-to-end recipe for adding a seventh tab

To add a new seventh tab destination without breaking anything, follow these steps in order:

1. **Extend `RootDestination`** — Add a new constructor entry with a stable `route` string (must not collide with existing nested routes such as `popular`, `country`, `genres`, `tag/{tag}`, `favourites`, `recents`, `add_by_url`, `station_detail`, `list_detail/{listId}`) and a new `R.string.*` resource name plus a corresponding `<string>` entry in `strings.xml`.
2. **Register a `NavigationBarItem` icon branch** — Inside the `NavigationBarItem`'s `icon = when (dest) { ... }` expression, add a case for the new `RootDestination` value pointing at a Material `Icons.Filled.*`.
3. **Register a `composable(...)` node in `NavHost`** — Add a `composable(RootDestination.NewTab.route)` block that composes the target screen and wires `onPlay` to navigate back to `RootDestination.NowPlaying.route`. Use `StationStore.select(station)` + `navigate("station_detail")` if the screen needs to open a station detail.
4. **Handle the case in the toolbar `when`** — Either add an explicit branch mapping the new route to a localized string, or rely on the `else` branch so the enum's `labelRes` is displayed automatically. Prefer an explicit branch when the route differs from the enum `route`.
5. **Choose the correct `saveState` / `restoreState` strategy** — For a tab that must always reset (like `Stations`), use `popUpTo(start).saveState = false` with `restoreState = false`. For a tab that should remember its position and filters, use `saveState = true` with `restoreState = true`. Both should keep `launchSingleTop = true`.
6. **Update `Destinations` list** — Confirm the new entry is present in the `destinations` list so it is rendered by `forEach`.

```mermaid
flowchart TD
    Step1["1. Extend RootDestination<br/>with route + labelRes"] --> Step2["2. Add NavigationBarItem icon branch"]
    Step2 --> Step3["3. Register NavHost composable(...)"]
    Step3 --> Step4["4. Handle toolbar when<br/>or fall back to labelRes"]
    Step4 --> Step5{"Reset-on-click?"}
    Step5 -->|Yes| Reset["saveState=false<br/>restoreState=false"]
    Step5 -->|No| Preserve["saveState=true<br/>restoreState=true"]
    Reset --> Step6["6. Ensure item is in destinations list"]
    Preserve --> Step6
    Step6 --> Done(["Seventh tab ready"])
```

[No diagram sources needed since this diagram shows a conceptual recipe, not actual code structure]

**Section sources**
- [NetRadioApp.kt:88-125](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L88-L125)
- [NetRadioApp.kt:276-310](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L276-L310)
- [NetRadioApp.kt:355-438](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L355-L438)
- [strings.xml:3-9](file://app/src/main/res/values/strings.xml#L3-L9)

## Dependency Analysis

The navigation graph has no circular dependencies because all edges are directional: root tabs own the layout and drive navigation, while leaf screens only emit callbacks upward.

```mermaid
graph LR
    Root["RootDestination"] --> Dest["destinations list"]
    Dest --> Bar["NavigationBar"]
    Dest --> Host["NavHost"]
    Host --> Screens["Screen Composables"]
    Screens --> Store["StationStore"]
    Screens --> Host
    Screens -.callback .-> Bar
```

**Diagram sources **
- [NetRadioApp.kt:88-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L88-L444)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

Notable coupling facts:

- `NetRadioApp` imports many screen composables directly; any new screen must be imported alongside its registration.
- `StationStore` is the only cross-screen dependency: it decouples `station_detail` from its caller by removing the need for URL arguments.
- The toolbar `when` block is the tightest coupling to route strings; changing a route literal requires editing it in two places (toolbar `when` and the `composable(...)` declaration) unless it remains a root tab.

**Section sources**
- [NetRadioApp.kt:1-86](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L86)
- [NetRadioApp.kt:126-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L126-L200)

## Performance Considerations

- **`launchSingleTop = true`** avoids composing duplicate instances of a destination, saving recomposition and stream subscriptions on every tab switch.
- **`popUpTo(...).saveState = true`** preserves large lists (e.g. `CountriesStationsScreen`, `GenresScreen`, `RecentsScreen`) in memory so scrolling back restores position without re-fetching. Only `Stations` opts out, accepting a small cost for predictable behavior.
- **Toolbar `firstOrNull` scan** runs over all six destinations on every back-stack change; this is negligible for six items but would warrant memoization if the bottom bar grew significantly.
- **`URLDecoder.decode`** inside the toolbar recomposition is guarded by a `try/catch` and runs only for the `tag/{tag}` route, so its overhead is bounded and safe.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely Cause | Fix |
| --- | --- | --- |
| Duplicate stack entry and screen flicker on `Back` | `launchSingleTop = false` or omitted | Set `launchSingleTop = true` in every `navController.navigate {...}` |
| Repeated `Stations` clicks drill deeper instead of resetting | Missing `popUpTo(...){ saveState = false }` / `restoreState = false` | Apply the `Stations` branch exclusively |
| Toolbar shows `Now Playing` for a new nested tab | Toolbar `when` has no branch, and `hierarchy` did not match a root tab | Add an explicit branch or ensure the route belongs to a root `RootDestination` |
| Genre name appears as `%C3%A4` or `+` in title | Missing `URLDecoder.decode` on decode path | Mirror the encode in `GenresScreen` with `URLDecoder.decode` |
| `list_detail/{listId}` shows an empty list | `listId` not extracted from `arguments` | Read `backStackEntry.arguments?.getString("listId")` |
| New tab not clickable | Missing from `destinations` list | Add the enum entry to `destinations` |
| `StationDetailScreen` opens but displays nothing | Forgot `StationStore.select(station)` before navigating | Call `StationStore.select(station)` then `navigate("station_detail")` |

**Section sources**
- [NetRadioApp.kt:126-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L126-L200)
- [NetRadioApp.kt:276-310](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L276-L310)
- [NetRadioApp.kt:360-373](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L373)
- [NetRadioApp.kt:396-413](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L396-L413)

## Conclusion

`NetRadioApp` centralizes the entire navigation contract in one composable. `RootDestination` and the `destinations` list are the authoritative declarations for the bottom bar, `NavHost` binds them to concrete composables, and the toolbar's hierarchical lookup keeps titles consistent across nested stacks. Two data-passing styles coexist cleanly: shared global state via `StationStore` for the station detail flow, and explicit path arguments for `list_detail/{listId}` and `tag/{tag}`. The `Stations` tab intentionally resets state on every click, while all other tabs preserve it — a deliberate trade-off between freshness and continuity. Any future seventh tab must be added consistently across the enum, the icon `when`, the `NavHost` node, the toolbar `when`, and the state-retention strategy.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Complete route catalogue with callers

| Route | Defined In | Called From |
| --- | --- | --- |
| `now_playing` | `NavHost` | `SearchScreen.onPlay`, `FavouritesScreen.onPlay`, `RecentsScreen.onPlay`, `ListDetailScreen.onPlay`, `PopularStationsScreen.onPlay`, `CountryStationsScreen.onPlay`, `GenresScreen.onSelect`, `AddByUrlScreen.onPlay`, `StationDetailScreen.onPlay` |
| `stations` | `NavHost` | Bottom bar |
| `search` | `NavHost` | Bottom bar |
| `favourites_root` | `NavHost` | Bottom bar |
| `recents_root` | `NavHost` | Bottom bar |
| `settings` | `NavHost` | Bottom bar |
| `popular` | `NavHost` | `StationsScreen.onOpenPopular` |
| `country` | `NavHost` | `StationsScreen.onOpenNearby` |
| `genres` | `NavHost` | `StationsScreen.onOpenGenres` |
| `tag/{tag}` | `NavHost` | `GenresScreen.onSelect` |
| `favourites` | `NavHost` | `StationsScreen.onOpenFavourites` |
| `recents` | `NavHost` | `StationsScreen.onOpenRecents` |
| `add_by_url` | `NavHost` | `StationsScreen.onOpenAddByUrl` |
| `station_detail` | `NavHost` | Every screen via `StationStore.select` + `navigate` |
| `list_detail/{listId}` | `NavHost` | `SettingsScreen.onOpenList` |

**Section sources**
- [NetRadioApp.kt:355-438](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L355-L438)