# CacheStore — Ephemeral Screen-Level Caches

<cite>
**Referenced Files in This Document**
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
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

`CacheStore` is a lightweight, single-process cache that keeps transient radio-browser.info results inside an Android DataStore preferences file named `cache`. The values it persists are derived from network calls, so they can always be recomputed; the cache exists to reduce repeated network requests when screens such as Popular Stations, Genres, and Search history revisit their data after process death.

This document explains:

- Every persisted key and its associated getter and writer.
- Why popularity and tag lists are cached.
- How search-history entries are validated, deduplicated, truncated, and ordered.
- That the cache survives process death but must never be treated as durable user data.
- The explicit contrast with `SettingsStore`, which holds user decisions and collections.
- The error-tolerant JSON decoding pattern shared by all three read operations.
- A troubleshooting guide for stale keys, corrupt payloads, and invalidation expectations.

The intended audience includes UI authors who need safe cache usage, and developers maintaining the data layer or adding new cache-backed screens.

## Project Structure

Cache-related code lives under the application store package, while consuming screens live in the UI screen packages. Cache writers also depend on the repository abstraction responsible for radio-browser.info network access.

```mermaid
graph TB
    subgraph "Data Layer"
        Repository["RadioRepository"]
    end

    subgraph "Persistence Layer"
        CacheStore["CacheStore<br/>DataStore: cache"]
        SettingsStore["SettingsStore<br/>DataStore: settings"]
    end

    subgraph "UI Screens"
        Popular["PopularStationsScreen"]
        Genres["GenresScreen"]
        TagDetail["TagStationsScreen"]
        Search["SearchScreen"]
    end

    Popular --> Repository
    PoplarDepot["Poplar Stores popular_json"]
    Popular -.-> CacheStore
    CacheStore --> Popular

    Genres --> Repository
    GenreStore["Stores tags_json"]
    Genres -.-> CacheStore
    CacheStore --> Genres

    Search -.-> CacheStore
    CacheStore --> Search

    TagDetail --> Repository
    Search --> SearchVM["SearchViewModel"]
```

**Diagram sources**
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [PopularStationsScreen.kt:60-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L60-L116)
- [GenresScreens.kt:77-134](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L77-L134)
- [SearchScreen.kt:36-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L36-L118)

**Section sources**
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## Core Components

`CacheStore` is implemented as an object backed by a single DataStore instance created with the preference name `cache`. It exposes three independent caches:

| Key | Preference type | JSON payload | Writers | Read API | Intended consumer | Purpose |
|---|---|---|---|---|---|---|
| `popular_json` | String | `List<Station>` | `setPopular(context, stations)` | `popular(context)` | Popular Stations screen | Avoid a fresh top-stations request immediately after first load |
| `tags_json` | String | `List<Tag>` | `setTags(context, tags)` | `tags(context)` | Genres screen | Avoid a full tag listing request when returning to genres |
| `search_history_json` | String | `List<String>` | `addRecentSearch(context, query)` | `recentSearches(context)` | Search screen | Show recent searches without additional network access |

All three keys use Kotlin strings converted through `stringPreferencesKey`, so DataStore stores them as raw preference values. Their contents are serialized by kotlinx serialization, not by Android `SharedPreferences` helper methods.

### Why popularity and tag caches exist

Both `topStations` and `getTags` call the radio-browser.info network layer. For frequently opened screens, recomputing those results causes redundant network traffic and longer startup delay. The cache reduces this cost while preserving correctness because:

1. The owning screen still performs the network load on demand.
2. The cache is only used as fallback display data.
3. Any network failure leaves the UI showing previously cached results instead of failing hard.

**Section sources**
- [CacheStore.kt:14-51](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L51)
- [RadioRepository.kt:43-58](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L43-L58)

## Architecture Overview

The architecture separates *cache* from *user decision*.

```mermaid
sequenceDiagram
    participant Screen as "Screen Composable"
    participant Store as "CacheStore"
    participant Repo as "RadioRepository"
    participant DS as "Android DataStore"
    participant Network as "radio-browser.info"

    Screen->>Repo: "Load fresh data"
    Repo->>Network: "topStations / getTags"
    Network-->>Repo: "Network result"
    Repo-->>Screen: "Successful list"
    Screen->>Store: "Write list"
    Store->>DS: "Encode JSON to cache"

    Screen->>Store: "Read cached flow"
    Store->>DS: "Decode JSON back to List"
    DS-->>Store: "Raw string or missing key"
    Store-->>Screen: "Flow<List<T>>"
```

**Diagram sources**
- [CacheStore.kt:15-51](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L15-L51)
- [PopularStationsScreen.kt:85-96](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L85-L96)
- [GenresScreens.kt:100-110](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L100-L110)
- [RadioRepository.kt:48-58](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L48-L58)

