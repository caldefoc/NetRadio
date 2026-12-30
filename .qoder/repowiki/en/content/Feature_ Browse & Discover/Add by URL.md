# Add by URL

<cite>
**Referenced Files in This Document**
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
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

The **Add by URL** feature is the least-constrained discovery entry point in NetRadio. It lets a user paste an arbitrary stream address and immediately play it, add it to favourites, or open it in an external browser — with no server lookup required. The screen is implemented as a small Jetpack Compose `@Composable`, so it has almost no state outside its two text inputs and three action buttons.

This document explains the composable, its internal `buildStation()` helper, the design decision behind synthetic station identity, the behaviour of each button, validation constraints, error feedback flow, and where stricter input validation could be introduced.

## Project Structure

The sub-feature lives inside the application module under the `ui.screens` package, while the supporting types are located in `data`, `player`, and `store` packages.

```mermaid
graph TB
    App["NetRadioApp.kt<br/>navigation entry"] --> Screen["AddByUrlScreen.kt<br/>AddByUrlScreen()"]
    Screen --> Station["Station.kt<br/>Station + favouriteKey()"]
    Screen --> Store["SettingsStore.kt<br/>toggleFavourite()"]
    Screen --> Player["PlayerManager.kt<br/>playQueue() / play()"]
    Player --> NowPlaying["NowPlayingScreen.kt<br/>error display"]
```

**Diagram sources**
- [NetRadioApp.kt:424-431](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L424-L431)
- [AddByUrlScreen.kt:27-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L27-L93)
- [Station.kt:8-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L8-L22)
- [PlayerManager.kt:67-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L67-L145)
- [NowPlayingScreen.kt:100-180](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L100-L180)

**Section sources**
- [AddByUrlScreen.kt:1-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L1-L93)
- [NetRadioApp.kt:420-433](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L420-L433)

## Core Components

### `AddByUrlScreen(onPlay: (Station) -> Unit = {})`

`AddByUrlScreen` is a top-level Composable owned by the navigation graph at route `"add_by_url"`. It receives an optional `onPlay` callback used to hand the constructed station to the navigation layer; its default is an empty lambda, which makes the component testable and reusable in isolation.

Inside the composition it creates four locals:

| Local | Type | Purpose |
| --- | --- | --- |
| `name` | `MutableState<String>` | Optional displayed name for the new station |
| `url` | `MutableState<String>` | Raw stream URL entered by the user |
| `ctx` | `Context` | Current Android `Context` from `LocalContext.current` |
| `scope` | `CoroutineScope` | Composition-owned scope for `SettingsStore.toggleFavourite(...)` |

Both `name` and `url` are initialised to the empty string, so their respective fields start blank.

### Private `buildStation(): Station?` helper

`buildStation()` is defined locally inside `AddByUrlScreen`, so it is private to that screen and cannot be invoked from elsewhere. Its logic is:

1. Read `url.value` and call `.trim()`. Store the trimmed value in `streamUrl`.
2. If `streamUrl.isBlank()`, return `null`.
3. Otherwise construct a `Station` instance using:
   - `id = streamUrl` (the raw trimmed stream URL),
   - `name = name.value.trim().ifBlank { streamUrl }`, falling back to the URL when the name is blank,
   - `urlResolved = streamUrl`,
   - `url = streamUrl`.

Because the function returns `Station?`, every caller decides how to react to an invalid or missing URL.

```mermaid
flowchart TD
    Start(["buildStation()"]) --> Trim["Trim url value<br/>into streamUrl"]
    Trim --> Blank{"streamUrl is blank?"}
    Blank -->|Yes| NullReturn["return null"]
    Blank -->|No| Build["Construct Station with:<br/>id = streamUrl<br/>name = name trimmed or streamUrl<br/>urlResolved = streamUrl<br/>url = streamUrl"]
    Build --> ReturnStation["return Station"]
```

