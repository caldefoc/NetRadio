# Modularisation Roadmap and Gradle Refactor Implications

<cite>
**Referenced Files in This Document**
- [spec.txt](file://spec.txt)
- [README.md](file://README.md)
- [settings.gradle.kts](file://settings.gradle.kts)
- [build.gradle.kts](file://build.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [app/src/main/java/com/netradio/app/MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [app/src/main/java/com/netradio/app/data/Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [app/src/main/java/com/netradio/app/data/Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [app/src/main/java/com/netradio/app/data/Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [app/src/main/java/com/netradio/app/store/StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [docs/TESTING.md](file://docs/TESTING.md)
</cite>

## Table of Contents

1. Introduction
2. Current Project Structure
3. Proposed Module Boundaries
4. Architecture Overview
5. Public API Surfaces per Module
6. Gradle Migration Plan
7. Dependency Analysis
8. Highest-Risk Refactors
9. Phased Migration Sequence
10. Testing Guardrails
11. Conclusion

## Introduction

NetRadio is a single Android module whose source tree already groups code by concern: data access, DataStore-backed stores, ExoPlayer orchestration, foreground playback service, Compose navigation, and shared UI components. The product specification describes the following user-visible views and areas: Main screen, Player Screen, View Lists Screen, List Detail Screen, Station Detail Screen, Settings screen, About screen, Search screen, Bookmarks, Favourites, Popular Stations, Listening History, and Add-by-URL handling.

The forward goal is to convert the application from one deployable unit into feature-oriented modules without changing its external behaviour or `applicationId = com.caldefoc.netradio`. This roadmap proposes stable façade boundaries so that screens cannot bypass `BrowseScreensApi`, `LibraryStoreApi`, `PlaybackApi`, or equivalent module interfaces, while keeping the current `data`, `store`, and `player` packages as shared libraries rather than top-level Android modules for the early phases.

The repository currently exposes no module boundary enforcement. Every Kotlin file imports `com.netradio.app.*` directly, which means a future `browse` module could import `PlayerManager` through ordinary dependency inclusion instead of the intended `playback` abstraction. Modularity must therefore be introduced deliberately at interface points first.

**Section sources**
- [spec.txt:1-62](file://spec.txt#L1-L62)
- [app/build.gradle.kts:18-25](file://app/build.gradle.kts#L18-L25)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-70](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L70)

## Current Project Structure

```mermaid
graph TB
    Application["netradio-app<br/>AGP Android application"] --> MainActivity["MainActivity"]
    Application --> NetRadioApp["NetRadioApp navigation shell"]
    Application --> Data["data package"]
    Application --> Store["store package"]
    Application --> Player["player package"]
    Application --> Playback["playback package"]
    Application --> UIMain["ui package"]

    Data --> Client["RadioBrowserClient"]
    Data --> Service["RadioBrowserService"]
    Data --> Repository["RadioRepository"]
    Data --> Models["Station / Country / Tag"]

    Store --> Settings["SettingsStore"]
    Store --> Cache["CacheStore"]
    Store --> UserList["StationStore"]
    Store --> Backup["UserDataBackup"]

    UIMain --> Repository
    UIMain --> Settings
    UIMain --> Cache
    UIMain --> Player
    Player --> Service
    Player --> Settings
    Playback --> Player
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-70](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L70)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-25](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L25)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-25](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L25)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-20](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L20)

At present there are two relevant Gradle elements. The root build script declares AGP, Kotlin, and Kotlin serialization plugins with `apply false`. The project includes only the `:app` module, uses namespace `com.netradio.app`, and builds the release package as `com.caldefoc.netradio`. All network, storage, media, navigation, Compose, test, and tooling dependencies live under `app/build.gradle.kts`.

| Current element | Present location | Expected modularised ownership |
|---|---|---|
| AGP and Kotlin plugin versions | Root build script | Remain at root; each Android library adds them through convention scripts or applies platform configuration |
| Module registration | `settings.gradle.kts` | Retains `include(":app")`, gains `include(":feature-browse", ":feature-library", ":feature-playback", ":feature-settings", ":lib-data", ":lib-store", ":lib-player")` |
| Module implementation | `app/build.gradle.kts` | Each new module receives its own `build.gradle.kts` |
| Feature inter-dependencies | None yet | Declared explicitly in dependent module build scripts |
| Shared models and contracts | `app/src/main/java/com/netradio/app/*` | Promoted to `lib-data` and `lib-store` once compile-time boundaries exist |

**Section sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [app/build.gradle.kts:1-30](file://app/build.gradle.kts#L1-L30)
- [app/build.gradle.kts:86-116](file://app/build.gradle.kts#L86-L116)

## Proposed Module Boundaries

The proposed surface follows the views described in the specification and the existing package responsibilities.

| Proposed module | View group it owns | Responsibility | Consumers expected |
|---|---|---|---|
| `browse` | Search, popular stations, genres, countries, add-by-url, main hub | Query `RadioRepository`, display results, persist searches, expose station selection | `ui`, `library`, `playback`, `settings` |
| `library` | Favourites, custom lists, recents, view-list and list-detail screens | Persist and observe favourites, custom lists, recents | `ui`, `browse`, `settings` |
| `playback` | Foreground service, notification, player lifecycle coordination | Own `PlayBackService`, coordinate ExoPlayer, notify system | `ui`, `browse`, `library`, `settings` |
| `player` | ExoPlayer creation, queue, metadata, state flows | Create and manage `ExoPlayer`, emit player events | `playback`, and any caller that needs player control |
| `settings` | Theme preference, backup/export/import, about UI | Read/write dark theme and exposed settings UI; call `UserDataBackup` | `ui` |
| `lib-data` | Retrofit client, service definition, `RadioRepository`, `Station`, `Country`, `Tag` | HTTP access and domain models | `browse`, `library`, `settings`, tests |
| `lib-store` | DataStore schema, `SettingsStore`, `CacheStore`, `StationStore`, `UserDataBackup` | Preferences and JSON-based persistence | `library`, `settings`, `browse`, tests |
| `app` | Activity, splash, Compose navigation shell, bottom navigation, screen composition | Assemble features and maintain `applicationId` | End user APK |

A critical design decision is that the initial refactor keeps `lib-data` and `lib-store` as normal Kotlin-style library modules with public Kotlin classes, because those files are currently shared objects rather than bounded API surfaces. Explicit interfaces must be added before they can become true internal implementation details.

**Section sources**
- [spec.txt:1-62](file://spec.txt#L1-L62)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-20](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L20)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-35](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L35)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-25](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L25)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-20](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L20)

## Architecture Overview

```mermaid
graph TB
    subgraph "Feature Modules"
        Browse["browse<br/>search + popular + genres + countries + add-by-url"]
        Library["library<br/>favourites + lists + recents"]
        Playback["playback<br/>foreground service + notification"]
        SettingsMod["settings<br/>theme + backup + about"]
    end

    subgraph "Shared Packages"
        LibData["lib-data<br/>Retrofit client, service, repository, models"]
        LibStore["lib-store<br/>DataStore schema, cache, backup, store APIs"]
        LibPlayer["lib-player<br/>ExoPlayer lifecycle manager"]
    end

    App["app<br/>activity, navigation shell, compose screens"]

    Browse --> LibData
    Library --> LibStore
    SettingsMod --> LibStore
    App --> Browse
    App --> Library
    App --> Playback
    App --> SettingsMod
    Playback --> LibPlayer
    Playback --> LibStore
    Browse --> LibStore
    Library --> LibData
```

This layout preserves backward compatibility during migration because every consumer still resolves `com.netradio.app.*` package names until all modules move their types into stable exported namespaces.

The `browse` module should not directly instantiate `RadioBrowserClient` or construct `RadioRepository` itself unless it is the owner of remote discovery. The `library` module should obtain its station lists through `LibraryStoreApi`, not by reading DataStore keys. The `playback` module should request playback through an interface, not reach into private `PlayerManager` fields.

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-70](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L70)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-20](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L20)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-35](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L35)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-25](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L25)

## Public API Surfaces per Module

### browse module

The `browse` façade can be expressed as `BrowseScreensApi`. It should expose query entry points plus presentation-only helpers such as loading state wrappers or search history operations.

| Surface | Visibility rule | Reason |
|---|---|---|
| `searchByName(query, limit)` | Public | Directly corresponds to `RadioRepository.searchByName` but can be extended with browsing-specific validation |
| `popularStations(limit)` | Public | Maps to `topStations` while allowing the module to control caching policy |
| `availableTags(limit)` | Public | Supplies the genre navigation list |
| `stationsByTag(tag, limit, offset)` | Public | Used by tag detail rendering |
| `stationsByCountry(codeOrName, limit)` | Public | Supports both exact code and fuzzy country resolution |
| `stationsByUuids(uuids)` | Public | Used when reloading favourite or recent stations |
| `addRecentSearch(query)` | Public | Keeps history inside the discovery flow |
| `stationSelectionFlow()` | Public | Provides the currently selected station used by downstream screens |

The module may depend on `lib-data` for `Station`, `Country`, `Tag`, and repository calls, and on `lib-store` for search-history persistence. It must not own DataStore preference keys such as `FAV_JSON`, `CUSTOM_LISTS_JSON`, or `RECENT_JSON`.

### library module

`LibraryStoreApi` becomes the boundary between `library` and persistent storage. `SettingsStore` already provides some of these operations under private constants; the API surface must be extracted so that callers cannot write arbitrary keys.

| Surface | Visible operation | Notes |
|---|---|---|
| `favouriteStations()` | Observe favourite list | Returns `List<Station>` through a Flow |
| `toggleFavourite(station)` | Add or remove favourite | Uses identity determined by `favouriteKey()` |
| `customLists()` | Observe all custom lists | Each list contains an id, name, and station collection |
| `addCustomList(name, stations)` | Create a list | New UUID is generated by the API |
| `deleteCustomList(listId)` | Remove a list | Removes the whole list |
| `addStationToList(listId, station)` | Append if absent | Duplicates are prevented by identity comparison |
| `removeStationFromList(listId, station)` | Remove by identity | Null-safe equality compares ids, then url-plus-name |
| `recentEntries()` | Observe recent items | Up to 20 entries |
| `addRecent(station)` | Insert newest position | De-duplicates by recent id |
| `selectedStation()` | Observe current selection | Provided by `StationStore.selected` |
| `select(station)` | Update selected station | Simple presenter state owned by the library |

Because `SettingsStore` currently holds the raw preference keys, `lib-store` must promote either an explicit interface or a sealed result type so that `library` depends only on the contract.

### playback module

The first concrete interface boundary should sit above the current tight coupling between `PlaybackService` and `PlayerManager`. A `PlaybackApi` can hide background-service start/stop, queue submission, and observed playback state.

| Surface | Intended contract |
|---|---|
| `startQueue(context, stations, startIndex)` | Builds the queue, selects the index, and requests foreground playback |
| `play(context, station)` | Plays a single station |
| `togglePlayPause()` | Pauses or resumes depending on current state |
| `stop(context)` | Stops the player and foreground service |
| `currentStationFlow()` | Emits the selected station |
| `isPlayingFlow()` | Emits active playback state |
| `nowPlayingFlow()` | Emits current title text |
| `errorFlow()` | Emits transient playback error messages |

The `playback` module owns the `Service` subclass, Notification channel, `PlayerNotificationManager`, idle cleanup, and foreground lifecycle. The `player` module owns ExoPlayer construction, MediaItem preparation, and low-level player state. In this decomposition, `PlaybackService` consumes `lib-player`; `PlayerManager` does not own the `Service` lifecycle and must not create its own instance except for player setup.

### settings module

The settings façade should expose theme observation, backup invocation, and optional about content. It should call `lib-store` instead of manipulating DataStore directly.

| Surface | Contract |
|---|---|
| `isDarkFlow()` | Reads the persisted boolean theme flag |
| `setDark(context, value)` | Persists and re-emits the theme flag |
| `export(context)` | Produces JSON including favourites, recents, lists, and theme |
| `import(context, content)` | Merges imported data and returns an import summary |
| `aboutContent()` | Returns static attribution strings for the About screen |

The module depends on `lib-store` for `UserDataBackup` and `SettingsStore.isDark`, but it must never touch `MediaMetadata`, `PendingIntent`, `Player`, or `ExoPlayer`.

### lib-data

The package already approximates a well-scoped shared module. Its recommended exported surface is:

- Domain models: `Station`, `Country`, `Tag`, plus `Station.favouriteKey()`.
- Network factory: `RadioBrowserClient.serviceFor(baseUrl)` and `serverList()`.
- Repository: `RadioRepository` constructed with `servers` and `serviceFor`.

The Retrofit interface remains internal to the package if the repository is the sole HTTP consumer. If tests outside the module need it, the contract should be placed in an `api` submodule or an internal visibility declaration marked for test compilation. Because `RadioRepository` accepts servers and the service factory, it is already mockable without changing how production code constructs it.

### lib-store

Exports should include typed store operations rather than raw preference keys:

- `SettingsStore` façade: theme, favourites, recent entries, custom lists, add/remove/list operations, and `RecentEntry` / `CustomList` structures.
- `CacheStore` façade: cached popular stations, tags, and recent searches.
- `StationStore`: current selection flow.
- `UserDataBackup`: export string and merged import result.

`lib-store` should retain `Context` parameters where DataStore initialization requires it. That dependency on Android context is acceptable here because it is the narrowest layer touching platform storage APIs.

### lib-player

The module should expose ExoPlayer-related state and commands without exposing `androidx.media3.common.Player` internals beyond what is required for notifications:

- `createPlayer(context)`
- `playQueue(context, stations, startIndex)`
- `play(context, station)`
- `togglePlayPause()`
- `stop(context)`
- State Flows for current station, playing state, now-playing title, and error.

Internal fields such as `EXO_PLAYER`, `APPCONTEXT`, and private listener lambdas remain module-private. Only `getOrCreatePlayer(context)` has meaning in the current code; a refactored module would keep object-singleton semantics only after confirming that testing and process restart scenarios do not require dependency injection.

## Gradle Migration Plan

The first step is additive only. Do not delete any file from `app` until every consumer compiles against the same symbol name.

### Step 1 — Register new modules without moving files

Update `settings.gradle.kts` to include the planned modules alongside the existing `:app` entry. Keep every file under `app/src/main/java/com/netradio/app/*` until the next step, so existing imports continue working.

Additions mirror the proposed boundaries:

- `:feature-browse`
- `:feature-library`
- `:feature-playback`
- `:feature-settings`
- `:lib-data`
- `:lib-store`
- `:lib-player`

### Step 2 — Move each module’s build file

Each module directory receives a `build.gradle.kts`. The module script applies only the plugins and runtime configuration that apply to it. Android libraries should use `com.android.library` instead of `com.android.application`. The application module should remain the only place declaring `applicationId = "com.caldefoc.netradio"`.

Keep the current `compileOptions` Java 17 target and Compose extension version aligned across modules. Centralise version numbers in the root script or a libs catalog instead of repeating them.

### Step 3 — Declare inter-module dependency matrices

Dependency direction should match the proposed architecture:

| Consumer | Allowed compile dependencies |
|---|---|
| `feature-browse` | `lib-data`, `lib-store` |
| `feature-library` | `lib-store`, `lib-data` |
| `feature-playback` | `lib-player`, `lib-store` |
| `feature-settings` | `lib-store` |
| `lib-store` | `lib-data` |
| `lib-data` | Network, serialization, and coroutine dependencies only |
| `lib-player` | Media3 and coroutines only |
| `app` | All feature modules and shared libraries |

No reverse dependency from a shared library to a feature module is allowed. The graph should always flow upward from lower-value libraries toward higher-value features and finally the application.

### Step 4 — Promote source directories and rename packages gradually

After the build succeeds with the new modules, move Kotlin files into module-specific packages. Because all existing consumers resolve the full package path, keep the published class name identical initially. If package renaming is unavoidable, introduce the new package under the existing directory first, copy the types, update module exports, then replace old imports in a separate commit.

Current high-import paths that will require migration:

- `com.netradio.app.data.*`
- `com.netradio.app.store.*`
- `com.netradio.app.player.*`
- `com.netradio.app.playback.*`
- `com.netradio.app.ui.screens.*`
- `com.netradio.app.R`

In module mode, R resources usually stay with the Android module that defines them. Features consume resource IDs through the app module’s generated class unless a dedicated resource library module is created later.

### Step 5 — Extract facade interfaces

Until explicit interfaces exist, the build script alone cannot prevent a module from reaching deep into another module. Define interfaces such as `BrowseScreensApi`, `LibraryStoreApi`, `PlaybackApi`, `PlayerApi`, and `SettingsFacade` in the consuming module or in a small API-only module, then implement them in the feature source set.

Once the interface exists, mark the corresponding implementation as `internal` within its module and declare only the interface visible to consumers. This is the point where `api` versus `implementation` becomes meaningful:

- `lib-data/api` exposes `Station`, `Country`, `Tag`, `RadioRepository`, and `RadioBrowserClient.serverList()`.
- `lib-store/api` exposes store contracts and backup/restore data classes.
- `lib-player/api` exposes player command and state functions.
- Feature implementations belong in `implementation` of their own module so that `app` can only see the façade.

### Step 6 — Revalidate and prune

Run `connectedDebugAndroidTest` after every phase. Delete obsolete imports only after verifying that every Compose screen, ViewModel, and test resolves correctly. Preserve `applicationId`, `namespace`, `minSdk`, and `targetSdk` throughout so the APK stays installable and indistinguishable from the current release.

## Dependency Analysis

```mermaid
graph LR
    Data["lib-data"] --> Models["Domain models"]
    Data --> Network["Retrofit + OkHttp"]

    Store["lib-store"] --> Data
    Store --> Storage["DataStore + JSON"]

    Player["lib-player"] --> Media["Media3 ExoPlayer"]

    Browse["feature-browse"] --> Data
    Browse --> Store

    Library["feature-library"] --> Store
    Library --> Data

    Playback["feature-playback"] --> Player
    Playback --> Store

    Settings["feature-settings"] --> Store

    App["app"] --> Browse
    App --> Library
    App --> Playback
    App --> Settings
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-20](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L20)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-35](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L35)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-25](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L25)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-20](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L20)

Current direct coupling points worth protecting with compile-time boundaries:

1. **`PlayerManager` → `PlaybackService`**: Playback starts the service and stops it on demand.
2. **`PlaybackService` → `PlayerManager.getOrCreatePlayer(context)`**: The service obtains the same ExoPlayer singleton rather than receiving it.
3. **`PlayerManager` → `SettingsStore.addRecent`**: Playback persists recents directly instead of calling a store façade.
4. **`NetRadioApp` → global `PlayerManager` state**: Navigation observes playing state directly.
5. **`SettingsStore` → `SettingsStore.RecentEntry` and `CustomList`**: `UserDataBackup` reaches into nested data classes declared in the same module.

Only item five is a minor cross-file dependency; the other four are module-grade boundaries.

## Highest-Risk Refactors

### Safe refactors

`RadioRepository` already accepts `servers: List<String>` and `serviceFor: (String) -> RadioBrowserService`. Tests can substitute mirrors without touching the network, and production code relies on its defaults. Promoting it into `lib-data` is low risk because it has no `Context`, no `Activity`, and no Compose dependency. Mirror fallback logic, sanitisation, and duplicate removal can move independently.

### High-risk refactors

The strongest candidate for the first interface boundary is the interaction between `PlaybackService` and `PlayerManager`. Their current relationship looks like this:

```mermaid
classDiagram
    class PlayerManager {
        -EXOPLAYER
        -APPCONTEXT
        +currentStation
        +isPlaying
        +nowPlaying
        +error
        +getOrCreatePlayer(context)
        +playQueue(context, stations, startIndex)
        +play(context, station)
        +togglePlayPause()
        +stop(context)
    }

    class PlaybackService {
        -NOTIFICATIONMANAGER
        -PLAYER
        +onCreate()
        +onStartCommand(intent, flags, startId)
        +onDestroy()
    }

    class RadioBrowserService {
        <<interface>>
        +searchStations()
        +topStations()
        +getTags()
        +stationsByTag()
        +stationsByCountryCode()
        +getCountries()
        +stationsByCountryFuzzy()
    }

    class RadioRepository {
        +searchByName()
        +topStations()
        +tags()
        +stationsByTag()
        +stationsByCountry()
        +stationsByCountryName()
        +stationsByUuids()
    }

    PlaybackService --> PlayerManager : "creates and observes ExoPlayer"
    PlayerManager --> RadioRepository : "stores recents after playback"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

Two properties make this refactor risky. First, `PlayerManager` is a process-wide singleton holding an `Application` context and the only `ExoPlayer` instance. Second, `PlaybackService.onCreate()` invokes `PlayerManager.getOrCreatePlayer(this)` directly, while `PlayerManager.startService(context)` starts and stops the same `PlaybackService`. Breaking this loop requires creating a coordinator interface that both classes receive.

The safest sequence is:

1. Define `PlayerApi` with commands and observed state Flows.
2. Wrap the existing `PlayerManager` singleton behind `PlayerApi`.
3. Replace `PlaybackService.getOrCreatePlayer` with constructor-injected `PlayerApi`.
4. Move `startService` and `stopService` out of `PlayerManager` into a `PlaybackCoordinator` or `playback` implementation.
5. Verify unit tests, because `testDebugUnitTest` runs `RadioRepositoryTest`, `RadioBrowserClientTest`, `SettingsStoreTest`, and `UserDataBackupTest`.
6. Then verify device-dependent integration.

Note that `PlaybackService` and `PlayerManager` are explicitly excluded from automated testing documentation. They are validated manually, which increases the importance of keeping their observable outputs minimal and clearly separated.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:40-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L40-L182)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:20-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L20-L97)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-20](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L20)
- [docs/TESTING.md:39-47](file://docs/TESTING.md#L39-L47)

## Phased Migration Sequence

### Phase 1 — Stabilise shared packages

Move only package organisation and build configuration, not public behaviour.

- Add `lib-data`, `lib-store`, and `lib-player` module declarations.
- Move `Station`, `Country`, `Tag`, and `favouriteKey()` into `lib-data`.
- Move `RadioBrowserClient`, `RadioBrowserService`, and `RadioRepository` into `lib-data`.
- Move `SettingsStore`, `CacheStore`, `StationStore`, and `UserDataBackup` into `lib-store`.
- Move `PlayerManager` into `lib-player`.
- Keep `PlaybackService` temporarily in `app`, since the notification lifecycle belongs with the application’s manifest and foreground lifecycle.
- Confirm `./gradlew testDebugUnitTest`.

### Phase 2 — Extract façade interfaces

Introduce façade types before restricting visibility:

- `BrowseScreensApi`
- `LibraryStoreApi`
- `PlaybackApi`
- `PlayerApi`
- `SettingsFacade`

Change `PlayerManager` and `PlaybackService` to depend on `PlayerApi` and `PlaybackApi`. Keep the legacy global accessors for one release window so existing `PlayerManager.` calls compile.

### Phase 3 — Build feature modules

Create `feature-browse`, `feature-library`, `feature-playback`, and `feature-settings`. Route `NetRadioApp` screen registration through feature entry points rather than letting `app` own every screen import.

### Phase 4 — Promote internal packages to `implementation`

Mark non-facade classes inside shared modules as `internal`. Verify that only the intended facade crosses module boundaries. Any new transitive leak is intentionally recorded, not silently tolerated.

### Phase 5 — Clean up imports

After verification, migrate imports from:

- `app/src/main/java/com/netradio/app/data` → `feature-browse` or `lib-data`
- `app/src/main/java/com/netradio/app/store` → `feature-library` or `lib-store`
- `app/src/main/java/com/netradio/app/player` → `lib-player`
- `app/src/main/java/com/netradio/app/playback` → `feature-playback`
- `app/src/androidTest` → updated package names per module

### Phase 6 — Final APK validation

Ensure that:

- `applicationId = "com.caldefoc.netradio"` is unchanged.
- `assembleDebug` produces the previous APK signature family.
- `connectedDebugAndroidTest` passes.
- Manual playback and backup flows still work.
- No unused legacy singleton entry points remain.

## Testing Guardrails

The repository documents three levels of quality checks. The modularisation strategy must preserve them.

| Test level | Command | Impact of module change |
|---|---|---|
| JVM unit tests | `./gradlew testDebugUnitTest` | Verify after each `lib-*` module promotion |
| Android instrumentation | `./gradlew connectedDebugAndroidTest` | Run after every phase involving `ui/*`, activity, navigation, permissions, or feature wiring |
| Manual playback pass | Device test plan | Required after any `playback` or `player` boundary change |

Important constraints already present in the suite:

- Unit tests run on the JVM and simulate network failures with `RadioBrowserClientTest` and `RadioRepositoryTest`.
- `SettingsStoreTest` runs on Robolectric with isolated DataStore files.
- `UserDataBackupTest` verifies merge behaviour and rejected backups.
- Instrumentation validates bottom-bar destinations, Stations-hub links, Settings branding, and backup actions.
- Notification and playback automation are not covered; the manual pass remains authoritative for `PlaybackService` and `PlayerManager`.

Add module-level unit tests soon after the interface extraction, especially around `BrowseScreensApi`, `LibraryStoreApi`, and `PlaybackApi`, so that future changes inside a module fail the correct tests rather than producing confusing transitive breakages.

**Section sources**
- [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47)
- [app/build.gradle.kts:72-84](file://app/build.gradle.kts#L72-L84)
- [app/build.gradle.kts:86-116](file://app/build.gradle.kts#L86-L116)

## Conclusion

The repository is already organised by responsibility, which makes it suitable for staged feature modules. The safest path is to treat the existing `data`, `store`, `player`, and `playback` packages as shared libraries, extract stable public APIs first, and allow `browse`, `library`, `playback`, and `settings` features to consume those APIs.

The highest-confidence refactor is promoting `RadioRepository`, domain models, and the Retrofit client into `lib-data`, because they are already constructed with injectable factory inputs. The highest-risk refactor is decoupling `PlaybackService` and `PlayerManager` through `PlayerApi` and `PlaybackApi`, because their current singleton-and-context relationship forms a tight feedback loop.

Do not over-modularise immediately. Small module splits increase rebuild cost, packaging complexity, and accidental transitive leaks more quickly than they improve readability. Use the Gradle matrix and `api` versus `implementation` visibility to enforce façades, keep `applicationId` fixed at every step, and validate `testDebugUnitTest` followed by `connectedDebugAndroidTest` before merging each phase. Release-critical playback and notification behaviour should remain verified by the documented manual pass.