The cache is intentionally thin. It has no expiry, no TTL logic, no invalidation endpoint, and no background sync job. Consumers decide whether cached content is acceptable, whether to refresh, and how to show loading versus cached state.

## Detailed Component Analysis

### Popular stations cache: `popular_json`

#### Key contract

| Aspect | Specification |
|---|---|
| Preference key | `popular_json` |
| Value type | `StringPreferenceKey` |
| Stored format | JSON array of `Station` objects |
| Writer | `setPopular(context, stations)` |
| Reader | `popular(context): Flow<List<Station>>` |
| Default value | Missing key returns empty array and then empty list |
| Failure behavior | JSON decode failure becomes empty list |
| Primary consumer | Popular Stations screen |

#### Write flow

1. A nonempty successful station list reaches the screen.
2. The screen calls `setPopular(context, stations)`.
3. The implementation encodes the list into a JSON string.
4. The encoded string is written into the active DataStore transaction.
5. Because the reader observes `cacheStore.data`, later reads see the new value.

#### Read flow and error tolerance

`popular()` maps over the preferences DataStore flow and extracts the stored string. When absent, it uses an empty array default. Decoding happens inside `runCatching`; any malformed JSON yields an empty list rather than a crash.

```mermaid
flowchart TD
    StartPop(["Call popular(context)"]) --> ObservePrefs["Observe cacheStore.preferences flow"]
    ObservePrefs --> Extract["Extract 'popular_json' or use '[]'"]
    Extract --> Decode["Attempt JSON decode to List<Station>"]
    Decode --> DecodeOk{"Decoded successfully?"}
    DecodeOk -->|Yes| EmitList["Emit populated Station list"]
    DecodeOk -->|No| EmitEmpty["Emit empty list"]
    EmitList --> EndPop(["Composable receives stable flow"])
    EmitEmpty --> EndPop
```

**Diagram sources**
- [CacheStore.kt:19-24](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L19-L24)

Screen consumers should treat the returned flow as potentially empty during initial load, before the ViewModel completes its network load.

**Section sources**
- [CacheStore.kt:19-27](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L19-L27)
- [PopularStationsScreen.kt:85-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L85-L116)
- [RadioRepository.kt:51-54](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L51-L54)

### Tags cache: `tags_json`

#### Key contract

| Aspect | Specification |
|---|---|
| Preference key | `tags_json` |
| Value type | `StringPreferenceKey` |
| Stored format | JSON array of `Tag` objects |
| Writer | `setTags(context, tags)` |
| Reader | `tags(context): Flow<List<Tag>>` |
| Default value | Missing key returns empty array and then empty list |
| Failure behavior | JSON decode failure becomes empty list |
| Primary consumer | Genres screen |

The `Tag` model carries a nullable `name` and a nullable `stationCount`. Because names can be null, genre list filtering compares names defensively rather than assuming every tag has a human-readable label.

#### Write flow

The Genres screen writes the result of `repository.tags()` only when the resulting list is nonempty. Empty results therefore do not replace existing genre data.

#### Read flow

`tags()` follows the same empty-default and `runCatching` pattern as the popular cache.

```mermaid
flowchart TD
    StartTags(["Call tags(context)"]) --> Prefs["Read 'tags_json' from DataStore"]
    Prefs --> HasValue{"Value present?"}
    HasValue -->|No| EmptyDefault["Use '[]'"]
    HasValue -->|Yes| UseValue["Use stored JSON string"]
    EmptyDefault --> Decode["Decode to List<Tag>"]
    UseValue --> Decode
    Decode --> Valid{"Valid JSON?"}
    Valid -->|Yes| Emission["Emit list of Tag entries"]
    Valid -->|No| EmptyEmission["Emit empty list"]
    Emission --> EndTags(["Screen shows cached or loading data"])
    EmptyEmission --> EndTags
```

**Diagram sources**
- [CacheStore.kt:30-41](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L30-L41)
- [GenresScreens.kt:100-110](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L100-L110)

**Section sources**
- [CacheStore.kt:16-41](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L16-L41)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [GenresScreens.kt:77-134](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L77-L134)

### Search history cache: `search_history_json`

#### Key contract

| Aspect | Specification |
|---|---|
| Preference key | `search_history_json` |
| Value type | `StringPreferenceKey` |
| Stored format | JSON array of strings |
| Writer | `addRecentSearch(context, query)` |
| Reader | `recentSearches(context): Flow<List<String>>` |
| Maximum length | 20 entries |
| Insertion position | New entry prepended |
| Duplicate handling | `distinct()` removes earlier duplicates |
| Blank input | Rejected silently |
| Ordering rule | Newest-first among unique entries |

#### Validation

If the query is blank, `addRecentSearch` returns immediately and does not touch the DataStore. This prevents accidental empty items from being persisted simply because a field was reset or an implicit submission occurred.

