# Project Overview

<cite>
**Referenced Files in This Document **
- [README.md](file://README.md)
- [spec.txt](file://spec.txt)
- [build.gradle.kts](file://build.gradle.kts)
- [settings.gradle.kts](file://settings.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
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
NetRadio is a free, privacy-first Android internet radio app published by CaldeFoc. It lets users browse tens of thousands of community-maintained stations from radio-browser.info and play them without an account, API key, or tracking — all personal data remains on the device. The target audience is general Android users (roughly age 7+) who want station browsing, favourites, background playback and portable backups.

The application ships as a single APK with `minSdk` 24, `targetSdk` 34, built with Kotlin, Jetpack Compose and Material 3. It exposes only two entry points to Android: `com.netradio.app.MainActivity` for the UI graph and `.playback.PlaybackService` for foreground stream playback.

Key positioning claims supported by the source:
- No sign-up flow and no credentials are requested.
- All persisted preferences, favourites, recents and custom lists live in DataStore files under the app package namespace `com.netradio.app`.
- Network requests go straight to radio-browser.info endpoints with mirror fallback.
- User-owned backup content is plain JSON that can be moved between devices.

The project also maintains a specification, `spec.txt`, which describes additional screens and behaviours such as explicit bookmarks, song history, dedicated full-screen versus minimised player modes, an About screen, a separate Station Detail screen, and a visualisation when inactive. Several of these exist today either as small screens or as behaviour inside existing screens, but they are not shipped as distinct top-level features described in the spec. See the gap analysis below and [Appendix A — Spec-to-implementation comparison](#appendix-a--spec-to-implementation-comparison).

## Project Structure
The repository contains Gradle build scripts at the root and a single Android module, `app`. Inside `app/src/main/java/com/netradio/app`, the code follows the README’s stated split:
- `data/` holds `Station`, `Country`, `Tag`, `RadioBrowserClient`, `RadioBrowserService` and `RadioRepository`.
- `store/` owns persistent state through DataStore: `SettingsStore`, `CacheStore` and `UserDataBackup`.
- `player/PlayerManager` encapsulates Media3 ExoPlayer.
- `playback/PlaybackService` runs playback as a foreground service.
- `ui/` contains Compose navigation, screens, shared components and theme.

```mermaid
graph TB
    MainActivity["MainActivity<br/>theme switch + NetRadioTheme"] --> NetRadioApp["NetRadioApp<br/>Navigation Compose host"]
    NetRadioApp --> NowPlayingScreen["NowPlayingScreen"]
    NetRadioApp --> StationsScreen["StationsScreen hub"]
    NetRadioApp --> SearchScreen["SearchScreen"]
    NetRadioApp --> FavouritesScreen["FavouritesScreen"]
    NetRadioApp --> RecentsScreen["RecentsScreen"]
    NetRadioApp --> SettingsScreen["SettingsScreen"]
    NetRadioApp --> GenresScreens["Genres / Tag lists"]
    NetRadioApp --> StationDetailScreen["StationDetailScreen"]
    NowPlayingScreen --> PlayerManager["PlayerManager"]
    GenresScreens --> RadioRepository["RadioRepository"]
    SearchScreen --> RadioRepository
    StationsScreen --> RadioRepository
    RadioRepository --> RadioBrowserClient["RadioBrowserClient"]
    RadioBrowserClient --> Remote["radio-browser.info<br/>endpoints and mirrors"]
    PlayerManager --> PlaybackService["PlaybackService"]
    SettingsScreen --> UserDataBackup["UserDataBackup"]
    SettingsScreen --> SettingsStore["SettingsStore"]
    CacheStore --> Remote
    RadioRepository --> CacheStore
```

**Diagram sources **
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [NetRadioApp.kt:201-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L444)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

## Core Components

### Package and platform scope
| Aspect | Value in the project |
|---|---|
| Application ID | `com.caldefoc.netradio` |
| Namespace | `com.netradio.app` |
| Minimum SDK | 24 |
| Target SDK | 34 |
| Compile options | Java/Kotlin 17 |
| Build format | Single module APK via AGP 8 and Gradle Kotlin DSL |
| Language / UI | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| Manifest launcher | `com.netradio.app.MainActivity` |

Android permissions declared are Internet, foreground service, notification posting, and coarse/fine location. Location permissions reflect the original spec intent around “stations near me”, while the running code currently supports explicit country browsing through radio-browser.info rather than GPS-based discovery.

**Section sources**
- [app/build.gradle.kts:10-43](file://app/build.gradle.kts#L10-L43)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

### Delivered feature set
| Feature | Where it is implemented |
|---|---|
| Now Playing | Artwork, current name, track metadata, play/pause/stop, favourite toggle and Share button |
| Discover hub | Top-level tabs plus Popular, Country, Genres and Add-by-URL destinations |
| Search | Name, tag and recent-query search with genre and tag detail lists |
| Your Library | Favourites, recents and named custom lists with add/remove |
| Mini-player overlay | Compact card shown below the tab bar when viewing non-Now Playing destinations |
| Background playback | Foreground service with media controls and auto-stop when idle |
| Add by URL | Paste a direct stream address when a station is not listed |
| Backup / restore | JSON export and merge-friendly import of favourites, recents, lists and dark preference |
| Light / dark theme | Calm green palette derived from the logo across light and dark schemes |
| Local caching | Popular list, tag list and recent searches cached before network responses arrive |
| Version information | App version and last update time shown in Settings |

**Section sources**
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L200)
- [NetRadioApp.kt:201-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L444)
- [GenresScreens.kt:1-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L252)
- [SettingsScreen.kt:1-186](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L1-L186)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

### Gap between spec intentions and shipped implementation
| Specification item | Current implementation | Notes |
|---|---|---|
| Multiple user lists and per-list add/delete | Custom lists exist with create, view, add station, remove station and delete | Closest match to “create multiple lists” |
| Full-screen or minimised player mode | One large Now Playing screen; a compact mini-player card overlays the active tab but does not replace the destination | No navigation-driven maximise/minimise toggle |
| User bookmarks | No dedicated Bookmark destination or persistence type | Recents act like a temporary listening log; favourites act like saved items |
| Recently played stations | Implemented as a fixed-length recent entry list | Matches “show recently played stations” |
| Listening History / Song History | Recency is stored; full history is not retained | Not exposed as its own screen |
| Player view listing ID/name, art, controls, favourites | Implemented in Now Playing and Station Detail | Matches most of the “Player” description |
| Import/export including favourites | Implemented with merge semantics | List and recent imports skip duplicates |
| Theme support | Dark and light green Material 3 scheme | Matches spec terminology |
| Popular stations by location | Country and genre browsing are implemented; no map or GPS view | “Stations near me” is not active |
| Main bottom nav with Now Playing, Stations, Search, Settings | Now Playing, Stations, Search, Favourites, Recents and Settings | Extra Favourites and Recents tabs are present |
| View Lists Screen | Settings hosts the list manager | Not a standalone top-level screen |
| List Detail Screen | `ListDetailScreen` exists behind `list_detail/{listId}` | Exists and is reachable |
| Station Detail Screen | Present and renders favicon, country, tags, bitrate, codec and share action | Exists, opened from other screens |
| About screen | Version details are embedded in Settings | Not a separate navigation destination |
| Visualisation when inactive | Not implemented | Audio playback continues without an inactive-mode visualizer |

**Section sources**
- [spec.txt:1-62](file://spec.txt#L1-L62)
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [NetRadioApp.kt:201-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L444)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)
- [SettingsScreen.kt:1-186](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L1-L186)

## Architecture Overview
At a high level, the app separates concerns into five layers:

1. **Data and network**: `RadioBrowserClient` builds Retrofit instances and attaches the required User-Agent header. `RadioRepository` wraps the service, sanitises names and tags, deduplicates entries and walks a four-server mirror list when network or server errors occur.
2. **Store and persistence**: `SettingsStore` holds preferences, favourites, recents and named custom lists. `CacheStore` caches popular stations, tags and recent searches. `UserDataBackup` reads those stores and produces or merges JSON blobs.
3. **Player engine**: `PlayerManager` lazily creates a Media3 ExoPlayer instance, maps `Station` values to `MediaItem`, updates playing state, now-playing title and error flows, then delegates foreground lifecycle.
4. **Playback foreground service**: `PlaybackService` registers a low-importance notification channel, binds `PlayerNotificationManager`, and removes itself when playback reaches idle.
5. **UI screens**: `NetRadioApp` composes Scaffold, TopAppBar, mini-player and Navigation Host. Each destination renders a Composable screen that observes store flows and invokes `PlayerManager` or `RadioRepository`.

```mermaid
flowchart TD
    Start(["User opens NetRadio"]) --> Theme["MainActivity applies NetRadioTheme<br/>based on SettingsStore"]
    Theme --> NavHost["NetRadioApp shows launch route"]
    NavHost --> Discover{"User selects discovery entry"}
    Discover --> Search["searchByName / tags / countries"]
    Discover --> Popular["topStations"]
    Discover --> Genres["getTags then stationsByTag"]
    Discover --> Country["stationsByCountry or fuzzy lookup"]
    Search --> Cache["CacheStore supplies previous result"]
    Popular --> Cache
    Genres --> Cache
    Country --> Cache
    Search --> Result["Station list displayed"]
    Popular --> Result
    Genres --> Result
    Country --> Result
    Result --> Play["PlayerManager.play or playQueue"]
    Play --> Service["PlaybackService foreground notification"]
    Service --> Stream["ExoPlayer begins stream"]
    Stream --> Update["currentStation, isPlaying, nowPlaying flows updated"]
    Update --> Screens["NowPlaying, mini-player and detail refresh"]
```

**Diagram sources **
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:201-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L444)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Detailed Component Analysis

### Station data model
`Station` is a serialisable value class whose fields mirror the radio-browser.info response. Notably, it carries both the original `url` and the resolved `url_resolved` value so streams can be played reliably after redirection. The helper function used by favourites and recents chooses identity using `stationuuid`, then `name`, then resolved URL, then original URL.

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
        +favouriteKey() String?
    }

    class Tag {
        +String id
        +String name
        +Int stationCount
    }

    class Country {
        +String name
        +String code
        +String countryCode
        +Int stationCount
    }

    Station o-- Tag : "tags field contains tags"
    Station ||-- Tag : "filters by tag"
    Station ||-- Country : "filters by country"
```

**Diagram sources **
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### Data and network layer
`RadioBrowserClient` defines the main endpoint and three mirrors, constructs an OkHttp client with a `User-Agent` identifying NetRadio on Android, and memoises a Retrofit service per base URL. During debug builds it enables OkHttp logging.

`RadioRepository` implements mirror failover in a single helper function. On `IOException` or a server-side 5xx response it tries the next mirror; client or decoding exceptions do not trigger further attempts because every mirror would fail identically. Responses are cleaned by removing leading symbols, truncating long strings, deduplicating by lowercase name and optionally sorting alphabetically except for ranked results.

```mermaid
sequenceDiagram
    participant Screen as "Composable screen"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Mirror as "radio-browser.info mirror"
    participant Cache as "CacheStore"

    Screen->>Repo: searchByName / topStations / tags(...)
    Repo->>Client: serviceFor(baseUrl)
    Client-->>Repo: RadioBrowserService
    Repo->>Mirror: request
    alt Request succeeds
        Mirror-->>Repo: decoded list
        Repo->>Screen: cleaned stations
        opt Populating popular or genres cache
            Repo->>Cache: setPopular / setTags
        end
    else Network or server error
        Mirror-->>Repo: IOException / 5xx
        Repo->>Mirror: retry with next mirror
        Mirror-->>Repo: result or final error
        Repo->>Screen: error flow
    end
```

**Diagram sources **
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

`stationsByCountryName` is deliberately lenient. Common English aliases resolve to ISO codes, the list performs case-insensitive exact matching, contains matching, optional two-letter code matching and falls back to a fuzzy country search when no clean mapping exists.

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

### Persistence and backup layer
`SettingsStore` uses DataStore Preferences keys for dark mode, merged favourites, recents and named custom lists. A legacy `FAV_SET` string set is read for backwards compatibility and replaced by JSON on first write. Recents are trimmed to 20 entries and are de-duplicated by stable identity. Custom lists guard against duplicate stations by comparing both UUID and matching URL-plus-name equality.

`CacheStore` keeps popular stations, tag listings and recent search queries under a separate DataStore preference file, exposing both cold flows and synchronous setters.

`UserDataBackup` serializes or deserializes `BackupData`, which identifies the app and version, records the export timestamp, and includes favourites, recents, custom lists and the stored dark-mode choice. Import skips favourites and recents already present by identity, adds missing lists by name, merges unique stations into existing lists, and caps merged recents at 20 entries.

```mermaid
flowchart TD
    Export["Settings -> Export"] --> Serialize["UserDataBackup.export()<br/>collect favouriteStations, recent, customLists, isDark"]
    Serialize --> Json["kotlinx.serialization JSON blob"]
    Json --> File["CreateDocument launcher writes netradio-backup.json"]

    Import["Settings -> Import"] --> Read["OpenDocument reads bytes"]
    Read --> Parse["Decode to BackupData"]
    Parse --> MergeFav["Merge new favourites by favouriteKey"]
    Parse --> MergeRecent["Add unseen recent entries, cap at 20"]
    Parse --> MergeLists["Add new lists; add missing stations to same-named lists"]
    MergeFav --> Write["SettingsStore.update"]
    MergeRecent --> Write
    MergeLists --> Write
    Write --> Report["ImportResult counts shown to user"]
```

**Diagram sources **
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### Player engine and foreground playback
`PlayerManager` is a process-wide Kotlin object. Its lazy `ensurePlayer` method configures Media3 audio attributes once, attaches listeners for playing state changes, media metadata changes and playback errors, and returns a shared `ExoPlayer`. `playQueue` filters out empty URLs, builds `MediaItem` entries including artwork URI, prepares the queue, seeks to the requested index, sets `playWhenReady`, updates flows and schedules adding the first playable station to recents.

It deliberately reloads a station if play is attempted after the player becomes idle, since stop or stream failure clears the queue. `startForegroundService` wraps the call so an exception during service start does not crash UI launching paths.

`PlaybackService` creates a `netradio_playback` notification channel, builds a minimal ongoing notification, connects `PlayerNotificationManager` to the shared player and enables Stop, Next and Previous actions. When the player reports `STATE_IDLE` through its listener, the service removes the foreground notification and calls `stopSelf`. A null-start sticky restart with no queued media exits immediately rather than hanging as an empty foreground service.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "play() or playQueue()"
    Preparing --> Buffering : "prepare() + playWhenReady"
    Buffering --> Playing : "prepared and resource available"
    Playing --> Paused : "togglePlayPause()"
    Paused --> Playing : "togglePlayPause()"
    Playing --> Idle : "stream error or manual stop"
    Paused --> Idle : "manual stop"
    Playing --> Stopping : "PlaybackService idle listener"
    Paused --> Stopping : "PlaybackService idle listener"
    Stopping --> [*]
```

**Diagram sources **
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

### UI composition and navigation
`MainActivity` collects `isDark` from `SettingsStore`, wraps `setContent` with `NetRadioTheme`, and delegates all routing to `NetRadioApp`. That component owns a short splash delay, window status bar colour adaptation, Android 13+ notification permission request, top app bar with launcher icon, the mini-player surface visible outside Now Playing, a six-destination bottom navigation bar, and a `NavHost`.

Top destinations include Now Playing, Stations, Search, Favourites, Recents and Settings. Subroutes cover Popular stations, Country stations, Genres, tagged stations, Favourites, Recents, Add by URL, a selected custom list and station detail. Every destination except Stations preserves navigation state so lists remain scrolled and searched.

The mini-player is drawn above the tab bar whenever `PlayerManager.currentStation` is non-null and the current destination is not Now Playing. It displays the station name and provides play/pause and stop actions, keeping playback accessible without forcing the user into the full screen.

```mermaid
flowchart LR
    Root["RootDestination routes"] --> NP["now_playing"]
    Root --> ST["stations"]
    Root --> SR["search"]
    Root --> FAV["favourites_root"]
    Root --> REC["recents_root"]
    Root --> SET["settings"]
    ST --> POP["popular"]
    ST --> CNT["country"]
    ST --> GEN["genres"]
    ST --> SUB["add_by_url"]
    FAV --> FAV2["favourites"]
    REC --> REC2["recents"]
    GEN --> TAG["tag/{tag}"]
    NP --> DET["station_detail via StationStore.select"]
    SR --> DET
    ST --> DET
    FAV2 --> DET
    REC2 --> DET
    SET --> LIST["list_detail/{listId}"]
```

**Diagram sources **
- [NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [NetRadioApp.kt:201-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L444)

The Now Playing screen shows artwork, station name, optional track metadata, error text, play/pause/stop buttons, a favourite toggle and a Share button. It can open station detail through `onOpenDetail` and offers an alert dialog to add the current station to an existing custom list.

Settings provides the dark theme toggle, version info, Export and Import buttons backed by Activity Result Launchers, and the custom list manager where names, members and deletions are handled.

Station Detail displays the fetched `StationStore.selected` value with its favicon, country, tags, bitrate, codec, optional resolved URL, a Play button and a Share chooser.

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [NowPlayingScreen.kt:1-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L229)
- [SettingsScreen.kt:1-186](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L1-L186)
- [StationDetailScreen.kt:1-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L1-L78)

## Dependency Analysis
The runtime dependency direction is intentionally one-way: UI screens observe stores and player state but do not directly instantiate Retrofit clients; stores coordinate DataStore operations and optional backups; the player depends on Media3 and triggers the service; and the repository depends only on `RadioBrowserClient`, OkHttp and kotlinx.serialization.

```mermaid
graph LR
    MainActivity["MainActivity"] --> NetRadioApp["NetRadioApp"]
    NetRadioApp --> Screens["Compose screens"]
    Screens --> SettingsStore["SettingsStore"]
    Screens --> CacheStore["CacheStore"]
    Screens --> PlayerManager["PlayerManager"]
    Screens --> RadioRepository["RadioRepository"]
    PlayerManager --> PlaybackService["PlaybackService"]
    PlayerManager --> SettingsStore
    RadioRepository --> RadioBrowserClient["RadioBrowserClient"]
    RadioRepository --> CacheStore
    PlaybackService --> PlayerManager
```

**Diagram sources **
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

Cohesion is reasonable for a single module: each domain has its own package, and shared responsibilities stay within `data`, `store`, `player`, `playback` and `ui`. There is no circular Kotlin import cycle visible among the analysed modules; the strongest coupling is `PlaybackService` calling back into `PlayerManager.getOrCreatePlayer`.

## Performance Considerations
- Mirror failover protects against individual server outages, but retries sequentially. Long outage chains increase discovery latency until the final mirror is reached or exhausted.
- Response cleaning limits `name` to 75 characters and `tags` to 100 characters and sorts deduplicated results. This reduces layout work for very large lists.
- Cached popular lists, tags and recent searches give offline-visible content without waiting for the network. However, `CacheStore` does not implement TTL or invalidation, so cached data ages indefinitely unless overwritten.
- `SettingsStore` keeps recents capped at 20 entries and search history capped at 20 entries, limiting persistent storage growth.
- The mini-player recomputes visibility based on the player state and current destination. Because it observes shared flows inside `NetRadioApp`, screens not currently rendered still update correctly when playback changes.
- The release build disables minification by default. Keeping `isMinifyEnabled = false` improves build speed but increases the released artifact size. If APK size matters, consider enabling R8/proguard for release builds and validating the release task separately.

## Troubleshooting Guide

### Playback does not start
`PlayerManager.setStationItem` returns false when the resolved or original URL is blank, and `playQueue` returns early with a “Stream unavailable” message when the filtered station list is empty or the requested index cannot be matched. Check whether the station has a valid `url` or `url_resolved`. A successful response from radio-browser.info may still carry a dead stream link.

**Section sources**
- [PlayerManager.kt:85-140](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L85-L140)

### Stream stops and the service stays alive
`PlaybackService` stops itself only when the underlying Media3 player enters `STATE_IDLE`. If a stream error leaves the player in another terminal state, the notification may persist until the user taps Stop or the system reclaims it. The current `togglePlayPause` path explicitly re-prepares when the player is idle.

**Section sources**
- [PlaybackService.kt:22-40](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L40)
- [PlayerManager.kt:155-176](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L155-L176)

### Discovery always fails
`RadioRepository.withFallback` continues to the next mirror only on `IOException` or HTTP 5xx errors. A 404, malformed JSON or authentication-style rejection will break out of the loop immediately. Verify that the User-Agent header is allowed by the active mirror and that the correct endpoint family is being called. Debug builds emit OkHttp logs, which help distinguish client-side failures from server responses.

**Section sources**
- [RadioRepository.kt:14-39](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L39)
- [RadioBrowserClient.kt:15-42](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L15-L42)

### Import adds nothing or loses data
`UserDataBackup.import` never deletes existing items. New favourites and recents are excluded if their identity already exists, and repeated custom lists are collapsed into the first list with the same name. Imported custom-list stations that already exist in the target list are skipped. If import seems ineffective, confirm the file is valid JSON and that its entries use different identity keys from what is already installed.

**Section sources**
- [UserDataBackup.kt:35-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L35-L73)
- [SettingsStore.kt:140-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L140-L158)

### Notification permission not granted on Android 13+
The app requests `POST_NOTIFICATIONS` at startup. If permission is denied, the service can still start, but notification visibility may be reduced. The manifest declares the permission and sets the foreground service type to media playback.

**Section sources**
- [NetRadioApp.kt:92-111](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L92-L111)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Conclusion
NetRadio delivers its core promise as a lightweight, private internet radio app: discoverable stations from radio-browser.info, playable in the background with a persistent notification, personally owned favourites and lists, and simple JSON portability. The package split under `com.netradio.app` is clear and consistent, and the most sensitive user-facing flows — streaming, mirroring and local storage — have straightforward error handling.

Where the shipping implementation differs from `spec.txt` is mainly structural: there is no separate About screen, bookmark persistence, song/history screen, or visualization-on-inactive behaviour. Many of those ideas overlap with existing elements — Station Detail, Recents, favourites and the custom list editor — so future work can often extend rather than replace current screens. Before expanding, keep in mind that the design avoids a strict MVVM separation despite ViewModel usages in some screens, and that cached DataStore files lack expiry rules.

## Appendices

### Quick start
The development workflow is intentionally minimal. Clone the repository, open it in Android Studio Ladybug or newer, build with Gradle and Run against an emulator or device running Android 7.0 or later.

- Clone the repository into a workspace directory.
- Open the cloned root in Android Studio.
- Execute the debug assemble task from the project root.
- Attach an Android 7.0 or later emulator or device and press Run.

No configuration is required for the debug build. Release signing requires a git-ignored keystore property file in the project root and is optional for normal development.

**Section sources**
- [README.md:51-72](file://README.md#L51-L72)
- [app/build.gradle.kts:10-43](file://app/build.gradle.kts#L10-L43)

### Getting started reference
Use the project README for installation steps, release instructions and test commands. Unit tests run on the JVM with Robolectric, while Compose instrumentation tests require a connected device or emulator. Playback, notifications and file picker flows are verified manually according to the testing guide.

**Section sources**
- [README.md:51-79](file://README.md#L51-L79)
- [app/build.gradle.kts:87-116](file://app/build.gradle.kts#L87-L116)

### Technology Stack reference
| Layer | Chosen technology |
|---|---|
| Language and UI | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| Playback engine | Media3 ExoPlayer running inside a foreground `Service` |
| HTTP client | Retrofit with okhttp3 and kotlinx.serialization converter |
| Serialization | Kotlinx serialization with JSON |
| Local storage | DataStore Preferences for settings, playlists and preferences; separate cache preferences for transient lists |
| Image loading | Coil Compose integration |
| Diagnostics | OkHttp logging interceptor active for debug builds |
| Build system | Gradle Kotlin DSL, AGP 8, compiled for Java 17 |

All of these choices come from `app/build.gradle.kts`, while the top-level build script pins AGP and Kotlin versions, and `settings.gradle.kts` centralises repositories for the whole project.

**Section sources**
- [README.md:43-50](file://README.md#L43-L50)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

### Terminology quick reference
| Term | Meaning in this project |
|---|---|
| `com.netradio.app` | Kotlin package namespace and app UI root |
| `Station` | Serializable model for one radio-browser.info entry |
| `PlayerManager` | Process-scoped Media3 ExoPlayer controller observed by the UI |
| `PlaybackService` | Android foreground service hosting the media notification |
| `SettingsStore` | DataStore-backed holder for favourites, recents, themes and custom lists |
| `CacheStore` | In-app cache for popular stations, genres and recent searches |
| `RadioRepository` | Retry-and-clean wrapper over radio-browser.info API functions |
| `RadioBrowserClient` | Retrofit/OkHttp factory for the community directory |
| `UserDataBackup` | JSON export/import helper for portable user data |

[No sources needed since this section consolidates terms already introduced above]