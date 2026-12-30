# Browse & Discover — Feature Overview

<cite>
**Referenced Files in This Document**
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [StationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt)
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

The **Browse & Discover** feature is the heart of NetRadio's discovery experience. It answers a single user question in many different ways: *"Which radio station should I listen to right now?"* Every entry point under the **Stations** tab — **Search**, **Popular Stations**, **Genres/Tags**, **Country Listing**, and **Add by URL** — funnels into one unified flow. Regardless of how the user expresses their intent, each screen ultimately produces a `List<Station>` that is rendered as rows of `StationListItem` composable cards. Tapping play on any row invokes `PlayerManager.playQueue(context, results, index)` to start playback and optionally navigates to the **Now Playing** screen.

This document explains the shared plumbing that makes those five screens behave consistently, plus the common lifecycle pattern (ViewModel + UI state + caching + favourite detection) reused across all of them. It cross-references the child documents that own the Playback Engine, Library, and Data Layer concerns, so readers can trace a feature end-to-end without losing context.

### Purpose at a Glance

- **Uniform output**: every discovery action returns `List<Station>`.
- **Uniform rendering**: `StationListItem` displays name, favicon, country/tags, and offers play / favourite / detail actions.
- **Uniform playback contract**: `onPlay` hands off to `PlayerManager.playQueue(context, results, index)`.
- **Uniform persistence**: favourites, recents, and cached lists live in Data Stores.
- **Uniform resilience**: requests are retried across mirror servers before surfacing an error.

## Project Structure

The Browse & Discover feature spans four packages under the application module:

```mermaid
graph TB
    subgraph "Data Layer"
        Repo["RadioRepository"]
        Client["RadioBrowserClient"]
        Service["RadioBrowserService"]
        ModelStation["Station"]
        ModelTag["Tag"]
        ModelCountry["Country"]
    end

    subgraph "Store Layer"
        Cache["CacheStore"]
        Settings["SettingsStore"]
    end

    subgraph "Player Layer"
        PM["PlayerManager"]
    end

    subgraph "UI Layer"
        Row["StationListItem"]
        Hub["StationsScreen"]
        Screens["Discovery Screens<br/>Search / Popular / Genres / Country / AddByUrl"]
    end

    Screens --> Repo
    Repo --> Client
    Client --> Service
    Service --> Remote["Remote Server"]
    Screens --> Row
    Row --> PM
    Screens --> Cache
    Screens --> Settings
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [StationsScreen.kt:1-68](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt#L1-L68)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)

The **Stations** hub screen (`StationsScreen`) is a simple navigation launcher: it renders a fixed set of menu items ("Popular", "Country", "Genres", "Favourites", "Recents", "Add by URL") and delegates each tap to a callback supplied by its caller. Each menu item maps to a distinct child screen that implements one discovery mode.

**Section sources**
- [StationsScreen.kt:29-68](file://app/src/main/java/com/netradio/app/ui/screens/StationsScreen.kt#L29-L68)

## Core Components

The Browse & Discover feature rests on five pillars. Together they define what "a station list" means and how it travels from the network to the player.

| Component | Responsibility | Key Types |
|-----------|----------------|-----------|
| `RadioBrowserService` | Retrofit interface declaring the remote HTTP contract | `searchStations`, `topStations`, `getTags`, `stationsByTag`, `stationsByCountryCode`, `stationsByUuid`, `getCountries`, `stationsByCountryFuzzy` |
| `RadioBrowserClient` | Builds OkHttp/Retrofit instances per mirror server and exposes the ordered mirror list | `serverList()`, `serviceFor(baseUrl)` |
| `RadioRepository` | Mirror-aware request execution, sanitization, deduplication, sorting, and country resolution | `withFallback`, `String.sanitize`, `List<Station>.clean`, `searchByName`, `topStations`, `tags`, `stationsByTag`, `stationsByCountry`, `stationsByCountryName`, `stationsByUuids` |
| `Station` | Serializable model representing one stream | `id`, `name`, `url`, `urlResolved`, `favicon`, `tags`, `country`, `bitrate`, `codec`, `geoLat`, `geoLong`; helper `favouriteKey()` |
| `PlayerManager` | ExoPlayer-backed queue manager; receives `playQueue(...)` from every row's `onPlay` | `playQueue`, `play`, `togglePlayPause`, `currentStation`, `isPlaying`, `nowPlaying`, `error` |

The `Station` model is the currency of the whole feature. Its identity helper, `favouriteKey()`, resolves a stable key from `id ?: name ?: urlResolved ?: url`, which is used for favourites and recents; custom URL stations therefore use their URL as the identity.

**Section sources**
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [PlayerManager.kt:22-75](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L22-L75)

## Architecture Overview

Every discovery screen follows the same control flow: **Screen → ViewModel → RadioRepository → RadioBrowserClient → Remote Server → clean/fallback → List<Station>**. The repository sits between UI concerns and the raw network, applying three transformations that guarantee a clean, deduplicated, sorted list before it ever reaches the player.

```mermaid
flowchart TD
    Screen["Discovery Screen<br/>Search / Popular / Genres / Country / AddByUrl"]
    VM["ViewModel<br/>StateFlow UI state"]
    Repo["RadioRepository"]
    Fallback["withFallback()<br/>iterate mirrors + retry"]
    Client["RadioBrowserClient"]
    Remote["Remote Server<br/>radio-browser.info"]
    Clean["clean() / sanitize()"]
    Result["List&lt;Station&gt;"]
    Row["StationListItem"]
    Play["PlayerManager.playQueue(context, results, index)"]

    Screen --> VM
    VM --> Repo
    Repo --> Fallback
    Fallback --> Client
    Client --> Remote
    Remote --> Fallback
    Fallback --> Clean
    Clean --> Result
    Result --> Screen
    Screen --> Row
    Row --> Play
