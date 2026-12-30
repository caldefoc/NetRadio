# UI & Theme System

<cite>
**Referenced Files in This Document **
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [FavouritesScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
- [SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
- [StationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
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

This document describes NetRadio's Material 3 user interface system with a focus on theming, reusable components, Compose patterns, responsive/layout guidance, and accessibility compliance. The app is an internet radio browser and player built with Jetpack Compose and Material 3; its colour vocabulary comes from a calm green palette derived from the launcher icon (charcoal + lime), producing mint containers, dark-surface themes, and consistent contrast ratios across light and dark modes.

The theme root is defined in `Theme.kt`, consumed by `NetRadioTheme` and wrapped around all screens inside `MainActivity`. The central list item used throughout every station-list screen is `StationListItem`. Screens demonstrate state hoisting from `StateFlow.collectAsState`, one-shot effects via `LaunchedEffect`, coroutine scoping for persistence, and use of `MaterialTheme` tokens for colour semantics rather than hard-coded colours.

[No sources needed since this section summarizes without analyzing specific files]

## Project Structure

The UI layer lives under `com.netradio.app.ui`:

- `theme/Theme.kt` — defines `LightColors`, `DarkColors`, and the `NetRadioTheme` composable that installs a `MaterialTheme` with the computed `ColorScheme`.
- `NetRadioApp.kt` — root application shell: splash gate, navigation host, top bar, bottom mini-player surface, status-bar accent, and notification-permission handling.
- `components/StationListItem.kt` — the shared card-row component used by every list screen.
- `screens/*.kt` — per-screen composables that consume stores (`SettingsStore`, `CacheStore`) and the `StationListItem` component.
- `store/SettingsStore.kt` — persisted settings provider for dark mode, favourites, recents, and custom lists (used heavily by screens to derive local UI state).

```mermaid
graph TB
    MainActivity["MainActivity<br/>Compose entry point"] --> NetRadioTheme["NetRadioTheme<br/>colorScheme provider"]
    NetRadioTheme --> NetRadioApp["NetRadioApp<br/>NavigationHost + TopBar + BottomSurface"]
    NetRadioApp --> StationsScreen["StationsScreen"]
    NetRadioApp --> PopularStationsScreen["PopularStationsScreen"]
    NetRadioApp --> SearchScreen["SearchScreen"]
    NetRadioApp --> FavouritesScreen["FavouritesScreen"]
    NetRadioApp --> RecentsScreen["RecentsScreen"]
    NetRadioApp --> ListDetailScreen["ListDetailScreen"]
    NetRadioApp --> StationDetailScreen["StationDetailScreen"]
    StationsScreen --> StationListItem["StationListItem"]
    PopularStationsScreen --> StationListItem
    SearchScreen --> StationListItem
    FavouritesScreen --> StationListItem
    RecentsScreen --> StationListItem
    ListDetailScreen --> StationListItem
```

**Diagram sources **
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Core Components

### Theme tokens and factories

`Theme.kt` defines two private factory constants — `LightColors` and `DarkColors` — each created through `lightColorScheme` / `darkColorScheme`. Both expose the standard Material 3 token set: `primary`, `secondary`, `tertiary`, `background`, `surface`, `error` and their `on*` / `container` variants, plus the full `surfaceContainer*` ramp (`surfaceContainerLowest` … `surfaceContainerHighest`) and inverse tokens. The comment above `LightColors` records the design intent: the palette is derived from the launcher icon (charcoal + lime), producing a calm green-teal family so the top bar, navigation bar, buttons, and accents all share one hue.

| Token | Light value | Dark value | Semantic role |
|---|---|---|---|
| `primary` | `0xFF256D52` (deep teal) | `0xFF93D5B4` | Brand accent for icons, toggles, badges |
| `secondary` | `0xFF4F635A` | `0xFFB1CCBD` | Secondary accent for containers and chips |
| `tertiary` | `0xFF5A6B22` | `0xFFB4CE67` | Tertiary emphasis, e.g. list-row accents |
| `background` | `0xFFF5F8F6` | `0xFF111412` | Page background |
| `surface` | `0xFFF5F8F6` | `0xFF111412` | Surface base, paired with `onSurface` |
| `error` | `0xFFBA1A1A` | `0xFFFFB4AB` | Error states and destructive actions |

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

### NetRadioTheme wrapper

`NetRadioTheme(darkTheme: Boolean = true, content: @Composable () -> Unit)` selects the matching colour scheme based on `darkTheme` and installs it via `MaterialTheme(colorScheme = colors, content = content)`. It is the single entry point through which all downstream composables obtain their colour tokens; no composable should hard-code `Color(...)` literals for UI elements.

`MainActivity` subscribes to the persisted dark preference and calls `setContent { NetRadioTheme(darkTheme = dark) { NetRadioApp() } }`, so toggling the switch persists and propagates into the theme root immediately.

**Section sources**
- [Theme.kt:81-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L81-L89)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)

### Colour usage rules enforced across the codebase

1. **Surface tinting for card rows.** Every list row uses `CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)` (or `.secondaryContainer` / `.tertiaryContainer` where semantically distinct). This guarantees container/background separation on both light and dark backgrounds without redeclaring colours.
2. **Contrast against the dark background.** Text colours come from `onPrimaryContainer` / `onSecondaryContainer` / `onSurfaceVariant`, which are chosen by Material to contrast with their respective containers. For example, the top bar uses `TopAppBarDefaults.topAppBarColors(containerColor = primaryContainer, titleContentColor = onPrimaryContainer)`.
3. **Status bar accent applied from the window inset controller.** Inside `NetRadioApp`, the current `statusBarColor` is computed from `MaterialTheme.colorScheme.primaryContainer`, converted with `toArgb()`, then applied to the activity window's `statusBarColor` and paired with `WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDark` — where `isDark` is derived from `MaterialTheme.colorScheme.background.luminance() < 0.5f`. A guard `if (!view.isInEditMode)` prevents execution during layout inspection / previews.

```mermaid
flowchart TD
    Start(["NetRadioApp composable"]) --> ReadCols["Read colorScheme from MaterialTheme"]
    ReadCols --> ComputeAccent["Compute statusBarColor = colorScheme.primaryContainer"]
    ComputeAccent --> IsDark{"background luminance < 0.5?"}
    IsDark --> ApplySE["SideEffect writes window.statusBarColor<br/>and appearanceLightStatusBars flag"]
    ApplySE --> InEdit{"view.isInEditMode?"}
    InEdit -->|Yes| Skip["Skip window writes (preview-safe)"]
    InEdit -->|No| ApplySE
```

**Diagram sources **
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

**Section sources**
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [StationsScreen.kt:1-68](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt#L1-L68)

## Architecture Overview

The UI tree is rooted at `MainActivity`, which hosts a single `NetRadioTheme` providing a `MaterialTheme`. `NetRadioApp` builds the navigation shell: a splash gate (`remember { mutableStateOf(true) }` cleared after a `delay(2000)`), a `NavigationHost` backed by `rememberNavController()`, a `TopAppBar` whose container/title colours track the active destination, and a bottom `Surface` showing a persistent mini-player only when `PlayerManager.currentStation` is non-null and the destination is not `NowPlaying`. All screens subscribe to data via `collectAsState` on `StateFlow` objects and hand back callback lambdas for side effects.

```mermaid
graph LR
    subgraph "Shell"
        MainActivity
        NetRadioTheme
        NetRadioApp
    end
    subgraph "Screens"
        S1["StationsScreen"]
        S2["PopularStationsScreen"]
        S3["SearchScreen"]
        S4["FavouritesScreen"]
        S5["RecentsScreen"]
        S6["ListDetailScreen"]
        S7["StationDetailScreen"]
    end
    subgraph "Data"
        Store["SettingsStore"]
        Cache["CacheStore"]
        VM["ViewModel + StateFlow"]
    end
    MainActivity --> NetRadioTheme
    NetRadioTheme --> NetRadioApp
    NetRadioApp --> S1
    NetRadioApp --> S2
    NetRadioApp --> S3
    NetRadioApp --> S4
    NetRadioApp --> S5
    NetRadioApp --> S6
    NetRadioApp --> S7
    S1 --> Store
    S2 --> Store
    S3 --> Store
    S4 --> Store
    S5 --> Store
    S6 --> Store
    S2 --> VM
    S3 --> Cache
```

**Diagram sources **
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)

## Detailed Component Analysis

### StationListItem — the central reusable row

`StationListItem` is the single source of truth for how every station row is rendered. Its API consists of typed props plus optional extension points.

| Prop | Type | Purpose |
|---|---|---|
| `station` | `Station` | Data binding: name, country, tags, favicon, url fields |
| `isFavourite` | `Boolean` | Drives the filled vs outlined favourite icon and tint |
| `onPlay` | `() -> Unit` | Card-level play action (attached to the whole card via `clickable`) |
| `onToggleFavourite` | `() -> Unit` | Switches the station's favourite state |
| `onOpenDetail` | `() -> Unit` | Navigates to `StationDetailScreen` for that station |
| `extraAction` | `(@Composable () -> Unit)?` | Optional trailing icon slot (e.g. remove-from-list) |

**Layout structure.** The outermost element is a `Card` with `RoundedCornerShape(8.dp)`, default elevation of `2.dp`, padding of `8.dp` horizontally / `4.dp` vertically, and `containerColor = MaterialTheme.colorScheme.surfaceContainer`. Its modifier chains `.padding(...).clickable { onPlay() }`, so tapping anywhere on the row triggers playback. Inside sits a Material 3 `ListItem`:

- `headlineContent` → station name (`titleMedium`, single line, ellipsis overflow), falling back to `"Unknown"`.
- `supportingContent` → country + tags joined by a bullet (`bodySmall`, single line, ellipsis).
- `leadingContent` → `AsyncImage` sized at `40.dp`; `model = station.favicon`, with placeholder and error both bound to the app launcher mipmap resource so a missing favicon never leaves an empty gap.
- `trailingContent` → a `Row` that optionally renders `extraAction()` first, then the favourite `IconButton` (icon toggled between `Icons.Filled.Favorite` and `Icons.Outlined.FavoriteBorder`; tint is `primary` when favoured, `onSurfaceVariant` otherwise), followed by the info `IconButton` using `Icons.Filled.Info`.

**Accessibility labels.** Each trailing `Icon` carries a `contentDescription` — `"Favourite"` and `"Info"` respectively — ensuring talk-back can announce purpose even though the row is already labelled by headline text. The `AsyncImage` sets `contentDescription = null` because the station name already communicates the artwork's meaning.

**State handling.** The component is deliberately stateless: it receives boolean state from the caller and exposes callbacks. `isFavourite` is recomputed per row from the caller's `SettingsStore.favourites(ctx).collectAsState(...)` set, and the actual mutation is delegated to `SettingsStore.toggleFavourite(ctx, station)`.

**Performance considerations.** Two areas matter most:
- Image decoding: `AsyncImage` delegates loading to Coil. Because every row constructs its own `painterResource(R.mipmap.ic_launcher)` expressions, placeholder/error painter references are cheap but not cached; the real cost is network decoding of `station.favicon`. Rows are rendered inside `LazyColumn` with stable `key` lambdas (`itemsIndexed(filtered, key = { idx, _ -> idx })`), avoiding unnecessary re-decoding when the surrounding list rebinds.
- Layout passes: `StationListItem` itself does not hold any `remember` state, so it only recomposes when its inputs change. Because `StationListItem` reads no `MaterialTheme` beyond what `CardDefaults` and `ListItem` read internally, swapping the theme at the root does not trigger row recomposition solely due to colour access; however, capturing `MaterialTheme.colorScheme.*` values too early outside the consumer will capture stale values. See the troubleshooting section for details.

```mermaid
classDiagram
    class StationListItem {
        +Station station
        +Boolean isFavourite
        +onPlay() void
        +onToggleFavourite() void
        +onOpenDetail() void
        +extraAction() composable?
    }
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
    }
    class ListItem {
        +headlineContent()
        +supportingContent()
        +leadingContent()
        +trailingContent()
    }
    class AsyncImage {
        +model String
        +placeholder painter
        +error painter
    }
    StationListItem --> Station : "binds"
    StationListItem --> ListItem : "wraps"
    ListItem --> AsyncImage : "leading content"
```

**Diagram sources **
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### Screen usage patterns (state hoisting, effects, transitions)

Across the screens, four patterns recur and define the project's Compose style:

**1. Collecting `StateFlow` with `collectAsState`.** Every screen reads persisted data declaratively:
- `FavouritesScreen` collects `SettingsStore.favourites(ctx)` as a `Set<String>` and `favouriteStations(ctx)` as `List<Station>`;
- `RecentsScreen` collects `SettingsStore.recent(ctx)`;
- `SettingsScreen` collects `SettingsStore.isDark(ctx)` and `customLists(ctx)`;
- `PopularStationsScreen` collects `CacheStore.popular(ctx)`;
- `StationDetailScreen` collects `StationStore.selected`.

All provide `initial = ...` defaults so the UI can render before the first emissions.

**2. Using `remember` for non-recomputable values.** Local search queries are held with `var searchQuery by remember { mutableStateOf("") }`. In `PopularStationsScreen` and `RecentsScreen`, expensive conversions are wrapped: e.g. mapping `RecentEntry` to `Station` objects is done inside a `remember(recents.value) { ... }` block so it only reruns when the source list changes.

**3. One-shot side effects with `LaunchedEffect`.** Screens perform work keyed to keys or once:
- `FavouritesScreen` keys on `favStations`: `LaunchedEffect(favStations) { vm.load(favStations) }`;
- `PopularStationsScreen` loads on mount with `LaunchedEffect(Unit) { vm.load() }` and caches results with `LaunchedEffect(state.value.results) { if (results.isNotEmpty()) CacheStore.setPopular(...) }`;
- `NetRadioApp` gates the splash with `LaunchedEffect(Unit) { delay(2000); showSplash = false }` and requests notification permission on Android 13+ inside a guarded `LaunchedEffect`.

**4. Animating list reorder with `updateTransition`.** Reorder-like transitions are driven by `updateTransition` over animated state, letting items move smoothly between positions as the backing list changes.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "FavouritesScreen"
    participant VM as "FavouritesViewModel"
    participant Repo as "RadioRepository"
    participant Store as "SettingsStore"

    User->>Screen: open Favourites
    Screen->>Store: collect favourites()
    Screen->>Store: collect favouriteStations()
    Screen->>VM: load(favStations)
    VM->>Repo: stationsByUuids(uuids)
    Repo-->>VM: fresh metadata or empty
    VM-->>Screen: StateFlow emits FavouritesUiState
    Screen->>Screen: filter by searchQuery
    Screen->>Screen: StationListItem(isFavourite = ...)
    User->>Screen: tap toggle favourite
    Screen->>Store: toggleFavourite(station)
    Store-->>Screen: Flow emits updated set
```

**Diagram sources **
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

**Section sources**
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [SettingsScreen.kt:1-186](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L1-L186)

### Adding a new theme-aware property to an existing component

To add a theme-driven prop to a component such as `StationListItem`:

1. Add a typed parameter (for example `showDivider: Boolean = false`) alongside the existing props.
2. Derive any colour or shape decisions from `MaterialTheme.colorScheme` rather than accepting raw `Color` arguments, so callers automatically pick up light/dark variants.
3. Apply the derived value inside the affected element (e.g. a border via `Modifier.border` using `colorScheme.outline`, or a `cardColors` override using `colorScheme.secondaryContainer`).
4. Wire the call site in each screen to pass the computed `isFavourite` value consistently with the existing pattern.

Because `StationListItem` currently reads colours directly from `CardDefaults.cardColors` and `ListItem` internals, adding a new semantic branch keeps the component stable and testable while still honouring the global palette.

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [StationsScreen.kt:1-68](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt#L1-L68)

### Introducing a `@Preview`-friendly component variant

When you add a preview for a theme-dependent component:

1. Create a companion `@Preview` function annotated with `@Preview` and, if the component reads colours from the theme, wrap its body in `NetRadioTheme(darkTheme = false) { ... }` and/or `NetRadioTheme(darkTheme = true) { ... }` so both palettes render.
2. Pass synthetic but representative `Station` instances (with `id`, `name`, `favicon`, and `country`) so images resolve to the fallback launcher icon rather than failing silently.
3. If your component reads `LocalContext` or window insets, guard those branches with `if (!LocalInspectionContext.current.isDesignTime)` or similar to avoid crashes in the designer.

This mirrors the existing approach in `NetRadioApp`, where window writing is guarded by `if (!view.isInEditMode)`.

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Dependency Analysis

The UI depends on several layers. Colours flow from `Theme.kt` into `MaterialTheme`; screens depend on `SettingsStore` and `CacheStore` for data; list screens depend on `StationListItem`; and the app shell depends on `PlayerManager` for the persistent bottom surface.

```mermaid
graph TB
    Theme["Theme.kt<br/>LightColors / DarkColors"]
    AppShell["NetRadioApp.kt"]
    Mains["MainActivity.kt"]
    Slab["StationListItem.kt"]
    S1["StationsScreen.kt"]
    S2["PopularStationsScreen.kt"]
    S3["SearchScreen.kt"]
    S4["FavouritesScreen.kt"]
    S5["RecentsScreen.kt"]
    S6["ListDetailScreen.kt"]
    S7["StationDetailScreen.kt"]
    Store["SettingsStore.kt"]
    Player["PlayerManager"]
    
    Theme --> AppShell
    Theme --> Slab
    Mains --> AppShell
    AppShell --> S1
    AppShell --> S2
    AppShell --> S3
    AppShell --> S4
    AppShell --> S5
    AppShell --> S6
    AppShell --> S7
    S1 --> Slab
    S2 --> Slab
    S3 --> Slab
    S4 --> Slab
    S5 --> Slab
    S6 --> Slab
    S2 --> Player
    S4 --> Player
    S5 --> Player
    Slab --> Store
    S1 --> Store
    S2 --> Store
    S3 --> Store
    S4 --> Store
    S5 --> Store
    S6 --> Store
```

**Diagram sources **
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Performance Considerations

- **Avoid premature colour capture.** Capturing `MaterialTheme.colorScheme.primary` or similar at composable construction time (outside the element that needs it) captures the previous theme and leads to stale tints after a theme switch. Always read tokens inside the affected element or inside a `CompositionLocal`-aware consumer such as `CardDefaults` / `ListItem`.
- **Keep list-item composables stateless.** `StationListItem` holds no internal state, so changing `isFavourite` at the call site is sufficient and avoids per-row `remember` churn.
- **Use stable keys in lazy lists.** Every `LazyColumn` in the screens uses `itemsIndexed(list, key = { idx, _ -> idx })`. Providing a stable identity prevents unnecessary recreation of rows when data changes.
- **Wrap expensive mappings in `remember`.** Converting `RecentEntry` to `Station` or computing filtered lists should be memoized (`remember(recents.value) { }`) so repeated recompositions do not rebuild object graphs.
- **Defer heavy work off the main thread.** ViewModels launch repository calls on `Dispatchers.IO`; `LaunchedEffect` is used for short-lived one-shot tasks; `rememberCoroutineScope()` scopes persistence writes.
- **Guard preview and design-time code.** Window writes and activity-result launches are gated behind `!view.isInEditMode` or inspection checks so previews remain fast.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Images fail silently in CI emulators

`StationListItem` falls back to the launcher mipmap resource for both placeholder and error cases. On headless emulators or CI agents without a display server, `AsyncImage` may emit errors without visible feedback. Confirm behaviour by:
- Rendering the same `Station` in a `@Preview` to verify the fallback icon appears.
- Ensuring `favicon` is non-null so the `error` branch only triggers for unreachable URLs, not missing data.
- Checking logs for Coil decode failures and confirming the fallback painter is present at compile time.

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)

### Theme toggle lag when recomposing many rows

A rapid theme switch causes `MaterialTheme` to replace the `ColorScheme`, which invalidates every composition node reading the theme. Symptoms include jank when navigating large lists after toggling dark/light. Mitigations:
- Ensure list rows do not compute derived colours inline; rely on `MaterialTheme.colorScheme` tokens read directly by `Card` / `ListItem`.
- Avoid creating large intermediate collections during recomposition; keep filtering inside `remember` blocks tied to the query string.
- Keep row-level state minimal — pass booleans (`isFavourite`) and callback lambdas rather than storing mutable state inside the row.

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)

### Incorrect tinting when `MaterialTheme` colours are captured too early

If a colour is resolved outside the target element — for example computing a `Color` variable at the top of a long list screen and passing it down — it will not update when the user switches themes. Correct by moving the `MaterialTheme.colorScheme.*` read into the element that renders the coloured content, or let Material primitives (such as `CardDefaults.cardColors`) perform the resolution. The same rule applies to `LocalInspectionContext`-driven logic.

**Section sources**
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

### Status bar contrast mismatch

`NetRadioApp` computes `isDark` from `background.luminance() < 0.5f`. Any theme that pairs a very mid-tone background with a light-status-bar flag risks poor legibility. Prefer keeping the `background` token either clearly light (`0xFFF5F8F6`) or clearly dark (`0xFF111412`) so the luminance threshold correctly distinguishes the two modes.

**Section sources**
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

## Conclusion

NetRadio's UI system centres on a small, well-defined theme surface in `Theme.kt` with a calm green-teal palette derived from the launcher icon, exposed through a single `NetRadioTheme` composable. Every screen consumes colours via `MaterialTheme` tokens, and the only meaningful theme-facing hook is the `darkTheme` boolean. `StationListItem` is the shared list primitive that standardises how stations appear, including image fallbacks, trailing actions, and accessibility labels. Screens consistently hoist state from `StateFlow`, use `remember` for memoisation, and apply `LaunchedEffect` for one-shot persistence work. With attention to the three known pitfalls — silent image failures in CI, theme-toggle recomposition cost, and stale colour capture — the system scales cleanly as new screens and behaviours are added.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Reference table: screens and their collected flows

| Screen | Primary `collectAsState` sources | Extra concerns |
|---|---|---|
| `StationsScreen` | None (local `remember` list) | Pure menu grid driving navigation callbacks |
| `PopularStationsScreen` | `vm.ui`, `CacheStore.popular(ctx)` | Loading/error progress, caching results |
| `SearchScreen` | `vm.uiState`, `CacheStore.recentSearches(ctx)` | Recent-term suggestions, keyboard IME actions |
| `FavouritesScreen` | `SettingsStore.favourites(ctx)`, `favouriteStations(ctx)` | VM-driven refresh of favourite metadata |
| `RecentsScreen` | `SettingsStore.recent(ctx)` | Mapping `RecentEntry` to `Station` |
| `ListDetailScreen` | `SettingsStore.customLists(ctx)` | Remove-from-list `extraAction` slot |
| `StationDetailScreen` | `StationStore.selected` | Share intent, detail fields |
| `SettingsScreen` | `SettingsStore.isDark(ctx)`, `customLists(ctx)` | Export/import backup, version display |

**Section sources**
- [StationsScreen.kt:1-68](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt#L1-L68)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [FavouritesScreen.kt:1-106](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L1-L106)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L1-L77)
- [ListDetailScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L1-L77)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)
- [SettingsScreen.kt:1-186](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L1-L186)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)