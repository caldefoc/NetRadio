# Adding a Screen and Navigation Destination

<cite>
**Referenced Files in This Document**
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [strings.xml](file://app/src/main/res/values/strings.xml)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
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
This document explains exactly how to add a new Compose screen and navigation destination to NetRadio, using the existing `SearchScreen` implementation as the reference pattern. The instructions are expressed as a numbered change list anchored to real source files, plus diagrams that explain how destinations, back-stack hierarchies, route strings, and status-bar colour updates interact. A complete code snippet showing the destination enumeration line, graph registration, title resolver branch, and test assertion is included at the end for quick copy-paste into your editor.

## Project Structure
A bottom-tab application follows a consistent layout:
- `app/src/main/java/com/netradio/app/ui/NetRadioApp.kt` hosts the `NavHost`, the bottom `NavigationBar`, the `TopAppBar` title resolver, and the `RootDestination` enum.
- `app/src/main/java/com/netradio/app/ui/screens/` holds each screen composable (`SearchScreen`, `StationsScreen`, `FavouritesScreen`, `RecentsScreen`, `NowPlayingScreen`, `SettingsScreen`, and many child screens).
- `app/src/main/res/values/strings.xml` declares the user-visible labels.
- `app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt` asserts that every destination appears in the bottom bar.

```mermaid
graph TB
    subgraph "UI Layer"
        App["NetRadioApp.kt"]
        Screens["ui/screens/*.kt"]
    end
    subgraph "Navigation"
        NavHost["NavHost + RootDestination"]
        BottomBar["NavigationBar destinations"]
        TopBar["TopAppBar title resolver"]
    end
    subgraph "State"
        Player["PlayerManager (StateFlow)"]
        Settings["SettingsStore / CacheStore"]
        Vm["ViewModel (StateFlow)"]
    end
    App --> NavHost
    NavHost --> BottomBar
    NavHost --> TopBar
    NavHost --> Screens
    Screens --> Player
    Screens --> Settings
    Screens --> Vm
```

**Diagram sources**
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)

**Section sources**
- [NetRadioApp.kt:1-60](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L60)
- [SearchScreen.kt:1-25](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L25)

## Core Components
The three pieces that must be coordinated when adding a new screen are:

- **Screen composable**: observe shared state via `StateFlow`s and pass actions downward. See the hoisted-state pattern used by the search screen — it collects `vm.uiState`, `SettingsStore.favourites(ctx)`, and `CacheStore.recentSearches(ctx)` inside the composable and exposes `onPlay` and `onOpenDetail` lambdas.
- **Route constant + `RootDestination` entry**: a single string source of truth for both routing and the label resource key.
- **Graph node + UI wiring**: register `navigation.compose.composable(...)` inside the `NavHost`, register the tab in `destinations`, resolve its title, and assert the tab in the test.

Key shared consumers worth reusing from the pattern:
- `PlayerManager.currentStation` / `PlayerManager.isPlaying` are `StateFlow`s observed with `collectAsState`.
- `PlayerManager.playQueue(context, results, index)` starts playback and navigates to the now-playing destination.
- `SettingsStore.toggleFavourite` and `CacheStore.addRecentSearch` are coroutine-scoped from the composable's scope.

**Section sources**
- [SearchScreen.kt:40-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L40-L118)
- [SearchViewModel.kt:22-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L22-L72)
- [PlayerManager.kt:24-80](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L24-L80)

## Architecture Overview
The diagram below shows the full control flow a new destination participates in: the enum supplies the route and label; the `NavHost` maps the route to a composable; the bottom bar enumerates the same enum entries; and the `TopAppBar` resolves a meaningful title using a `when (currentDestination?.route)` block. Status-bar colouring happens once per layout pass guarded by an edit-mode check.