**Diagram sources**
- [AddByUrlScreen.kt:34-42](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L34-L42)
- [Station.kt:8-18](file://app/src/main/java/com/netradio/app/data/Station.kt#L8-L18)

**Section sources**
- [AddByUrlScreen.kt:27-42](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L27-L42)

#### Why `id` is set to the raw stream URL

A station added through **Add by URL** is not returned by RadioBrowser, so it does not carry a server-supplied UUID. Without a stable identity, `favouriteKey()` would fall back to `name` and then `urlResolved`, which means two URLs typed differently but resolving to the same audio source would produce distinct favourite entries.

Setting `id = streamUrl` guarantees a deterministic identity derived directly from the URL. This also satisfies `favouriteKey()`, which prefers `id` before any other field.

**Consequence:** two added URLs that differ will always create different favourites, even if they resolve to the same underlying stream at runtime. In practice this is intentional — users who manually type two spellings of the same URL get two separate entries, avoiding accidental merging across independently maintained spellings. Users who want one canonical favourite should keep only one spelling.

### Action Buttons

All three buttons live in a single horizontally spaced `Row` and share the same guard pattern:

1. Call `buildStation()`.
2. If the result is `null`, show `Toast.makeText(ctx, "Please enter station details", Toast.LENGTH_SHORT).show()`.
3. Otherwise proceed with the action.

| Button | Guarded Action | Notes |
| --- | --- | --- |
| **Play** | Calls `onPlay(s)` with the constructed station | Transitions to the Now Playing screen via the handler wired in `NetRadioApp`, which calls `PlayerManager.play(ctx, station)` and navigates to `RootDestination.NowPlaying.route` |
| **Fav** | `scope.launch { SettingsStore.toggleFavourite(ctx, s) }` | Persistently adds or removes the synthetic station from the favourites list stored in DataStore |
| **Link** | Opens an external browser with `Intent(Intent.ACTION_VIEW, Uri.parse(s.urlResolved))` via `ctx.startActivity(intent)` | Delegates URI parsing and scheme handling to the system |

Each button rebuilds the `Station` independently, meaning the name and URL are captured at click time rather than being shared reactive UI state. There is no preview panel that would need synchronisation.

```mermaid
flowchart TD
    Click(["User taps button"]) --> Build["val s = buildStation()"]
    Build --> Valid{"s != null?"}
    Valid -->|No| Toast["Show 'Please enter station details'"]
    Valid -->|Yes| ActionType{"Which button?"}
    ActionType -->|Play| PlayCall["onPlay(s)<br/>→ now playing navigation"]
    ActionType -->|Fav| FavLaunch["scope.launch { SettingsStore.toggleFavourite(ctx, s) }"]
    ActionType -->|Link| OpenUri["startActivity(ACTION_VIEW, Uri.parse(s.urlResolved))"]
    PlayCall --> End(["Done"])
    FavLaunch --> End
    OpenUri --> End
    Toast --> End
```

**Diagram sources**
- [AddByUrlScreen.kt:48-92](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L48-L92)
- [NetRadioApp.kt:424-431](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L424-L431)
- [SettingsStore.kt:75-88](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L75-L88)

#### Fav button code excerpt path

The favourite toggle is implemented as a coroutine launch that persists the synthetic station. The complete lambda is in [AddByUrlScreen.kt:67-73](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L67-L73), and the persistence logic is in [SettingsStore.kt:75-88](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L75-L88).

### Layout Summary

The screen layout uses a single root `Column` with padding 16dp and vertical spacing of 12dp between children:

1. First child: `OutlinedTextField` bound to `name.value`, label **"Name (optional)"**, modifier `Modifier.fillMaxWidth()`.
2. Second child: `OutlinedTextField` bound to `url.value`, label **"Stream URL"**, modifier `Modifier.fillMaxWidth()`.
3. Third child: a `Row` containing three equally weighted (`Modifier.weight(1f)`) `Button`s labelled **Play**, **Fav**, and **Link**.

There is no dedicated submit key handling, and the three actions do not depend on keyboard submission.

**Section sources**
- [AddByUrlScreen.kt:33-92](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L33-L92)

## Architecture Overview

The Add by URL screen sits between the static navigation graph and the player/store layers. It owns no navigation state itself; instead, navigation is triggered by the `onPlay` callback supplied at the route definition.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "AddByUrlScreen"
    participant Nav as "NetRadioApp route handler"
    participant Player as "PlayerManager"
    participant Store as "SettingsStore"
    participant OS as "Android System Browser"

    User->>Screen: Enter name / URL, tap Play
    Screen->>Screen: buildStation()
    Screen-->>Nav: onPlay(station)
    Nav->>Player: play(ctx, station)
    Player->>Player: ensurePlayer()
    Player->>Store: addRecent(context, station) [IO]
    Player->>Player: prepare(), play(), startService()
    Player-->>Nav: emits currentStation / error flows
    Nav-->>User: Navigate to Now Playing screen
    User->>Screen: Tap Fav
    Screen->>Store: toggleFavourite(ctx, station) [fire-and-forget]
    User->>Screen: Tap Link
    Screen->>OS: startActivity(ACTION_VIEW, Uri)
```

**Diagram sources**
- [AddByUrlScreen.kt:27-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L27-L93)
- [NetRadioApp.kt:424-431](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L424-L431)
- [PlayerManager.kt:67-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L67-L145)
- [SettingsStore.kt:75-88](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L75-L88)

## Detailed Component Analysis

### `Station` and `favouriteKey()`

The `Station` data class is serialised with kotlinx.serialization annotations mapping to the RadioBrowser JSON keys. All properties are nullable with defaults of `null`, because both server-supplied and synthetic stations may lack some fields.

For Add by URL, the fields populated are `id`, `name`, `url`, and `urlResolved`; `favicon`, `tags`, `country`, `bitrate`, `codec`, `geoLat`, and `geoLong` remain `null`.

```mermaid
classDiagram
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
        +Double geoLat
        +Double geoLong
        +favouriteKey() String
    }
    class AddByUrlScreen {
        +mutableStateOf name
        +mutableStateOf url
        -buildStation() Station
        +AddByUrlScreen(onPlay)
    }
    class SettingsStore {
        +toggleFavourite(context, station)
        +favouritesStations(context)
        +recent(context)
    }
    class PlayerManager {
        +play(context, station)
        +playQueue(context, stations, index)
        +currentStation StateFlow
        +error StateFlow
    }

    AddByUrlScreen --> Station : "constructs"
    AddByUrlScreen --> SettingsStore : "uses"
    AddByUrlScreen --> PlayerManager : "delegates playback through onPlay"
    SettingsStore --> Station : "persists via favouriteKey()"
    PlayerManager --> Station : "streams via urlResolved / url"
