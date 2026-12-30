# Troubleshooting: Theme, Back Stack & Deep Links

<cite>
**Referenced Files in This Document**
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [SplashScreen.kt](file://app/src/main/java/com/netradio/app/ui/SplashScreen.kt)
- [SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [StationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [TESTING.md](file://docs/TESTING.md)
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

This document is a focused diagnostic guide for six specific runtime defects in the NetRadio Android app. Each defect is described with its root cause, observable evidence in the source code, reproduction steps, and a concrete fix path. The six issues are:

1. **Theme does not update on rotation / after toggling**
2. **Duplicate destinations / empty screen after switching tabs**
3. **Lost deep link / blank start destination**
4. **Notification permission prompt loops on Android 13+**
5. **Status bar wrong colour in preview / `isInEditMode`**
6. **Splash never dismisses**

The primary entry point is `MainActivity`, which sets the theme once and then renders `NetRadioApp`. All navigation, theming, status-bar tinting, notification-permission logic, and splash behaviour live inside `NetRadioApp`. Because most of these concerns share the same composable tree, they can interfere with one another — a theme flag frozen outside `setContent` will also affect `MainActivity`'s composition cycle, and a misconfigured route in the `NavHost` will both duplicate the favourites screen and break deep links.

## Project Structure

```mermaid
graph TB
    subgraph "app module"
        MA["MainActivity<br/>setContent + theme"] --> NET["NetRadioApp<br/>NavHost + Scaffold + topBar + bottomBar"]
        NET --> THEM["NetRadioTheme<br/>MaterialTheme"]
        NET --> SPL["SplashScreen"]
        NET --> STAT["StationsScreen"]
        NET --> SETT["SettingsScreen"]
        NET --> FAV["FavouritesScreen"]
        NET --> REC["RecentsScreen"]
        NET --> POP["PopularStationsScreen"]
        NET --> GEN["GenresScreen"]
        NET --> TAG["TagStationsScreen"]
        NET --> CTRY["CountryStationsScreen"]
        NET --> DET["StationDetailScreen"]
        NET --> LIST["ListDetailScreen"]
        NET --> ADD["AddByUrlScreen"]
        STORE["SettingsStore"] -.-> SETT
        STORE -.-> NET
    end
```

**Diagram sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-60](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L60)

## Core Components

### MainActivity — single composition root for the theme

`MainActivity.onCreate` calls `setContent` exactly once and collects `SettingsStore.isDark(context)` into a state holder that is passed as `darkTheme` to `NetRadioTheme`. This placement is correct *because* the flow is collected inside `setContent`; moving it outside would freeze the value (see Issue 1).

**Section sources**
- [MainActivity.kt:13-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L13-L20)
- [SettingsStore.kt:32-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L32-L40)

### NetRadioApp — central orchestration point

`NetRadioApp` is where the majority of defects originate:

- Splash guard via a remembered boolean plus `LaunchedEffect`
- Status-bar colour and light/dark icon tint via `SideEffect`
- Notification-permission request via `rememberLauncherForActivityResult` + `LaunchedEffect(Unit)`
- `Scaffold` with a custom `topBar` (title lookup) and `bottomBar` (tab bar)
- `NavHost` with `startDestination = RootDestination.NowPlaying.route` and many `composable` nodes

**Section sources**
- [NetRadioApp.kt:62-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L62-L200)
- [NetRadioApp.kt:300-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L300-L444)

## Architecture Overview

```mermaid
sequenceDiagram
    participant OS as "Android OS"
    participant MA as "MainActivity"
    participant SS as "SettingsStore"
    participant NT as "NetRadioTheme"
    participant NA as "NetRadioApp"
    participant NV as "NavController"

    OS->>MA: onCreate(savedInstanceState)
    MA->>SS: isDark(context) -> Flow<Boolean>
    SS-->>MA: Flow emission (initial true)
    MA->>NT: NetRadioTheme(darkTheme = dark)
    NT->>NA: NetRadioApp()
    NA->>NA: remember splash = true
    NA->>NA: LaunchedEffect(delay 2000ms)
    NA->>NV: NavHost(startDestination = now_playing)
    Note over NA,NV: If showSplash stays true forever,<br/>the whole graph never composes.
    alt user presses tab
        NA->>NV: navigate(dest.route) { popUpTo... }
        NV-->>NA: back stack changes
        NA->>NA: recompute title, selected item
    end
```

**Diagram sources**
- [MainActivity.kt:13-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L13-L20)
- [NetRadioApp.kt:62-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L62-L200)
- [SettingsStore.kt:32-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L32-L40)

## Detailed Component Analysis

### Issue 1 — Theme does not update on rotation / after toggling

#### Cause

Two related pitfalls exist here.

**(a) Collecting `SettingsStore.isDark` outside `setContent`.** In `NetRadioApp` the variable `isDark` is computed directly from `MaterialTheme.colorScheme.background.luminance()` rather than from `SettingsStore`. That value is only read at composition time and is *not* subscribed to `Flow<Boolean>` persistence. Meanwhile, the persisted toggle lives in `SettingsStore.isDark(context)` and is collected in `MainActivity`'s `setContent` block. If either collector were hoisted out of `setContent` — for example inside a lambda stored by `remember` or as a file-level variable — the Flow subscription would be established before the CompositionRoot existed and the value would be frozen at the initial emission. Any subsequent `setDark(context, value)` call would still reach DataStore, but no recomposition would occur.

Evidence in the current code: the persisted theme is correctly collected inside `setContent` at [MainActivity.kt:16-17](file://app/src/main/java/com/netradio/app/MainActivity.kt#L16-L17), but the status-bar tinting in `NetRadioApp` uses a derived luminance value instead of observing `isDark` directly. This means toggling dark theme updates the colour palette but the status-bar icons may lag because the side effect depends on `MaterialTheme.colorScheme.background.luminance()` rather than the store's own boolean.

**(b) `NetRadioTheme` hoisted above the collection point.** If `NetRadioTheme(...){ NetRadioApp() }` were placed outside the `setContent` lambda or captured in a state holder, Compose would treat it as a stable subtree and never re-compose when `dark` changed.

Evidence: the theme composable is defined without side effects, which is correct — see [Theme.kt:81-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L81-L89) — so it *must* sit under the collection point.

**(c) Writing through DataStore vs. a local copy.** `SettingsStore.setDark` writes through the shared `DataStore` instance, which is test-swappable via `storeFactory`. Mutating a local `mutableStateOf` instead would survive config changes but would not persist across process death. Evidence: [SettingsStore.kt:38-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L38-L40).

#### Evidence

| Aspect | Location | Notes |
|---|---|---|
| Persistence API (Flow) | `SettingsStore.isDark` | returns `Flow<Boolean>`, defaults to `true` |
| Persistence API (suspend writer) | `SettingsStore.setDark` | writes key `"dark"` into DataStore |
| Collector in UI | `MainActivity` | inside `setContent` |
| Local derived luminance in `NetRadioApp` | line ~76 | not subscribed to the store |

#### Reproduction steps

1. Launch the app, open Settings, toggle the Dark theme switch.
2. Press Home and reopen the app — the theme should be preserved.
3. Rotate the device — colours and status-bar icons should follow.
4. Confirm `SettingsStoreTest.dark-theme-defaults-to-on-and-persists` passes, and add an assertion that re-reads the store after `setDark`.

#### Fix

- Keep the `collectAsState(initial = true)` call inside `setContent` as it is today.
- Either make `NetRadioTheme` pass the same boolean used by the status-bar tint, or derive `isDark` from the store's boolean rather than recomputing from `colorScheme.background.luminance()` at every composition.
- Ensure no component hoists `NetRadioTheme` or the `dark` state holder above the `setContent` boundary.
- Verify the store write goes through `SettingsStore.setDark(context, value)`, which is what `SettingsScreen` already does at [SettingsScreen.kt:144-149](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L144-L149).

**Section sources**
- [MainActivity.kt:13-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L13-L20)
- [SettingsStore.kt:32-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L32-L40)
- [SettingsScreen.kt:140-152](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L140-L152)
- [Theme.kt:81-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L81-L89)
- [SettingsStoreTest.kt:92-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L92-L97)

---

### Issue 2 — Duplicate destinations / empty screen after switching tabs

#### Cause

The bottom bar contains two definitions of the `favourites` destination: one registered as `RootDestination.Favourites.route` (`"favourites_root"`) at [NetRadioApp.kt:360-370](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L370) and a literal `"favourites"` node at [NetRadioApp.kt:410-420](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L410-L420). Similarly, `recents` has both `RootDestination.Recents.route` (`"recents_root"`) and a literal `"recents"`. Navigating to `"favourites"` therefore lands on a *different* destination than the one the bottom bar selects (`"favourites_root"`), and the selected item becomes mismatched with the visible screen — this is the "empty screen" symptom.

Additionally, the `popUpTo`/`launchSingleTop`/`restoreState` trio is only correct for the `Stations` branch. Other tabs use `saveState = false` while calling `launchSingleTop = true` together — mixing state save and single-top semantics can leave stale fragments on the back stack, producing duplicate destinations. Removing the `popUpTo(findStartDestination())` entirely causes roots to stack, so it must stay.

#### Evidence

- Special `Stations` branch clears state deliberately with `saveState = false` and `launchSingleTop = true` at [NetRadioApp.kt:240-260](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L240-L260).
- All other branches set `saveState = true` while also using `launchSingleTop = true` at [NetRadioApp.kt:262-272](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L262-L272).
- Two literal string registrations exist for `favourites` and `recents`: [NetRadioApp.kt:410-420](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L410-L420), [NetRadioApp.kt:422-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L422-L432).

```mermaid
flowchart TD
    Start(["User taps tab"]) --> Which{"Which destination?"}
    Which -->|Stations| PopClear["popUpTo(start)<br/>saveState=false<br/>launchSingleTop=true"]
    Which -->|Other| PopKeep["popUpTo(start)<br/>saveState=true<br/>launchSingleTop=true<br/>restoreState=true"]
    PopClear --> Navigate["navController.navigate(route)"]
    PopKeep --> Navigate
    Navigate --> CheckRoute{"route matches registered composable?"}
    CheckRoute -->|"no match"| Blank["blank screen / crash"]
    CheckRoute -->|"matches twice"| Dup["duplicate destinations"]
    CheckRoute -->|"unique"| Show["screen shown, tab selected"]
```

**Diagram sources**
- [NetRadioApp.kt:240-280](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L240-L280)
- [NetRadioApp.kt:360-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L432)

#### Reproduction steps

1. Start the app on Now Playing.
2. Tap the Stations tab → tap Genres → go to a tag page.
3. Tap the Favourites tab twice in quick succession.
4. Observe the bottom bar highlight and whether the expected content renders; inspect the back stack (see below).
5. Navigate to the app from a deep link if one is added.

#### Debug technique

Inspect the back stack at runtime with:

```kotlin
val queue = navController.backQueue.map { it.destination.route }
Log.d("NAV", "back-stack = $queue")
```

Do this after each tab tap. A duplicated or missing route confirms the collision described above.

#### Fix

- Unify naming: replace every literal `"favourites"` / `"recents"` registration and navigation call with `RootDestination.Favourites.route` / `RootDestination.Recents.route`, or remove the redundant literal nodes.
- Make `launchSingleTop = true` consistent across *all* branches rather than only `Stations`.
- Choose `saveState` intentionally per tab; do not mix `saveState = false` with `restoreState = true`.
- Keep `popUpTo(navController.graph.findStartDestination().id)` in every branch to prevent stacking roots.
- Add a UI test that asserts the back-queue contents for each tab transition.

**Section sources**
- [NetRadioApp.kt:240-280](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L240-L280)
- [NetRadioApp.kt:360-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L432)
- [NetRadioUiTest.kt:48-57](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L48-L57)

---

### Issue 3 — Lost deep link / blank start destination

#### Cause

`NetRadioApp` declares `startDestination = RootDestination.NowPlaying.route` at [NetRadioApp.kt:310-314](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L310-L314). If `startDestination` is ever changed without adding a matching `composable(...)`, the `NavHost` cannot resolve the route and the graph renders blankly.

The deeper issue is route naming. `RootDestination` defines `Favourites("favourites_root", ...)` and `Recents("recents_root", ...)`, but several navigation calls and `composable` registrations use the shorter literal strings `"favourites"` and `"recents"`. The `composable("favourites")` declaration duplicates the screen declared under `RootDestination.Favourites.route` ("favourites_root"). If a deep link targets `"favourites"`, it will land on the literal-node branch instead of the one referenced by the bottom bar, causing the mismatch described in Issue 2. There is currently no `startDeepLink` configured at all.

#### Evidence

- Enum values for the two routes: [NetRadioApp.kt:52-57](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L52-L57).
- Both routes declared: `RootDestination.Favourites.route` at [NetRadioApp.kt:360-370](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L370) and literal `"favourites"` at [NetRadioApp.kt:410-420](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L410-L420).
- Literal `"recents"` at [NetRadioApp.kt:422-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L422-L432).
- No `startDeepLink` argument anywhere in the file.

#### Reproduction steps

1. Add a `deepLink` attribute to any `composable(...)` node.
2. Launch the app from the deep link URI.
3. Verify the correct screen renders and the bottom bar is selected.
4. Assert the resolved route equals the expected constant.

#### Fix

- Unify all references to the Favourites and Recents routes to their enum constants, removing the redundant literal nodes.
- When adding `startDeepLink`, use `deepLinks = listOf(deepLink { uriPattern = "netradio://..." })` on the target `composable`, and prefer URIs that encode the full route so tests can assert equality.
- In tests, launch with `createAndroidComposeRule<MainActivity>().activity.supportFragmentManager`, perform a simulated deep-link navigation, then assert `navController.currentBackStackEntry?.destination?.route == RootDestination.<X>.route`.
- Guard the `startDestination` value against drift by referencing it from the enum rather than hard-coding a string.

**Section sources**
- [NetRadioApp.kt:52-57](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L52-L57)
- [NetRadioApp.kt:310-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L310-L432)
- [NetRadioUiTest.kt:26-46](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L26-L46)

---

### Issue 4 — Notification permission prompt loops on Android 13+

#### Cause

At [NetRadioApp.kt:90-100](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L90-L100) the permission launcher is created with `rememberLauncherForActivityResult` inside `NetRadioApp`, and the request is launched from `LaunchedEffect(Unit)`. `LaunchedEffect(Unit)` reruns whenever the surrounding scope restarts (for example, when recomposition cycles after the splash hides), so `launcher.launch(POST_NOTIFICATIONS)` can be issued repeatedly. On Android 13+ a repeated launch shows the system prompt again, and if the user denies it the loop continues because there is no "already asked" guard.

#### Evidence

- Launcher creation: `rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission())` at [NetRadioApp.kt:92-96](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L92-L96).
- Request inside `LaunchedEffect(Unit)`: [NetRadioApp.kt:97-100](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L97-L100).
- Manual pass expects "the notification permission prompt appears once on Android 13+": [TESTING.md:36-37](file://docs/TESTING.md#L36-L37).

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Asking : "LaunchedEffect(Unit) runs"
    Asking --> Granted : "user grants"
    Asking --> Denied : "user denies"
    Granted --> Idle
    Denied --> Looping : "LaunchedEffect reruns and relaunches"
    Looping --> Denied : "prompt shown again"
    DenialGuard --> Idle : "once = true, skip launch"
```

**Diagram sources**
- [NetRadioApp.kt:90-100](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L90-L100)

#### Reproduction steps

1. Install the app on a device/emulator running Android 13+.
2. Launch the app; note the system notification permission dialog.
3. Deny the permission and return to the app; confirm whether the dialog reappears.
4. Repeat until it no longer reappears (or never does — that is the bug).

#### Fix

- Introduce a `var requestedOnce = remember { mutableStateOf(false) }` flag and check it before launching; only launch when it is `false`, then set it to `true`.
- Alternatively, move the request into a ViewModel/`rememberCoroutineScope` block guarded by a flag.
- Explain the intended UX: the first launch asks; if denied, the app falls back silently and never prompts again. The manual pass documents this expectation.

**Section sources**
- [NetRadioApp.kt:90-100](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L90-L100)
- [TESTING.md:36-37](file://docs/TESTING.md#L36-L37)

---

### Issue 5 — Status bar wrong colour in preview / `isInEditMode`

#### Cause

The status-bar tinting code casts `view.context` to `Activity` and accesses `.window` at [NetRadioApp.kt:76-84](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L76-L84). Inside a layout preview (`isInEditMode == true`) the context is *not* an `Activity`, so this cast throws `ClassCastException` and breaks the entire composition, which is why previews show a blank canvas.

The guard `if (!view.isInEditMode)` exists specifically to prevent this crash: it skips the cast when the view is being rendered by the preview engine. Without it, every preview that touches the status bar would fail.

#### Evidence

- Guard clause: `if (!view.isInEditMode)` at [NetRadioApp.kt:75-84](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L75-L84).
- Cast and window access: `(view.context as Activity).window` at [NetRadioApp.kt:77-78](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L77-L78).

```mermaid
flowchart TD
    Enter(["compose body"]) --> IsEdit{"view.isInEditMode?"}
    IsEdit -->|true| Skip["skip status-bar tinting<br/>preview works"]
    IsEdit -->|false| Cast["view.context as Activity"]
    Cast --> Access["window.statusBarColor = ..."]
    Access --> Tint["WindowCompat.insetsController<br/>.isAppearanceLightStatusBars"]
    Tint --> Done(["status bar updated"])
```

**Diagram sources**
- [NetRadioApp.kt:72-88](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L72-L88)

#### Reproduction steps

1. Open `NetRadioApp` in the Android Studio Preview panel.
2. Toggle between light and dark theme in the preview toolbar.
3. Confirm the preview renders without crashing and the status-bar color reflects the current theme.
4. Comment out the `isInEditMode` check and verify the preview fails.

#### Fix

- Keep the `if (!view.isInEditMode)` guard around the `Activity` cast.
- If you need to support previews programmatically, wrap the cast in a `try/catch` and fall back gracefully.
- The `SurfaceEffect` uses `MaterialTheme.colorScheme.primaryContainer` and derives `isDark` from luminance, so both values must agree with the theme the preview is rendering.

**Section sources**
- [NetRadioApp.kt:72-88](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L72-L88)

---

### Issue 6 — Splash never dismisses

#### Cause

The splash is controlled by `showSplash` initialized to `true` via `remember { mutableStateOf(true) }` at [NetRadioApp.kt:64-72](file://app/src/main/java/com/netRadioApp.kt#L64-L72). `LaunchedEffect(Unit)` then delays for 2000 ms and sets `showSplash = false`. If anything throws before the `delay` completes — for example the `SideEffect` that casts `view.context as Activity` failing, or an exception during the `NavHost` graph build — the coroutine is cancelled and `showSplash` remains `true`, leaving a permanent white logo screen.

#### Evidence

- Splash boolean and `LaunchedEffect`: [NetRadioApp.kt:64-72](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L72).
- Early return when splash is showing: [NetRadioApp.kt:74-78](file://app/src/main/java/com/netRadioApp.kt#L74-L78).
- Coroutines default dispatcher is `Dispatchers.Main.immediate` in Compose, so the `delay` runs on the main thread.

```mermaid
flowchart TD
    Start(["splash visible"]) --> Launch["LaunchedEffect(Unit)"]
    Launch --> Delay["coroutine.delay(2000)"]
    Delay --> Set{"showSplash = false"}
    Set --> Hide["Scaffold + NavHost render"]
    Start --> Error{"Exception thrown before delay?"}
    Error -->|Yes| Keep["coroutine cancelled<br/>splash stays visible"]
    Error -->|No| Hide
```

**Diagram sources**
- [NetRadioApp.kt:64-78](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L78)

#### Reproduction steps

1. Launch the app.
2. Observe whether the logo disappears after roughly 2 seconds.
3. Simulate an early failure (e.g., force a null reference before the `NavHost`) and confirm the splash remains forever.
4. Check logcat for coroutine cancellation errors.

#### Fix

- Wrap the splash-dismiss logic in `runCatching` and log the error so failures are visible in logcat.
- Add a safety net timeout (for example, a second `LaunchedEffect` that forces `showSplash = false` after a long duration) so the app can never remain stuck on the splash.
- Confirm the `delay` runs on `Dispatchers.Main.immediate` (Compose's default for `LaunchedEffect`), which is appropriate here because `showSplash` is a regular state setter that triggers recomposition.

**Section sources**
- [NetRadioApp.kt:64-78](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L78)

## Dependency Analysis

The following diagram summarises how the defect surface spreads across the three files that matter most.

```mermaid
graph LR
    MS["MainActivity<br/>onCreate"] --> ST["SettingsStore<br/>isDark / setDark"]
    MS --> TT["NetRadioTheme"]
    TT --> NA["NetRadioApp"]
    NA --> SB["StatusBar tint<br/>isInEditMode guard"]
    NA --> NP["Notification permission<br/>LaunchedEffect(Unit)"]
    NA --> SP["Splash<br/>LaunchedEffect + delay"]
    NA --> BV["Bottom bar<br/>popUpTo + launchSingleTop"]
    NA --> NV["NavHost<br/>startDestination + composable nodes"]
    ST -. persists .-> SS["SettingsScreen<br/>Switch + setDark"]
```

**Diagram sources**
- [MainActivity.kt:13-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L13-L20)
- [NetRadioApp.kt:64-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L444)
- [SettingsStore.kt:32-40](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L32-L40)
- [SettingsScreen.kt:140-152](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L140-L152)

Key observations:

- **Tight coupling**: `NetRadioApp` owns status-bar tinting, permission requests, splash control, *and* the full navigation graph. Every change here can ripple into multiple defect classes.
- **No state ownership separation**: The theme flag is owned in `MainActivity`, the splash flag in `NetRadioApp`, and the permission-flag is absent — all living in composition scopes. A cleaner split would move them into a `@HiltViewModel` or at least a `remember` block owned at a higher level.
- **Single point of failure**: Because `NetRadioApp` is the only composition root after `MainActivity`, any exception during its body prevents the rest of the tree from building.

**Section sources**
- [NetRadioApp.kt:64-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L444)
- [MainActivity.kt:13-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L13-L20)

## Performance Considerations

- `rememberNavController()` is called once inside `NetRadioApp` — correct, since the host composable is not recomposed away on normal UI updates.
- `currentBackStackEntryAsState()` is called in both the `topBar` and `bottomBar` closures; this is intentional because both need the active route, but it does trigger two separate collections. Collapsing into a single `by` holder would avoid double work.
- `PlayerManager.currentStation` and `PlayerManager.isPlaying` are collected per-tab item inside the `bottomBar`, meaning they are collected even when the tab is not selected — consider moving that collection inside the conditional.
- The `delay(2000)` in the splash `LaunchedEffect` blocks the main coroutine for 2 seconds; this is acceptable for UX polish but should not be turned into a network wait.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Use this table to map symptoms to the exact lines to inspect and the fix to apply.

| Symptom | Likely cause | Evidence (file:line) | Fix |
|---|---|---|---|
| Dark theme freezes after rotation / toggle | Flow collected outside `setContent` | [MainActivity.kt:16-17](file://app/src/main/java/com/netradio/app/MainActivity.kt#L16-L17) | Keep collectors inside `setContent`; write through `SettingsStore.setDark` |
| Status bar stays light in dark mode | Derived luminance used instead of store's `isDark` | [NetRadioApp.kt:76](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L76) | Observe `Flow<Boolean>` directly |
| Duplicated favourite/recents screens | Literal `"favourites"` / `"recents"` nodes alongside enum routes | [NetRadioApp.kt:360-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L432) | Unify to `RootDestination.*.route` |
| Tab selection mismatches screen | Different routes for label vs. composable | [NetRadioApp.kt:240-272](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L240-L272) | Align `popUpTo`/`launchSingleTop`/`restoreState` consistently |
| Deep link lands on wrong screen | `startDeepLink` missing; route names colliding | [NetRadioApp.kt:52-57](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L52-L57) | Add `deepLinks` and unify naming |
| Blank app start destination | `startDestination` not registered | [NetRadioApp.kt:312](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L312) | Register a `composable` for every `startDestination` |
| Permission prompt repeats | `LaunchedEffect(Unit)` relaunches on restart | [NetRadioApp.kt:97-100](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L97-L100) | Add `once` guard flag |
| Preview crashes | Missing `isInEditMode` guard around `Activity` cast | [NetRadioApp.kt:75-84](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L75-L84) | Keep guard around the cast |
| Splash stays forever | Exception cancels `LaunchedEffect` before `delay` | [NetRadioApp.kt:64-72](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L72) | Log coroutine failure; add safety-net timeout |

**Section sources**
- [NetRadioApp.kt:64-100](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L64-L100)
- [NetRadioApp.kt:240-432](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L240-L432)
- [MainActivity.kt:13-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L13-L20)

## Conclusion

All six defects share a common root pattern: a small piece of code in `NetRadioApp` or `MainActivity` captures a value too early, duplicates a route name, or relies on an unguarded assumption about the execution context (main-thread dispatcher, `Activity` lifetime, `isInEditMode`). The practical remedy is to:

1. Keep every `Flow<Boolean>` subscription to `SettingsStore.isDark` strictly inside `setContent`.
2. Write theme changes exclusively through `SettingsStore.setDark`, which persists via DataStore.
3. Use `RootDestination.*.route` everywhere — no more literal `"favourites"` / `"recents"` collisions.
4. Keep `popUpTo(findStartDestination())` on every tab navigation and align `launchSingleTop` / `restoreState` semantics.
5. Guard permission requests with a `once` flag so `LaunchedEffect(Unit)` does not keep prompting.
6. Preserve the `isInEditMode` guard around the `Activity` cast.
7. Log coroutine failures around the splash `LaunchedEffect` and add a fallback timeout.

The existing `SettingsStoreTest` and `NetRadioUiTest` suites cover persistence, favourites handling, custom lists, and basic tab visibility — extend them with assertions for the navigation queue and deep-link resolution described above.