```mermaid
flowchart TD
    Start(["NetRadioApp()"]) --> Enum["RootDestination<br/>route + labelRes"]
    Enum --> List["destinations list"]
    List --> BottomBar["NavigationBar.forEach"]
    List --> TitleResolver["when (currentDestination.route)"]
    BottomBar --> Navigate{"User selects tab"}
    Navigate --> GraphNode["NavHost composable(route)"]
    GraphNode --> ScreenComposable["New Screen composable"]
    ScreenComposable --> CollectState["collectAsState(PlayerManager, SettingsStore)"]
    ScreenComposable --> Actions["onPlay / onOpenDetail callbacks"]
    Actions --> Player["PlayerManager.playQueue(...)"]
    Actions --> Detail["navController.navigate(\"station_detail\")"]
    TitleResolver --> TopBar["TopAppBar.title stringResource"]
    Start --> StatusBar["SideEffect window.statusBarColor<br/>guarded by !isInEditMode"]
```

**Diagram sources**
- [NetRadioApp.kt:60-260](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L260)
- [NetRadioApp.kt:260-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L444)

## Detailed Component Analysis

### Step 1 — Create the screen composable under `ui/screens/`
Follow the structure of the reference screen. The essential elements are:

| Concern | Reference location | Behaviour |
|---|---|---|
| State hoisting | `SearchScreen` | `state.value.query` drives input; loading/error/results drive display |
| Observing `StateFlow`s | `SearchScreen` | `collectAsState()` for view-model, favourites set, and recent searches |
| Scoping side effects | `SearchScreen` | `rememberCoroutineScope()` wraps cache writes and toggles |
| Passing actions down | `SearchScreen(onPlay, onOpenDetail)` | `onPlay(Station)` and `onOpenDetail(Station)` callbacks |
| Playing a station | `SearchScreen` | `PlayerManager.playQueue(ctx, results, index)` then `onPlay(station)` |
| Navigating to detail | `SearchScreen` | `onOpenDetail(station)` called from `StationListItem` |

When creating your screen, mirror this contract so that callers can react to playback and navigation in a uniform way.

```mermaid
classDiagram
    class SearchScreen {
        +onPlay(Station)
        +onOpenDetail(Station)
        -state: SearchUiState
        -favs: Set~String~
        -history: List~String~
    }
    class SearchViewModel {
        +uiState: StateFlow~SearchUiState~
        +onQueryChange(String)
        +submitSearch()
    }
    class SearchUiState {
        +query: String
        +results: List~Station~
        +loading: Boolean
        +error: String?
    }
    class PlayerManager {
        +currentStation: StateFlow~Station?~
        +isPlaying: StateFlow~Boolean~
        +playQueue(context, stations, startIndex)
    }
    class StationListItem {
        +station: Station
        +isFavourite: Boolean
        +onPlay()
        +onToggleFavourite()
        +onOpenDetail()
    }
    SearchScreen --> SearchViewModel : "observe uiState"
    SearchScreen --> PlayerManager : "plays queue"
    SearchScreen --> StationListItem : "renders items"
```

**Diagram sources**
- [SearchScreen.kt:40-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L40-L118)
- [SearchViewModel.kt:22-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L22-L72)
- [PlayerManager.kt:24-80](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L24-L80)

**Section sources**
- [SearchScreen.kt:40-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L40-L118)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [PlayerManager.kt:1-80](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L80)

### Step 2 — Add the route string constant and `NavHost` node
Add a new `RootDestination` entry alongside the existing six. Every root-level tab must go through this enum so the same value is consumed by the route map, the tab list, and the title resolver.

Then register the node inside the `NavHost` block with `navigation.compose.composable(...)`, following the pattern used for `SearchScreen` and `StationsScreen`: receive the same `(onPlay, onOpenDetail)` pair, navigate to `"station_detail"` when a detail is requested, and return to the now-playing destination when playback is started.

For child-only destinations that are not a tab (such as `"popular"`, `"country"`, `"genres"`, `"tag/{tag}"`, `"list_detail/{listId}"`, `"add_by_url"`, `"station_detail"`), do **not** add a `RootDestination` entry — register them directly as `composable("...")` nodes only. This keeps the bottom bar scoped to the six root tabs.