```

**Diagram sources**
- [Station.kt:8-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L8-L22)
- [AddByUrlScreen.kt:27-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L27-L93)
- [SettingsStore.kt:75-88](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L75-L88)
- [PlayerManager.kt:67-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L67-L145)

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### Validation Constraints

The screen performs only whitespace trimming. There is **no regex, protocol check, hostname validation, or `Uri.isValid` check** performed before constructing the `Station`. This is a deliberate choice to keep the screen lightweight and fast.

Validation consequences:

| Scenario | Behaviour | Where it fails |
| --- | --- | --- |
| Empty or whitespace-only URL | `buildStation()` returns `null`; toast shown | AddByUrlScreen |
| Missing scheme (for example `example.com/stream.mp3`) | `Intent.ACTION_VIEW` and the player receive an invalid URI | Android OS or ExoPlayer |
| Unknown scheme (for example `ftp://...`) | May fail when resolved | Android OS or media layer |
| Empty host or malformed host | Player fails to connect | ExoPlayer/network layer |
| Malformed URI bytes | `Uri.parse` throws, caught later or surfaces as failure | Android framework |

The recommended user-facing symptom is an error rendered on the **Now Playing** screen. `PlayerManager` exposes an `error: StateFlow<String?>` that is read by `NowPlayingScreen` via `collectAsState()`, and the screen draws a coloured text node when the flow holds a non-blank value. When `playQueue()` or `setStationItem()` encounters an unresolvable or blank URL, the manager sets `_error.value = "Stream unavailable"`.

