# Bootstrap and Navigation Flow

<cite>
**Referenced Files in This Document**
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [SplashScreen.kt](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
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
This document explains how NetRadio starts, applies the persisted theme, displays a splash screen for two seconds, and then composes its main navigation shell. It traces `MainActivity.onCreate` through `SettingsStore.isDark`, `NetRadioTheme`, and `NetRadioApp`. It also documents how routes map to Composable screens, how the top app bar title is resolved dynamically, how six tab destinations are presented in the bottom navigation bar, and how the floating mini-player overlay is hidden inside the Now Playing destination. Finally, it covers status-bar colour propagation and the pitfalls of reading settings before DataStore emits its initial value.

## Project Structure
The bootstrap surface is intentionally small:

- `MainActivity` launches the Compose UI.
- `SplashScreen` draws the logo while the main app initializes.
- `NetRadioTheme` chooses Material 3 light or dark colour schemes.
- `NetRadioApp` composes the scaffold, navigation host, top bar, tab bar, and mini-player overlay.
- `SettingsStore` persists the dark-mode flag through Android DataStore.
- `PlayerManager` exposes the current station and playback state used by the mini-player overlay.

```mermaid
graph TB
    Activity["MainActivity<br/>onCreate"] --> Theme["NetRadioTheme<br/>light or dark colours"]
    Settings["SettingsStore.isDark<br/>DataStore Flow<Boolean>"] --> Activity
    Activity --> App["NetRadioApp<br/>Scaffold + NavHost"]
    App --> TopBar["TopAppBar<br/>dynamic title"]
    App --> Tabs["BottomNavigation<br/>six destinations"]
    App --> Host["NavHost with composable screens"]
    App --> Mini["Mini-player overlay<br/>hidden when NowPlaying is active"]
    Host --> Screens["Stations, Search,<br/>Favourites, Recents, Settings,<br/>plus sub-screens"]
```

**Diagram sources**
- [MainActivity.kt:10-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L20)
- [Theme.kt:68-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L68-L89)
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)
- [NetRadioApp.kt:82-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L82-L444)

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)

## Core Components
- `MainActivity` reads the dark-mode `Flow`, converts it to a Compose state, applies `NetRadioTheme`, and mounts `NetRadioApp`.
- `SettingsStore.isDark(context)` returns a `Flow<Boolean>` backed by the persisted `dark` preference key. The default is `true` when no value exists yet.
- `NetRadioTheme(darkTheme)` selects `DarkColors` or `LightColors` and installs `MaterialTheme.colorScheme`.
- `NetRadioApp` owns the splash timer, navigation controller, top bar, bottom tabs, and `NavHost`.

**Section sources**
- [MainActivity.kt:10-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L20)
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)
- [Theme.kt:68-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L68-L89)

## Architecture Overview
The application follows a straightforward Compose-first entry path, with persistence delivered asynchronously via `StateFlow`. After the splash contract completes, the navigation graph becomes active.

```mermaid
sequenceDiagram
    participant OS as "Android System"
    participant Activity as "MainActivity"
    participant Store as "SettingsStore"
    participant DS as "DataStore Preferences"
    participant Theme as "NetRadioTheme"
    participant App as "NetRadioApp"
    participant Splash as "SplashScreen"
    participant Nav as "NavController"

    OS->>Activity: "onCreate"
    Activity->>Store: "isDark(context)"
    Store->>DS: "Read 'dark' key"
    DS-->>Store: "Boolean or null"
    Store-->>Activity: "Flow<Boolean>"
    Activity->>Activity: "collectAsState(initial = true)"
    Activity->>Theme: "NetRadioTheme(darkTheme)"
    Theme-->>Activity: "MaterialTheme applied"
    Activity->>App: "Compose NetRadioApp"
    App->>Splash: "Display for two seconds"
    App->>Nav: "rememberNavController()"
    App->>App: "Set status-bar color"
    App-->>OS: "UI shown"
```

**Diagram sources**
- [MainActivity.kt:10-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L20)
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)
- [NetRadioApp.kt:82-119](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L82-L119)
- [SplashScreen.kt:15-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L15-L30)

## Detailed Component Analysis

