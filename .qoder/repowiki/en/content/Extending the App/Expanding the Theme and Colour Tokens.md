# Expanding the Theme and Colour Tokens

<cite>
**Referenced Files in This Document**
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [colors.xml](file://app/src/main/res/values/colors.xml)
- [themes.xml](file://app/src/main/res/values/themes.xml)
- [strings.xml](file://app/src/main/res/values/strings.xml)
- [README.md](file://README.md)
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
9. [Verification Steps](#verification-steps)
10. [Conclusion](#conclusion)

## Introduction

NetRadio uses Material 3 Compose theming rather than plain XML colours for its main interface. The app's colour identity is a calm green-teal family derived from the launcher icon, expressed as two `ColorScheme` objects:

- **Light theme** — white surface backgrounds with deep green accents and light mint containers.
- **Dark theme** — charcoal surfaces with lighter green accents and dark mint containers.

Both scheme objects are defined together so that every named token has a matching pair. Screens obtain their palette from `MaterialTheme.colorScheme`, including the navigation bar background, top-app-bar container, mini-player card, and status-bar colour. Because these values live in one file, adding a new semantic token requires touching only `Theme.kt` and the small number of consumption sites, instead of editing dozens of hard-coded `Color(...)` literals.

The document explains how to expand this token vocabulary safely, where to consume tokens, and how to confirm that both light and dark modes remain accessible after the change.

## Project Structure

Theming touches three cooperating layers:

| Layer | Responsibility | Primary file |
|---|---|---|
| Palette definition | Declares `LightColors` and `DarkColors` | `app/src/main/java/com/netradio/app/ui/theme/Theme.kt` |
| Root composable wrapper | Chooses light or dark palette and supplies it to `MaterialTheme` | `app/src/main/java/com/netradio/app/MainActivity.kt` |
| Container composable | Computes status-bar colour, applies token-based UI colours, and hosts screens | `app/src/main/java/com/netradio/app/ui/NetRadioApp.kt` |
| Playback runtime | Owns the media service and notification pipeline; must avoid Compose-only colours when constructing Android resources | `app/src/main/java/com/netradio/app/player/PlayerManager.kt` and `app/src/main/java/com/netradio/app/playback/PlaybackService.kt` |
| Static platform defaults | Supplies fallback XML colours used by `Theme.NetRadio` and splash rendering before Compose runs | `app/src/main/res/values/themes.xml` and `colors.xml` |

```mermaid
graph TB
    Main["MainActivity<br/>chooses dark mode"] --> NetRadioTheme["NetRadioTheme<br/>builds Material colorScheme"]
    NetRadioTheme --> Light["LightColors<br/>light ColorScheme"]
    NetRadioTheme --> Dark["DarkColors<br/>dark ColorScheme"]
    NetRadioTheme --> NetRadioApp["NetRadioApp<br/>Scaffold, bars, mini-player"]
    NetRadioApp --> StatusBar["Status bar via<br/>primaryContainer"]
    NetRadioApp --> NavBar["Navigation bar via<br/>primaryContainer"]
    NetRadioApp --> MiniPlayer["Mini-player card via<br/>secondaryContainer"]
    NetRadioApp --> PlayerManager["PlayerManager<br/>media engine"]
    PlayerManager --> PlaybackService["PlaybackService<br/>foreground notification"]
    ThemesXml["themes.xml<br/>platform style"] --> Activity
    ColorsXml["colors.xml<br/>static fallback"] --> Activity
```

**Diagram sources**
- [Theme.kt:16-77](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L16-L77)
- [MainActivity.kt:14-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L14-L20)
- [NetRadioApp.kt:102-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L102-L145)
- [NetRadioApp.kt:201-240](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L240)
- [PlayerManager.kt:1-40](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L40)
- [PlaybackService.kt:1-45](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L45)
- [themes.xml:1-7](file://app/src/main/res/values/themes.xml#L1-L7)
- [colors.xml:1-9](file://app/src/main/res/values/colors.xml#L1-L9)

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [themes.xml:1-7](file://app/src/main/res/values/themes.xml#L1-L7)
- [colors.xml:1-9](file://app/src/main/res/values/colors.xml#L1-L9)

## Core Components

### Palette definitions

`LightColors` and `DarkColors` are declared as private module-level objects using `lightColorScheme` and `darkColorScheme`. Each object exposes the complete Material 3 colour vocabulary: primary, secondary, tertiary, error, background, surface variants, outline tokens, and inverse tokens. Their pairing ensures that every semantic role is available in both themes.

Key existing relationships established by the current palette:

| Token | Light role | Dark role | Consumed by |
|---|---|---|---|
| `background` | Very light off-white | Very dark charcoal | Dark-mode detection |
| `surface` | Matches light background | Matches dark background | Surface content regions |
| `primary` | Deep green accent | Muted green tint | Accent semantics |
| `primaryContainer` | Light mint container | Dark mint container | Status bar and navigation bar |
| `onPrimaryContainer` | Dark text over mint | Light text over mint | Top-app-bar title |
| `secondary` | Medium sage tone | Lighter sage tone | Secondary affordances |
| `secondaryContainer` | Light mint-secondary container | Dark mint-secondary container | Mini-player card background |
| `outlineVariant` | Mid-tone outline | Contrast outline | Mini-player border |
| `inverseSurface` | Inverted background | Light inverted background | Inverse-surface patterns |

This design supports future expansion because the application reads colours through Material tokens rather than raw hex values in most composables. Adding a new token therefore creates an additional row in both table entries without changing any other file.

**Section sources**
- [Theme.kt:16-45](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L16-L45)
- [Theme.kt:47-77](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L47-L77)

### Root theme wrapper

`NetRadioTheme` receives a single `darkTheme` flag, selects `DarkColors` or `LightColors`, and wraps its child content with `MaterialTheme(colorScheme = colors)`. It is intentionally minimal: theme choice belongs in `MainActivity`, and all children access the palette through `MaterialTheme.colorScheme`.

**Section sources**
- [Theme.kt:79-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L79-L89)

### Activity entry point

`MainActivity` observes `SettingsStore.isDark()` and passes that boolean into `NetRadioTheme(darkTheme = dark) { NetRadioApp() }`. The observed preference drives the entire tree once `setContent` executes, which makes it safe to read the setting during composition rather than guarding against repeated configuration.

**Section sources**
- [MainActivity.kt:14-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L14-L20)

## Architecture Overview

The theme decision flows from persisted settings through three stages.

```mermaid
sequenceDiagram
    participant Activity as "MainActivity"
    participant Settings as "SettingsStore.isDark"
    participant Theme as "NetRadioTheme"
    participant Scheme as "LightColors / DarkColors"
    participant App as "NetRadioApp"
    participant Window as "Android Window"

    Activity->>Settings: Collect dark preference
    Settings-->>Activity: Boolean preference
    Activity->>Theme: Set darkTheme flag
    Theme->>Scheme: Select matching ColorScheme
    Theme-->>App: Expose MaterialTheme.colorScheme
    App->>App: Compute status-bar colour from primaryContainer
    App->>Window: Apply statusBarColor and appearance flags
```

**Diagram sources**
- [MainActivity.kt:14-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L14-L20)
- [Theme.kt:79-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L79-L89)
- [NetRadioApp.kt:116-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L116-L145)

## Detailed Component Analysis

### Step 1: Add a Named Semantic Colour

The first extension step is to introduce one token per visual role, in both theme objects. Choose a name describing the token’s purpose, not its hue:

| Guidance | Recommendation |
|---|---|
| Preferred naming style | Use semantic names such as `ActionAccent`, `SelectedChipBackground`, `OverlayCard`, or `FocusIndicator`. |
| Avoid | Pure-hue names such as `MintGreen`, `Seafoam`, or `Charcoal`, which become wrong when the palette shifts. |
| Always mirror | If the token appears in `LightColors`, add an equivalent entry in `DarkColors`. |
| Preserve inversion | A token intended to carry text should include its own contrast-safe value, but prefer deriving text colours from `on{Token}` where the Material scheme already provides an appropriate variant. |
| Keep scope narrow | One token per distinct role keeps the palette auditable and reduces accidental reuse. |

The implementation pattern is identical in both colour schemes: add the same property name inside each `colorScheme` lambda, assign an opaque ARGB colour, and verify that it participates meaningfully with surrounding elements rather than duplicating `primary`, `secondary`, `tertiary`, or an existing `surface*` token.

For a background-style overlay token, place the entry alongside the other `surfaceContainer` rows so review is immediate. For an action accent or focus token, place it near `primaryContainer`, `secondaryContainer`, and `tertiaryContainer`, because consumers usually compare it against similar accent roles.

A practical check is whether the colour could be substituted by an existing token without losing meaning. If yes, no new token is required. If no, create the token.

```mermaid
flowchart TD
    Start(["Identify needed visual role"]) --> Compare{"Can an existing token express the role?"}
    Compare -->|Yes| Reuse["Use primaryContainer, secondaryContainer,<br/>tertiaryContainer, or a surface token"]
    Compare -->|No| Declare["Declare the new token in LightColors"]
    Declare --> Mirror["Declare the same token in DarkColors"]
    Mirror --> Contrast{"Does it meet Material 3 minimum contrast?"}
    Contrast -->|No| Adjust["Adjust light and dark values together"]
    Contrast -->|Yes| Consumer["Add the token to its consumption site"]
    Adjust --> Consumer
    Consumer --> Test(["Verify in both modes"])
```

**Diagram sources**
- [Theme.kt:16-45](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L16-L45)
- [Theme.kt:47-77](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L47-L77)

**Section sources**
- [Theme.kt:16-77](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L16-L77)

### Step 2: Document and Update Consumption Sites

Consumption sites should read the token at the Composable that owns the affected region. Updating more locations than necessary increases the chance that a token remains inconsistent across screens.

#### Status-bar colour in `NetRadioApp.kt`

The root app computes its status-bar colour directly from `MaterialTheme.colorScheme.primaryContainer`:

- It obtains `statusBarColor = MaterialTheme.colorScheme.primaryContainer`.
- Inside a `SideEffect`, it converts the value to an integer and assigns `window.statusBarColor`.
- It derives darkness by calling `MaterialTheme.colorScheme.background.luminance() < 0.5f`, then sets `isAppearanceLightStatusBars` accordingly.

When replacing a status-bar colour with a custom token, replace the single `primaryContainer` read. Do not duplicate the conversion or brightness computation, because doing so can drift between the two branches.

The resulting sequence is important because an incorrect assignment either produces a black or transparent status bar, or leaves the icon tint mismatched with the background.

```mermaid
flowchart TD
    Entry(["NetRadioApp composition"]) --> Read["Read primaryContainer from colorScheme"]
    Read --> SideEffect["Enter SideEffect on recomposition"]
    SideEffect --> Cast["Cast LocalView context to Activity"]
    Cast --> Apply["Assign window.statusBarColor"]
    Apply --> Brightness["Compute luminance from background"]
    Brightness --> Flag{"Is luminance below 0.5?"}
    Flag -->|Yes| DarkFlag["Set isAppearanceLightStatusBars false"]
    Flag -->|No| LightFlag["Set isAppearanceLightStatusBars true"]
```

**Diagram sources**
- [NetRadioApp.kt:116-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L116-L145)

**Section sources**
- [NetRadioApp.kt:116-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L116-L145)

#### Mini-player background in `NetRadioApp.kt`

The now-playing mini-player is shown above the navigation bar when playback is active outside the Now Playing screen. Its visible area consists of:

- A `Surface` whose background is `MaterialTheme.colorScheme.secondaryContainer`.
- A rounded border using `MaterialTheme.colorScheme.outlineVariant`.
- An inner content row holding the station label and play controls.

Because the token is read twice inside one component boundary, replacing it with a dedicated token requires updating only the two usages belonging to that card, plus its documentation comment. This is preferable to scattering the literal colour throughout unrelated screens.

The mini-player also triggers recomposition from `PlayerManager.currentStation` and `PlayerManager.isPlaying`, so the background update must be cheap and state-driven rather than recalculated through heavy work. Keeping the colour reading next to the `Surface` call satisfies this naturally.

```mermaid
flowchart TD
    Stream["PlayerManager.currentStation flow"] --> State["collectAsState in NetRadioApp"]
    State --> Render["Decide whether to show mini-player"]
    Render --> Card["Render Surface with token"]
    Card --> Border["Apply outlineVariant border"]
    Card --> Controls["Render play and stop controls"]
    Controls --> Background{"Background token valid?"}
    Background -->|Yes| Smooth["Smooth transition across recomposition"]
    Background -->|No| Crash["Compose runtime failure or missing contrast"]
```

**Diagram sources**
- [NetRadioApp.kt:146-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L146-L245)
- [PlayerManager.kt:14-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L14-L30)

**Section sources**
- [NetRadioApp.kt:146-245](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L146-L245)
- [PlayerManager.kt:14-30](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L14-L30)

#### Notification container colours in `PlaybackService.kt`

`PlaybackService` is a foreground `Service`, not a Compose component. Its notification construction relies on Android API classes such as `NotificationCompat.Builder` and `PlayerNotificationManager`. Those APIs resolve resource IDs and Media3 styles through system channels rather than through `MaterialTheme`.

Consequences for theming:

- Do **not** pass Compose `Color` objects directly to notification constructors unless they are converted with `.toArgb()` and stored appropriately.
- Prefer keeping notification visuals under control through Media3 configuration and channel importance rather than manually overriding every notification element.
- Reserve `toArgb()` conversions for cases where an exact colour is genuinely required, and keep those conversions close to the platform API boundary.
- Treat `PlaybackService` as the correct location for any token-to-int conversion needed by notifications, not in the rest of the UI.

The existing service builds a small placeholder notification, configures a `MediaDescriptionAdapter`, installs Media3 actions, and starts itself in the foreground. Any colour change intended for user-visible notification surfaces should therefore be introduced as a documented exception to the Compose-only rule, with its light/dark sources kept next to the corresponding UI token in `Theme.kt`.

**Section sources**
- [PlaybackService.kt:29-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L29-L97)

### Pitfall 1: Token Present Only in LightColors

If a new token exists only in `LightColors`, `DarkColors` retains the original default generated by `darkColorScheme`, or worse, a field reference can fail depending on how the token was added. The project already instantiates colours with explicit `Color(kotlin.Int)` ARGB values, so a token declared as a nullable or optional property while consumed as a non-null colour is likely to produce a `NullPointerException` at construction time.

The safest prevention rules are:

1. Add tokens in pairs.
2. Run dark-theme compilation and preview separately from light-theme compilation.
3. Never expose the theme object without building both configurations in the development script.
4. Treat an NPE at app startup as a strong signal that one theme object was updated incompletely.

### Pitfall 2: Using a Token in Dynamic Colour Contexts

On platforms that support dynamic Material colour, the platform may supply its own `ColorScheme` or modify values supplied by the app. Hard-coding a raw integer token where the caller expects a dynamically resolved value can override or bypass the platform palette, producing colours that conflict with the wallpaper or accessibility preferences.

Prefer consuming the token through the Material theme where possible. If a direct ARGB value is unavoidable, treat that site as a platform integration boundary and isolate the conversion. Document why static colour input is necessary, and verify the behaviour on devices where dynamic colour is enabled.

## Dependency Analysis

```mermaid
classDiagram
    class MainActivity {
        +onCreate(bundle) void
    }
    class NetRadioTheme {
        +netRadioTheme(darkTheme, content) void
    }
    class LightColors {
        +light ColorScheme
    }
    class DarkColors {
        +dark ColorScheme
    }
    class NetRadioApp {
        +netRadioApp() void
    }
    class PlayerManager {
        +currentStation StateFlow
        +isPlaying StateFlow
        +play(context, station) void
    }
    class PlaybackService {
        +onCreate() void
        +startForeground(id, notification) void
    }

    MainActivity --> NetRadioTheme : "wraps"
    NetRadioTheme --> LightColors : "selects"
    NetRadioTheme --> DarkColors : "selects"
    NetRadioTheme --> NetRadioApp : "renders"
    NetRadioApp --> PlayerManager : "reads state"
    PlayerManager --> PlaybackService : "starts foreground service"
```

**Diagram sources**
- [MainActivity.kt:14-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L14-L20)
- [Theme.kt:79-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L79-L89)
- [NetRadioApp.kt:102-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L102-L145)
- [PlayerManager.kt:54-105](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L54-L105)
- [PlaybackService.kt:37-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L37-L97)

The dependency graph is deliberately shallow. `MainActivity` depends only on `SettingsStore` and `NetRadioTheme`. The theme depends only on the two colour schemes. `NetRadioApp` depends on tokens exposed by `MaterialTheme` and on `PlayerManager`. `PlayerManager` manages playback and starts `PlaybackService`. No screen imports `Theme.kt` directly; screens receive colours indirectly from `MaterialTheme`.

## Performance Considerations

Composable recompositions happen frequently as playback state changes. Theme expansions should respect this reality:

- **Avoid recalculating colours inside loops.** Read the token once at the boundary of the affected `Row`, `Column`, or `Surface`.
- **Do not derive colours inside tight iteration paths.** Station lists and tag lists may render many items.
- **Keep token declarations immutable.** The existing `ColorScheme` values are module-level immutable structures, which lets Compose recompute only affected nodes.
- **Prefer material tokens over computed brushes** where the same colour suffices. Brushes improve gradient affordances but cost more layout work.
- **Keep `SideEffect` blocks minimal.** The status-bar branch performs one cast, one assignment, and one boolean flag calculation. Adding expensive logic there risks blocking composition-thread updates.

These constraints are most relevant to the mini-player, the bottom navigation bar, and the status-bar side effect. The theme definition layer itself adds negligible runtime cost compared with network loading and image decoding.

## Troubleshooting Guide

| Symptom | Likely cause | Resolution |
|---|---|---|
| App crashes on launch with a null reference from a colour declaration | The token was added to only one of the two colour schemes | Add the token to both `LightColors` and `DarkColors`, then rebuild both configurations. |
| Status bar remains black or white while the rest of the UI is themed | The token replacement removed the `primaryContainer` read or left the brightness comparison unchanged | Restore the brightness derivation from `background.luminance()` and keep exactly one status-bar assignment. |
| Icon tint does not match the status-bar background | The light/dark `appearance` flag still reflects the old background-derived path | Confirm that the same condition toggles `isAppearanceLightStatusBars`. |
| Mini-player background flickers or loses colour | Token changed inside a rapidly recomposing stream consumer | Move the colour read outside any high-frequency block and keep it next to the `Surface`. |
| Notification colour looks stale | `PlaybackService` does not use `MaterialTheme` | Keep the colour conversion in the service layer and document it; do not assume Compose theming propagates automatically. |
| Colours ignore system dynamic theming | A static `Color(kotlin.Int)` or XML colour was forced where a token or dynamic value was expected | Replace the constant with a token read from `MaterialTheme.colorScheme` where possible. |
| Text becomes unreadable in dark mode | New token lacks adequate contrast | Verify light-background-on-dark token and vice versa, following Material 3 minimum contrast guidance. |

**Section sources**
- [Theme.kt:16-77](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L16-L77)
- [NetRadioApp.kt:116-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L116-L145)
- [PlaybackService.kt:29-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L29-L97)

## Verification Steps

Follow these steps after introducing a new token:

1. **Compile both configurations.** Build and run the debug variant in light theme and again in dark theme. Do not rely solely on the IDE preview.
2. **Toggle Dark theme in Settings.** Navigate to the Settings screen, enable or disable dark mode, and observe every screen, including navigation, search, stations, genres, favourites, recents, and Now Playing.
3. **Confirm the new token everywhere it is used.** Check the top-app-bar container if it consumes the token, the mini-player card if the token governs its background, and any surface or accent region explicitly updated during the change.
4. **Confirm the status bar and navigation bar behave correctly.** The status bar must use the assigned token colour, and the navigation bar must remain readable. The light/dark indicator should toggle with the background luminance test.
5. **Restart the application.** Close and relaunch NetRadio to verify that `SettingsStore.isDark()` restores the correct theme and that the token is stable after process recreation.
6. **Start playback outside Now Playing.** Play a station, navigate away, and confirm the mini-player card renders the token background smoothly while recomposing on state changes.
7. **Check the notification.** Confirm the foreground service starts cleanly and that the notification remains visible. If you modified notification-colour handling, also confirm it survives a process restart.
8. **Inspect accessibility contrast.** Review both light and dark versions with normal vision and, where possible, with device accessibility colour filters. A token that works visually in light mode often fails in dark mode.
9. **Record the intent of the token.** Add a short comment above the declaration explaining its semantic role. Future maintainers should be able to identify misuse before it becomes a bug.

## Conclusion

Extending NetRadio’s theme system means adding one semantic token to both `LightColors` and `DarkColors`, documenting its intended use, and replacing a limited set of consumption sites with that token. The current architecture already centralizes palette decisions in `Theme.kt`, routes theme selection through `MainActivity`, and exposes colours through `MaterialTheme.colorScheme` in `NetRadioApp.kt`. That structure makes controlled expansion straightforward.

The critical safeguards are pair-wise declarations, contrast validation for both themes, preservation of the luminance-based status-bar decision, and isolation of platform integrations in `PlaybackService`. When these precautions are followed, a new token improves consistency without introducing null references, dynamic-colour conflicts, or inaccessible contrasts. The recommended verification routine—toggle dark theme, inspect every screen, start playback, and restart the app—provides reliable confirmation that the token behaves consistently across Compose UI, the mini-player, and the background playback service.