```mermaid
flowchart LR
    Url["User stream URL"] --> Add["AddByUrlScreen.validate()<br/>only trim"]
    Add --> Play["PlayerManager.play()"]
    Play --> Media["ExoPlayer.setUri(url)"]
    Media --> Network["Network / stream resolution"]
    Network --> Success{"Playable?"}
    Success -->|Yes| Playing["Now Playing updates title/favicon"]
    Success -->|No| Err["PlayerManager.error = 'Stream unavailable'"]
    Err --> Ui["NowPlayingScreen.error drawn in red"]
```

**Diagram sources**
- [AddByUrlScreen.kt:34-42](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L34-L42)
- [PlayerManager.kt:67-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L67-L145)
- [NowPlayingScreen.kt:100-180](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L100-L180)

Recommended location for stricter input validation:

- Option A — inline in `buildStation()`: reject `Uri.parse(streamUrl)` and return `null` for parse failures, providing clearer toast feedback such as an explicit message stating that the format is invalid.
- Option B — a dedicated validation helper called before button actions, returning a richer error descriptor that can drive either a toast or an in-field hint, leaving the player layer as the final fallback for network-layer failures.

### Fire-and-Forget Favourite Addition

`SettingsStore.toggleFavourite(...)` writes a `suspend` function into a `DataStore`. The button launches it inside `scope.launch { ... }` without awaiting, without try/catch, and without showing an explicit success message. Success is implied by the persisted change becoming visible in the Favourites screen on next collection. If persistence fails, the exception propagates out of the coroutine and is handled by the coroutine's uncaught exception policy — there is no retry, no dialog, and no toast.

Users receiving immediate confirmation for Play and Link have an asymmetry here. Any future enhancement to confirm favourite addition should account for that existing asymmetry rather than assume all write actions report status.

### Independent Station Construction Per Click

Play, Fav, and Link each evaluate `buildStation()` in their own `onClick` block. This means:

- The captured `Station` reflects whatever was typed at the exact moment the button was pressed.
- Editing fields after tapping a button does not retroactively affect that action.
- No intermediate recomposition state is shared between the three paths, which keeps each branch simple but prevents previewing a constructed station ahead of time.
- Repeatedly pressing a button re-trims and reconstructs the object; given the current implementation this is cheap enough that caching provides no measurable benefit.

**Section sources**
- [AddByUrlScreen.kt:33-92](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L33-L92)
- [SettingsStore.kt:75-88](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L75-L88)
- [PlayerManager.kt:67-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L67-L145)

## Dependency Analysis

The screen has shallow coupling but meaningful reach into downstream systems.

```mermaid
graph LR
    Screen["AddByUrlScreen.kt"] --> Station["Station.kt"]
    Screen --> Store["SettingsStore.kt"]
    Screen --> Player["PlayerManager.kt"]
    Screen --> NetApp["NetRadioApp.kt"]
    Store --> Serial["kotlinx.serialization"]
    Player --> Exo["androidx.media3 / ExoPlayer"]
    Player --> Store
    Store --> DataStore["androidx.datastore.preferences"]
    Player --> Playback["PlaybackService"]
```

**Diagram sources**
- [AddByUrlScreen.kt:1-26](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L1-L26)
- [NetRadioApp.kt:424-431](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L424-L431)
- [SettingsStore.kt:1-15](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L15)
- [PlayerManager.kt:1-22](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L22)

**Coupling notes:**

- `AddByUrlScreen` depends on `Station`, `SettingsStore`, and `android` platform APIs for `Intent`, `Uri`, `Toast`, and `Context`.
- It does **not** depend on `PlayerManager` directly; navigation is delegated entirely to the `onPlay` callback. This reduces tight coupling and allows the screen to be used with alternative playback routes.
- `SettingsStore.toggleFavourite` calls into Kotlin serialization and Android DataStore.
- `PlayerManager` owns the `ExoPlayer` instance and dispatches to `PlaybackService` as a foreground service.