### MainActivity lifecycle and theme bootstrap
`MainActivity.onCreate` calls `setContent` and collects `SettingsStore.isDark(this)` through `collectAsState(initial = true)`. The first rendered value is `true`, so light/dark switching stabilizes once DataStore emits either the persisted `dark` flag or the default. The result is passed directly into `NetRadioTheme`.

Because `collectAsState` uses a `MutableStateFlow`-compatible collector wrapper over the returned flow, every subsequent setting change recomposes the theme automatically.

**Section sources**
- [MainActivity.kt:10-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L20)

### SettingsStore Dark-State Contract
| Concern | Implementation detail |
| --- | --- |
| Persisted key | `booleanPreferencesKey("dark")` |
| Initial default | `null` from DataStore maps to `true` through Kotlin's nullable operator |
| Read API | `isDark(context)` returns `Flow<Boolean>` |
| Write API | `setDark(context, value)` writes immediately |
| Persistence mechanism | `preferencesDataStore("settings")` |
| Testability | Internal factory can be swapped per test |
| Restart survival | Values survive process restart because they are written into an indexed preferences file |

```mermaid
flowchart TD
    Start(["Read SettingsStore.isDark"]) --> CheckPersisted{"Is 'dark' present?"}
    CheckPersisted -->|"Yes"| EmitPersisted["Emit persisted Boolean"]
    CheckPersisted -->|"No"| EmitDefault["Emit default true"]
    EmitPersisted --> ApplyTheme["Compose NetRadioTheme"]
    EmitDefault --> ApplyTheme
```

**Diagram sources**
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)

**Section sources**
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)

### NetRadioTheme and Status-Bar Propagation
`NetRadioTheme(darkTheme)` selects between `LightColors` and `DarkColors` and wraps the tree with `MaterialTheme.colorScheme`. `NetRadioApp` derives the status-bar color from `primaryContainer` and sets both the window colour and the appearance-light modifier using `WindowInsetsController`.

| Value | Light theme | Dark theme |
| --- | --- | --- |
| Background | `Color(0xFFF5F8F6)` | `Color(0xFF111412)` |
| Primary container | `Color(0xFFC6EED7)` | `Color(0xFF0C4E37)` |
| Status-bar text style | Dark foreground | Light foreground |

```mermaid
classDiagram
    class SettingsStore {
        +isDark(context) Flow~Boolean~
        +setDark(context, value) suspend void
    }

    class NetRadioTheme {
        -LightColors ColorScheme
        -DarkColors ColorScheme
        +apply(darkTheme) MaterialTheme
    }

    class WindowController {
        +setStatusBarColor(color)
        +isAppearanceLightStatusBars(Boolean)
    }

    class NetRadioApp {
        +render() Scaffold
        +applyStatusBarTheme()
    }

    SettingsStore --> NetRadioTheme : "provides dark flag"
    NetRadioTheme --> NetRadioApp : "wraps content"
    NetRadioApp --> WindowController : "updates status bar"
```

**Diagram sources**
- [Theme.kt:11-66](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L11-L66)
- [Theme.kt:68-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L68-L89)
- [NetRadioApp.kt:99-119](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L99-L119)

**Section sources**
- [Theme.kt:11-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L11-L89)
- [NetRadioApp.kt:99-119](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L99-L119)

### SplashScreen Two-Second Contract
`NetRadioApp` maintains a local splash flag that flips after a two-second delay. During that interval, only `SplashScreen` renders. Once the delay elapses, `showSplash` becomes false and the main scaffold composition continues.

```mermaid
stateDiagram-v2
    [*] --> Initializing
    Initializing --> DisplayingSplash : "Show SplashScreen"
    DisplayingSplash --> ShowingMain : "delay(2000)"
    ShowingMain --> [*]
```

**Diagram sources**
- [NetRadioApp.kt:82-92](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L82-L92)
- [SplashScreen.kt:15-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L15-L30)

**Section sources**
- [NetRadioApp.kt:82-92](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L82-L92)
- [SplashScreen.kt:1-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L1-L30)

### Composition Tree
At the lowest level, each screen is declared as a `composable` route. The outer shell wraps them in a `Scaffold` whose `topBar` shows the icon and dynamic title and whose `bottomBar` hosts six navigation items. When a player item is already selected, a mini-player row appears above the tab bar unless the current destination is `now_playing`.

