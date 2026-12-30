# Search by Name

<cite>
**Referenced Files in This Document**
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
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
9. [Conclusion](#conclusion)

## Introduction
The Search by Name feature lets users search a community radio directory for stations using free-form text, review recent searches, and play results from the resulting list. It is implemented as a Compose screen, a `ViewModel`, and an I/O-backed repository pipeline that performs mirror failover and data cleaning before returning station results. Recent searches are persisted locally so the interface shows useful content even without network activity.

This document explains:
- User input and the two search triggers.
- Query validation and blank-query guard behavior.
- Presentation states for loading, error, empty history, and results.
- Playback integration with result lists.
- Data shape through `SearchUiState` and `Station`.
- Performance implications of debouncing and cache replacement semantics.
- Common edge cases and troubleshooting tips.

[No sources needed since this section provides general guidance]

## Project Structure
Search by Name touches four layers inside the single-module Android application:

| Layer | Responsibility | Representative File |
|---|---|---|
| UI composition | Renders the search field, progress, errors, history, and result rows | `SearchScreen.kt` |
| View model | Exposes `uiState`, applies query validation, coordinates I/O | `SearchViewModel.kt` |
| Data access | Calls the remote directory with mirror fallback and normalizes results | `RadioRepository.kt` |
| Storage and playback | Records recent searches and starts a player queue across result indices | `CacheStore.kt`, `PlayerManager.kt` |
| Shared domain type | Station identity used across favorites, recents, and player queues | `Station.kt` |

```mermaid
graph TB
    subgraph "UI"
        SearchScreen["SearchScreen composable"]
        PlayerManagerCall["PlayerManager.playQueue call"]
    end

    subgraph "ViewModel"
        ViewModel["SearchViewModel"]
        UiState["SearchUiState"]
        FlowPipeline["debounce + distinctUntilChanged"]
    end

    subgraph "Data"
        Repository["RadioRepository.searchByName"]
        CleanStep["clean() normalization"]
        Server["Remote Stations API"]
    end

    subgraph "Storage"
        CacheStore["CacheStore.addRecentSearch / recentSearches"]
    end

    SearchScreen --> ViewModel
    SearchScreen --> CacheStore
    SearchScreen --> PlayerManagerCall
    ViewModel --> FlowPipeline
    FlowPipeline --> Repository
    Repository --> CleanStep
    CleanStep --> Server
    SearchScreen --> UiState
    CacheStore --> SearchScreen
```

**Diagram sources**
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [RadioRepository.kt:60-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L60-L74)
- [CacheStore.kt:47-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L47-L61)
- [PlayerManager.kt:80-132](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L132)

**Section sources**
- [README.md:1-30](file://README.md#L1-L30)
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)

## Core Components
Search by Name is composed around three cooperating pieces:

### SearchScreen
The screen observes `vm.uiState`, current favorites, and cached recent searches. It exposes:
- An `OutlinedTextField` labelled “Search stations.”
- A trailing search icon that calls the local `doSearch()` helper.
- An IME action configured as `ImeAction.Search`, which also calls `doSearch()`.
- Conditional rendering of a full-width `LinearProgressIndicator`, error text, recent-search history, or indexed station items.

```mermaid
sequenceDiagram
    participant User as "User"
    participant TextField as "OutlinedTextField"
    participant Screen as "SearchScreen.doSearch()"
    participant VM as "SearchViewModel"
    participant Store as "CacheStore"
    
    User->>TextField: "Types text"
    TextField->>VM: "onQueryChange(it)"
    User->>TextField: "Taps search icon"
    TextField->>Screen: "doSearch()"
    Screen->>Screen: "Trim query and check not blank"
    Screen->>VM: "onQueryChange(q)"
    Screen->>VM: "submitSearch()"
    Screen->>Store: "addRecentSearch(ctx, q)"
    Store-->>Screen: "persisted"
```

**Diagram sources**
- [SearchScreen.kt:57-80](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L57-L80)
- [SearchViewModel.kt:38-44](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L38-L44)
- [CacheStore.kt:47-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L47-L61)

### SearchViewModel
The view model owns:
- `uiState: StateFlow<SearchUiState>` consumed by the screen.
- `onQueryChange(value)` that updates both public UI state and the internal flow.
- `submitSearch()`, which enforces a minimum length of two characters and returns to an empty/reset state when the guard fails.
- A private `observeQuery()` coroutine that pipes the query through `debounce(400)` and `distinctUntilChanged()` before calling the repository.

### SearchUiState
`SearchUiState` captures everything the screen renders:
- `query`: current text, including leading and trailing whitespace until `doSearch()` trims it.
- `results`: the latest successful station list, defaulting to an empty list.
- `loading`: progress indicator flag.
- `error`: optional localized-style message populated after failures.

### CacheStore recent searches
Recent searches are stored under a single JSON key and exposed as a `Flow<List<String>>`. `addRecentSearch` prepends the new term, removes duplicates while preserving insertion order for the remaining entries, keeps at most 20 items, and replaces the previous stored blob rather than merging into an arbitrary structure.

### Repository clean step
`searchByName(query)` returns `emptyList()` when the input is blank. Successful responses are passed through `clean()`, which shortens names and tags, deduplicates by normalized name, and sorts alphabetically unless explicitly told otherwise.

**Section sources**
- [SearchScreen.kt:38-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L38-L118)
- [SearchViewModel.kt:14-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L14-L72)
- [CacheStore.kt:47-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L47-L61)
- [RadioRepository.kt:60-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L60-L74)

## Architecture Overview
The feature follows a unidirectional flow with reactive state and isolated I/O:

```mermaid
flowchart TD
    Start(["Text entered"]) --> Choice{"Trigger type"}
    Choice -->|"Trailing Icon or ImeAction.Search"| DoSearch["SearchScreen.doSearch()"]
    Choice -->|"Typing continues"| ObserveQuery["observeQuery() debounce(400)"]
    DoSearch --> BlankGuard{"Trimmed query blank?"}
    ObserveQuery --> LengthGuard{"Length >= 2?"}
    BlankGuard -->|"Yes"| UpdateUI["Clear loading and error"]
    BlankGuard -->|"No"| EmitState["onQueryChange + submitSearch<br/>+ addRecentSearch"]
    LengthGuard -->|"No"| ResetResults["Reset results, loading, error"]
    LengthGuard -->|"Yes"| IoRequest["repository.searchByName(q)"]
    EmitState --> IoRequest
    IoRequest --> NetworkResult{"Network call succeeded?"}
    NetworkResult -->|"Yes"| Results["Set results, hide loading"]
    NetworkResult -->|"No"| ErrorState["Set error message, hide loading"]
    Results --> Render["LazyColumn renders results"]
    ErrorState --> Render
    ResetResults --> Render
    UpdateUI --> Render
```

**Diagram sources**
- [SearchScreen.kt:57-80](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L57-L80)
- [SearchViewModel.kt:38-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L38-L72)
- [RadioRepository.kt:60-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L60-L74)

## Detailed Component Analysis

### SearchScreen implementation
`SearchScreen` collects:
- `vm.uiState` as a composed state.
- Current favorites from `SettingsStore.favourites`.
- Recent searches from `CacheStore.recentSearches`.
- A coroutine scope for asynchronous cache writes.

#### Input behavior
The search field binds to `state.value.query` and delegates every change to `vm.onQueryChange(it)`. The trailing icon and `KeyboardActions(onSearch = { doSearch() })` share one implementation that trims the query and enters the blank guard branch.

#### Blank guard in doSearch
`doSearch()` only acts when the trimmed query is not blank. In that branch it updates the public query state, submits the explicit search, and records the recent search term without any minimum-character enforcement. This means a single-character query can be launched explicitly but will still be ignored by the automatic pipeline because `observeQuery()` applies the same length condition after its debounce.

#### Presentation states
| State | Condition | Rendering |
|---|---|---|
| Loading | `state.value.loading == true` | Full-width `LinearProgressIndicator` above the list |
| Error | `state.value.error != null` | `Text(state.value.error ?: "")` directly above the list |
| Empty with recent searches | `query.isBlank()` and `history.isNotEmpty()` | Heading “Recent Searches” followed by history rows |
| Results | `query` is non-blank or no history | Indexed `LazyColumn` over `results` |

#### Result row logic
For each item, the index is used as both list key and queue position:
- `favId` falls back through `station.id`, `station.name`, `station.urlResolved`, then `station.url`.
- `isFav` derives from comparing `favId` against the current favorites set.
- Tapping calls `PlayerManager.playQueue(ctx, results, index)` so previous and next navigation remain consistent across the complete result set returned by the search request.

```mermaid
flowchart TD
    Row(["Station row tapped"]) --> ResolveId["Resolve favId<br/>id → name → urlResolved → url"]
    ResolveId --> CompareFav["Compare against current favourites"]
    CompareFav --> PlayQueue["PlayerManager.playQueue(ctx, results, index)"]
    PlayQueue --> BuildMedia["Build MediaItems from list"]
    BuildMedia --> FindStart["Find matching start station by identifier"]
    FindStart --> QueueSuccess{"Filter list not empty?"}
    QueueSuccess -->|"Yes"| Seek["Seek to computed index and start playback"]
    QueueSuccess -->|"No"| SetError["Set 'Stream unavailable' error"]
    Seek --> Notify["Update now playing and notification service"]
```

**Diagram sources**
- [SearchScreen.kt:96-117](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L96-L117)
- [PlayerManager.kt:80-132](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L132)

#### Code reference paths
- Search field and `doSearch` entry point: `SearchScreen.doSearch` helper around [SearchScreen.kt:57-80](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L57-L80).
- Progress, error, history, and results branches: [SearchScreen.kt:80-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L80-L118).
- Favorite resolution and play queue call: [SearchScreen.kt:105-116](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L105-L116).

**Section sources**
- [SearchScreen.kt:38-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L38-L118)

### SearchViewModel implementation
`SearchViewModel` exposes a small public surface:

| Member | Purpose |
|---|---|
| `uiState: StateFlow<SearchUiState>` | Stable read-only state observed by the screen |
| `onQueryChange(value: String)` | Writes the raw text to both UI state and the internal query flow |
| `submitSearch()` | Guards on query length, manages loading/error/results lifecycle, and dispatches I/O |

#### Minimum-length guard
`submitSearch()` reads `_uiState.value.query` and resets `results`, `loading`, and `error` when fewer than two characters are present. Only valid queries enter the IO dispatcher block.

#### Auto-triggered pipeline
The constructor enables `observeQuery()`. That coroutine:
1. Debounces incoming query emissions by 400 ms.
2. Drops identical adjacent values with `distinctUntilChanged()`.
3. Resets presentation when the queued value is shorter than two characters.
4. Sets `loading = true` and clears prior errors.
5. Calls `repository.searchByName(q)` with structured success and failure handling.

Because debounce runs first and then the minimum-length check runs again, typing never floods the network and does not show stale results while the user continues editing.

```mermaid
classDiagram
    class SearchUiState {
        +String query
        +List~Station~ results
        +Boolean loading
        +String error
    }

    class SearchViewModel {
        -MutableStateFlow~String~ queryState
        -MutableStateFlow~SearchUiState~ _uiState
        +StateFlow~SearchUiState~ uiState
        +onQueryChange(value) void
        +submitSearch() void
        -observeQuery() void
    }

    class RadioRepository {
        +searchByName(query, limit) List~Station~
        -withFallback(block) T
        -clean(sort) List~Station~
    }

    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
        +String tags
    }

    SearchViewModel --> SearchUiState : "emits"
    SearchViewModel --> RadioRepository : "calls searchByName"
    RadioRepository --> Station : "returns"
```

**Diagram sources**
- [SearchViewModel.kt:14-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L14-L72)
- [RadioRepository.kt:60-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L60-L74)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

#### Code reference paths
- Public state flow and constructor wiring: [SearchViewModel.kt:14-37](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L14-L37).
- `onQueryChange` and `submitSearch` guards: [SearchViewModel.kt:38-56](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L38-L56).
- Debounced observation: [SearchViewModel.kt:58-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L58-L72).

**Section sources**
- [SearchViewModel.kt:14-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L14-L72)

### CacheStore and recent searches
`recentSearches(context)` reads a stored JSON list and safely decodes it, defaulting to an empty list when the value is missing or malformed. `addRecentSearch(context, query)`:

1. Returns immediately if the query is blank.
2. Reads the existing blob.
3. Prepends the new query.
4. Applies `.distinct()` to remove duplicate terms.
5. Takes the first 20 entries.
6. Encodes and stores the result.

This implementation replaces the whole history blob each time instead of merging into a more complex index. A newly added term becomes the newest item; older duplicates are removed from later positions.

**Section sources**
- [CacheStore.kt:47-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L47-L61)

### Repository and data normalization
`searchByName(query, limit = 30)` delegates to a mirror-aware wrapper. For a blank query, it returns `emptyList()`. On success, the response passes through `clean()`, which:
- Truncates names to 75 characters and tags to 100 characters.
- Removes leading non-alphanumeric characters before trimming.
- Deduplicates by lowercased and trimmed name.
- Sorts alphabetically unless explicitly disabled.

```mermaid
flowchart LR
    Input["Query string"] --> BlankCheck{"Is blank?"}
    BlankCheck -->|"Yes"| Empty["Return empty list"]
    BlankCheck -->|"No"| MirrorLoop["Try available servers"]
    MirrorLoop --> Success{"First successful response?"}
    Success -->|"Yes"| Normalize["sanitize name and tags"]
    Normalize --> Distinct["deduplicate by normalized name"]
    Distinct --> Sorted["Sort alphabetically"]
    Sorted --> Output["Final Station list"]
    MirrorLoop --> Failure["Retry on network or server error"]
```

**Diagram sources**
- [RadioRepository.kt:10-26](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L26)
- [RadioRepository.kt:60-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L60-L74)

**Section sources**
- [RadioRepository.kt:10-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L74)

## Dependency Analysis
The feature depends on shared data and storage types rather than duplicating them.

```mermaid
graph LR
    SearchScreen["SearchScreen"]
    SearchViewModel["SearchViewModel"]
    CacheStore["CacheStore"]
    SettingsStore["SettingsStore"]
    PlayerManager["PlayerManager"]
    RadioRepository["RadioRepository"]
    Station["Station"]
    RemoteApi["Remote Directory"]

    SearchScreen --> SearchViewModel
    SearchScreen --> CacheStore
    SearchScreen --> SettingsStore
    SearchScreen --> PlayerManager
    SearchViewModel --> RadioRepository
    SearchViewModel --> Station
    SearchScreen --> Station
    CacheStore --> Station
    PlayerManager --> Station
    RadioRepository --> RemoteApi
```

**Diagram sources**
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

Key coupling details:
- `SearchScreen` holds no business logic beyond traversal and presentation; it delegates state mutation and I/O to `SearchViewModel`.
- `SearchViewModel` owns query flow state and the loading/error/results contract.
- `RadioRepository` insulates the UI from network retry policy and output normalization.
- `Station` identifiers appear in favorites, recents, and player queue selection, making its `id`, `name`, `urlResolved`, and `url` fields important integration points.
- `CacheStore` uses an opaque JSON string key; other components cannot inspect individual history items except through the provided `Flow`.

**Section sources**
- [SearchScreen.kt:38-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L38-L118)
- [SearchViewModel.kt:14-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L14-L72)
- [RadioRepository.kt:10-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L74)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Performance Considerations
- **Debounce reduces requests.** `observeQuery()` waits 400 ms after the last keystroke before applying the downstream operation, preventing rapid successive requests during typing.
- **Distinct filtering drops redundant requests.** Identical consecutive queries do not trigger another repository call.
- **Minimum length avoids expensive short queries.** Both `submitSearch()` and `observeQuery()` return early with a reset state when fewer than two characters are present.
- **Repository clean cost is proportional to result size.** Normalization maps, sanitizes strings, deduplicates, and sorts up to the requested limit, typically 30 results.
- **History write is bounded.** `addRecentSearch` limits persistence to 20 items and removes duplicates before encoding.
- **Playback initialization filters null URLs.** `playQueue` skips stations whose URL fields are absent or blank, reducing unnecessary media-item construction.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
| Symptom | Likely cause | What to check |
|---|---|---|
| Typing produces no network calls | Debounce has not finished or query is shorter than two characters | Verify `debounce(400)`, `distinctUntilChanged()`, and the length guard inside `observeQuery()` |
| Explicit single-character search loads nothing | `doSearch()` permits execution, but both `submitSearch()` and `observeQuery()` reset state below length 2 | Enter at least two characters, or rely on the visual prompt showing recent searches |
| Previous and next buttons stop working | Wrong index was used or the result list changed between selection and playback | Confirm `PlayerManager.playQueue(ctx, results, index)` receives the full result list and stable index |
| Stream unavailable despite a visible row | `PlayerManager.filter` found no usable URL, or the target station could not be matched after deduplication | Inspect `urlResolved` and `url`; prefer stations with resolved URLs |
| Identical-looking stations disappear | `clean()` deduplicates by normalized lowercase name | Add different station names or verify the upstream name differences |
| Recent search not appearing immediately | Recent searches are read from a separate `Flow` and may need another collection tick | Reopen the screen or trigger another edit so the flow emits |
| History appears replaced instead of merged | `addRecentSearch` encodes a new top-prepended array and stores it | Treat history as append-only by position; avoid depending on retained older entries beyond the first 20 |
| Error text remains after retry | Retry path clears `error` before requesting; previous errors should clear unless a real failure occurs | Confirm the current `loading == false` and `error` state after the network callback |

**Section sources**
- [SearchViewModel.kt:38-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L38-L72)
- [SearchScreen.kt:57-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L57-L118)
- [CacheStore.kt:47-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L47-L61)
- [PlayerManager.kt:80-132](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L132)
- [RadioRepository.kt:60-74](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L60-L74)

## Conclusion
The Search by Name feature balances responsiveness and reliability by combining a fast local preview, a debounced auto-pipeline, and a guarded explicit submission path. `SearchUiState` centralizes the four presentation conditions, while `SearchViewModel` protects against short and empty queries. Repository-level normalization handles malformed or duplicated names, and `CacheStore` provides compact recent-search history without complex merge logic. Passing the entire result list into `PlayerManager.playQueue` ensures smooth prev/next navigation across all returned stations.

[No sources needed since this section summarizes without analyzing specific files]