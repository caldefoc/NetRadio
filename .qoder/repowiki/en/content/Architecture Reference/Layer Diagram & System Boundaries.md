# Layer Diagram & System Boundaries

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [spec.txt](file://spec.txt)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [app/src/main/java/com/netradio/app/data/Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [app/src/main/java/com/netradio/app/data/Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [app/src/main/java/com/netradio/app/data/Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [app/src/main/java/com/netradio/app/store/StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
</cite>

## Table of Contents

1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Why a Functional Layer Split Instead of MVC or MVVM](#why-a-functional-layer-split-instead-of-mvc-or-mvvm)
4. [Module-Layer Diagram](#module-layer-diagram)
5. [System Boundaries](#system-boundaries)
6. [Dependency Direction Rules](#dependency-direction-rules)
7. [Dependency Injection Style](#dependency-injection-style)
8. [Component Analysis](#component-analysis)
9. [Performance Characteristics](#performance-characteristics)
10. [Troubleshooting Guide](#troubleshooting-guide)
11. [Conclusion](#conclusion)

## Introduction

NetRadio is an Android internet-radio application that reads the community directory at `api.radio-browser.info`, lets the user browse stations, keep favourites and custom lists, and play streams with background audio. The repository README states that each layer has one responsibility: the `data` package talks to the directory, `store` owns persisted data, `player` and `playback` own the stream, and `ui` renders it. The specification also requires strict error handling and local caching because the app should consume minimal resources and remain usable when network conditions vary.

This document describes the architecture from the system boundary perspective rather than from the individual UI screens. It explains why the codebase uses a thin functional layer split instead of an MVC or MVVM container pattern, what each package imports, where the process ends and the device or remote service begins, and how test doubles exercise the boundaries without requiring a dependency-injection framework.

The documentation distinguishes two concepts that are easy to confuse:

- A **package** is a Kotlin namespace.
- A **layer** is the architectural role that package plays.

In NetRadio these coincide closely: `ui/` is presentation, `data/` is domain abstractions plus network infrastructure, `store/` is persistence, `player/` is the media engine owner, and `playback/` is the Android runtime binding.

## Project Structure

The module is intentionally flat. Everything lives under `com.netradio.app`, so imports use full package paths rather than feature prefixes. Each subpackage has a small, single-purpose file set.

| Package | Responsibility | Primary files |
|---|---|---|
| `data` | Station model, country/tag models, Retrofit interface, OkHttpClient-based client, repository policy | `RadioBrowserClient.kt`, `RadioBrowserService.kt`, `RadioRepository.kt`, `Station.kt`, `Country.kt`, `Tag.kt` |
| `store` | DataStore preferences, favourites, recents, custom lists, cache, export/import format | `CacheStore.kt`, `SettingsStore.kt`, `StationStore.kt`, `UserDataBackup.kt` |
| `player` | Single ExoPlayer lifecycle, state flows, queue selection, player-facing API for other packages | `PlayerManager.kt` |
| `playback` | Foreground Service, notification channel, notification controls, idle cleanup | `PlaybackService.kt` |
| `ui` | Compose navigation root, screens, shared component, theme | `NetRadioApp.kt`, `screens/*`, `components/*`, `theme/*` |
| `MainActivity.kt` | Application entry point and Compose host | `MainActivity.kt` |
| Tests | Repository retry logic, JSON decode, DataStore-backed stores | `data/*`, `store/*` |
| Instrumentation tests | Bottom bar destinations, settings layout, permissions setup | `NetRadioUiTest.kt` |

```mermaid
graph TB
    subgraph App["Single com.netradio.app module"]
        Main["MainActivity<br/>Compose host"]
        subgraph Ui["Presentation layer"]
            NetRadioApp["NetRadioApp.kt"]
            Screens["Screens<br/>search, stations,<br/>now playing, settings"]
            Components["StationListItem.kt"]
            Theme["Theme.kt"]
        end
        subgraph PlayerLayer["Media ownership"]
            PlayerManager["PlayerManager.kt"]
        end
        subgraph PlaybackLayer["Android runtime binding"]
            PlaybackService["PlaybackService.kt"]
        end
        subgraph Domain["Domain abstraction"]
            Client["RadioBrowserClient.kt"]
            Service["RadioBrowserService.kt"]
            Repository["RadioRepository.kt"]
            Models["Station, Country, Tag"]
        end
        subgraph Persistence["Persistence"]
            CacheStore["CacheStore.kt"]
            SettingsStore["SettingsStore.kt"]
            StationStore["StationStore.kt"]
            Backup["UserDataBackup.kt"]
        end
    end

    NetRadioApp --> Screens
    NetRadioApp --> PlayerManager
    NetRadioApp --> StationStore
    Screens --> Repository
    Screens --> SettingsStore
    Screens --> CacheStore
    Screens --> Backup
    PlayerManager --> PlaybackService
    PlayerManager --> SettingsStore
    PlaybackService --> PlayerManager
    Repository --> Client
    Backup --> SettingsStore
    SettingsStore --> Models
    CacheStore --> Models
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-60](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L60)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-25](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L25)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-25](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L25)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-20](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L20)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-30](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L30)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [spec.txt:1-62](file://spec.txt#L1-L62)
- [app/build.gradle.kts:1-20](file://app/build.gradle.kts#L1-L20)

## Why a Functional Layer Split Instead of MVC or MVVM

MVC and MVVM usually require either a shared state object or a DI container that makes every feature viewable by every other feature. NetRadio deliberately avoids both, using a layered, constructor-injected approach instead.

### No shared ViewModel tree

The spec calls for Now Playing, Stations, Search, Favourites, Recents, Lists, Add by URL, Settings, and station detail. A large shared ViewModel would need to hold search queries, selected countries, favourite sets, recent entries, list mutations, and the current playback item together. The chosen alternative is composition:

- `StationStore` holds only the currently selected station.
- `PlayerManager` exposes state flows read by screens but is not owned by any screen.
- `SettingsStore` exposes collections as `Flow`s.
- Each screen collects only what it needs.

`ui/NetRadioApp.kt` reads `PlayerManager.currentStation` and `PlayerManager.isPlaying` directly from the Compose tree and drives bottom-bar content based on the route. There is no central controller coordinating all of those values.

### Presentation layer stays thin

`ui/` contains screens, theme, navigation destinations, and one shared list component. It observes store flows, performs formatting decisions inside the screen or its immediate helper function, and triggers repository or store actions through plain functions. The repository returns business-ready data, not raw JSON fragments, so screens do not implement sanitisation or country alias mapping themselves.

### Domain abstraction owns rules

The repository is not merely a network façade. It owns three responsibilities that belong to the domain, not to the Android platform:

1. **Mirror failover.** Network failures and 5xx responses move to the next configured base URL. Client errors and decoding errors are not retried because they would behave identically everywhere. Cancellation escapes immediately.
2. **Sanitisation and deduplication.** Names and tag strings have leading non-alphanumeric characters removed before comparison, and duplicate station names are reduced to the first response.
3. **Sort order preservation.** Popular stations return in vote order and are explicitly marked not to be re-sorted alphabetically, while search results are sorted after cleaning.

### No DI container

There is no Hilt, Koin, or custom object graph. Dependencies flow by construction:

- `RadioRepository` takes `servers`, `serviceFor`, and a `RadioBrowserService`. Tests supply them.
- `PlaybackService` does not receive `PlayerManager`; it looks it up. This is intentional (see the Dependency Direction Rules).
- Stores take their `Context`.
- Screens call static APIs.

This means dependency direction is visible in import statements and constructors rather than declared through annotations or registration modules. That reduces indirection at the cost of fewer automated compilation checks. The trade-off is acceptable because the app has one Gradle module and six clear layers.

**Section sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:60-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L60-L140)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L30)
- [app/src/main/java/com/netradio/app/store/StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Module-Layer Diagram

```mermaid
graph TB
    subgraph L4["Layer 4 — Presentation"]
        UI_NETRADIO_APP["ui/NetRadioApp.kt"]
        UI_SCREENS["ui/screens/*.kt"]
        UI_COMPONENTS["ui/components/StationListItem.kt"]
        UI_THEME["ui/theme/Theme.kt"]
    end

    subgraph L3["Layer 3 — Media ownership"]
        PLAYER_PLAYER_MANAGER["player/PlayerManager.kt"]
    end

    subgraph L2b["Layer 2b — Android runtime binding"]
        PLAYBACK_PLAYBACK_SERVICE["playback/PlaybackService.kt"]
    end

    subgraph L2a["Layer 2a — Infrastructure"]
        DATA_CLIENT["data/RadioBrowserClient.kt"]
        DATA_SERVICE["data/RadioBrowserService.kt"]
        DATA_MODELS["data/Station.kt<br/>data/Country.kt<br/>data/Tag.kt"]
    end

    subgraph L1["Layer 1 — Domain policy"]
        DATA_REPOSITORY["data/RadioRepository.kt"]
    end

    subgraph PERSISTENCE["Persistence"]
        STORE_SETTINGS["store/SettingsStore.kt"]
        STORE_CACHE["store/CacheStore.kt"]
        STORE_STATION["store/StationStore.kt"]
        STORE_BACKUP["store/UserDataBackup.kt"]
    end

    REMOTE["Remote API<br/>radio-browser.info mirrors"]

    UI_SCREENS --> DATA_REPOSITORY
    UI_SCREENS --> STORE_SETTINGS
    UI_SCREENS --> STORE_CACHE
    UI_SCREENS --> STORE_BACKUP
    UI_NETRADIO_APP --> PLAYER_PLAYER_MANAGER
    UI_NETRADIO_APP --> STORE_STATION

    PLAYER_PLAYER_MANAGER --> PLAYBACK_PLAYBACK_SERVICE
    PLAYER_PLAYER_MANAGER --> STORE_SETTINGS
    PLAYBACK_PLAYBACK_SERVICE --> PLAYER_PLAYER_MANAGER

    DATA_REPOSITORY --> DATA_CLIENT
    DATA_CLIENT --> DATA_SERVICE
    DATA_CLIENT --> DATA_MODELS
    STORE_BACKUP --> STORE_SETTINGS

    DATA_REPOSITORY -.imports only .-> DATA_MODELS
```

Allowed import directions:

- `ui/* → player/*, store/*, data/*`
- `player/* → playback/*, store/*`
- `playback/* → player/*`
- `data/* → external libraries only; no internal package depends inward on ui, playback, or store.`
- `store/* → data/*` through serialisable value types, not through repositories or network interfaces.

Imported files:

```text
data/
├── RadioBrowserClient.kt
├── RadioBrowserService.kt
├── RadioRepository.kt
├── Station.kt
├── Country.kt
└── Tag.kt

player/
├── PlayerManager.kt

playback/
├── PlaybackService.kt

store/
├── CacheStore.kt
├── SettingsStore.kt
├── StationStore.kt
└── UserDataBackup.kt

ui/
├── NetRadioApp.kt
├── SplashScreen.kt
├── theme/Theme.kt
├── components/StationListItem.kt
└── screens/{AddByUrlScreen, CountryStationsScreen, FavouritesScreen,
           GenresScreens, ListDetailScreen, NowPlayingScreen,
           PopularStationsScreen, RecentsScreen, SearchScreen,
           SearchViewModel, SettingsScreen, StationDetailScreen,
           StationsScreen}.kt
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## System Boundaries

Four concrete system boundaries separate NetRadio’s Kotlin code from external systems. Identifying them matters because failure modes, permissions, lifetimes, and testing strategies differ at each boundary.

### Remote API boundary: `RadioBrowserService`

`RadioBrowserService` is a Retrofit interface annotated with HTTP methods. Its contract is a list of query or path parameters returning serialisable models. `RadioBrowserClient` builds the Retrofit instance once per base URL, attaches a `User-Agent` header expected by radio-browser.info, and caches created services in a concurrent map.

The remote boundary includes:

| Element | Boundary role | Implementation location |
|---|---|---|
| Base URLs | Mirror endpoints | `RadioBrowserClient.serverList()` |
| HTTP method routing | GET paths under `json/...` | `RadioBrowserService` |
| Serialization | Unknown keys ignored, JSON decode | `RadioBrowserClient.json`, models in `Station.kt`, `Country.kt`, `Tag.kt` |
| Retry policy | Not inside Retrofit — moved into the repository | `RadioRepository.withFallback` |
| Request identity | `NetRadio/1.0 (Android)` | OkHttp interceptor |
| Test double | MockWebServer verifies headers, paths, and decoded fields | `RadioBrowserClientTest` |

Retrying on every mirror is incorrect for every error type. A malformed client request or decoding error will repeat against every mirror and still fail. Only unreachable servers and server-side failures warrant progression. The repository separates `IOException` and 5xx `HttpException` from all other exceptions, which is why the unit tests can assert that a 400 error stops after the first mirror.

### Android platform boundary: `PlaybackService`

`PlaybackService` converts the internal `ExoPlayer` into an OS-level foreground service with a media notification. This boundary crosses several system contracts:

| Boundary aspect | Required behaviour | Where enforced |
|---|---|---|
| Foreground contract | Service must call `startForeground` | `onCreate` and `onStartCommand` |
| Notification permission | `POST_NOTIFICATIONS` requested on Android 13+ | `NetRadioApp.kt` launcher |
| Notification channel | Unique ID and low importance | `PlaybackService.onCreate` |
| System controls | Previous, next, stop | `PlayerNotificationManager` configuration |
| Content click | Reopen the main activity | `MediaDescriptionAdapter.createCurrentContentIntent` |
| Idle cleanup | Remove foreground state and service when idle | Listener added to the bound player |
| Sticky restart safety | Stop when recreated without intent or queue | `onStartCommand` guard |

Because the service keeps running in the background, it must not hold a longer reference cycle than the active stream. When the underlying player reaches `STATE_IDLE`, the listener calls `stopForeground(STOP_FOREGROUND_REMOVE)` and `stopSelf()`. A process death followed by a sticky restart with an empty queue also exits immediately.

### File-system boundary: `content://` picker

User data export and import use the content provider API rather than direct file access:

- Export requests a `application/json` destination through `ActivityResultContracts.CreateDocument`.
- Import requests `OpenDocument` and accepts several text and octet-stream types.
- Reading and writing goes through `context.contentResolver`.
- The exported structure is a `BackupData` class with app identifier, version, timestamp, favourites, recents, custom lists, and optional dark-theme setting.
- Import merges new items and never deletes existing ones.

The merge rule is deliberate: importing favourites filters out entries whose stable key already exists; importing recents filters by `id`; importing lists adds whole lists when there is no matching case-insensitive name and adds only absent stations otherwise. This allows a partial or partially overwritten backup to be recovered without clobbering fresh data.

### Internal process boundary: single `ExoPlayer`

`PlayerManager` holds exactly one `ExoPlayer` instance for the process lifetime. It is constructed lazily through `ensurePlayer`, given music media usage, and wired to `StateFlow`s for current station, playing state, now-playing title, and error message. Because there is no second owner, neither screen nor service may create another instance. Any caller receives the same player through `getOrCreatePlayer(context)`.

The player boundary also includes its state machines:

- After Stop or certain playback errors, ExoPlayer becomes idle.
- Resuming then requires re-populating the queue and calling `prepare()` again.
- `togglePlayPause()` detects the idle state and reloads the current station if the queue was cleared.
- If no playable URL survives filtering, `playQueue` emits “Stream unavailable” instead of starting an empty queue.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:12-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L12-L30)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:30-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L30-L120)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:12-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L12-L97)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:100-145](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L100-L145)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt:20-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L20-L48)

## Dependency Direction Rules

The allowed import relationships can be summarised as concrete rows. These are written as actual package targets rather than vague “upper layer calls lower layer”.

| Source package | May import | Rationale |
|---|---|---|
| `ui/*` | `player/*`, `store/*`, `data/*` | Presentation reads current playback, persists preference-driven lists, and obtains clean domain objects. It should not construct network clients or control the service directly. |
| `player/*` | `playback/*`, `store/*` | Media ownership starts the foreground service and records recently played stations. |
| `playback/*` | `player/*` | The service binds to the player to read metadata and respond to notification events; it must not own or recreate the ExoPlayer. |
| `data/*` | External libraries only; `data/*` itself only | The network abstraction must not depend on presentation, persistence, or media. |
| `store/*` | `data/*` only for serialisable models | Stores write `Station`, `Tag`, and nested settings classes. They do not call repositories or network code. |

The table below is stricter than most conventions because `player` imports `playback` as well. Normally `player` would own everything. Here the reason is lifecycle: starting or stopping `PlaybackService` is part of playback state transitions, and adding a separate `PlaybackController` would add indirection without decoupling the two concerns.

| Relationship | Direction | Is this normal? | Verdict |
|---|---|---|---|
| `ui → data` | Up-to-down | Normal | Valid — UI consumes cleaned domain output. |
| `ui → store` | Up-to-down | Normal | Valid — screens observe preferences. |
| `ui → player` | Up-to-down | Mostly normal | Acceptable here because there is no view-model abstraction between the two. |
| `player → store` | Cross-layer | Unusual | Safe — only side-effect writes and state observation. |
| `player → playback` | Cross-layer | Intentional exception | Necessary for foreground lifecycle signalling. |
| `playback → player` | Down-to-up | Requires justification | Explained below. |
| `data → any internal runtime package` | Forbidden | Correct | Keeps the package testable off-device. |

### Why playback reading PlayerManager backwards is intentional

`PlaybackService` looks up `PlayerManager.getOrCreatePlayer(this)`, registers an idle listener, and forwards that `Player` into `PlayerNotificationManager`. It does not instantiate or destroy the player.

This is safe for four reasons:

1. **Ownership remains unambiguous.** Only `PlayerManager` creates and configures the `ExoPlayer`. The service reads and subscribes.
2. **Resource ownership stays shallow.** The service removes its listener and nulls its `Player` reference in `onDestroy`. It does not close the player.
3. **Identity is guaranteed by construction.** Every caller of `getOrCreatePlayer` receives the same object because `exoPlayer` is stored in the `PlayerManager` companion object.
4. **Lifecycle coupling is explicit.** The backward reference documents the exact relationship: the service reports state about the owner’s player rather than acting as another owner.

The risk is a potential hidden reference cycle through listeners and `StateFlow` subscribers. The code mitigates it by removing the listener in `onDestroy` and allowing the foreground service to terminate when the player reaches `STATE_IDLE`.

```mermaid
flowchart TD
    PlayCall["User selects a station"] --> EnsurePlayer["PlayerManager.ensurePlayer"]
    EnsurePlayer --> HasPlayer{"ExoPlayer exists?"}
    HasPlayer -->|"No"| Build["Build single ExoPlayer<br/>with music audio attributes"]
    HasPlayer -->|"Yes"| UseExisting["Reuse existing ExoPlayer"]
    Build --> FilterUrls["Filter stations missing both url and urlResolved"]
    UseExisting --> FilterUrls
    FilterUrls --> CanStart{"Playable start station found?"}
    CanStart -->|"No"| SetError["Set 'Stream unavailable'"]
    CanStart -->|"Yes"| Queue["Set media items<br/>and seek to target index"]
    Queue --> Prepare["Prepare and play"]
    Prepare --> StartService["Start foreground PlaybackService"]
    StartService --> RecordRecent["Append RecentEntry through SettingsStore"]
    RecordRecent --> StateUpdate["Update current station<br/>and error flows"]
    SetError --> StateUpdate
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:60-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L135)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:125-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L125-L158)

## Dependency Injection Style

There is no DI container. Dependency delivery varies by layer, and choosing the right technique per layer keeps tests simple.

| Target | Injection mechanism | Reason |
|---|---|---|
| `RadioBrowserService` implementations | Constructor parameter `serviceFor: (String) -> RadioBrowserService` plus default factory delegate | Enables per-test fake implementations without mutating global state. |
| Server list | Constructor parameter `servers` with default `RadioBrowserClient.serverList()` | Allows mirror ordering to be controlled from tests. |
| DataStore factory | `internal var storeFactory` property on `SettingsStore` | Allows Robolectric tests to point storage at a temporary protobuf file. |
| `ExoPlayer` | Singleton lookup through `PlayerManager` | Guarantees exactly one player instance across the process. |
| `Context` | Passed through function arguments or `LocalContext.current` | Keeps stores and Android-only code reachable from unit tests via `ApplicationProvider.getApplicationContext()`. |

The `serviceFor` factory pattern is the clearest example of deliberate design. `RadioRepository` does not know whether it is talking to Retrofit-generated code, a manual mock, or a fake that throws specific errors. Its unit test creates a `FakeService` implementing `RadioBrowserService` and passes it through `serviceFor`, so retry logic, cancellation behaviour, sort-order preservation, sanitisation, deduplication, and the tag-query fallback can all be verified off-device.

`SettingsStore.storeFactory` follows the same idea: tests override it during `@Before`, then restore scope behaviour during `@After`. This avoids scattering mock creation throughout `SettingsScreen`.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L30)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:14-48](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L14-L48)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:20-30](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L30)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:25-39](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L25-L39)

## Component Analysis

### RadioRepository: the business-policy layer

`RadioRepository` sits between domain consumers and the network client. It has no knowledge of Compose, Services, or DataStore.

```mermaid
classDiagram
    class RadioBrowserService {
        <<interface>>
        +searchStations(name, limit) List~Station~
        +topStations(limit) List~Station~
        +getTags(order, reverse, limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByTagPath(tag, limit, offset) List~Station~
        +stationsByCountryCode(code, limit) List~Station~
        +stationsByCountry(country, limit) List~Station~
        +stationsByGeo(lat, lon, radius, limit) List~Station~
        +stationsByUuid(uuids) List~Station~
        +getCountries(searchterm, limit) List~Country~
        +stationsByCountryFuzzy(country, limit) List~Station~
    }

    class RadioBrowserClient {
        -servers List~String~
        -client OkHttpClient
        -services Map~String,RadioBrowserService~
        +service RadioBrowserService
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }

    class RadioRepository {
        -servers List~String~
        -serviceFor Function~String,RadioBrowserService~~
        -withFallback(block) T
        -sanitize(value, maxLength) String?
        -clean(stations, sort) List~Station~
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(code, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class Station {
        +id String?
        +name String?
        +url String?
        +urlResolved String?
        +favicon String?
        +tags String?
        +country String?
        +bitrate Int?
        +codec String?
        +geoLat Double?
        +geoLong Double?
    }

    class Country {
        +name String
        +code String?
        +stationCount Int
    }

    class Tag {
        +name String?
        +stationCount Int?
    }

    RadioBrowserClient ..> RadioBrowserService : "creates Retrofit implementation"
    RadioRepository --> RadioBrowserService : "invokes through injected factory"
    RadioRepository --> Station : "returns cleaned copies"
    RadioRepository --> Country : "reads during country mapping"
    RadioRepository --> Tag : "returns tags"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/data/Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [app/src/main/java/com/netradio/app/data/Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)

Key algorithmic properties:

| Operation | Complexity implication | Notes |
|---|---|---|
| `withFallback` | O(min(mirrors, retries)) | Stops at the first non-retryable error. |
| Sanitise name | O(n) per string | Truncation is bounded by the constant maximum length. |
| Deduplicate by name | O(n log n) due to sorting, O(n) before it | Case-insensitive trimmed comparison. |
| Top stations clean | O(n) | Sorting is skipped so vote ranking stays intact. |
| Country name resolution | O(c) plus fuzzy scan | Exact name match first, descending-station-count substring match, then two-letter code match, then fuzzy query. |
| Recents insertion | O(20) after dedup | Fixed cap keeps operations cheap. |

The country alias mapping is implemented inline as a lowercase map covering common regional variations for Great Britain and the United States. Mapped aliases resolve directly without a network round trip. Otherwise the repository fetches up to 500 countries and tries successively broader matches before issuing a fuzzy query.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:31-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L31-L136)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:50-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L50-L122)

### PlayerManager: the single media owner

`PlayerManager` is a Kotlin `object`, meaning there is exactly one instance per loaded class loader and thus per process. Its public surface consists of player creation, queue and single-station play, toggle, and stop. Internally it maintains five mutable state flows.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "set station or queue"
    Preparing --> Playing : "player.play()"
    Playing --> Paused : "togglePlayPause()"
    Paused --> Playing : "togglePlayPause()"
    Playing --> Idle : "stream error / stop"
    Paused --> Idle : "stream error / stop"
    Idle --> Idle : "rebuild queue after stop or error"
    Note right of Idle : "ExoPlayer can be STATE_IDLE<br/>after stop or unrecoverable error"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:120-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L120-L182)

Important implementation constraints:

- `urlResolved` is preferred over `url` because the browser directory resolves redirects.
- Stations without either address are filtered out before queue construction.
- If the requested start index cannot be matched after filtering, the operation fails rather than playing a different station.
- Error display is generic: “Stream unavailable” covers blank URLs, invalid indices, and some ExoPlayer error reporting paths.
- Adding a recent station runs on `Dispatchers.IO`, so UI dispatch work does not block playback setup.
- `startService` swallows all exceptions. Starting a foreground service can throw on versions before the manifest declares `FOREGROUND_SERVICE` or when notification permission is denied.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

### PlaybackService: the Android binding layer

`PlaybackService` maps the media engine to `PlayerNotificationManager`, a `NotificationChannel`, and the foreground lifecycle.

```mermaid
sequenceDiagram
    participant Screen as "UI Screen"
    participant Player as "PlayerManager"
    participant Service as "PlaybackService"
    participant OS as "Android NotificationManager"
    participant Store as "SettingsStore"

    Screen->>Player: "play(station)"
    Player->>Player: "ensurePlayer(context)"
    Player->>OS: "startForegroundService(Intent)"
    OS-->>Service: "onCreate()"
    Service->>OS: "createNotificationChannel(netradio_playback)"
    Service->>Player: "getOrCreatePlayer(this)"
    Service->>Player: "addListener(idleListener)"
    Service->>OS: "startForeground(1001, notification)"
    Service-->>Player: "bound ExoPlayer reference"
    Player->>Store: "addRecent(context, station)"
    Note over Player,Store: "Runs on Dispatchers.IO"
    Player-->>Screen: "StateFlow updates"
    Service->>OS: "bind notification to bound player"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:45-90](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L45-L90)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:135-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L135-L182)

The `START_STICKY` result means the system may recreate the service after a memory reclaim. The `onStartCommand` guard prevents a meaningless notification cycle by checking whether the recreated instance has a valid intent and a non-empty queue. Both guards are necessary: the `idleListener` removes the foreground state only when the media player itself becomes idle.

**Section sources**
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

### Store layer: persistence boundaries

Each store owns one concern. None implements networking or UI.

| Store | Flow API | Write API | Persistent key set | Notes |
|---|---|---|---|---|
| `CacheStore` | `popular`, `tags`, `recentSearches` | `setPopular`, `setTags`, `addRecentSearch` | `cache` preferences | Last popular list, tag list, and last 20 searches |
| `SettingsStore` | `isDark`, `favouriteStations`, `favourites`, `customLists`, `recent` | All mutation functions listed below | `settings` preferences | Includes legacy id-set migration and `storeFactory` |
| `StationStore` | `selected` | `select` | In-memory `MutableStateFlow` | Process-scoped selection state |
| `UserDataBackup` | none | `export`, `import` | Calls other stores | Serialises and merges `BackupData` |

`SettingsStore.favouriteStations` returns full `Station` objects, while `favourites` returns their `favouriteKey()` strings. This dual API supports both UI rendering and identity-based operations such as import deduplication. The `sameAs` helper treats two stations equal only when both identifiers are non-null and match, or when both have equal addresses and names. This avoids treating two null ids as equal.

`UserDataBackup.import` returns counts so the UI can report precisely what changed. It applies at most twenty recents and skips already-present favourites, list names, and stations.

**Section sources**
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### User-data import flow

```mermaid
flowchart TD
    Start(["SettingsScreen.Import selected"]) --> Read["OpenInputStream(contentResolver)"]
    Read --> Parse["Decode BackupData"]
    Parse --> DecodeSuccess{"JSON valid?"}
    DecodeSuccess -->|"No"| Fail(["Show 'not a valid NetRadio backup'"])
    DecodeSuccess -->|"Yes"| MergeFavs["Merge non-existing favourites"]
    MergeFavs --> MergeRecents["Filter and prepend new recents, cap at 20"]
    MergeRecents --> MergeLists["Add new lists or merge stations by name"]
    MergeLists --> MergeTheme["Apply darkTheme if present"]
    MergeTheme --> Count["Return ImportResult"]
    Count --> Present(["Display counts in SettingsScreen"])
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:45-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L45-L73)
- [app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt:60-105](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L60-L105)

**Section sources**
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt:1-186](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L1-L186)

## Performance Characteristics

The architecture makes performance trade-offs explicit rather than hiding them in framework callbacks.

| Concern | Behaviour | Source of cost | Mitigation |
|---|---|---|---|
| Network retries | Up to four mirrors | Retries only for `IOException` and 5xx errors | Non-retryable errors short-circuit immediately |
| Mirror discovery | Country list search returns at most 500 entries | One network call per ambiguous country name | Exact aliases avoid it; exact name and two-letter code try cheaper comparisons first |
| Result duplication | Station dedup is by lowercase trimmed name | Two `map` plus `sortedBy` chains | Bounded by response limit; top stations skip sorting |
| Name truncation | Max 75 characters for station names, 100 for tags | String copy and substring | Constant-length bounds |
| Audio decoding | ExoPlayer handles codecs and buffering | Off main thread | `AudioAttributes.MUSIC` usage delegates scheduling to the audio framework |
| Storage writes | DataStore Preferences protobuf edits | Background scheduler | Operations are suspend functions; only short flows collect on UI threads |
| Recent list | Insert at front, filter duplicates, then cap at 20 | Small fixed collection | No linear growth beyond twenty items |
| Service lifecycle | Idle listener removes foreground state | OS binder and alarm management | Prevents lingering notification and service after stream failure |

Caching is primarily UI-first: `CacheStore` gives screens instant content while the real list loads, and failed decodes degrade to empty lists rather than throwing into UI composition. Playback history and favourite lists live in `settings`, while discovered lists live in `cache`, keeping frequently edited user data separate from large query payloads.

The build targets Java 17 and uses AGP 8, Compose BOM 2024.02.00, ExoPlayer 1.3.1, Retrofit 2.9.0, Media3 1.3.1, and DataStore 1.0.0. Keeping dependencies scoped to one application module avoids multi-module class-loading complexity but means every change compiles the whole app.

**Section sources**
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:31-75](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L31-L75)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:130-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L130-L158)

## Troubleshooting Guide

Common issues can often be traced back to one of the system boundaries.

| Symptom | Likely boundary | Investigation | Fix direction |
|---|---|---|---|
| Mirror always fails even when others are reachable | Remote API retry | Check exception type in `withFallback` | Verify that failing requests throw `IOException` or a 5xx `HttpException`, not a 4xx or decoding error |
| Duplicate stations with different uuids appear once | Domain policy | Compare lowercase trimmed names after sanitisation | Adjust dedup key if upstream provides distinct identities that should not merge |
| Country search falls back to expensive fuzzy query repeatedly | Domain policy | Add or correct the country alias map | Keep the most common national variants near the top |
| Permission warning on Android 13+ | Platform boundary | Check notification permission result | Confirm launcher is invoked during app startup |
| Notification appears but nothing plays | Platform boundary | Inspect `buildNotification`, channel ID, and media description adapter | Ensure the bound player is non-null before building the manager |
| Notification persists after playback stops | Platform boundary | Listen for `STATE_IDLE` | Verify the listener is attached during `onCreate` and removed in `onDestroy` |
| Recreating service does not show stale content | Platform boundary | Inspect `onStartCommand` stickiness | Keep the null-intent and empty-queue exit path |
| Restarting playback shows no sound | Process boundary | Player is `STATE_IDLE` after stop or error | `togglePlayPause` rebuilds queue and prepares again |
| Back button or notification stop clears queue | Process boundary | Service calls `stop` internally | Re-add `prepare` and original station in idle recovery path |
| Imported data disappeared | File-system boundary | Import uses merge semantics | Verify import source has unique keys and that existing data is still present |
| Exported file is unreadable | File-system boundary | Check MIME filter and `CreateDocument` URI | Ensure content resolver output stream is opened non-null before writing |
| UI test cannot start activities | Instrumentation boundary | MIUI denies instrumentation activity starts | Grant the `appops` permission used by `NetRadioUiTest` |

Unit tests cover the hard-to-debug cases because they remove the Android runtime. `RadioRepositoryTest` asserts that cancellation does not trigger retries, that the last error is propagated when all mirrors fail, and that search sanitisation preserves the expected character transformations. `RadioBrowserClientTest` uses `MockWebServer` to verify the exact HTTP path, the `User-Agent` header, and field remapping from JSON names like `url_resolved`. `SettingsStoreTest` runs under Robolectric and validates legacy favourite migration, duplicate removal, capped recents, list identity comparison, and dark-theme default persistence.

Instrumentation tests grant notification permissions and MIUI app ops, wait for the app to reach a terminal UI marker, then assert bottom-bar destinations, section links, and settings controls.

**Section sources**
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

## Conclusion

NetRadio’s architecture is defined more by what it refuses than by what it contains. It does not use MVC or MVVM containers because a shared state object would mix navigation, search, playback, and storage into one fragile coupling. It uses six purpose-specific packages with a single exception: `playback/*` reads `player/*` so the notification can react to the media engine without becoming its owner.

The strongest structural decisions are:

1. `RadioRepository` owns business rules — sanitisation, deduplication, sort order, country aliasing, and mirror failover — far from the network client.
2. `RadioBrowserClient` and `RadioBrowserService` are pure infrastructure with no knowledge of app policy.
3. `store/*` owns only persistence and exposes Kotlin flows rather than imperative getters.
4. `PlayerManager` guarantees one ExoPlayer per process.
5. `PlaybackService` binds the player to Android’s foreground-service and notification contracts.
6. No DI container is used; dependencies arrive through constructors, delegated factories, and explicit object lookups.
7. Each system boundary has an observable entry point and a testable or manually verifiable escape hatch.

The dependency table is intentionally asymmetrical because some relationships are genuinely one-directional while others are mutually dependent by necessity. Understanding that asymmetry explains the rest of the codebase.