```mermaid
graph TB
    Scaffold["Scaffold"] --> TopBar["TopAppBar<br/>icon + resolved title"]
    Scaffold --> Body["NavHost body"]
    Scaffold --> BottomBar["BottomNavigation<br/>six destinations"]
    Body --> NowPlaying["now_playing"]
    Body --> Stations["stations"]
    Body --> Search["search"]
    Body --> Favourites["favourites_root or favourites"]
    Body --> Recents["recents_root or recents"]
    Body --> Settings["settings"]
    Body --> Popular["popular"]
    Body --> Country["country"]
    Body --> Genres["genres"]
    Body --> Tag["tag/{tag}"]
    Body --> ListDetail["list_detail/{listId}"]
    Body --> AddUrl["add_by_url"]
    Body --> StationDetail["station_detail"]
    Body --> Mini["Mini-player Row<br/>when station is set and not NowPlaying"]
```

**Diagram sources**
- [NetRadioApp.kt:120-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L120-L444)

### Bottom Tab Bar Destinations
The tab bar lists six destinations:

| Destination constant | Route string | Icon | Purpose |
| --- | --- | --- | --- |
| `RootDestination.NowPlaying` | `now_playing` | Star | Full-screen player controls |
| `RootDestination.Stations` | `stations` | Tune | Discovery hub |
| `RootDestination.Search` | `search` | Search | Name, tag, and country search |
| `RootDestination.Favourites` | `favourites_root` | Favorite | Favourite stations |
| `RootDestination.Recents` | `recents_root` | History | Last twenty played entries |
| `RootDestination.Settings` | `settings` | Settings | Backup, restore, custom lists, theme |

Each item selects based on whether the current back stack destination’s route equals the destination route within its hierarchy. Selecting the `Stations` destination clears the back stack up to the root without saving or restoring nested screen state; other destinations preserve their individual state but use `launchSingleTop = true` to avoid duplicate instances.

```mermaid
flowchart TD
    ClickTab{"User taps tab"} --> IsStations{"Destination is Stations?"}
    IsStations -->|"Yes"| ClearStack["popUpTo(startDestination),<br/>saveState = false,<br/>restoreState = false"]
    IsStations -->|"No"| KeepState["popUpTo(startDestination),<br/>saveState = true,<br/>restoreState = true"]
    ClearStack --> Navigate["navController.navigate(route)"]
    KeepState --> Navigate
```

**Diagram sources**
- [NetRadioApp.kt:201-274](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L274)

**Section sources**
- [NetRadioApp.kt:201-274](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L274)

### Dynamic Title Resolution and Start Destination
Two mechanisms decide the top-bar text:

1. **Hierarchy match**: For each `RootDestination`, the code checks whether the current destination’s route is contained in that destination’s hierarchy. If so, its `labelRes` is used as a fallback label resource.
2. **Route-specific override**: Exact route strings such as `now_playing`, `popular`, `country`, `genres`, `favourites`, `recents`, `add_by_url`, `station_detail`, `list_detail/{listId}`, and `tag/{tag}` resolve explicit titles. Parameterized titles decode a URL-encoded tag value from the back-stack entry arguments.

If neither rule matches, the label derived from the topmost destination hierarchy falls back to the resource associated with the matching `RootDestination`, or `nav_now_playing` otherwise. This keeps the title coherent even for deep nested sub-routes.

The navigation host declares `startDestination = RootDestination.NowPlaying.route`, which is why the initial status always begins there.

```mermaid
flowchart TD
    Entry(["TopAppBar composes title"]) --> GetBackStack["Read currentBackStackEntry"]
    GetBackStack --> MatchRoot{"Does destination match<br/>a RootDestination hierarchy?"}
    MatchRoot -->|"Yes"| UseLabelRes["Use RootDestination.labelRes"]
    MatchRoot -->|"No"| UseNowPlaying["Use nav_now_playing"]
    GetBackStack --> RouteMap{"Does route match<br/>explicit cases?"}
    RouteMap -->|"Yes"| ResolveRoute["Resolve literal or decoded title"]
    RouteMap -->|"No"| ChooseFallback["Choose labelRes or nav_now_playing"]
```

