# Theming, Mini-Player Overlay & Status Bar Integration

<cite>
**Referenced Files in This Document**
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [colors.xml](file://app/src/main/res/values/colors.xml)
- [themes.xml](file://app/src/main/res/values/themes.xml)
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

## Introduction

This document explains the Material 3 theming layer for NetRadio and how it couples to the app shell at runtime. The theme is intentionally minimal: two color schemes define the visual identity, and the shell derives its status bar appearance from those colors instead of duplicating contrast logic. The mini-player overlay also participates in this coupling — its container colour and border colour are read from `MaterialTheme.colorScheme`, so switching between light and dark mode changes both surface tone and border visibility consistently.

The goal is to make these relationships explicit so that adding a new semantic colour role does not silently break contrast in either mode.

## Project Structure

The relevant code lives under `app/src/main`:

| Layer | Path | Responsibility |
| --- | --- | --- |
| Theme definition | `ui/theme/Theme.kt` | Defines light/dark schemes and the single Compose wrapper |
| App shell | `ui/NetRadioApp.kt` | Scaffold, top bar, navigation, mini-player overlay, status bar management |
| Activity entry | `MainActivity.kt` | Reads user preference and installs `NetRadioTheme` |
| Playback state | `player/PlayerManager.kt` | Emits current station and play state as `StateFlow`s |
| XML resources | `res/values/colors.xml`, `themes.xml` | Legacy XML tokens and Android manifest theme defaults |

```mermaid
graph TB
    MainActivity["MainActivity<br/>installs NetRadioTheme"]
    Theme["NetRadioTheme<br/>LightColors / DarkColors"]
    Shell["NetRadioApp<br/>Scaffold + NavigationBar"]
    StatusBar["Status Bar<br/>WindowCompat"]
    Player["PlayerManager<br/>currentStation / isPlaying"]
    MiniPlayer["Mini-Player Overlay"]
    TopBar["TopAppBar"]
    NavBar["NavigationBar"]

    MainActivity --> Theme
    Theme --> Shell
    Shell --> TopBar
    Shell --> MiniPlayer
    Shell --> NavBar
    Shell --> StatusBar
    MiniPlayer --> Player
    TopBar --> Theme
    NavBar --> Theme
    StatusBar --> Theme
```

**Diagram sources**
- [MainActivity.kt:10-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L19)
- [Theme.kt:76-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L76-L89)
- [NetRadioApp.kt:84-144](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L84-L144)
- [NetRadioApp.kt:196-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L196-L245)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

**Section sources**
- [MainActivity.kt:10-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L19)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

## Core Components

### `LightColors` and `DarkColors`

`Theme.kt` defines two private scheme builders:

- `LightColors` builds a `lightColorScheme` whose base palette comes from charcoal plus lime, producing a calm green-teal family with mint containers.
- `DarkColors` builds a matching `darkColorScheme`. Every role has an explicit opposite luminance pair — for example, the dark `background` is near-black while `onBackground` is a light neutral.

No typography or shape override is applied. The `NetRadioTheme` composable chooses between the two schemes using `darkTheme` and forwards them to `MaterialTheme(colorScheme = colors, content = content)`. Screens therefore consume Material 3 defaults for text sizing, headline styles, rounded shapes, elevation mapping, and type scale.

| Scheme | Key role values |
| --- | --- |
| Light | `primaryContainer` is a light mint surface; `background` and `surface` share the same pale value |
| Dark | `primaryContainer` becomes a deep muted teal; `background` and `surface` share a dark charcoal |

Because `outlineVariant` is defined separately from the background, it can remain visible on both modes without being identical to the surface.

**Section sources**
- [Theme.kt:10-75](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L10-L75)
- [Theme.kt:76-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L76-L89)

### Semantic roles consumed by the shell

Only four roles are actually used by the app shell:

| Role | Where it is used | Purpose |
| --- | --- | --- |
| `primaryContainer` | Top bar container, bottom-navigation container | Provides the themed background for elevated chrome |
| `secondaryContainer` | Mini-player Surface background | Gives the mini-player a clearly separated, lower-emphasis surface |
| `outlineVariant` | Mini-player border stroke | Renders a subtle border that contrasts with both backgrounds |
| `background.luminance()` | Status-bar darkness decision | Computes whether icons should be light or dark |

The first three roles determine what pixels get painted. The fourth derives contrast automatically, which is important because it ties the status bar icon colour directly to the same background token that controls all other surfaces.

**Section sources**
- [NetRadioApp.kt:112-118](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L112-L118)
- [NetRadioApp.kt:120-126](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L120-L126)
- [NetRadioApp.kt:196-205](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L196-L205)
- [NetRadioApp.kt:245-246](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L245-L246)

## Architecture Overview

`NetRadioTheme` sits above `NetRadioApp`, which itself wraps every screen inside a `Scaffold`. The status bar is configured once per recomposition of the shell through a `SideEffect`, while playback state flows outward from `PlayerManager` into the overlay.

```mermaid
graph TB
    subgraph "Compose Tree"
        Entry["MainActivity.setContent"]
        Wrapper["NetRadioTheme"]
        Shell["NetRadioApp"]
        Scaff["Scaffold"]
        Top["TopAppBar"]
        Mini["Mini-Player Surface"]
        Nav["NavigationBar"]
        Routes["NavHost + screens"]
    end

    subgraph "Runtime State"
        Flow1["PlayerManager.currentStation"]
        Flow2["PlayerManager.isPlaying"]
        Settings["SettingsStore.isDark"]
    end

    Entry --> Wrapper
    Wrapper --> Shell
    Shell --> Scaff
    Scaff --> Top
    Scaff --> Mini
    Scaff --> Nav
    Scaff --> Routes
    Shell --> Flow1
    Shell --> Flow2
    Entry --> Settings
    Mini --> Flow1
    Mini --> Flow2
```

**Diagram sources**
- [MainActivity.kt:12-18](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L18)
- [Theme.kt:76-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L76-L89)
- [NetRadioApp.kt:84-110](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L84-L110)
- [NetRadioApp.kt:128-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L128-L245)
- [PlayerManager.kt:23-34](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L23-L34)

## Detailed Component Analysis

### `NetRadioTheme` and colour selection

The theme function accepts `darkTheme` (defaulting to `true`) and forwards `content` into `MaterialTheme`. Selection is a simple branch over `darkTheme`; there is no dynamic colour generation, feature flag, or runtime palette extraction.

This simplicity is intentional. Because the entire app uses tokens rather than hard-coded hex values, swapping the chosen scheme automatically updates every consumer. The trade-off is that any consumer referencing an undeclared role or falling back to a default must still behave correctly when `darkTheme` changes — which is why the shell reads `background.luminance()` rather than storing a second boolean.

```mermaid
flowchart TD
    Start(["NetRadioTheme(darkTheme, content)"]) --> Branch{"darkTheme?"}
    Branch -->|true| PickDark["Select DarkColors"]
    Branch -->|false| PickLight["Select LightColors"]
    PickDark --> Wrap["MaterialTheme(colorScheme = selected)"]
    PickLight --> Wrap
    Wrap --> Content["Render content"]
```

**Diagram sources**
- [Theme.kt:76-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L76-L89)

**Section sources**
- [Theme.kt:76-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L76-L89)
- [MainActivity.kt:12-18](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L18)

### Status-bar management in `NetRadioApp`

Inside `NetRadioApp`, two values are computed from the active theme before the scaffold renders:

1. `statusBarColor` is assigned from `MaterialTheme.colorScheme.primaryContainer`.
2. `isDark` is derived by calling `luminance()` on `background` and comparing it against `0.5f`.

Both are then guarded by `if (!view.isInEditMode)`, and window mutation is wrapped in a `SideEffect`. Inside that effect:

- `window.statusBarColor` receives the ARGB form of `primaryContainer`.
- `WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars` is set to the negation of `isDark`.

The guard prevents crashes during layout preview, where `LocalView` may not yet represent a real activity. The `SideEffect` ensures the mutation happens after composition, avoiding accidental writes during the measurement or recomposition pass. Reading `background.luminance()` means the system decides whether icons need to be light or dark based on the exact same colour that colours the rest of the UI, so changing `background` cannot produce a status bar with wrong-contrast icons.

```mermaid
flowchart TD
    Compute["Compute statusBarColor and isDark"] --> Guard{"view.isInEditMode?"}
    Guard -->|true| Skip["Skip window access"]
    Guard -->|false| Effect["SideEffect"]
    Effect --> Window["Get Activity window"]
    Window --> Color["Set statusBarColor from primaryContainer"]
    Window --> Contrast["Set isAppearanceLightStatusBars from !isDark"]
```

**Diagram sources**
- [NetRadioApp.kt:112-126](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L112-L126)

**Section sources**
- [NetRadioApp.kt:104-126](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L104-L126)

#### Why `SideEffect` is required

| Concern | Inline call risk | `SideEffect` behaviour |
| --- | --- | --- |
| Recomposition | Could trigger repeated JNI calls and race the compositor | Executes only after the committed composition result |
| Layout pass | Side effects mutate platform state during measurement | Occurs after layout settles |
| Preview safety | Layout previews could crash on activity cast or null window | Still guarded by `isInEditMode` |
| Determinism | Platform side effects mixed into value computation break predictability | Declared intent is external to composition logic |

`SideEffect` is therefore the correct place for non-composable, imperative mutations like changing `Window` properties.

**Section sources**
- [NetRadioApp.kt:104-126](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L104-L126)

#### Why luminance beats a second boolean

A stored boolean would have to stay synchronized manually whenever `background` changed. Luminance removes that synchronization burden and expresses the actual intent: *the status bar should use light-coloured icons on dark backgrounds*. It also documents the threshold — `0.5f` is the midpoint at which the switch occurs — rather than hiding it behind an opaque toggle.

**Section sources**
- [NetRadioApp.kt:114-115](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L114-L115)
- [NetRadioApp.kt:123](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L123)

### Mini-player overlay

The overlay is rendered inside `Scaffold.bottomBar`, positioned above `NavigationBar`. Its visibility condition combines two signals:

1. `PlayerManager.currentStation.collectAsState()` is non-null — there is a station loaded.
2. The current route is not `now_playing` — the full Now Playing screen already owns playback controls.

When visible it builds a `Surface` with:

- Background from `secondaryContainer`.
- Border from `outlineVariant` with `RoundedCornerShape(12.dp)`.
- A row containing the truncated station name, Play/Pause, and Stop buttons.

Play/Pause icon selection comes from `PlayerManager.isPlaying.collectAsState()`, so pressing Pause updates the icon immediately without recreating the player. The row click navigates to the Now Playing route, while the Stop button calls `PlayerManager.stop(ctx)` and the Play/Pause button calls `PlayerManager.togglePlayPause()`.

```mermaid
sequenceDiagram
    participant UI as "NetRadioApp bottomBar"
    participant Station as "PlayerManager.currentStation"
    participant Play as "PlayerManager.isPlaying"
    participant Nav as "NavController"

    UI->>Station: collectAsState()
    Station-->>UI: currentStation flow value
    UI->>Play: collectAsState()
    Play-->>UI: isPlaying flow value
    alt station present and not now_playing
        UI->>UI: Render Surface with secondaryContainer and outlineVariant
        User->>UI: Click row
        UI->>Nav: Navigate to now_playing
        User->>UI: Tap play/pause
        UI->>Play: togglePlayPause()
        User->>UI: Tap stop
        UI->>Play: stop(context)
    else already showing now_playing
        UI->>UI: Skip overlay rendering
    end
```

**Diagram sources**
- [NetRadioApp.kt:200-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L200-L245)
- [PlayerManager.kt:143-169](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L143-L169)

#### Design rationale for placement in the bottom bar

Placing the overlay inside `bottomBar` keeps the playback widget structurally attached to the page chrome rather than floating above everything else. This gives several advantages:

- **Unified surface.** The mini-player shares the bottom region with `NavigationBar`, so both elements receive the same container treatment (`primaryContainer`) and natural padding.
- **Predictable stacking.** `Scaffold` reserves space for `bottomBar`, so content below the navigation bar does not hide behind or overlap the player row.
- **Intent separation.** A floating card suggests an optional, dismissible action. The mini-player is a permanent control channel for the currently selected station, which matches material guidance for persistent playback controls.
- **Interaction clarity.** Row clicks replace stations and navigate to the full player, while separate icons change state. Keeping both inside the same container makes the affordances consistent.

A remaining consideration is that `Scaffold` passes `padding` into `content`, but not into `bottomBar` unless explicitly configured. Any extra inset needed between the mini-player and the navigation items must come from the overlay's own modifier or by adjusting the Scaffold's nested scroll handling.

**Section sources**
- [NetRadioApp.kt:128-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L128-L245)
- [PlayerManager.kt:23-34](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L23-L34)

### Text overflow strategy

The application ships six bottom-tabs: Now Playing, Stations, Search, Favourites, Recents, and Settings. On narrow widths each label can become tight, so the implementation chooses controlled truncation over wrapping or clipping:

| Component | Strategy |
| --- | --- |
| Tab labels | `maxLines = 1`, `softWrap = false`, `wrapContentWidth(unbounded = true, align = CenterHorizontally)` |
| Station name in mini-player | `TextOverflow.Ellipsis` with `weight(1f)` |
| Icons | Fixed `IconButton`, never expanded |

Unbounded width allows each tab to size itself independently instead of being forced into equal-width segments. When the column becomes too narrow, the whole label overflows horizontally rather than breaking mid-word. Ellipsis on the station name lets the most important context — the station — remain readable while the control buttons keep their fixed width.

Note that all three `Icon` components in the file pass `contentDescription = null` to make them presentation-only within their surrounding interactive element.

**Section sources**
- [NetRadioApp.kt:223-239](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L223-L239)
- [NetRadioApp.kt:209-214](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L209-L214)
- [NetRadioApp.kt:215-222](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L215-L222)

### Accessibility notes

The current implementation provides:

- Static strings through `stringResource(id = dest.labelRes)` for bottom-tabs.
- A short textual description for the top bar title.
- Truncation that preserves reading order for assistive tools.

Limitations worth recording:

- All `Icon` parameters set `contentDescription = null`. Screen readers will therefore describe rows by station name and position, not by the exact button role. Reviewers may want to add meaningful descriptions to the Play/Pause and Stop icons when they are discoverable independently.
- The splash delay is controlled by a timer rather than a lifecycle-aware signal; accessibility users expecting immediate feedback do not receive additional indication of what is loading.

**Section sources**
- [NetRadioApp.kt:209-222](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L209-L222)
- [strings.xml:1-10](file://app/src/main/res/values/strings.xml#L1-L10)

## Dependency Analysis

The theme depends only on Material 3 types and `androidx.compose.ui.graphics.Color`. The shell depends on the theme, navigation APIs, `PlayerManager`, and Android window access.

```mermaid
classDiagram
    class NetRadioTheme {
        +Boolean darkTheme
        +Composable content()
    }

    class LightColors
    class DarkColors
    class MaterialTheme

    NetRadioTheme --> LightColors : "selects when darkTheme is false"
    NetRadioTheme --> DarkColors : "selects when darkTheme is true"
    NetRadioTheme --> MaterialTheme : "wraps"
```

**Diagram sources**
- [Theme.kt:10-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L10-L89)

```mermaid
graph LR
    MainActivity["MainActivity"]
    NetRadioTheme["NetRadioTheme"]
    NetRadioApp["NetRadioApp"]
    PlayerManager["PlayerManager"]
    Xml["XML resources"]

    MainActivity --> NetRadioTheme
    NetRadioTheme --> NetRadioApp
    NetRadioApp --> PlayerManager
    NetRadioApp --> Xml
```

**Diagram sources**
- [MainActivity.kt:10-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L19)
- [NetRadioApp.kt:84-144](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L84-L144)

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [MainActivity.kt:10-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L10-L19)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Performance Considerations

- **Minimal recomposition.** Both `currentStation` and `isPlaying` are observed through `collectAsState()`, so the overlay only recomposes when flow values change.
- **Single side effect.** Status bar mutation is isolated in one `SideEffect`, preventing repeated JNI invocation across every child recomposition.
- **Immutable colours.** Colours are declared at module level; `NetRadioTheme` computes the selected scheme once per composable invocation and forwards it down.
- **No custom type or shape.** Using Material 3 defaults avoids unnecessary recreation of style objects and reduces composition complexity.
- **Preview-safe window access.** The `isInEditMode` check avoids heavy or unsafe calls during design-time composition.

## Troubleshooting Guide

| Symptom | Likely cause | Where to inspect |
| --- | --- | --- |
| Status bar colour does not match TopAppBar | `primaryContainer` was changed in one scheme but not the other | `LightColors` and `DarkColors` |
| Status bar icons invisible on dark mode | `background` luminance still above `0.5f` | `background` values in both schemes |
| Border disappears in dark mode | `outlineVariant` equals `background` | Dark scheme `outlineVariant` entry |
| Mini-player overlaps navigation | Missing padding or Scaffold inset handling for `bottomBar` | Overlay modifiers and Scaffold usage |
| Icon buttons announce nothing | `contentDescription = null` | Each `IconButton` in the overlay |
| Tabs truncate unexpectedly | Narrow width combined with unbounded width and single-line enforcement | Bottom navigation label `Text` |
| No dark mode support | `settingsStore.isDark` not wired into `NetRadioTheme` | `MainActivity` |

**Section sources**
- [Theme.kt:10-75](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L10-L75)
- [NetRadioApp.kt:112-126](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L112-L126)
- [NetRadioApp.kt:200-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L200-L245)
- [NetRadioApp.kt:223-239](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L223-L239)
- [MainActivity.kt:12-18](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L18)

## Conclusion

NetRadio’s theming is deliberately small and dependency-free. Two hand-matched colour schemes provide a green-teal brand identity, and the shell consumes exactly four semantic roles. Status-bar appearance is computed from `primaryContainer` and `background.luminance()`, keeping icon contrast consistent without a second source of truth. The mini-player is embedded in the bottom bar so it stays visually connected to navigation chrome, reads state reactively from `PlayerManager`, and uses Material 3 colours for surface and border.

### Checklist for extending the theme

Before adding any new color role to a screen:

1. Define the role in `LightColors`.
2. Define the corresponding role in `DarkColors`.
3. Verify `primaryContainer` contrast is adequate in both modes.
4. Verify `outlineVariant` remains visible against both background values.
5. Confirm every `contentDescription` reflects the intended role, not `null`.
6. Re-check the status bar after changing `background`, since contrast is computed automatically.

Missing step 2 is the most common regression path: a colour works in light mode but produces low-contrast or invisible content in dark mode because the dark entry was left out or accidentally copied from the light palette.