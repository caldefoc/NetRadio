# Activity Bootstrap & Splash Flow

<cite>
**Referenced Files in This Document**
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [SplashScreen.kt](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [colors.xml](file://app/src/main/res/values/colors.xml)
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
This document explains how NetRadio bootstraps its UI at process start, and how the splash screen is implemented as a pure Compose flow. It covers `MainActivity.onCreate`, the collected dark-theme state, `NetRadioTheme`, and the single-screen `SplashScreen` composable. The goal is to make the bootstrap contract — particularly why `initial = true` is used, why no manual refresh is required after writing the dark preference, and why this splash avoids the classic "white screen" artifact — clear for both new and experienced readers.

## Project Structure
The bootstrap chain touches four small files plus one resource:

| File | Role in bootstrap |
|---|---|
| `MainActivity.kt` | Entry point that creates the single composition root and subscribes to the dark preference. |
| `Theme.kt` | Declares light/dark color palettes and `NetRadioTheme`. |
| `SettingsStore.kt` | Exposes `isDark` as a `Flow<Boolean>` backed by DataStore preferences. |
| `NetRadioApp.kt` | Root composable that owns the 2-second splash timer and the app shell. |
| `SplashScreen.kt` | Full-bleed painter for the logo splash. |
| `colors.xml` | Defines `splash_background`, matching the launcher icon's charcoal tone. |

```mermaid
graph TB
    MA["MainActivity.onCreate"] --> SS["SettingsStore.isDark<br/>collectAsState(initial = true)"]
    SS --> NT["NetRadioTheme(darkTheme = dark)"]
    NT --> NRA["NetRadioApp()"]
    NRA --> SP["SplashScreen()"]
    SP --> RB["R.color.splash_background<br/>R.mipmap.ic_launcher 256 dp"]
    NRA --> Shell["Scaffold + navigation (after splash)"]
    NRA -.->|"remember + LaunchedEffect<br/>delay(2000)"| Timer["showSplash flag"]
```

**Diagram sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [SplashScreen.kt:1-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L1-L30)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [SettingsStore.kt:1-60](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L60)
- [colors.xml:1-9](file://app/src/main/res/values/colors.xml#L1-L9)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Core Components
- **`MainActivity.onCreate`** — calls `super.onCreate`, then `setContent { ... }`. Inside `setContent` it collects `SettingsStore.isDark(this)` into a local property using `collectAsState(initial = true)`, immediately applies `NetRadioTheme(darkTheme = dark)`, and renders `NetRadioApp()` as the theme content.
- **`SettingsStore.isDark`** — returns a `Flow<Boolean>` from the DataStore `preferences` map, falling back to `true` when the key has never been written.
- **`NetRadioTheme`** — picks `DarkColors` or `LightColors` from `Theme.kt` and wraps the supplied `content` with `MaterialTheme(colorScheme = colors)`.
- **`SplashScreen`** — a `Box` filling the screen, background colour `R.color.splash_background`, centring `R.mipmap.ic_launcher` at `256.dp`.
- **`NetRadioApp`** — owns a `remember { mutableStateOf(true) }` flag, starts a `LaunchedEffect(Unit)` that delays 2000 ms and sets it false, returns early while showing `SplashScreen()`, and otherwise builds the app shell.

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [SettingsStore.kt:20-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L40)
- [Theme.kt:70-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L70-L89)
- [SplashScreen.kt:15-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L15-L30)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

## Architecture Overview
The entire process has exactly **one** composition root (`setContent` inside `onCreate`). There is no separate XML activity theme acting as a placeholder window background, so there is nothing to swap on the first frame. The layout is therefore always the themed Compose tree — either the splash branch or the full app shell — and transitions between them are purely compositional.

```mermaid
flowchart TD
    A["Process starts<br/>Android launches MainActivity"] --> B["onCreate: super.onCreate + setContent"]
    B --> C{"Collect SettingsStore.isDark<br/>collectAsState(initial = true)"}
    C --> D["Compose tree: NetRadioTheme(darkTheme = dark)"]
    D --> E["NetRadioApp"]
    E --> F{"showSplash == true?"}
    F -->|Yes| G["SplashScreen: Box + background + centered launcher 256dp"]
    F -->|No| H["Scaffold + NavHost + top bar + bottom bar"]
    E -.-> I["LaunchedEffect(Unit)<br/>delay(2000 ms) → showSplash = false"]
    I --> F
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

## Detailed Component Analysis

### `MainActivity.onCreate`: collecting the initial dark value
On first composition, `collectAsState(initial = true)` supplies `dark = true` before the first upstream emission completes. Because `isDark` falls back to `true` internally anyway, the very first frame is consistent with the persisted default. The composed theme then immediately becomes accurate once the first DataStore read emits, without any intermediate light flash.

Key points:
- `dark` is a Compose state (`by collectAsState`), so downstream recomposition happens automatically on change.
- The subscription lives inside `setContent`, guaranteeing the lifetime of the stream matches the lifecycle of the composition.
- `NetRadioTheme` re-runs for every child whenever `dark` changes, because it is declared right above `NetRadioApp()`.

**Section sources**
- [MainActivity.kt:9-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L9-L19)
- [SettingsStore.kt:30-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L38)
- [Theme.kt:72-88](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L72-L88)

### Why `initial = true` matches the theme default
`SettingsStore.isDark` returns a `Flow<Boolean>` where the fallback is `true`. `Theme.kt`'s `NetRadioTheme` defaults `darkTheme` to `true` as well, and selects `DarkColors` for the dark branch. Setting `initial = true` therefore guarantees that the initial composition uses the same palette as the persistence default, avoiding any visible mismatch between the first frame and the persisted preference.

| Aspect | Value | Reason |
|---|---|---|
| Flow default | `true` | `it[DARK] ?: true` in `isDark` |
| Theme default | `true` | `NetRadioTheme(darkTheme: Boolean = true)` |
| Composition initial | `true` | `collectAsState(initial = true)` |

**Section sources**
- [SettingsStore.kt:30-38](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L30-L38)
- [Theme.kt:72-88](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L72-L88)
- [MainActivity.kt:12-17](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L17)

### Re-composition contract: no manual refresh needed
Because `isDark` is observed inside `setContent`, any subsequent emission flows through `collectAsState` and marks the composition dirty. The next composition pass re-evaluates `NetRadioTheme(darkTheme = dark)`, which swaps `DarkColors` ↔ `LightColors` for the entire subtree. The same `dark` variable is then passed down into `NetRadioApp`, so every descendant observes the current scheme.

Sequence of events when the user toggles a setting:

```mermaid
sequenceDiagram
    participant User as "User"
    participant Store as "SettingsStore"
    participant MS as "Main composition"
    participant Theme as "NetRadioTheme"
    participant App as "NetRadioApp"

    User->>Store: setDark(context, newValue)
    Store-->>MS: Flow emits updated Boolean
    MS->>MS: collectAsState updates dark
    MS->>Theme: re-compose with new darkTheme
    Theme->>Theme: pick DarkColors / LightColors
    Theme->>App: re-compose whole app subtree
    Note over MS,App: No manual refresh call anywhere in the chain
```

**Diagram sources**
- [MainActivity.kt:12-17](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L17)
- [SettingsStore.kt:38-42](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L38-L42)
- [Theme.kt:72-88](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L72-L88)

**Section sources**
- [MainActivity.kt:12-17](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L17)
- [SettingsStore.kt:34-42](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L34-L42)

### `SplashScreen`: full-bleed painter
`SplashScreen` is deliberately tiny: a `Box` sized `fillMaxSize()` with `background(colorResource(R.color.splash_background))`, aligned `Center`, containing a single `Image` from `R.mipmap.ic_launcher` at `Modifier.size(256.dp)`. Its only external input is the resource IDs, which makes it trivially testable and free of business logic.

The background colour `splash_background` is a mid-tone charcoal derived from the launcher icon, so the splash blends naturally with the logo rather than clashing.

```mermaid
classDiagram
    class SplashScreen {
        +@Composable SplashScreen()
    }
    class BoxLayout {
        +Modifier fillMaxSize()
        +Modifier background(colorResource)
        +Alignment Center
    }
    class LauncherImage {
        +painter id = R.mipmap.ic_launcher
        +contentDescription = "NetRadio"
        +size = 256.dp
    }
    SplashScreen *-- BoxLayout : "uses"
    SplashScreen *-- LauncherImage : "contains"
```

**Diagram sources**
- [SplashScreen.kt:15-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L15-L30)
- [colors.xml:6-7](file://app/src/main/res/values/colors.xml#L6-L7)

**Section sources**
- [SplashScreen.kt:1-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L1-L30)
- [colors.xml:1-9](file://app/src/main/res/values/colors.xml#L1-L9)

### Trigger in `NetRadioApp`: `remember` + `LaunchedEffect` + early return
`NetRadioApp` declares `var showSplash by remember { mutableStateOf(true) }`. A `LaunchedEffect(Unit)` schedules a 2000 ms delay and flips it to `false`. During the first ~2 seconds, the composable reaches an early `if (showSplash) { SplashScreen(); return }` branch and stops below, so no navigation state or permission requests execute until the splash ends.

Why this avoids the legacy white-screen problem:
- There is no XML `<activity android:theme="...">` placeholder that paints a white `android:windowBackground` on top of everything.
- `onCreate` immediately installs the real composition root, so the only thing ever painted by the window is the themed Compose tree.
- The splash is just another node in that tree, so there is no window-background swap on configuration changes or launch.

```mermaid
flowchart TD
    Start(["Enter NetRadioApp"]) --> Init["remember showSplash = true"]
    Init --> Effect["LaunchedEffect(Unit)"]
    Effect --> Wait["delay(2000 ms)"]
    Wait --> Flip["showSplash = false"]
    Init --> Check{"showSplash == true?"}
    Check -->|Yes| RenderSP["SplashScreen()<br/>return early"]
    RenderSP --> Check
    Check -->|No| BuildShell["Build Scaffold + nav + status bar"]
```

**Diagram sources**
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

**Section sources**
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)

### Comparison: splash implementation choices
| Concern | Legacy pattern | NetRadio approach |
|---|---|---|
| Window background | Separate XML theme placeholder → white flash | One composition root → themed splash is the only painting |
| Animation hook | Usually XML animation drawable | Compose transition hooks already available (`AnimatedVisibility`) |
| Duration source | XML attribute | Hard-coded Kotlin constant (`2000`) |
| External dependency | May depend on `androidx.core.splashscreen` | None — pure Compose + `kotlinx.coroutines.delay` |

[No sources needed since this section compares general patterns]

## Dependency Analysis
The bootstrap chain is intentionally shallow. The only cross-module coupling is from `MainActivity` to `SettingsStore`, `NetRadioTheme`, and `NetRadioApp`; `NetRadioApp` depends only on Compose runtime APIs and the splash component; `SplashScreen` depends only on `androidx.compose.foundation` and `R`.

```mermaid
graph LR
    Main["MainActivity"] --> Store["SettingsStore"]
    Main --> Theme["NetRadioTheme"]
    Main --> App["NetRadioApp"]
    App --> Splash["SplashScreen"]
    App --> Res["R.*"]
    Theme --> Colors["LightColors / DarkColors"]
    Store --> DS["DataStore Preferences"]
```

**Diagram sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [SplashScreen.kt:1-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L1-L30)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [SettingsStore.kt:1-42](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L42)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [SettingsStore.kt:1-42](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L42)

## Performance Considerations
- **Single composition root.** Having one `setContent` eliminates layout inflation and measure passes that happen when an XML view hierarchy replaces the first Compose draw.
- **`initial = true` avoids a wasted light-frame redraw.** The first frame is already on the correct palette, so no extra re-draw is triggered waiting for the first DataStore emission.
- **Hard-coded delay.** The 2000 ms duration is a constant, so there is no configuration lookup cost on the hot path. If you ever derive it from configuration, cache the resolved value outside `LaunchedEffect`.
- **Minimal splash content.** `SplashScreen` draws one `Box` and one `Image`, keeping the two-second phase cheap.
- **Avoid excessive recomposition.** Because `dark` lives at the very top of the composition tree, changing it recomputes the whole tree. Keep heavy work under their own remembered caches if you later move deeper logic into the theme or app shell.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

**Q: What happens if the user force-closes during the two seconds?**
A: The `remember { mutableStateOf(true) }` flag is process-scoped (not retained across process death). On a cold restart Android recreates `MainActivity` from scratch, so the flag resets to `true` and the 2-second timer restarts. There is no resumed splash timer, because `LaunchedEffect(Unit)` is keyed by the stable `Unit` sentinel — it does not survive process loss.

**Q: Why is the splash duration hard-coded rather than derived from configuration?**
A: A fixed constant keeps the bootstrap code minimal and deterministic. Reading configuration on every process start would add I/O and branching to the coldest path. Since the splash is meant to be a short, predictable branding moment, a constant is a deliberate trade-off for simplicity.

**Q: How do I add a fade-out animation to the splash?**
A: Wrap the splash branch in an animated visibility entry/exit API and transition the `showSplash` flag into a boolean shown-to-view model, then exit the branch when it becomes hidden. Keep the exit effect scoped outside `LaunchedEffect(Unit)` so the 2-second timer still drives the original flag, while the animation consumes the rendered-visible flag. Concretely: retain the existing `showSplash` (used for blocking the shell), derive a second `shownForView` state from it via `AnimatedVisibility`, and let `AnimatedVisibility` handle the crossfade when it leaves.

**Section sources**
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [SplashScreen.kt:1-30](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt#L1-L30)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)

## Conclusion
NetRadio's bootstrap is a compact, fully Compose-driven pipeline: `MainActivity.onCreate` → collected dark preference → `NetRadioTheme` → `NetRadioApp` → conditional `SplashScreen`. Using `initial = true` aligns the composition-time default with both the DataStore default and the theme default, eliminating a potential first-frame flash. The 2-second splash is driven by a `remember` flag plus a single `LaunchedEffect(Unit)`, and because there is only one composition root, it sidesteps the classic white-screen artifact without needing the AndroidX core splash screen library. Toggling dark mode requires no manual refresh — the state travels end to end through Compose's automatic invalidation.