**Diagram sources**
- [NetRadioApp.kt:120-162](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L120-L162)
- [NetRadioApp.kt:163-199](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L163-L199)
- [NetRadioApp.kt:275-305](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L275-L305)

### Navigation Graph
The navigation graph contains both root-level destinations and discovery/detail sub-routes:

| Route string | Composable screen | Parameters | Notes |
| --- | --- | --- | --- |
| `now_playing` | `NowPlayingScreen` | None | Start destination; hides mini-player |
| `stations` | `StationsScreen` | None | Opens popular, nearby, genres, favourites, recents, and add-by-url screens |
| `search` | `SearchScreen` | None | Navigates to `station_detail`; play navigates to Now Playing |
| `settings` | `SettingsScreen` | None | Passes list IDs through navigation |
| `list_detail/{listId}` | `ListDetailScreen` | `listId` | Selected list detail |
| `favourites_root` / `favourites` | `FavouritesScreen` | None | Both map to the same screen type |
| `recents_root` / `recents` | `RecentsScreen` | None | Both map to the same screen type |
| `popular` | `PopularStationsScreen` | None | Discover view |
| `country` | `CountryStationsScreen` | None | Discover view |
| `genres` | `GenresScreen` | None | Emits a tag before navigating |
| `tag/{tag}` | `TagStationsScreen` | `tag` | UTF-8-encoded tag |
| `add_by_url` | `AddByUrlScreen` | None | Plays immediately after adding |
| `station_detail` | `StationDetailScreen` | None | Plays station and returns to Now Playing |

```mermaid
graph LR
    Start["now_playing"] --> Stations["stations"]
    Start --> Search["search"]
    Start --> Settings["settings"]
    Start --> Favourites["favourites / favourites_root"]
    Start --> Recents["recents / recents_root"]

    Stations --> Popular["popular"]
    Stations --> Country["country"]
    Stations --> Genres["genres"]
    Stations --> ListDetail["list_detail/{listId}"]
    Stations --> AddByURL["add_by_url"]

    Genres --> Tag["tag/{tag}"]

    Search --> Detail["station_detail"]
    Popular --> Detail
    Country --> Detail
    Genres --> Detail
    Tag --> Detail
    Favourites --> Detail
    Recents --> Detail
    ListDetail --> Detail
    AddByURL --> Start
    Detail --> Start
```

**Diagram sources**
- [NetRadioApp.kt:275-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L275-L444)

### Floating Mini-Player Overlay
When a current station exists and the current route is not exactly `now_playing`, the bottom bar renders a floating row containing the station name, a play/pause toggle driven by `PlayerManager.isPlaying`, and a stop action calling `PlayerManager.stop(ctx)`. Playback also updates recents through `SettingsStore.addRecent` on an IO coroutine scope.

```mermaid
sequenceDiagram
    participant Screen as "Non-NowPlaying Screen"
    participant Player as "PlayerManager"
    participant Store as "SettingsStore"

    Screen->>Player: "play(context, station)"
    Player->>Store: "addRecent(context, station)"
    Player-->>Screen: "currentStation and isPlaying StateFlows update"
    Screen->>Screen: "Render mini-player row"
    Screen->>Player: "togglePlayPause()"
    Screen->>Player: "stop(context)"
```

**Diagram sources**
- [NetRadioApp.kt:199-274](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L199-L274)
- [PlayerManager.kt:72-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L182)

**Section sources**
- [NetRadioApp.kt:199-274](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L199-L274)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

### Common Pitfalls
| Pitfall | Risk | Mitigation |
| --- | --- | --- |
| Reading settings before DataStore emits | First read may appear null even though `collectAsState(initial = true)` provides a safe default for the theme boolean | Always collect through `collectAsState` with a reasonable initial value instead of blocking reads at startup |
| Assuming one theme emission | Changing the theme causes recomposition, but components must observe the correct `MaterialTheme.colorScheme` values | Access colors inside `LocalContext`-aware composables, not during static construction |
| Using stale route strings | Hard-coded literals like `favourites` or `favourites_root` both exist, and typos can reach unexpected screens | Prefer constants defined by `RootDestination` |
| Missing parameter decoding | Decoding assumes a valid tag; malformed input should fall back to the raw string | Wrap decoding in exception handling and keep the original parameter as a fallback |
| Not hiding the mini-player on Now Playing | Users would see redundant controls | Compare `currentDestination?.route == RootDestination.NowPlaying.route` |
| Forgetting background permission | Notification requests fail silently on Android 13+ | Request `POST_NOTIFICATIONS` through `rememberLauncherForActivityResult` when applicable |