```

**Diagram sources**
- [RadioRepository.kt:11-63](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L63)
- [RadioBrowserClient.kt:14-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L14-L57)
- [PlayerManager.kt:76-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L76-L122)
- [StationListItem.kt:31-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L31-L95)

### Shared Lifecycle Pattern

All discovery screens share one lifecycle contract:

1. A **`ViewModel`** holds UI state exposed as `StateFlow` / `MutableStateFlow`. The state carries the three modes the UI needs: `loading`, `error`, and the actual data payload.
2. A **`LaunchedEffect(Unit)`** triggers the initial load exactly once when the screen enters composition.
3. **`collectAsState()`** observes the state flow inside Compose and recomposes only when the value changes.
4. **Caching** via `CacheStore`: popular stations, tags, and recent searches are persisted in a dedicated `preferencesDataStore("cache")` and read back as flows, giving offline-friendlier startup.
5. **Favourite detection** via `SettingsStore.favourites(ctx).collectAsState()`, which maps stored favourites to a `Set<String>` of favourite keys for O(1) membership checks in each row.
6. **`StationListItem`** renders each row with three callbacks: `onPlay` (start playback), `onToggleFavourite` (add/remove favourite), and `onOpenDetail` (navigate to detail).

### Cross-References to Child Documents

| Child Concern | Contract From This Feature | Where It Lives |
|---------------|----------------------------|----------------|
| **Playback Engine** | `onPlay` → `PlayerManager.playQueue(context, results, index)` | `player/PlayerManager.kt` |
| **Library / Favourites** | `onToggleFavourite` → `SettingsStore.toggleFavourite(ctx, station)` | `store/SettingsStore.kt` |
| **Data Layer / Mirrors** | `RadioRepository.withFallback` iterating `RadioBrowserClient.serverList()` | `data/RadioRepository.kt`, `data/RadioBrowserClient.kt` |
| **API Contract** | Retrofit endpoints declared on `RadioBrowserService` | `data/RadioBrowserService.kt` |

## Detailed Component Analysis

### Repository Plumbing — `RadioRepository`

`RadioRepository` is the single funnel through which every discovery request passes. It is constructed with two injectable collaborators: an ordered list of mirror base URLs (defaulting to `RadioBrowserClient.serverList()`) and a service factory (defaulting to `RadioBrowserClient::serviceFor`). This design keeps the repository testable while keeping production wiring trivial.

#### `withFallback(block)`

`withFallback` implements the mirror-and-retry policy. It iterates the ordered `servers` list, invoking the supplied block against a service built for each base URL. Its behaviour on failure is deliberate:

- A `CancellationException` is rethrown immediately so coroutine cancellation propagates rather than being swallowed.
- An `IOException` or an `HttpException` with status `>= 500` is treated as *retryable*, and the loop advances to the next mirror.
- Any other exception (client-side errors such as 4xx, decoding failures, etc.) *short-circuits* the loop with `break`, because those would fail identically on every mirror.
- If all mirrors are exhausted, the last captured exception is thrown (or a generic `RuntimeException("Unknown error")` if none was captured).

#### `String.sanitize(maxLength)`

Sanitization normalizes dirty names coming from the directory. It strips leading non-alphanumeric characters (e.g. `"#"`, `"-"`, spaces), trims whitespace, and truncates to the given maximum length. If stripping produces a blank string, the original trimmed value is preserved instead. Callers override the default maximum: station names use **75** characters and tag strings use **100** characters.

#### `List<Station>.clean(sort)`

`clean` applies the presentation contract applied to almost every result set:

- Sanitize each station's `name` (max 75) and `tags` (max 100).
- Deduplicate by lowercased, trimmed name — the first occurrence wins, since the directory can list a station once per stream and the first entry is the most relevant.
- Sort alphabetically by name unless the caller opts out via `sort = false`.

The `topStations` path is the notable opt-out: popular stations are returned in vote order, and re-sorting alphabetically would hide the ranking, so `clean(sort = false)` preserves the API's ordering.

#### Public Request Methods

| Method | Behaviour | Sorting |
|--------|-----------|---------|
| `searchByName(query, limit)` | Blank query returns empty; otherwise calls `searchStations(name, limit)` then `clean()` | Alphabetical |
| `topStations(limit)` | Calls `topStations(limit)` then `clean(sort = false)` | Vote order preserved |
| `tags(limit)` | Calls `getTags(limit)`; no station-level cleaning | N/A (tag list) |
| `stationsByTag(tag, limit, offset)` | Calls `stationsByTag`, falling back to `stationsByTagPath` on non-cancellation exceptions; then `clean()` | Alphabetical |
| `stationsByCountry(countryCode, limit)` | Calls `stationsByCountryCode` then `clean()` | Alphabetical |
| `stationsByCountryName(country, limit)` | Alias mapping, country-list lookup, code matching, fuzzy fallback; final list cleaned | Alphabetical |
| `stationsByUuids(uuids)` | Empty input short-circuits; joins UUIDs and calls `stationsByUuid` | As returned |

The `stationsByCountryName` method is the richest resolution strategy. It first consults a hard-coded alias table mapping common spellings (`uk`, `united kingdom`, `usa`, `america`, etc.) to ISO codes, then performs a direct `getCountries` lookup with exact-name matching, contains-matching weighted by station count, and finally a two-letter code match. If nothing matches, it falls back to a fuzzy search endpoint and cleans the result.

**Section sources**
- [RadioRepository.kt:11-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L136)

### HTTP Client — `RadioBrowserClient`

`RadioBrowserClient` is a singleton object that owns networking configuration. It declares four ordered mirrors (global, Germany, Netherlands, Austria), configures a lenient JSON parser (`ignoreUnknownKeys = true`), and builds a shared `OkHttpClient` with a `User-Agent` header identifying the app as requested by the upstream service, plus optional HTTP logging in debug builds.

Services are cached per base URL in a `ConcurrentHashMap`, so repeatedly requesting the same mirror reuses a single Retrofit instance. Two accessors matter here:

- `serverList()` returns the ordered mirror list consumed by `RadioRepository`.
- `serviceFor(baseUrl)` returns (or lazily creates) a `RadioBrowserService` bound to that base URL.

**Section sources**
- [RadioBrowserClient.kt:14-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L14-L57)

### API Contract — `RadioBrowserService`

`RadioBrowserService` is the Retrofit interface defining the remote contract. It exposes GET endpoints for station search, top-voted stations, tags, stations-by-tag (query-string and path variants), stations-by-country-code, stations-by-country (exact), geo lookup, stations-by-UUID, countries listing, and fuzzy country search. Query parameters carry pagination and ordering defaults (for example, tags are fetched ordered by station count in reverse, and stations are limited to 30 or 100 depending on the call).

**Section sources**
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)

### Caching — `CacheStore`

`CacheStore` persists discovery payloads in a Data Store named `"cache"` using three string keys: `popular_json`, `tags_json`, and `search_history_json`. Each getter decodes JSON defensively with `runCatching { ... }.getOrElse { emptyList() }`, so a corrupt cache entry degrades gracefully to an empty list rather than crashing. `addRecentSearch` prepends a new query, de-duplicates, and caps history at 20 entries.

| Flow | Key | Decoding Strategy |
|------|-----|-------------------|
| `popular(context)` | `popular_json` | `List<Station>`, empty on failure |
| `tags(context)` | `tags_json` | `List<Tag>`, empty on failure |
| `recentSearches(context)` | `search_history_json` | `List<String>`, capped at 20 |

**Section sources**
- [CacheStore.kt:14-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L61)

### Persistence — `SettingsStore`

`SettingsStore` owns favourites, recents, and custom lists. For discovery it exposes:

- `favourites(context): Flow<Set<String>>` — maps stored favourite stations to a set of `favouriteKey()` strings, ideal for row-level favourite highlighting.
- `toggleFavourite(context, station)` — adds or removes a station based on its resolved key, migrating away from the legacy id-only key format on first write.
- `addRecent(context, station)` — records a recent entry keyed by `favouriteKey()`, capped at 20.

A private `storeFactory` indirection allows tests to swap in an isolated Data Store per test case.

**Section sources**
- [SettingsStore.kt:22-89](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L22-L89)
- [SettingsStore.kt:138-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L158)

### Rendering — `StationListItem`

`StationListItem` is the shared row component used by every discovery screen. It presents a Material 3 `Card` containing a `ListItem` with:

- **Leading content**: an `AsyncImage` favicon loaded via Coil, falling back to the app launcher icon on error.
- **Headline**: the station name (single line, ellipsized).
- **Supporting content**: `country • tags` (single line, ellipsized).
- **Trailing content**: an optional `extraAction` slot, a favourite toggle `IconButton` (filled vs outlined heart), and an info `IconButton`.

Its signature accepts `station`, `isFavourite`, and three callbacks — `onPlay`, `onToggleFavourite`, `onOpenDetail` — plus an optional `extraAction` composable. The whole card is also clickable and routes to `onPlay`, so tapping anywhere on the row plays the station.

**Section sources**
- [StationListItem.kt:31-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L31-L95)

### Playback Handoff — `PlayerManager`

The transition from discovery to playback is a single call: `PlayerManager.playQueue(context, stations, startIndex)`. It filters out stations lacking a usable URL, resolves the start station by identity, builds `MediaItem`s (URI plus metadata title/artwork), sets them on the shared `ExoPlayer`, seeks to the requested index, and starts the foreground `PlaybackService`. On success it updates `currentStation`, clears `nowPlaying` and `error`, and asynchronously records the station in recents via `SettingsStore.addRecent`. Any failure surfaces a human-readable message through the `error` state flow rather than throwing to the UI.

**Section sources**
- [PlayerManager.kt:22-75](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L22-L75)
- [PlayerManager.kt:76-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L76-L122)

## Dependency Analysis

The dependency graph below shows how discovery screens depend on shared components. Note that `RadioRepository` depends on `RadioBrowserClient` for both the mirror list and per-mirror services, while UI rows depend on both the storage layer and the player.

```mermaid
classDiagram
    class RadioRepository {
        -List~String~ servers
        -function serviceFor
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(code, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
        -withFallback(block) T
        -sanitize(maxLength) String
        -clean(sort) List~Station~
    }

    class RadioBrowserClient {
        +serverList() List~String~
        +serviceFor(baseUrl) RadioBrowserService
        +service RadioBrowserService
    }

    class RadioBrowserService {
        +searchStations(name, limit) List~Station~
        +topStations(limit) List~Station~
        +getTags(order, reverse, limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByTagPath(tag, limit, offset) List~Station~
        +stationsByCountryCode(code, limit) List~Station~
        +getCountries(searchterm, limit) List~Country~
        +stationsByCountryFuzzy(country, limit) List~Station~
        +stationsByUuid(uuids) List~Station~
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
        +Double geoLat
        +Double geoLong
        +favouriteKey() String
    }

    class PlayerManager {
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        +currentStation StateFlow
        +isPlaying StateFlow
        +error StateFlow
    }

    class SettingsStore {
        +favourites(context) Flow~Set~String~~
        +toggleFavourite(context, station) void
        +addRecent(context, station) void
    }

    class CacheStore {
        +popular(context) Flow~List~Station~~
        +tags(context) Flow~List~Tag~~
        +recentSearches(context) Flow~List~String~~
    }

    RadioRepository --> RadioBrowserClient : "uses mirrors + services"
    RadioRepository --> RadioBrowserService : "calls endpoints"
    RadioRepository --> Station : "produces"
    PlayerManager --> Station : "consumes"
    PlayerManager --> SettingsStore : "records recents"
    SettingsStore --> Station : "persists"
```

**Diagram sources**
- [RadioRepository.kt:7-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L7-L136)
- [RadioBrowserClient.kt:14-57](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L14-L57)
- [RadioBrowserService.kt:7-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L7-L76)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)
- [PlayerManager.kt:22-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L22-L122)
- [SettingsStore.kt:22-89](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L22-L89)

There are no circular dependencies: the data layer never references the UI or player layers, and the store layer depends only on models. The player depends on storage (to record recents) but not on the repository, preserving a clean one-way flow from discovery to playback.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## Performance Considerations

- **Mirror reuse**: `RadioBrowserClient` caches Retrofit services per base URL in a `ConcurrentHashMap`, avoiding redundant client construction during failover.
- **Defensive JSON decoding**: both `CacheStore` and `SettingsStore` wrap decoding in `runCatching` with an empty-list fallback, so malformed cache entries cannot crash a screen.
- **Bounded histories**: recent searches and recents are capped at 20 entries, keeping serialized payloads small.
- **Deduplication cost**: `clean()` performs a map + `distinctBy` + optional sort over the result list; this is linear in the number of stations and negligible for the typical 30–100 item limits.
- **Single ExoPlayer instance**: `PlayerManager` lazily creates one shared player, and `playQueue` replaces media items wholesale, avoiding accumulation of stale items.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely Cause | Resolution Path |
|---------|--------------|-----------------|
| Search returns empty list | Blank query | `searchByName` short-circuits on blank input; verify query is non-blank |
| All mirrors return errors | Network outage or upstream incident | `withFallback` exhausts mirrors and throws the last captured exception; surface via ViewModel `error` state |
| Favourite toggles do nothing | Missing identity | `toggleFavourite` returns early if `favouriteKey()` is null; ensure the station has id/name/url |
| Playback fails immediately | No playable URL | `playQueue` filters out stations without `urlResolved`/`url`; the start station is null after filtering, setting `error = "Stream unavailable"` |
| Corrupt cache shown as empty | Malformed JSON in Data Store | Decoders fall back to `emptyList()`; clear or refresh the affected cache key |
| Duplicate stations visible | Directory repeats a station per stream | `clean()`'s `distinctBy` keeps only the first occurrence by normalized name |

**Section sources**
- [RadioRepository.kt:11-63](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L11-L63)
- [RadioRepository.kt:49-54](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L49-L54)
- [PlayerManager.kt:76-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L76-L122)
- [SettingsStore.kt:60-68](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L60-L68)

## Conclusion

The Browse & Discover feature is defined by convergence: five distinct discovery entry points, one uniform output type (`List<Station>`), one rendering component (`StationListItem`), and one playback handoff (`PlayerManager.playQueue`). Behind that simplicity sit carefully engineered guarantees — mirror-based retries that distinguish transient from fatal failures, deterministic sanitization and deduplication, and resilient local caching. Because every screen shares the same ViewModel/UI-state lifecycle and the same storage and playback contracts, extending discovery to new sources requires no new infrastructure: implement a repository method returning `List<Station>` and render it through the existing components.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Transition Contracts Summary

- **Discovery → Playback Engine**: `StationListItem.onPlay` → `PlayerManager.playQueue(context, results, index)`. Optionally followed by navigation to the Now Playing screen.
- **Discovery → Library**: `StationListItem.onToggleFavourite` → `SettingsStore.toggleFavourite(ctx, station)`, observed via `SettingsStore.favourites(ctx)`.
- **Discovery → Data Layer**: `RadioRepository.withFallback` iterates `RadioBrowserClient.serverList()` and retries on `IOException` or HTTP status ≥ 500, short-circuiting on client/decoding errors.
- **Discovery → API**: All remote calls are declared on the `RadioBrowserService` Retrofit interface.

### Common Lifecycle Reference

```mermaid
stateDiagram-v2
    [*] --> Loading
    Loading --> Loaded : "repository returns List<Station>"
    Loading --> Error : "all mirrors fail"
    Loaded --> Loading : "refresh"
    Error --> Loading : "retry"
    Loaded --> [*] : "screen disposed"
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]