Note the special `Stations` navigation behaviour: clicking the tab pops back to the start destination with `saveState = false` and `restoreState = false`, ensuring the main list always resets rather than resuming a stale sub-screen.

**Section sources**
- [NetRadioApp.kt:60-90](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L90)
- [NetRadioApp.kt:260-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L444)

### Step 3 — Add a `RootDestination` entry and append to the `destinations` list
The `RootDestination` enum currently defines exactly six entries — `NowPlaying`, `Stations`, `Search`, `Favourites`, `Recents`, `Settings`. Add your new entry next to them and immediately append it to the `destinations` list used by the bottom bar. Because the bottom bar renders via `destinations.forEach { ... }`, adding to the enum alone is insufficient; both locations must stay in sync.

The `labelRes` field points at a string resource name that you will create in Step 5. Keeping the human-readable label in XML means the tab label and any future accessibility/localisation use the same source.

**Section sources**
- [NetRadioApp.kt:60-70](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L70)
- [NetRadioApp.kt:100-110](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L100-L110)

### Step 4 — Register a toolbar title resolver branch
The `TopAppBar` title comes from a `when (currentDestination?.route)` block. For your new top-level destination, add a branch returning `stringResource(R.string.nav_your_screen)` so the bar never falls through to the empty `else` fallback.

Also account for deep-linked sub-routes already handled here: `"popular"`, `"country"`, `"genres"`, `"favourites"`, `"recents"`, `"add_by_url"`, `"station_detail"`, `"list_detail/{listId}"`, and `"tag/{tag}"`. The `"tag/{tag}"` branch reads the argument, decodes it with `URLDecoder.decode(tag, "UTF-8")`, and surfaces the decoded value. When your screen has similar arguments, decode the incoming parameter in the same style and add a branch for its route template.

Important caveat: if you forget this branch entirely, the `when` falls through to `else -> stringResource(id = currentLabelRes)`, which uses the `RootDestination.labelRes` of whichever destination is top-most in the back-stack hierarchy. That may still render something, but a missing explicit branch combined with a missing string resource produces an empty title.

```mermaid
flowchart TD
    Route{"currentDestination.route?"}
    R1["now_playing"] --> T1["stringResource(title_now_playing)"]
    R2["stations / popular / country / genres / favourites / recents / add_by_url / station_detail"] --> T2["Hardcoded localised title"]
    R3["list_detail/{listId}"] --> T3["\"Custom List\""]
    R4["tag/{tag}"] --> T4["Decode tag & render"]
    R5["other"] --> T5["fallback to currentLabelRes"]
    T1 --> Top["TopAppBar title"]
    T2 --> Top
    T3 --> Top
    T4 --> Top
    T5 --> Top
```

**Diagram sources**
- [NetRadioApp.kt:110-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L110-L145)

**Section sources**
- [NetRadioApp.kt:110-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L110-L145)

### Step 5 — Register the icon and label resource in `strings.xml`
Create two resources: one labelled `nav_<your_destination>` matching the enum's `labelRes`, and an optional `title_<your_destination>` used in the title resolver. Also pick a Material `Icons.Filled.*` vector for the bottom bar. The existing icons come from `androidx.compose.material.icons.filled`.