**Section sources**
- [MainActivity.kt:10-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L20)
- [NetRadioApp.kt:99-162](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L99-L162)
- [NetRadioApp.kt:199-274](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L199-L274)
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Dependency Analysis
Bootstrap dependencies flow downward from the activity into stored state, theming, navigation, and playback.

```mermaid
graph TD
    MainActivity["MainActivity"] --> SettingsStore["SettingsStore"]
    MainActivity --> NetRadioTheme["NetRadioTheme"]
    NetRadioTheme --> Colors["LightColors and DarkColors"]
    NetRadioTheme --> NetRadioApp["NetRadioApp"]
    NetRadioApp --> NavController["NavController"]
    NetRadioApp --> SplashScreen["SplashScreen"]
    NetRadioApp --> PlayerManager["PlayerManager"]
    PlayerManager --> SettingsStore
    SettingsStore --> DataStore["Android DataStore"]
    NetRadioApp --> Windows["Window and WindowInsetsController"]
```

**Diagram sources**
- [MainActivity.kt:10-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L20)
- [NetRadioApp.kt:82-199](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L82-L199)
- [SettingsStore.kt:23-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L23-L38)
- [PlayerManager.kt:72-113](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L113)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Performance Considerations
- Collect the theme state once in `setContent`; theme changes trigger recomposition of the whole tree, so keep heavy work out of the content lambda.
- Avoid unnecessary recomposition inside the top bar by caching `currentBackStackEntryAsState()` outside expensive computations.
- Keep splash work minimal. The current layout inflates only an image and a background box, which is suitable for a two-second window.
- Mini-player rows should not compose when the user is viewing the full Now Playing screen; the route check already prevents this.
- Recents are capped at twenty entries, limiting JSON size growth across sessions.
- Status-bar updates run only when the view is not in edit mode and apply both colour and appearance-light modifiers together.

## Troubleshooting Guide
| Symptom | Likely cause | What to inspect |
| --- | --- | --- |
| Status bar does not update on theme switch | Window insets controller was skipped or context is invalid | Confirm `LocalView.current` is available and `window.statusBarColor` and `isAppearanceLightStatusBars` run inside `SideEffect` |
| Theme reverts after app restart | `setDark` was never called or failed | Verify `SettingsStore.setDark` writes succeed and `isDark(context)` returns `Flow<Boolean>` |
| Mini-player disappears unexpectedly | Current destination route exactly equals `now_playing` | Check the exact comparison rather than hierarchy-based matching |
| Navigation does not return to expected screen | Multiple routes map to the same screen class | Inspect both `favourites`/`favourites_root` and `recents`/`recents_root` mappings |
| Play adds a station repeatedly | Recent entry duplicates are removed before insertion | Inspect the filter-before-add logic in `addRecent` |
| Error notifications do not appear | Permission not granted | Confirm `POST_NOTIFICATIONS` request on Android 13+ |

**Section sources**
- [NetRadioApp.kt:99-119](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L99-L119)
- [SettingsStore.kt:97-121](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L97-L121)
- [NetRadioApp.kt:275-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L275-L444)

## Conclusion
NetRadio’s bootstrap sequence is deliberately incremental: `MainActivity` establishes a safe dark-mode default, then lets DataStore refine it through a `StateFlow`. The two-second splash keeps early rendering predictable before the navigation shell appears. `NetRadioApp` centralizes the theme-driven top bar, status-bar colouring, six-tab navigation, parameterized routes, and conditional mini-player visibility. Keeping route constants centralized, collecting settings through flows, and guarding non-now-playing UI behind explicit route checks makes the bootstrap and navigation behavior consistent across processes, configuration changes, and theme switches.