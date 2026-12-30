# Application Shell & Navigation

<cite>
**Referenced Files in This Document**   
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [SplashScreen.kt](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [colors.xml](file://app/src/main/res/values/colors.xml)
- [themes.xml](file://app/src/main/res/values/themes.xml)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Detailed Component Analysis](#detailed-component-analysis)
6. [Route Registry](#route-registry)
7. [Dependency Analysis](#dependency-analysis)
8. [Performance Considerations](#performance-considerations)
9. [Troubleshooting Guide](#troubleshooting-guide)
10. [Extending the Bottom Bar with a Seventh Tab](#extending-the-bottom-bar-with-a-seventh-tab)
11. [Conclusion](#conclusion)

## Introduction
This document describes the application shell and navigation layer that boots and hosts every screen in NetRadio. The activity entry point composes the dark-mode-aware theme, which wraps the main composable responsible for navigation, toolbars, bottom tabs, status-bar styling, and a persistent mini-player overlay. The guide explains how routes, destinations, splash behaviour, and theming interact so new screens can be added predictably.

## Project Structure
The shell lives inside the application module’s `main` source set:

- Activity and Compose entry point: [`MainActivity`](file://app/src/main/java/com/netradio/app/MainActivity.kt).
- Navigation graph, top app bar, bottom tabs, and overlay: [`NetRadioApp`](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt).
- Splash placeholder: [`SplashScreen`](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt).
- Material 3 colour definitions and theme wrapper: [`Theme`](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt).
- Theme XML, splash background color, and Android manifest: [`themes.xml`](file://app/src/main/res/values/themes.xml), [`colors.xml`](file://app/src/main/res/values/colors.xml), [`AndroidManifest.xml`](file://app/src/main/AndroidManifest.xml).

```mermaid
graph TB
    Manifest["AndroidManifest<br/>LAUNCHER intent"]
    Activity["MainActivity<br/>setContent + SettingsStore.isDark"]
    Theme["NetRadioTheme<br/>LightColors / DarkColors"]
    App["NetRadioApp<br/>NavHost, TopAppBar, BottomBar, Status Bar, Mini Player"]
    Screens["Feature Screens<br/>NowPlaying, Stations, Search, Details, Lists"]

    Manifest --> Activity
    Activity --> Theme
    Theme --> App
    App --> Screens
```

**Diagram sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components
- **Activity bootstrap:** `MainActivity.onCreate` calls `setContent`, reads `SettingsStore.isDark`, and passes it into `NetRadioTheme`. The root composable is `NetRadioApp`.
- **Navigation host:** `NetRadioApp` creates a `NavController`, draws `Scaffold`, configures `TopAppBar`, renders six bottom-bar items, and hosts a single `NavHost` with its `startDestination`.
- **Status-bar management:** On the non-editable view tree, a side effect updates the activity window’s status bar colour from the theme’s primary container and toggles the light/dark icon appearance based on background luminance.
- **Mini-player overlay:** A material surface above the tab bar shows the current station when playback exists and the current destination is not Now Playing.
- **Splash:** The app begins by showing a two-second composables-only splash, then hides it before revealing the navigation graph.

**Section sources**
- [MainActivity.kt:9-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L9-L19)
- [NetRadioApp.kt:70-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L444)
- [SplashScreen.kt:14-29](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L14-L29)
- [Theme.kt:72-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L72-L89)

## Architecture Overview
The lifecycle flows from the launcher through an Android Activity into Compose stateful UI.

```mermaid
sequenceDiagram
    participant Launcher as "System Launcher"
    participant Manifest as "AndroidManifest"
    participant Activity as "MainActivity"
    participant Store as "SettingsStore.isDark"
    participant Theme as "NetRadioTheme"
    participant App as "NetRadioApp"
    participant Nav as "NavController + NavHost"
    participant Screen as "Screen Composable"

    Launcher->>Manifest: MAIN / LAUNCHER intent
    Manifest->>Activity: onCreate
    Activity->>Store: collect dark preference
    Store-->>Activity: boolean
    Activity->>Theme: wrap content with Light/Dark scheme
    Theme->>App: render shell
    App->>App: show SplashScreen briefly
    App->>Nav: rememberNavController() + startDestination
    Nav->>Screen: compose selected route
    App->>Activity: update statusBarColor via SideEffect
```

**Diagram sources**
- [AndroidManifest.xml:12-23](file://app/src/main/AndroidManifest.xml#L12-L23)
- [MainActivity.kt:9-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L9-L19)
- [NetRadioApp.kt:70-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L444)

## Detailed Component Analysis

### MainActivity Bootstrap
`MainActivity` extends `ComponentActivity` and sets up the Compose tree once per configuration. It observes `SettingsStore.isDark` as a composition-time state so rotating or changing preferences triggers recomposition, then applies `NetRadioTheme(darkTheme = dark)` around `NetRadioApp`.

Important characteristics:
- The flow relies on `collectAsState` to keep the Compose tree reactive to changes.
- The theme supplies colours for every descendant composable.
- No navigation or drawing logic is placed here; only composition setup.

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)

### NetRadioApp Shell
`NetRadioApp` contains the navigation graph, toolbar title resolution, bottom tab bar, status-bar styling, permission handling, and the persistent mini player.

Key responsibilities:
- Initializes a local splash visibility flag and transitions away after a short delay.
- Creates one `NavController` for the entire shell.
- Draws `Scaffold` with a custom `TopAppBar` and a fixed `NavigationBar`.
- Hosts `NavHost` starting at the Now Playing route.
- Computes the active top-level destination from back stack hierarchy, not just the current route.
- Updates the Android window’s status bar colour and icon contrast on every composition.

#### Dynamic Title Implementation
The toolbar title is computed as follows:

1. Read the current back-stack entry using `currentBackStackEntryAsState`.
2. Determine whether the current destination’s hierarchy matches any `RootDestination`.
3. Map explicit route strings to localized labels or static titles.
4. Handle deep-linked parameters such as `tag/{tag}` by decoding the argument value.
5. Fallback to the matched `labelRes`, or to the default Now Playing label.

Because the value is derived inside the `TopAppBar` lambda and re-reads the latest back-stack entry on each composition, navigation changes immediately refresh the title without recreating controllers.

**Section sources**
- [NetRadioApp.kt:110-195](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L110-L195)

#### Bottom Tabs
The bottom bar iterates over all `RootDestination` values and renders one item per route:

- Icon mapping comes from an enum-to-icon table.
- Selection is determined by matching either the current route or any parent in the destination hierarchy.
- Click behavior clears and restores state according to whether the tab is a “root list” destination.
- The Stations tab uses a special navigation call that clears the back stack up to the start destination and avoids restoring intermediate saved state, ensuring navigation always returns to the top of the stations graph.

```mermaid
flowchart TD
    Entry(["Bottom bar onClick"]) --> IsStations{"Route is Stations?"}
    IsStations -->|Yes| ClearStack["Clear to start destination,<br/>do not save state"]
    ClearStack --> NavigateRoot["Navigate to RootDestination.Stations.route"]
    IsStations -->|No| NormalTab["Navigate to destination route<br/>clear below start and restore state"]
    NavigateRoot --> End([Selected])
    NormalTab --> End
```

**Diagram sources**
- [NetRadioApp.kt:230-310](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L230-L310)

#### Persistent Mini-Player Overlay
When playback has a current station and the current destination is not Now Playing, the scaffold’s content area shows a rounded surface containing:

- Station name with overflow clipping.
- Play/pause toggle driven by `PlayerManager.isPlaying`.
- Stop control.
- Click behaviour that navigates to the Now Playing destination.

The overlay is drawn outside the normal tab layout but still inside the scaffold padding area. It disappears automatically when the user reaches Now Playing because the condition explicitly skips rendering there.

**Section sources**
- [NetRadioApp.kt:196-229](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L196-L229)

#### Status-Bar Integration
The shell performs status-bar work only for the real view tree:

- Reads the theme’s `primaryContainer`.
- Applies the resulting ARGB value to the window status bar.
- Determines a light-on-dark decision by measuring the background luminance.
- Uses the compatibility insets controller to set `isAppearanceLightStatusBars`.

This keeps the shade consistent with the active Material palette rather than hard-coded colors.

**Section sources**
- [NetRadioApp.kt:100-130](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L100-L130)

### SplashScreen
`SplashScreen` is a minimal full-screen box using a solid background colour and the launcher icon centred in the middle. Its purpose is to give the user immediate visual feedback while initial network or state work finishes.

Behaviour in `NetRadioApp`:
- A local boolean is true initially.
- A launched effect waits approximately two seconds and then switches the flag to false.
- While true, only `SplashScreen` is rendered.
- After completion, `NetRadioApp` builds the actual navigation shell.

Why this avoids the legacy white screen:
- A traditional approach often leaves the system `windowBackground` visible until first draw.
- A composables-only splash draws content immediately after the window is attached, covering the brief native background.
- Keeping the implementation minimal avoids heavy startup logic and makes the transition predictable.

The XML theme still sets `splash_background` for both window background and status bar, so pre-Compose initialization stays visually consistent.

```mermaid
stateDiagram-v2
    [*] --> Loading
    Loading --> ShowingSplash : "onCreate + setContent"
    ShowingSplash --> ShowingShell : "delay completes"
    ShowingShell --> ShowingSplash : "configuration change rebuilds"
    ShowingShell --> [*] : "process destroyed"
```

**Diagram sources**
- [NetRadioApp.kt:70-99](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L99)
- [SplashScreen.kt:14-29](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L14-L29)
- [colors.xml:1-9](file://app/src/main/res/values/colors.xml#L1-L9)

**Section sources**
- [SplashScreen.kt:1-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L1-L30)
- [NetRadioApp.kt:70-99](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L99)

### Theme Integration
`NetRadioTheme` receives a `darkTheme` flag and selects between `LightColors` and `DarkColors`. Both are M3 `lightColorScheme`/`darkColorScheme` values sharing the same green-teal family derived from the launcher icon.

Notable aspects:
- The green palette provides consistent accents, containers, surfaces, and tonal variants across light and dark modes.
- Background luminance is used at runtime to decide whether status bar icons should be light or dark.
- `Surface` and `MaterialTheme` downstream inherit these colors from anywhere under `NetRadioTheme`.
- The XML theme names `Theme.NetRadio`, references the splash background color, and removes the action bar so Compose controls the app bar entirely.

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [colors.xml:1-9](file://app/src/main/res/values/colors.xml#L1-L9)
- [themes.xml:1-7](file://app/src/main/res/values/themes.xml#L1-L7)

## Route Registry
Every known route appears in this table. Deep links currently exist at the manifest level only for the launcher entry. Routes declared inside `NavHost` do not declare their own `startDeepLink` values. The column labeled “Bottom Bar” lists presence in `RootDestination.destinations`.

| Destination | Route Value | Parameters or Deep Link Handling | Bottom Bar | Start Deep Link Declaration |
| --- | --- | --- | --- | --- |
| Now Playing | `now_playing` | Plays or displays the currently selected station | Yes | Not declared |
| Stations | `stations` | Entry to popular/country/genres/favourites/recents/add URL | Yes | Not declared |
| Popular Stations | `popular` | Popular list; no route parameters | No | Not declared |
| Country Stations | `country` | Country list; no route parameters | No | Not declared |
| Genres | `genres` | Genre selection; navigates to `tag/{tag}` | No | Not declared |
| Tag Stations | `tag/{tag}` | `tag` path parameter, URL-decoded in toolbar title | No | Not declared |
| Search | `search` | Searches stations; open detail navigates to `station_detail` | Yes | Not declared |
| Favourites Root | `favourites_root` | Tab target | Yes | Not declared |
| Favourites List | `favourites` | Reused favourite station list shown from sub-navigation | No | Not declared |
| Recents Root | `recents_root` | Tab target | Yes | Not declared |
| Recents List | `recents` | Reused recent station list shown from sub-navigation | No | Not declared |
| Add By URL | `add_by_url` | Adds a station URL and starts playback | No | Not declared |
| Station Detail | `station_detail` | Shows station details and starts playback | No | Not declared |
| Custom List Detail | `list_detail/{listId}` | `listId` path parameter displayed as `Custom List` | No | Not declared |
| Any Deep Link Target | None declared per route | Only the launcher intent-filter points at `MainActivity` | Varies | Not individually declared |

Notes:
- Several features reuse the same list screen, for example favourites and recents have separate routes that compose the same underlying feature logic.
- The toolbar recognizes several nested routes explicitly instead of relying solely on `RootDestination` labels.
- Tag parameters are encoded when navigating from genres and decoded in the toolbar.

**Section sources**
- [NetRadioApp.kt:70-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L70-L444)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Dependency Analysis
The shell depends on navigation, material theming, stores, player state, and Android platform APIs.

```mermaid
graph LR
    MainActivity["MainActivity"] --> NetRadioTheme["NetRadioTheme"]
    NetRadioTheme --> MaterialTheme["MaterialTheme + Color Schemes"]
    MainActivity --> NetRadioApp["NetRadioApp"]
    NetRadioApp --> NavController["NavController"]
    NetRadioApp --> Scaffold["Scaffold"]
    NetRadioApp --> NavHost["NavHost"]
    NavHost --> ScreenA["NowPlayingScreen"]
    NavHost --> ScreenB["StationsScreen"]
    NavHost --> ScreenC["SearchScreen"]
    NavHost --> ScreenD["SettingsScreen"]
    NavHost --> NestedRoutes["Popular / Country / Genres / Tag / Detail / Lists"]
    NetRadioApp --> StatusBar["WindowInsetsControllerCompat"]
    NetRadioApp --> Player["PlayerManager state"]
    NetRadioApp --> SettingsStore["SettingsStore.isDark"]
```

**Diagram sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)

**Section sources**
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)

## Performance Considerations
- Keep splash work minimal. The current pattern is intentionally lightweight: a timer plus an icon. Avoid expensive network calls or database migrations directly inside the splash animation.
- Observe settings through `collectAsState` inside `setContent` so rotation and preference changes trigger a full recomposition and new colour schemes.
- Derive toolbar titles from read-backed state; recomposition happens cheaply on back-stack changes.
- Minimize layout calculations in status-bar side effects by reading from `LocalView` and avoiding object allocations during rapid recompositions.
- Use `popUpTo` and `launchSingleTop` carefully. The Stations destination disables state restoration to avoid stale graph states when returning to a large list.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Theme Does Not Update on Rotation
**Symptom:** After rotating the device or switching dark mode, old colors remain until the process restarts.

**Cause:** If `SettingsStore.isDark` were collected only once or read outside composition, changes would not reach `NetRadioTheme`.

**Fix:**
- Read `isDark` with a composition-scoped collector near the `setContent` boundary.
- Pass the resulting boolean directly into `NetRadioTheme(darkTheme = dark)`.
- Ensure the whole tree under `NetRadioTheme` includes the navigation graph so M3 colors are reapplied.

**Section sources**
- [MainActivity.kt:9-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L9-L19)
- [Theme.kt:72-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L72-L89)

### Back Stack Depth Causes Duplicate Destinations
**Symptom:** Multiple identical fragments appear, especially after repeated bottom-tab clicks.

**Cause:** Every click may create a new instance if navigation is not deduplicated.

**Fix:**
- Use `popUpTo` targeting `findStartDestination().id`.
- Use `launchSingleTop = true` for regular tabs.
- For Stations, additionally disable state saving while popping to ensure a clean list reset.

**Section sources**
- [NetRadioApp.kt:260-310](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L260-L310)

### `findStartDestination` Misconfiguration Loses Deep Link Start
**Symptom:** An external deep link does not display the intended route.

**Cause:** If navigation assumes `startDestination` equals a bottom tab while the app actually launches a different internal route, `popUpTo` logic may clear too much or too little of the back stack.

**Fix:**
- Set `NavHost.startDestination` explicitly to the intended entry route.
- Compare navigation targets against that documented start destination.
- When adding deep links, ensure both the manifest intent-filter and `NavHost` route agree about the entry path.

**Section sources**
- [NetRadioApp.kt:310-320](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L310-L320)
- [AndroidManifest.xml:12-23](file://app/src/main/AndroidManifest.xml#L12-L23)

### Toolbar Still Shows Generic Label on Deep Links
**Symptom:** Deep-linked tags or custom lists show an unexpected generic title.

**Cause:** The route string did not match the toolbar’s explicit branch, and no `RootDestination` matched the nested destination.

**Fix:**
- Add an explicit branch for new nested route prefixes.
- Extract arguments from `backStackEntry.arguments` and decode safely.
- Always provide a fallback that falls back to a sensible resource or route identifier.

**Section sources**
- [NetRadioApp.kt:130-185](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L130-L185)

## Extending the Bottom Bar with a Seventh Tab
Use this checklist to add a new top-level destination end to end.

1. **Define the route and label**  
   Add a new entry to `RootDestination` with its route string and string-resource label.

2. **Add a screen composable**  
   Create the destination composable under `ui.screens` and connect it to the store or player as required.

3. **Register the route in `NavHost`**  
   Add a `composable` block using the new `RootDestination.route`. Optionally add related nested routes beside it.

4. **Enable the tab in the bottom bar**  
   Include the new `RootDestination` in the `destinations` list so its icon and label render.

5. **Map the icon**  
   Add a new branch in the bottom-tab icon mapping.

6. **Handle click semantics**  
   Decide whether the tab behaves like Stations (clear and force reset) or like ordinary tabs (preserve state beneath the start destination).

7. **Optional deep link**  
   - Add a string resource for the route label.
   - Add a `composable` entry with a `deepLinks` block if the route must be launchable externally.
   - Confirm `startDestination` remains stable and distinguish nested routes from this new tab.

8. **Update toolbar titles if needed**  
   If the destination opens nested subroutes, extend the title branch that parses `currentDestination.route` and back-stack arguments.

9. **Verify status bar and mini-player behavior**  
   Confirm that `statusBarColor` remains correct after navigation and that the mini player hides when this new tab becomes active, unless it represents playback itself.

10. **Test these states**  
   - Rotate during navigation.
   - Open and close the tab multiple times.
   - Verify back stack depth is reasonable.
   - Launch an optional deep link, then return to the seventh tab.
   - Switch light and dark themes.

```mermaid
flowchart TD
    Define["Define RootDestination route + label"] --> Graph["Add NavHost composable"]
    Graph --> Bar["Add bottom tab + icon"]
    Bar --> Navigation["Choose popUpTo + singleTop behavior"]
    Navigation --> Title["Update toolbar title branches if nested"]
    Title --> OptionalLink{"External deep link needed?"}
    OptionalLink -->|Yes| Deeper["Add deepLinks + verify startDestination"]
    OptionalLink -->|No| Test["Test rotation, back stack, theme, mini player"]
    Deeper --> Test
    Test --> Complete(["Seven-tap shell verified"])
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

## Conclusion
The shell separates concerns cleanly: the activity collects user settings, the theme supplies a consistent palette, and `NetRadioApp` owns navigation, toolbar state, bottom tabs, status-bar coloring, and the persistent mini player. Adding destinations works by extending the enum, graph, toolbar labels, and tab map consistently. Most failures arise from missing recomposition boundaries, imprecise back-stack policies, or inconsistent `startDestination` assumptions. Following the provided tables and checklists keeps the shell robust across rotations, deep links, and theme changes.

[No sources needed since this section summarizes without analyzing specific files]