**Potential circular dependencies:** none observed. Navigation flows outward from the screen toward store and player layers, and none of them import `AddByUrlScreen`.

**Section sources**
- [AddByUrlScreen.kt:1-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L1-L93)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

## Performance Considerations

- `remember` is used for both `MutableState` values and the coroutine scope, so per-composition allocation happens once.
- `buildStation()` allocates a `Station` on each button press; the object is short-lived and contains only strings, so the cost is negligible.
- `SettingsStore.toggleFavourite` is launched on the coroutine's dispatcher, and the store's own IO work runs on `Dispatchers.IO` internally through `store(context)`.
- `PlayerManager.addRecent` uses `CoroutineScope(Dispatchers.IO).launch`, keeping persistence off the main thread.
- The layout contains no lists, images, or expensive measurement paths.

No significant performance risk exists for normal use. The only potential improvement would be caching a constructed `Station` if the same action were repeatedly requested without field changes, but the current single-click-per-action model does not require it.

## Troubleshooting Guide

Common situations and their likely causes.

| Symptom | Likely Cause | Where to Investigate |
| --- | --- | --- |
| Tapping a button shows "Please enter station details" | `buildStation()` found a blank trimmed URL | AddByUrlScreen input state |
| Nothing happens after tapping Fav | `favouriteKey()` returned `null`, so `toggleFavourite()` returned early, or a `null` `id` made `sameAs()` comparisons never match | Station.identity fields and SettingsStore |
| Stream does not start | URL lacks a valid scheme, empty host, or unsupported format | PlayerManager.setStationItem / ExoPlayer |
| Error appears below the station name | `PlayerManager.error` flow held a non-blank value | PlayerManager and NowPlayingScreen |
| Two spellings of the same stream appear as separate favourites | `id` is set to the trimmed URL, so different URLs produce different identities | Station.favouriteKey() and AddByUrlScreen.buildStation() |
| Adding a favourite produces no visible confirmation | Favourite toggle is fire-and-forget and deliberately has no success feedback | SettingsStore.toggleFavourite |

Recommended verification order:

1. Confirm the URL field is non-blank after trimming.
2. Try opening the same URL through the **Link** button first; if the system browser rejects it, the problem is the URI format rather than playback.
3. Check whether the URL plays in another player; a silent network refusal indicates a stream issue rather than an app bug.
4. Inspect the Now Playing error line and verify that the stream URL reaches `PlayerManager.setStationItem` via `urlResolved`.
5. If a favourite disappears unexpectedly, confirm both entries have identical trimmed URLs because equality for custom stores relies on matching IDs or matching URL plus name.

**Section sources**
- [AddByUrlScreen.kt:27-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L27-L93)
- [Station.kt:8-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L8-L22)
- [SettingsStore.kt:100-131](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L100-L131)
- [PlayerManager.kt:110-145](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L110-L145)
- [NowPlayingScreen.kt:100-190](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L100-L190)

## Conclusion

The Add by URL screen is intentionally minimal. Its only real gate is whitespace trimming, and it delegates everything else to downstream components:

- `buildStation()` is the sole place where user input becomes a `Station`, making it easy to audit the identity decision.
- Setting `id` to the trimmed URL gives synthetic stations a deterministic key for `favouriteKey()` and deduplication, at the cost of treating two different URLs as separate favourites even when they describe the same stream.
- The three action buttons follow an identical null-guard pattern and capture their `Station` at click time.
- Invalid streams fail downstream at the network and player layer, surfacing through `PlayerManager.error`, which NowPlaying renders in red.
- Favourite addition is fire-and-forget; there is no confirmation beyond the eventual persistence of the record.

If validation becomes important, adding a strict URI check inside `buildStation()` is the smallest, most surgical change available. If feedback parity becomes important, replacing the fire-and-forget favour toggle with a transient success indicator would align it with the other two actions — but only if the resulting UX does not interrupt users who frequently add many custom streams.