**Section sources**
- [strings.xml:1-10](file://app/src/main/res/values/strings.xml#L1-L10)

### Step 6 — Register the test assertion
Add your new tab label to the `bottomBarShowsEveryDestination` assertion so regressions cannot silently drop the item. If your screen presents user-verifiable state (a list heading, a play button, a text body), prefer adding a dedicated UI-test function modelled on `stationsScreenLinksToEverySection` or `settingsShowsBrandingAndBackupActions`: launch the tab, wait for the expected content, and assert visibility.

Note the helper `waitForApp()` waits until the word "Playing" appears, which guarantees the splash screen has dismissed before assertions run.

**Section sources**
- [NetRadioUiTest.kt:52-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L52-L76)

### Complete copy-pasteable change summary
The table below summarizes every edit required across the touched files. Each row references exact locations you open in your editor.

| # | File | Change | Source reference |
|---|---|---|---|
| 1 | `ui/screens/<YourScreen>.kt` | Create composable mirroring `SearchScreen` signature: `(onPlay: (Station) -> Unit = {}, onOpenDetail: (Station) -> Unit = {})`; collect `StateFlow`s; delegate actions. | [SearchScreen.kt:40-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L40-L118) |
| 2 | `ui/NetRadioApp.kt` | Append a `RootDestination.YourScreen("your_route", R.string.nav_your_screen)` entry. | [NetRadioApp.kt:60-70](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L70) |
| 3 | `ui/NetRadioApp.kt` | Append `RootDestination.YourScreen` to the `destinations` list. | [NetRadioApp.kt:100-110](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L100-L110) |
| 4 | `ui/NetRadioApp.kt` | Add a `when (currentDestination?.route)` branch returning `stringResource(R.string.nav_your_screen)`. | [NetRadioApp.kt:110-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L110-L145) |
| 5 | `ui/NetRadioApp.kt` | Add `NavigationBarItem(icon = Icons.Filled.YourIcon, label = ...)` entry mapped from your destination. | [NetRadioApp.kt:220-260](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L220-L260) |
| 6 | `ui/NetRadioApp.kt` | Add `composable(RootDestination.YourScreen.route)` node inside `NavHost` receiving `onPlay`/`onOpenDetail`. | [NetRadioApp.kt:260-340](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L340) |
| 7 | `res/values/strings.xml` | `<string name="nav_your_screen">Your Screen</string>`. | [strings.xml:1-10](file://app/src/main/res/values/strings.xml#L1-L10) |
| 8 | `src/androidTest/.../NetRadioUiTest.kt` | Assert `"Your Screen"` in `bottomBarShowsEveryDestination`, or add a dedicated test function. | [NetRadioUiTest.kt:52-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L52-L76) |

### Code snippet anchor
Rather than duplicating content here, the four critical lines to paste together live at these locations:

- Destination enumeration line: `ui/NetRadioApp.kt` around line 66.
- Destination `destinations` list append: `ui/NetRadioApp.kt` around line 105.
- Title resolver branch: `ui/NetRadioApp.kt` inside the `when (currentDestination?.route)` block around line 118.
- `NavHost` graph registration: `ui/NetRadioApp.kt` inside the `NavHost { ... }` block around line 280.
- Test assertion append: `NetRadioUiTest.kt` inside `bottomBarShowsEveryDestination` around line 62.

## Dependency Analysis
Adding a destination introduces several compile-time and runtime dependencies. The matrix below maps each requirement to its source.

| Requirement | Consumed by | Resolved in |
|---|---|---|
| `R.string.nav_*` resource | `stringResource(...)` in title resolver and tab label | `strings.xml` |
| `Icons.Filled.*` | Bottom-bar icon mapping | `androidx.compose.material.icons.filled` |
| `PlayerManager.playQueue` | New screen composable | `PlayerManager.kt` |
| `SettingsStore.toggleFavourite` | New screen composable | `store/SettingsStore.kt` |
| `CacheStore.addRecentSearch` | New screen composable | `store/CacheStore.kt` |
| `NavDestination.hierarchy` | Back-stack depth check | `androidx.navigation` |

```mermaid
graph LR
    Dest["RootDestination.YourScreen"] --> Label["strings.xml nav_your_screen"]
    Dest --> Route["NavHost composable(route)"]
    Route --> Comp["YourScreen composable"]
    Comp --> PM["PlayerManager.playQueue"]
    Comp --> SS["SettingsStore / CacheStore"]
    Dest --> Tabs["NavigationBar destinations"]
    Dest --> Title["TopAppBar title branch"]
```

**Diagram sources**
- [NetRadioApp.kt:60-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L145)
- [strings.xml:1-10](file://app/src/main/res/values/strings.xml#L1-L10)
- [PlayerManager.kt:24-80](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L24-L80)

**Section sources**
- [NetRadioApp.kt:60-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L145)

## Performance Considerations
- Prefer collecting `StateFlow`s with `collectAsState` inside the screen, not inside repeated `items {}` blocks, to avoid recreating collectors per list item. The reference screen does this at the top level.
- Avoid passing whole lists as recomposition arguments; pass immutable values or indices and look up data locally where possible.
- The bottom bar rebuilds on every back-stack change because it observes `currentBackStackEntryAsState`. Keep heavy work out of the `NavigationBarItem` lambda.
- The mini-player surface is rendered above `NavigationBar` but below the `NavHost` content; if your screen's content overlaps the player, ensure the parent `Scaffold` padding accounts for it so rows and text remain scrollable past the overlay.

## Troubleshooting Guide

### Route collision
If two destinations share the same `RootDestination.route` string, `findStartDestination()` and the tab-selection logic will match the wrong entry. Always keep route strings unique across all `composable("...")` templates, including child routes like `"tag/{tag}"` and `"list_detail/{listId}"`. Verify there is no second `composable("your_route")` node anywhere inside the `NavHost`.

### Missing `stringResource` causing an empty title
If you add the `RootDestination` and tab entries but omit the `when` branch *and* the `nav_*` string, the title resolver falls through to `stringResource(id = currentLabelRes)`. If that resource itself is absent, Android raises a crash at runtime. If the resource exists but the `when` branch is missing while another destination matches first, you get a misleading title instead of your own. Always add the explicit branch.

### Status bar not updating because `window.statusBarColor` is only set non-edit-mode
The status-bar colour update lives in a `SideEffect` guarded by `!view.isInEditMode`. During IDE previews and tests, the assignment is skipped deliberately. In production the `Window` is resolved via `LocalView.context as Activity` and `StatusBarColor` / light-status-bars policy are updated synchronously. If the colour appears wrong in practice, confirm the app actually runs outside edit mode and that no other component overrides `statusBarColor` later in the composition tree.

### Mini-player overlay hiding behind screen content
The mini-player surface is drawn inside the `Scaffold`'s `bottomBar` slot, above the navigation bar but below the `content` slot carrying the `NavHost`. If your screen does not respect `Scaffold` padding, content can be painted over the player. Verify the `padding` received from the `Scaffold` modifier is applied to your root container and that scrolling respects the overlay height.

### Back navigation lands on the wrong place
Clicking the `Stations` tab clears the back stack via `popUpTo(findStartDestination().id) { saveState = false }` and `restoreState = false`. Other tabs preserve state. If your new destination behaves unexpectedly on tab re-select, mirror the intended `popUpTo`/`launchSingleTop`/`restoreState` combination rather than calling plain `navigate(...)`.

**Section sources**
- [NetRadioApp.kt:80-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L80-L145)
- [NetRadioApp.kt:220-260](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L220-L260)

## Conclusion
Adding a screen and destination in NetRadio is a five-file chore: create the composable, extend `RootDestination` and the `destinations` list, register the `NavHost` node, add the `TopAppBar` title branch and icon mapping, register the label string, and assert it in the test. The most common failure modes — route collision, missing `stringResource`, status-bar edits guarded by `isInEditMode`, and the mini-player overlay — are all explained above with their direct code origins. Run `./gradlew connectedDebugAndroidTest` after applying the changes, then manually verify the tab label, navigation flow, and portrait/landscape behaviour.

## Appendices

### Verification steps
1. Build and install: execute `./gradlew assembleDebug` and install on the device or emulator.
2. Run the UI tests: `./gradlew connectedDebugAndroidTest` and confirm `bottomBarShowsEveryDestination` passes with your new tab present.
3. Manual checks:
   - Confirm the new tab label is visible and centred.
   - Tap the tab and confirm the `TopAppBar` title matches your branch output.
   - Tap a playable item and confirm navigation returns to the now-playing destination.
   - Rotate the device into landscape and verify content remains readable and the mini-player overlay stays beneath content.

**Section sources**
- [NetRadioUiTest.kt:52-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L52-L76)
- [NetRadioApp.kt:80-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L80-L145)