#### Sequence construction

Inside a DataStore edit block:

1. Read the current JSON string or default to `[]`.
2. Decode it with `runCatching { ... }.getOrElse { emptyList() }`.
3. Prepend the new query: `(listOf(query) + current)`.
4. Remove previous occurrences of the same query through `distinct()`.
5. Truncate through `take(20)`.
6. Encode the final list.

Because prepend and `distinct()` are applied together, the newest matching term appears first while previous identical terms disappear. After insertion, no other method mutates order.

#### Reading behaviour

`recentSearches()` always returns a flow. If nothing is stored yet, it emits an empty list. The Search screen only shows the “Recent Searches” section when the query is blank and the history flow contains at least one entry.

```mermaid
flowchart TD
    Entry(["Call addRecentSearch(context, query)"]) --> Blank{"Query is blank?"}
    Blank -->|Yes| Abort["Return without writing"]
    Blank -->|No| ReadCurrent["Read 'search_history_json' or use '[]'"]
    ReadCurrent --> Parse["Parse existing list"]
    Parse --> Prepend["Prepend new query"]
    Prepend --> Deduplicate["Apply distinct()"]
    Deduplicate --> Truncate["Take at most 20 entries"]
    Truncate --> Save["Write JSON back to DataStore"]
    Save --> UpdatedFlow["Existing subscribers receive updated history"]
    Abort --> EndHistory(["No state change"])
    UpdatedFlow --> EndHistory
```

**Diagram sources**
- [CacheStore.kt:43-59](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L43-L59)
- [SearchScreen.kt:47-60](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L47-L60)

**Section sources**
- [CacheStore.kt:43-59](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L43-L59)
- [SearchScreen.kt:36-79](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L36-L79)
- [SearchViewModel.kt:19-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L19-L72)

### Shared error-tolerant decoding pattern

All three getters share the same defensive strategy:

1. Map over the preferences DataStore flow.
2. Treat a missing key as an empty JSON array string.
3. Attempt to decode the string into the expected list type.
4. Replace any exception with an empty list.
5. Return a stable flow that may emit zero elements during initialization or corruption.

This makes cache failures invisible to the rest of the app. Instead of crashing, a broken cache degrades gracefully to a normal loading or empty state. The responsibility for distinguishing cache absence, decode failure, and genuine network failure belongs to the screen layer, not `CacheStore`.

```mermaid
classDiagram
    class CacheStore {
        +popular(context) Flow~List~Station~~
        +setPopular(context, stations) suspend
        +tags(context) Flow~List~Tag~~
        +setTags(context, tags) suspend
        +recentSearches(context) Flow~List~String~~
        +addRecentSearch(context, query) suspend
        -POPULAR_JSON : StringPreferenceKey
        -TAGS_JSON : StringPreferenceKey
        -SEARCH_HISTORY_JSON : StringPreferenceKey
    }

    class Station
    class Tag

    CacheStore --> Station : "popular_json decodes into"
    CacheStore --> Tag : "tags_json decodes into"
```

**Diagram sources**
- [CacheStore.kt:13-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L13-L61)

**Section sources**
- [CacheStore.kt:19-59](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L19-L59)

### Screen-level usage examples

The general pattern for reading cache data is:

1. Collect the returned flow with `collectAsState(initial = emptyList())`.
2. Treat the resulting list as either empty, partially loaded, or fully loaded.
3. Use `context.cacheStore.data.map { ... }` only where additional transformation beyond simple preference extraction is needed.
4. Wrap JSON decoding in `runCatching { Json.decodeFromString<List<T>>(json) }.getOrElse { emptyList() }`.

The following table summarizes how each screen uses the cache without exposing private internals.

| Screen | Cache API | Fallback strategy |
|---|---|---|
| Popular Stations | `CacheStore.popular(ctx).collectAsState(initial = emptyList())` | Shows network results when available; falls back to cached list otherwise |
| Genres | `CacheStore.tags(ctx).collectAsState(initial = emptyList())` | Shows network tags when available; falls back to cached tags otherwise |
| Search | `CacheStore.recentSearches(ctx).collectAsState(initial = emptyList())` | Shows recent terms when no query is active |
| AddByUrl | Not used | Not applicable |

The popular screen demonstrates the combined approach clearly: it collects the cache flow, stores network results after success, and displays whichever source currently has content. The screen must handle both flows emitting empty content during startup, so the empty-state path must remain correct even if the cache contains no entry.

**Section sources**
- [PopularStationsScreen.kt:76-96](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L76-L96)
- [GenresScreens.kt:96-110](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L96-L110)
- [SearchScreen.kt:45-60](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L45-L60)

## Dependency Analysis

`CacheStore` depends on three small external concerns:

| Dependency | Role | Failure consequence |
|---|---|---|
| Android `preferencesDataStore("cache")` | Provides a typed Preferences map | Absent key → `null` → decoded into empty list |
| kotlinx `Json.encodeToString` | Writes typed list into a string preference | Exception caught by caller of writer |
| kotlinx `Json.decodeFromString` | Converts stored string back to a list | Caught by `runCatching` and replaced with empty list |

The only business dependency outside `CacheStore` is that screens write results produced by `RadioRepository`. `CacheStore` itself never invokes network code.

```mermaid
graph LR
    JSON["kotlinx.serialization.Json"] --> Encode["CacheStore.setPopular"]
    JSON --> Decode["CacheStore.read flows"]
    DataStore["Android DataStore: cache"] --> CacheStore
    CacheStore --> ScreenPopular["PopularStationsScreen"]
    CacheStore --> ScreenGenres["GenresScreen"]
    CacheStore --> ScreenSearch["SearchScreen"]
    Repository["RadioRepository"] --> ScreenPopular
    Repository --> ScreenGenres
```

**Diagram sources**
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [PopularStationsScreen.kt:60-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L60-L116)
- [GenresScreens.kt:60-134](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L60-L134)
- [SearchScreen.kt:36-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L36-L118)

**Section sources**
- [CacheStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L12)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Performance Considerations

The cache avoids repeated network round trips but introduces a strict design requirement: **the cache must always be considered reloadable**.

Recommended rules for callers:

- Always keep a ViewModel-level network load.
- Never use the cache alone to determine whether a screen is fully initialized.
- Display loading indicators around the network operation even when cached data exists.
- Prefer displaying cached data under the same visual structure as freshly fetched data.
- Do not expose cache contents directly through public APIs that promise correctness.
- Avoid storing large media URLs or heavy nested structures; these JSON objects already contain station metadata, so storage growth should be monitored.
- Treat `take(20)` truncation as part of the public ordering guarantee for history.
- Reserve expensive transformations for the ViewModel, not the composable.

There is currently no automatic invalidation. Adding a new cache key therefore requires an explicit decision about when old values become untrustworthy.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Stale entries after adding a new cache key

A new cache key does not invalidate previous related data. If two screens previously relied on different unrelated keys, adding a third key will not remove the others. Authors should consider whether a logical grouping of keys needs a manual clear path.

Practical recommendations:

1. Decide which screen owns invalidation.
2. Clear only the affected key when its meaning changes.
3. Avoid a global reset unless a major schema change affects every cached screen.
4. Treat cache clear as a UI action, not a library side effect.
5. Ensure consumers can display empty content after a clear.

### Corrupt payload yields empty list

Because all three getters catch decode exceptions, a truncated or malformed JSON string becomes an empty list. The app will not crash, but users may see an unexpected empty or cached-fallback screen. Common causes include:

- Process death during `edit` completion.
- Manual editing of app data files.
- Upgrading a JSON schema without migration.
- Storage pressure causing partial write persistence.

Diagnosis steps:

1. Confirm that the corresponding network load is still invoked.
2. Check whether the screen falls back to cached content instead of showing an error.
3. Treat corrupted cache data as recoverable, not fatal.
4. Refresh the network once; if successful, the next write replaces the corrupted value.

### Invalidation is a screen-level concern, not a global reset

`CacheStore` has no global reset function. This is intentional. The cache is ephemeral view materialization, so each screen decides when cached content is no longer appropriate. Resetting every cache on every configuration change could degrade performance and create visible flicker.

Guidelines:

| Scenario | Recommended approach |
|---|---|
| User restarts a search | Let `recent_searches_json` grow naturally; blank-query rejection preserves order integrity |
| Popular stations list changes | Rely on ViewModel load replacing cached content on next fetch |
| Genre definitions change | Reload tags through ViewModel; cache acts only as backup |
| App update changes JSON model | Add migration logic where the cache key is read or rewritten |
| Developer testing requires clean state | Provide test harness helpers; avoid clearing all caches from production screens |

**Section sources**
- [CacheStore.kt:19-59](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L19-L59)
- [SearchScreen.kt:45-79](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L45-L79)

## Conclusion

`CacheStore` is deliberately minimal. It stores three JSON-backed lists, applies simple validation for search history, and converts decoding failures into safe empty flows. Its value comes from reduced network demand for popularity, genres, and recent searches, while remaining fully reloadable.

Authors should maintain a clear boundary:

- Use `CacheStore` for transient, recomputable view data.
- Use `SettingsStore` for durable user decisions and user-owned collections.
- Keep every screen capable of loading from the network independently of cache state.
- Handle empty flows explicitly.
- Apply invalidation locally rather than globally.
- Treat corrupt cache content as recoverable.

Following these rules ensures that the cache improves perceived responsiveness without becoming a hidden correctness requirement or a fragile persistence layer.

[No sources needed since this section summarizes without analyzing specific files]