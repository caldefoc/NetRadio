# Feature: Browse & Discover

<cite>
**Referenced Files in This Document**
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Detailed Component Analysis](#detailed-component-analysis)
   - [5.1 Search by Name](#51-search-by-name)
   - [5.2 Popular Stations](#52-popular-stations)
   - [5.3 Genres / Tag Browsing](#53-genres--tag-browsing)
   - [5.4 Country Listings](#54-country-listings)
   - [5.5 Add by URL](#55-add-by-url)
6. [Dependency Analysis](#dependency-analysis)
7. [Performance Considerations](#performance-considerations)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)

## Introduction

The **Browse & Discover** feature set is the primary discovery surface of NetRadio. A user can find stations in several independent ways — typing a partial name, browsing the current "popular" list, drilling into genre tags, narrowing by country, or pasting an arbitrary stream URL — but every one of these paths converges on the same intermediate representation: a list of `Station` objects produced by `RadioRepository`. That repository owns the policy for what makes a result usable at all: it **sanitises** station names and tags, **deduplicates** by normalized station name, **sorts** where ordering is not meaningful, and **failovers across mirrors** when the network or a remote server fails.

This document is a parent guide that explains the convergence contract (all modes → `Station` list) before splitting each discovery mode into its own child-level analysis. Each child documents:

- The user flow and which Compose screen is responsible.
- The `RadioRepository` method invoked.
- The shape of results returned.
- Error messages surfaced to the user.
- Edge cases such as empty lists, malformed input, servers returning zero votes, and duplicate stations in combined results.

Cross-references point readers to: the Playback Engine child (selection to playback), the Library child (favouriting after discovery), and the Data Layer child (mirror logic beyond this feature).

[No sources needed since this section provides conceptual framing without analyzing specific source files]

## Project Structure

The Browse & Discover capability is split across two layers:

- **UI screens** under `app/src/main/java/com/netradio/app/ui/screens`, one file per discovery mode plus shared navigation.
- **Data layer** under `app/src/main/java/com/netradio/app/data`, centered on `RadioRepository`, which composes `RadioBrowserService` endpoints and `RadioBrowserClient` mirror routing.

A thin `StationListItem` component renders every result row uniformly.

```mermaid
graph TB
    subgraph "Navigation"
        App["NetRadioApp.kt<br/>routes to screen destinations"]
    end

    subgraph "Discovery Screens"
        Search["SearchScreen"]
        Popular["PopularStationsScreen"]
        Genres["GenresScreen + TagStationsScreen"]
        Country["CountryStationsScreen"]
        Url["AddByUrlScreen"]
    end

    subgraph "ViewModels"
        VM_Search["SearchViewModel"]
        VM_Popular["PopularStationsViewModel"]
        VM_Genres["GenresViewModel + TagStationsViewModel"]
        VM_Country["CountryViewModel"]
    end

    subgraph "Data Layer"
        Repo["RadioRepository"]
        Svc["RadioBrowserService"]
        Client["RadioBrowserClient"]
    end

    subgraph "Shared Models"
        Station["Station"]
        TagModel["Tag"]
        CountryModel["Country"]
    end

    App --> Search
    App --> Popular
    App --> Genres
    App --> Country
    App --> Url

    Search --> VM_Search
    Popular --> VM_Popular
    Genres --> VM_Genres
    Country --> VM_Country

    VM_Search --> Repo
    VM_Popular --> Repo
    VM_Genres --> Repo
    VM_Country --> Repo

    Repo --> Svc
    Svc --> Client

    Repo --> Station
    Repo --> TagModel
    Repo --> CountryModel
```

**Diagram sources**
- [NetRadioApp.kt:1-60](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L60)
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [GenresScreens.kt:1-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L252)
- [CountryStationsScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L200)
- [AddByUrlScreen.kt:1-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L1-L93)

**Section sources**
- [NetRadioApp.kt:1-120](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L120)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

## Core Components

Every discovery mode returns a `List<Station>`, so the `Station` model is the canonical output contract of this feature. It is serializable from radio-browser.info JSON using field-name mapping (for example `stationuuid`, `url_resolved`, `favicons`, etc.), and carries optional fields so the UI can degrades gracefully when a server omits any value.

The companion function `favouriteKey()` defines the stable identity used by favourites and recents caches; custom URL stations use the stream URL itself as the id because they have no server-assigned uuid.

| Model | Purpose | Key Fields | Notes |
| --- | --- | --- | --- |
| `Station` | Result row and playable unit | `id`, `name`, `url`, `urlResolved`, `favicon`, `tags`, `country`, `bitrate`, `codec`, `geoLat`, `geoLong` | All nullable; `favouriteKey()` derives identity |
| `Tag` | Genre listing entry | `name`, `stationCount` | Used only while browsing tags |
| `Country` | Country lookup entry | `name`, `code`, `stationCount` | Used only for disambiguation, not display |

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

## Architecture Overview

The convergence point of Browse & Discover is `RadioRepository`. Each screen talks only to a view model; each view model calls a single repository method; the repository decides which mirror, which endpoint, and how to normalise the payload.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "Discovery Screen"
    participant VM as "SearchViewModel / PopularStationsViewModel / ..."
    participant Repo as "RadioRepository"
    participant Mirror as "Mirror 1 / Mirror 2 / ..."
    participant API as "RadioBrowserService"

    User->>Screen: "Type query / open Popular / pick tag / enter country"
    Screen->>VM: "onQueryChange(...) / load(...)"
    VM->>Repo: "searchByName(q) / topStations() / stationsByTag(...) / stationsByCountryName(...)"
    Repo->>API: "withFallback { service.searchStations(...) }"
    alt "first mirror succeeds"
        API-->>Repo: "List<Station>"
        Repo->>Repo: "sanitize -> distinctBy -> sort"
        Repo-->>VM: "clean List<Station>"
    else "network/server error"
        API-->>Repo: "IOException / HttpException(>=500)"
        Repo->>API: "retry on next mirror"
        API-->>Repo: "List<Station>"
    end
    VM->>Screen: "StateFlow update"
    Screen->>Screen: "render StationListItem rows"
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)

### The Convergence Contract

Regardless of origin, every list of stations that reaches a screen passes through `RadioRepository.clean(sort)`:

1. **Sanitisation** — station names are trimmed and truncated to 75 characters; tags strings are trimmed and truncated to 100. Leading non-alphanumeric characters are stripped first.
2. **Deduplication** — entries are removed by lower-cased, trimmed station name, so two rows for the same station collapse into the first occurrence.
3. **Sorting** — unless the caller requests preservation (the popular path), results are re-sorted alphabetically by name so users see consistent order across mirrors.

This is why `topStations()` deliberately passes `sort = false`: the upstream vote ranking must be preserved and would otherwise be destroyed by alphabetical resorting.

**Section sources**
- [RadioRepository.kt:27-42](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L27-L42)
- [RadioRepository.kt:58-62](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L58-L62)

## Detailed Component Analysis

### 5.1 Search by Name

**User flow.** The user types into the text field on the Search screen. While typing, the last search term is persisted to recent history and submitted either by pressing Enter or tapping the trailing search icon.

**Compose screen responsibilities.** `SearchScreen` owns three concerns:

- Holding the raw query string and exposing a `doSearch()` helper that trims, guards blankness, invokes `vm.onQueryChange(q)` and `vm.submitSearch()`, then records the query in recent searches.
- Rendering the loading indicator (`LinearProgressIndicator`) while `state.value.loading` is true.
- Rendering `state.value.error` as plain text when present.
- Choosing between two list bodies: recent searches (when the query is blank and history is non-empty) or station results via `LazyColumn` with `itemsIndexed`.
- Computing the favourite key per row from the fallback chain `station.id ?: station.name ?: station.urlResolved ?: station.url`.
- Launching `PlayerManager.playQueue(ctx, results, index)` so the pressed item plays within the already-displayed result context.

**Debounce strategy.** Debouncing lives entirely in `SearchViewModel.observeQuery()`, which pipes the mutable query flow through `debounce(400).distinctUntilChanged()` before calling `repository.searchByName(q)`. This coalesces rapid keystrokes so a 1–4 character prefix does not immediately trigger a network call.

**Blank-query guard.** There are two independent guards:

- `SearchViewModel.submitSearch()` short-circuits when the query length is below 2, resetting results to an empty list and clearing the error flag.
- `RadioRepository.searchByName()` short-circuits when `query.isBlank()`, returning an empty list immediately without touching the network.

**Loading / error / empty states.** `SearchUiState` carries `loading`, `error` (nullable String) and `results`. On success the state flips `loading` off and swaps the results; on failure it captures `e.message ?: "Error"` and shows it above the list. An empty result list renders nothing but the field.

**Recent search caching.** `CacheStore.addRecentSearch(context, query)` prepends the new query, keeps the list `distinct()` to avoid duplicates, and caps the total at 20 entries. `recentSearches(context)` exposes them as a `Flow<List<String>>` consumed by the screen with `initialValue = emptyList()`.

**Repository call site.** `repository.searchByName(query, limit)` delegates to `withFallback { it.searchStations(name = query, limit = limit) }` followed by `.clean()`.

**Result shape.** `List<Station>` with sanitized names/tags and no duplicates.

**Edge cases.**

- Query shorter than two characters produces an empty result set rather than a network request.
- Blank query produces an empty result set silently.
- Server errors surface as a visible error line; cancelled coroutines propagate immediately without overwriting the previous result.
- Empty server response renders an empty `LazyColumn`.

```mermaid
flowchart TD
    Start(["onQueryChange / submitSearch"]) --> CheckLen{"length < 2 ?"}
    CheckLen -->|"Yes"| Clear["Clear results<br/>clear loading / error"]
    CheckLen -->|"No"| SetLoading["Set loading = true"]
    SetLoading --> Call["repository.searchByName(q)"]
    Call --> WithFallback["withFallback loop"]
    WithFallback --> NetworkOk{"Network ok?"}
    NetworkOk -->|"Yes"| Clean["sanitize -> distinctBy -> sort"]
    NetworkOk -->|"No"| Retry{"Retryable error?"}
    Retry -->|"Yes"| NextMirror["Try next mirror"]
    Retry -->|"No"| Propagate["Throw lastError"]
    Clean --> Success["Set results, loading = false"]
    Fail["runCatching onFailure"] --> Error["Set error message, loading = false"]
    Success --> End(["StateFlow emits"])
    Error --> End
    Clear --> End
```

**Diagram sources**
- [SearchViewModel.kt:34-70](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L34-L70)
- [RadioRepository.kt:48-55](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L48-L55)

**Section sources**
- [SearchScreen.kt:1-118](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L1-L118)
- [SearchViewModel.kt:1-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L1-L72)
- [CacheStore.kt:45-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L45-L61)

### 5.2 Popular Stations

**User flow.** Opening the Popular destination loads the top-voted stations once. A local filter field lets the user narrow the displayed list without making another network call. Successful loads are written to a persistent cache.

**Compose screen responsibilities.** `PopularStationsScreen` manages:

- `LaunchedEffect(Unit)` triggering `vm.load()`.
- `LaunchedEffect(state.value.results)` persisting non-empty results into `CacheStore.setPopular(ctx, ...)`.
- A fallback to `CacheStore.popular(ctx)` when results are still empty, so an offline user still sees the previous popular list.
- In-memory filtering against `searchQuery` over `display`.
- Rendering each row with `PlayerManager.playQueue(ctx, filtered, index)` so the queue matches the currently-filtered view.

**Repository call site.** `repository.topStations(limit)` uses the `topvote` endpoint and explicitly disables alphabetical sorting so the server's vote order survives.

**Ordering guarantee.** The comment in `RadioRepository.topStations()` states the intent plainly: returned rows arrive in vote order, and re-sorting alphabetically would hide the ranking. `clean(sort = false)` preserves that order.

**Cache hit path.** If the network request completes successfully, the resulting list is stored in the Data Store under the `POPULAR_JSON` key, and subsequent sessions read it back as a `Flow<List<Station>>`. Decoding failures degrade to `emptyList()`, so corrupt cached JSON never crashes the screen.

**Result shape.** `List<Station>` preserving vote order, sanitized and deduplicated.

**Edge cases.**

- Servers returning zero votes produce an empty list; the screen falls back to the cached list or displays nothing.
- Because rows are rendered from the locally filtered list, the played queue indices align with the visual order rather than the unfiltered remote order.
- Duplicate stations arriving from the server are collapsed to the first entry by `distinctBy`.

```mermaid
flowchart TD
    Open(["Open Popular screen"]) --> Load["LaunchedEffect -> vm.load()"]
    Load --> Fetch["repository.topStations()"]
    Fetch --> CacheWrite["if non-empty -> CacheStore.setPopular()"]
    Fetch --> Display["display = results or cached.value"]
    Display --> Filter["Filter by searchQuery"]
    Filter --> Render["render itemsIndexed(filtered)"]
    Render --> Play["playQueue(ctx, filtered, index)"]
```

**Diagram sources**
- [PopularStationsScreen.kt:66-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L66-L116)
- [RadioRepository.kt:58-62](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L58-L62)
- [CacheStore.kt:14-26](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L26)

**Section sources**
- [PopularStationsScreen.kt:1-116](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L1-L116)
- [RadioRepository.kt:58-62](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L58-L62)

### 5.3 Genres / Tag Browsing

**User flow.** The genres surface has two composables working together:

- `GenresScreen` lists available tags and exposes a click handler `onSelect(tagName)` that navigates to a tag-detail route carrying the encoded tag name.
- `TagStationsScreen(tag, ...)` is reached via the `tag/{tag}` route and renders the stations tagged with that genre, supporting pagination through `loadMore()`.

**Two resolution paths for tag names.** `RadioBrowserService` declares both a query-based endpoint (`json/stations/bytag?tag=...`) and a path-based endpoint (`json/stations/bytag/{tag}`). `stationsByTag()` prefers the query form and, if it throws (most commonly due to an illegal URI path character in the decoded tag), catches the exception and retries via the path form. This covers tags whose percent-encoding differs between screens.

**Recursive drill-down.** The tag list flows into `TagStationsViewModel.load(tag)`, which decodes the URL-encoded tag name with `URLDecoder.decode(tag, "UTF-8")` before querying. The decoded value is used both for the call and for the status heading shown to the user, keeping the label human-readable.

**Pagination.** `TagStationsUiState` tracks `offset`, `hasMore`, and `results` separately. On successful load the offset advances by the number of received stations and `hasMore` is derived from whether exactly the requested limit was returned. `loadMore()` refuses to run while already loading or when `hasMore` is false.

**Local filtering.** Both the genre list and the tag result list expose an in-memory filter field applied over the display list only.

**Result shape.** `GenresScreen` returns `List<Tag>`; `TagStationsScreen` returns `List<Station>` after sanitisation and deduplication.

**Edge cases.**

- Tags containing special characters may fail on the query endpoint; the path-form fallback handles this transparently.
- If a tag resolves to zero stations, `hasMore` becomes false and the list simply stays empty.
- Malformed URL encoding in the tag segment falls back to the raw tag rather than crashing.
- Repeated clicks on the same tag while results exist short-circuit to the existing list instead of re-fetching.

```mermaid
classDiagram
    class GenresUiState {
        +List~Tag~ tags
        +boolean loading
        +String error
    }
    class GenresViewModel {
        +load() void
    }
    class TagStationsUiState {
        +List~Station~ results
        +boolean loading
        +String error
        +int offset
        +boolean hasMore
    }
    class TagStationsViewModel {
        +currentTag : String?
        +load(tag) void
        +loadMore() void
    }
    class GenresScreen {
        +onSelect(tag) void
    }
    class TagStationsScreen {
        +tag : String
        +onPlay(station) void
    }
    GenresViewModel --> GenresUiState : "produces"
    TagStationsViewModel --> TagStationsUiState : "produces"
    GenresScreen --> GenresViewModel : "consumes"
    TagStationsScreen --> TagStationsViewModel : "consumes"
    TagStationsViewModel --> RadioRepository : "stationsByTag(...)"
```

**Diagram sources**
- [GenresScreens.kt:70-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L70-L252)
- [RadioRepository.kt:69-80](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L69-L80)

**Section sources**
- [GenresScreens.kt:1-252](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L1-L252)
- [RadioRepository.kt:69-80](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L69-L80)
- [RadioBrowserService.kt:30-45](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L30-L45)

### 5.4 Country Listings

**User flow.** The country screen performs three things:

1. Requests location permissions (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`) and, when granted, geocodes the last known location into a country code.
2. Presents a free-text box for the user to type a country name and a "Go" button.
3. Shows a running banner stating which country is being queried, optionally annotating it with the detected human-readable name.

**Alias mapping layer.** Before any network call, `stationsByCountryName()` builds a `codeAliases` map from common human names and abbreviated codes to ISO codes. Matches are case-insensitive and include entries such as `"uk"` → `"GB"`, `"britain"` → `"GB"`, `"usa"` → `"US"`, and `"america"` → `"US"`.

**Exact match.** If no alias matched, the repository fetches the country catalogue from the remote `getCountries("", 500)` and selects the first entry whose `name` equals the input ignoring case.

**Substring match.** If exact matching fails, it searches the country catalogue sorted by descending `stationCount` for the first entry whose `name` contains the input ignoring case.

**ISO code match.** As a third fallback — useful when the user types `"DE"` or `"FR"` — a strict two-character code comparison runs against `code`.

**Fuzzy fallback.** If all lookups still yield no match, the repository calls `stationsByCountryFuzzy(country, limit)` which hits the generic fuzzy endpoint and runs the normal `.clean()` pipeline. This is the catch-all that absorbs misspellings and diacritic variants.

**Detected country annotation.** When geolocation resolves a country, `CountryUiState.detectedCountry` carries the human-readable name. The screen appends it in parentheses after the `currentSearchTerm`, giving the user a hint about which ambiguity was resolved automatically.

**Result shape.** `List<Station>` following alias resolution, exact/substring/code matching, or fuzzy fallback.

**Ambiguous-country UX.** Because substring matching picks the highest-population match first, long ambiguous queries (for example a city or region name included in a country name) will resolve to the largest matching country. No explicit "choose among matches" dialog is implemented; the annotated banner is the sole signal. Users who need a specific sub-region should refine the free-text box until the banner narrows.

**Edge cases.**

- Missing permissions leave the auto-detection branch inert; the user can still type freely.
- Geocoder returns null on unsupported devices; the screen degrades to manual entry.
- Fuzzy fallback can return zero results if the service returns none for the supplied string.
- Invalid UTF-8 sequences during geocoding are caught internally and treated as unavailable rather than surfacing an exception.

```mermaid
flowchart TD
    Input["User enters country or detected"] --> AliasCheck{"Matches codeAliases?"}
    AliasCheck -->|"Yes"| CodeCall["stationsByCountry(code)"]
    AliasCheck -->|"No"| Exact["Exact name match"]
    Exact -->|"Found"| CodeCall
    Exact -->|"Not found"| Substring["Substring match ordered by stationCount"]
    Substring -->|"Found"| CodeCall
    Substring -->|"Not found"| IsoCode["Two-char code match"]
    IsoCode -->|"Found"| CodeCall
    IsoCode -->|"Not found"| Fuzzy["stationsByCountryFuzzy(country)"]
    Fuzzy --> Clean["sanitize -> distinctBy -> sort"]
    CodeCall --> Clean
    Clean --> Banner["Show 'Showing stations for: X'"]
```

**Diagram sources**
- [RadioRepository.kt:82-127](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L82-L127)
- [CountryStationsScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L200)

**Section sources**
- [CountryStationsScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L200)
- [RadioRepository.kt:82-127](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L82-L127)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

### 5.5 Add by URL

**User flow.** The Add URL screen presents two fields — an optional name and a required Stream URL — and three action buttons: **Play**, **Fav**, and **Link**. All three share the same builder function.

**Synthetic Station creation.** `buildStation()` trims the URL; if blank it returns `null`. Otherwise it constructs a synthetic `Station` with:

- `id` set to the raw URL.
- `name` taken from the name field, falling back to the URL when blank.
- `urlResolved` and `url` both set to the stream address.

Because `Station.favouriteKey()` falls back to `id` when `name` is absent, favours of manually added stations stay stable across restarts as long as the URL does not change.

**Validation.** The only validation performed is non-blank URL checking inside `buildStation()`. There is no live schema validation of the URL string — it is treated as opaque and handed straight to the player or the system browser depending on the action chosen.

**Action behaviour:**

- **Play** — `onPlay(s)` transitions directly into playback.
- **Fav** — `SettingsStore.toggleFavourite(ctx, s)` toggles the favourite flag.
- **Link** — starts a standard `ACTION_VIEW` intent with the URL parsed into a `Uri`, delegating playback to whatever application the user has registered for the protocol.

**Generic artwork tile fallback.** `StationListItem` renders the favicon with Coil using `R.mipmap.ic_launcher` as both placeholder and error painter. When no `favicon` is present on the synthetic station, or when decoding fails, the app icon is shown instead of a blank space. This is the "generic artwork tile" behaviour described in the objective.

**Result shape.** A single `Station`, not a list. No repository interaction occurs.

**Edge cases.**

- Empty URL produces a toast reading "Please enter station details" and no action.
- Malformed URLs are not rejected; the player receives them unchanged and the system browser receives whatever parses.
- Stations with identical URLs collide in the favourite set because `favouriteKey()` derives identity from the URL.
- A very long URL becomes the display name unless the user supplies a shorter name.

```mermaid
flowchart TD
    Open(["Open Add URL screen"]) --> Fields["Enter name and stream URL"]
    Fields --> Action{"Which action?"}
    Action -->|"Play"| Build["buildStation()"]
    Action -->|"Fav"| Build
    Action -->|"Link"| Build
    Build --> Valid{"URL blank?"}
    Valid -->|"Yes"| Toast["Toast: Please enter station details"]
    Valid -->|"No"| Choice{"Action branch"}
    Choice -->|"Play"| onPlay["onPlay(synthetic Station)"]
    Choice -->|"Fav"| toggle["SettingsStore.toggleFavourite()"]
    Choice -->|"Link"| intent["startActivity ACTION_VIEW"]
    onPlay --> End(["Transition to playback"])
    toggle --> End
    intent --> End
    Toast --> End
```

**Diagram sources**
- [AddByUrlScreen.kt:34-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L34-L93)
- [StationListItem.kt:40-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L40-L95)
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)

**Section sources**
- [AddByUrlScreen.kt:1-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L1-L93)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [StationListItem.kt:1-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L1-L95)

## Dependency Analysis

Each discovery screen depends on its own View Model, which in turn depends on exactly one `RadioRepository` instance. `RadioRepository` depends on `RadioBrowserService`, which is materialised through `RadioBrowserClient.serviceFor(baseUrl)`. Clients are memoised in a `ConcurrentHashMap` keyed by base URL, so every mirror gets a single Retrofit instance.

```mermaid
graph LR
    Screen["SearchScreen / Popular / Genres / Country / Url"]
    VM["ViewModel (*ViewModel)"]
    Repo["RadioRepository"]
    Svc["RadioBrowserService"]
    Cli["RadioBrowserClient<br/>serviceFor(baseUrl)"]
    Mirrors["4 mirror bases"]

    Screen --> VM
    VM --> Repo
    Repo --> Svc
    Svc --> Cli
    Cli --> Mirrors
```

**Diagram sources**
- [RadioRepository.kt:1-15](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L15)
- [RadioBrowserClient.kt:10-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L58)

### Mirror Failover Mechanics

`withFallback` iterates over the ordered server list returned by `RadioBrowserClient.serverList()`. For each mirror it instantiates the appropriate service and executes the block. Two categories of failure trigger retry:

- `IOException` — interpreted as a network reachability failure.
- `HttpException` with HTTP status ≥ 500 — interpreted as a transient server-side failure.

All other exceptions (`CancellationException` excluded) break the loop immediately, because client or decoding errors would reproduce identically on every mirror and therefore cannot be remedied by switching hosts.

The user agent header `NetRadio/1.0 (Android)` is attached to every outgoing request, satisfying the radio-browser.info convention. Logging is enabled only under `BuildConfig.DEBUG`.

**Section sources**
- [RadioRepository.kt:16-26](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L26)
- [RadioBrowserClient.kt:10-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L10-L58)

## Performance Considerations

Several deliberate design choices keep the Browse & Discover surface responsive:

- **Debounced autocomplete** in `SearchViewModel.observeQuery()` batches rapid typing behind a 400 ms window and ignores repeats with `distinctUntilChanged()`, avoiding N requests for N keystrokes.
- **Minimum query length** of two characters short-circuits before reaching the network, further reducing unnecessary calls.
- **In-memory filtering** in Popular, Genres and Country screens avoids network round-trips when the user narrows an already-loaded list.
- **Caching**: Popular tags and tags are persisted to the Data Store and surfaced as Flows, so subsequent opens render instantly from disk. Recent searches are capped at 20 entries and kept distinct, bounding memory usage.
- **Single Retrofit per mirror** via `ConcurrentHashMap.getOrPut` prevents object churn when failover cycles through hosts.
- **Lazy columns** throughout mean only visible rows compose their images, and Coil's error path reuses the launcher icon resource rather than allocating a placeholder image per cell.
- **`distinctBy` is O(n)** over the server response size, but responses are limited (typically 30–100 rows), so it is negligible compared to network latency.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely cause | Where to inspect |
| --- | --- | --- |
| Search yields nothing even though stations exist | Query shorter than two characters is rejected; or blank query returns early | `SearchViewModel.submitSearch()` and `RadioRepository.searchByName()` |
| Typing generates many network calls | Debounce boundary exceeded or disabled | `SearchViewModel.observeQuery()` |
| Results lose their popularity ranking | Accidentally passing `sort = true` | `RadioRepository.topStations()` |
| Popular screen shows stale data after reload | Cached JSON is invalid and degrades to `[]` | `CacheStore.popular()` decode branch |
| Genres list loads but tapping a tag returns nothing | Tag decoding failed mid-way | `TagStationsViewModel.load()` try/catch around `URLDecoder.decode` |
| Country query shows a surprising large country | Substring match chose the highest-population candidate | `RadioRepository.stationsByCountryName()` substring branch |
| Manual URL stations cannot be favoured reliably | Identity derived from URL means different URLs do not merge | `Station.favouriteKey()` |
| All mirrors fail | Only `IOException` or HTTP ≥ 500 trigger retry; other exceptions abort the loop | `RadioRepository.withFallback()` |
| Artwork always shows the app icon | No favicon or Coil error resolved | `StationListItem` AsyncImage error painter |

**Section sources**
- [SearchViewModel.kt:47-70](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L47-L70)
- [RadioRepository.kt:16-42](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L16-L42)
- [CacheStore.kt:14-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L14-L61)
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)
- [StationListItem.kt:40-95](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L40-L95)

## Conclusion

Browse & Discover is built around a single discipline: **every discovery mode funnels into a `List<Station>` owned by `RadioRepository`**, which applies sanitisation, deduplication, conditional sorting, and mirror failover as uniform policy. The individual screens contribute only interaction specifics — debounce windows, blank guards, pagination state, permission requests, and local filters — while the data layer guarantees that what lands on screen is safe, unique, and correctly ordered. Keeping this separation means adding a new discovery mode requires only a view model, a screen, and one repository call; the hard work of robustness is already written once.

**Cross-references.** For the transition from selection to audio transport, see the **Playback Engine** child. To track what happens when a discovered station is marked as a favourite, see the **Library** child. For the deep mechanics of mirror selection, timeout handling, and service memoisation, see the **Data Layer** child.

[No sources needed since this section summarizes without analyzing specific files]