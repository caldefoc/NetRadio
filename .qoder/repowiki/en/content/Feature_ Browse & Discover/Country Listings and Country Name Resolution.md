# Country Listings and Country Name Resolution

<cite>
**Referenced Files in This Document**
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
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
The Country sub-feature lets users discover radio stations by country. It supports three entry points:

- Direct ISO country code lookup, such as `US` or `GB`.
- Human-readable country name lookup, such as `France` or `United States`, including alias expansion.
- Fuzzy name fallback when an exact match cannot be resolved locally.

It also offers automatic location detection at the top of the screen after the user grants location permissions. The feature composes a Compose UI state model with a small ViewModel that delegates actual station loading to a repository that handles mirror retries and data cleaning.

This document explains how the UI state flows into the ViewModel, how the permission flow triggers cold one-shot geocoding, and exactly how country names are resolved down to an ISO code before final station retrieval.

## Project Structure
The relevant pieces live in two packages:

- Data layer: `Country` model and `RadioRepository` for API access, alias resolution, directory lookup, code shortcuts, fuzzy fallback, network retry, and station cleanup.
- UI layer: `CountryStationsScreen`, which declares the `CountryUiState`, the `CountryViewModel`, the permission launcher, automatic location detection, search text field, result filter, status labels, error rendering, and the results list.

```mermaid
graph TB
    manifest["AndroidManifest<br/>Location Permissions"]
    screen["CountryStationsScreen<br/>Compose UI + ViewModel"]
    vm["CountryViewModel<br/>loadByCountryCode / loadByCountryName"]
    repo["RadioRepository<br/>Alias map + directory + fuzzy"]
    api["RadioBrowser Service"]
    android["Android Geocoder + LocationManager"]

    manifest --> screen
    screen --> vm
    vm --> repo
    repo --> api
    screen --> android
    android --> vm
```

**Diagram sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [CountryStationsScreen.kt:1-248](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L248)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

**Section sources**
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [CountryStationsScreen.kt:1-248](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L248)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components
- `CountryUiState` carries results, loading flag, error message, current search term, and optional detected country. This is the single source of truth rendered by the screen.
- `CountryViewModel` exposes two synchronous-entry methods:
  - `loadByCountryCode(code, countryName)` resolves stations from an ISO code.
  - `loadByCountryName(name)` resolves through aliases, directory lookup, shortcut code, and fuzzy fallback.
- `RadioRepository.stationsByCountryName(country, limit)` implements the full resolution pipeline.
- Automatic location detection lives inside `CountryStationsScreen` and calls back into `vm.loadByCountryCode` once per cold launch.

Key behaviors:

- Both ViewModel methods guard against repeated work using an identical early-return check that compares the new input to the current search term while non-empty results already exist.
- Network calls happen on `Dispatchers.IO`.
- Errors become UI text rather than crashes.
- Final results are cleaned: duplicate station names are removed and values are sanitized.

**Section sources**
- [CountryStationsScreen.kt:50-130](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L50-L130)
- [RadioRepository.kt:70-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L70-L136)

## Architecture Overview
The feature follows a thin-screen plus dedicated ViewModel pattern backed by a single-purpose repository.

```mermaid
sequenceDiagram
    participant Android as "Android Runtime"
    participant Screen as "CountryStationsScreen"
    participant VM as "CountryViewModel"
    participant Repo as "RadioRepository"
    participant Service as "RadioBrowserService"

    Android->>Screen: Start screen
    Screen->>Android: Request multiple permissions
    Android-->>Screen: Permission result
    Screen->>Screen: Run location detection once when allowed
    Screen->>VM: loadByCountryCode(code, detectedName)
    VM->>Repo: stationsByCountry(code)
    Repo->>Service: stationsByCountryCode
    Service-->>Repo: Stations
    Repo-->>VM: Cleaned stations
    VM-->>Screen: Update UI state
```

**Diagram sources**
- [CountryStationsScreen.kt:70-160](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L70-L160)
- [RadioRepository.kt:85-100](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L85-L100)

## Detailed Component Analysis

### UI State and ViewModel Guards
`CountryUiState` contains:

| Field | Purpose | Default Behavior |
|---|---|---|
| `results` | Station list shown to the user | Empty list until loaded |
| `loading` | Progress indicator visibility | `false` unless a request is in flight |
| `error` | Text surfaced above the list | `null` until failure |
| `currentSearchTerm` | Label text and deduplication key | `null` before any explicit load |
| `detectedCountry` | Optional suffix label indicating automatic detection | `null` unless provided |

Both `loadByCountryCode` and `loadByCountryName` implement this guard before starting a background task:

```mermaid
flowchart TD
    Start(["Load Entry"]) --> Compare["Compare New Input With Current Search Term"]
    Compare --> HasResults{"Existing Results Are Not Empty?"}
    HasResults -->|Yes| Skip["Skip Load Call"]
    HasResults -->|No| Launch["Launch IO Task"]
    Launch --> SetLoading["Set Loading True And Update Term"]
    SetLoading --> CallAPI["Call Repository Method"]
    CallAPI --> Success{"Success?"}
    Success -->|Yes| Populate["Store Results And Clear Error"]
    Success -->|No| StoreError["Store Error Message"]
    Populate --> End(["Idle UI State"])
    StoreError --> End
    Skip --> End
```

The important guarantee is that if the same term was already searched and succeeded, tapping again does not reissue a network request. That matters because geocoding may otherwise trigger a second load even though the screen already has data.

The only exception path where duplicate loads could still occur is during automatic location detection: permission flow can complete, then the effect runs, and it additionally requires that `currentSearchTerm == null` and `results.isEmpty()` before geocoding. These two conditions make location detection run at most once while the screen is cold.

**Section sources**
- [CountryStationsScreen.kt:50-130](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L50-L130)

### Permission Flow and One-Shot Location Detection
The screen requests fine and coarse location permissions using `rememberLauncherForActivityResult` bound to `ActivityResultContracts.RequestMultiplePermissions()`. After permission delivery, `hasPermission` becomes true when either permission is granted.

A separate `LaunchedEffect(hasPermission)` gate ensures location detection occurs only when all three conditions hold:

1. At least one location permission is granted.
2. No explicit search has been performed yet.
3. No results are present.

That combination means automatic detection is cold: it happens at the top of the screen lifecycle while no user search has taken precedence.

Once inside, the helper `getLastKnownLocation(ctx)` selects the least-inaccurate known location among `NETWORK_PROVIDER` and `GPS_PROVIDER`. If a location exists, the implementation branches by Android version:

| Platform Branch | Call Style | Dispatcher Context | Result Handling |
|---|---|---|---|
| Android 13 and later | Callback-based `Geocoder.getFromLocation(lat, lon, 1) { addresses -> ... }` | Runs within the coroutine body, not explicitly switched | Extracts `addresses[0].countryCode` and optional `countryName` |
| Older versions | Synchronous deprecated `getFromLocation(...)` | Wrapped in `withContext(Dispatchers.IO)` | Same extraction and `let { ... }` guard |

In both branches, the call chain is guarded by empty-list checks and a non-blank country code check. A missing code silently skips loading; it does not set an error.

```mermaid
flowchart TD
    Granted{"At Least One Location Permission?"} -->|No| Stop["Do Not Detect Location"]
    Granted -->|Yes| Cold{"Current Search Is Null AND Results Empty?"}
    Cold -->|No| Stop
    Cold -->|Yes| GetLocation["Pick Best Known Location"]
    GetLocation --> HasLocation{"Location Available?"}
    HasLocation -->|No| Stop
    HasLocation -->|Yes| Branch{"SDK Int Greater Than Or Equal To 33?"}
    Branch -->|Yes| Async["Callback-Based Reverse Geocode"]
    Branch -->|No| Sync["Synchronous Deprecated Geocode On IO"]
    Async --> FirstAddress["Use Address Zero"]
    Sync --> FirstAddress
    FirstAddress --> HasCode{"Country Code Present?"}
    HasCode -->|Yes| LoadCode["Load By Country Code"]
    HasCode -->|No| Silent["Skip Without Error"]
```

**Diagram sources**
- [CountryStationsScreen.kt:70-160](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L70-L160)
- [CountryStationsScreen.kt:220-248](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L220-L248)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

The locale passed to `Geocoder` comes from `Locale.getDefault()`. Because geocoding relies on platform locale tables rather than Kotlin normalization, language and script variation remain controlled by device locale settings.

### Manual Country Search UI
The search row contains:

- A `TextField` labelled `Search Country (e.g. France, US)`.
- A `Go` button that trims the input and either:
  - Calls `vm.loadByCountryName(input)` when non-blank, or
  - Shows `Toast.makeText(ctx, "Please enter a name", ...)` when blank.

The field’s local state is `countryInput`, which owns what the user types next but is NOT used to filter results.

Filtering instead uses a separate local variable `searchQuery` applied to already-loaded results. A station passes filtering only when its `name` or `tags` contains the query under case-insensitive matching. When the query is blank, the unfiltered list is displayed.

The resulting label combines the active search term with an optional detected suffix:

- Base label: `Showing stations for: <currentSearchTerm>`.
- Suffix: `(detectedCountry)` only when the ViewModel passed a non-null detected name.

```mermaid
flowchart LR
    Input["Country TextField"] --> Action["Go Button"]
    Action --> Blank{"Input Blank?"}
    Blank -->|Yes| Toast["Show Short Toast Warning"]
    Blank -->|No| ViewModel["loadByCountryName(trimmed)"]
    ViewModel --> Repository["Resolution Pipeline"]
    Results["Loaded Stations"] --> Filter["Local searchQuery Filter"]
    Filter --> List["LazyColumn Result List"]
```

**Diagram sources**
- [CountryStationsScreen.kt:150-200](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L150-L200)
- [RadioRepository.kt:70-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L70-L136)

### Resolution Pipeline Inside `stationsByCountryName`
The repository method normalizes once, then proceeds through ordered stages. Each stage may short-circuit the rest.

| Stage | Decision Rule | Outcome That Skips Remaining Stages |
|---|---|---|
| Normalization | Trim whitespace and convert to lowercase | Normalization completes before decision logic |
| Exact and partial alias mapping | Lowercased alias map returns an ISO code | Returns mapped stations immediately |
| Directory fetch | Fetch up to 500 countries via `withFallback` | Directory fetch must succeed before further comparison |
| Exact name match | Case-insensitive `equals` against `name` | Uses matching `code` to load stations when present |
| Partial name match | Case-insensitive `contains`; best score wins | Sorting by descending `stationCount` decides ties |
| Two-letter shortcut | Length equals `2` | Tries matching the raw two letters against each country’s code |
| Fuzzy fallback | Call `stationsByCountryFuzzy(country, limit)` | Always runs last and always returns a list |

Important details:

- **Aliasing.** The alias table covers United Kingdom variants such as `uk`, `u.k.`, `united kingdom`, `great britain`, `britain`, `england`, `scotland`, and `wales`, all resolving to `GB`. USA variants such as `usa`, `u.s.a.`, `us`, `u.s.`, `united states`, and `america` resolve to `US`.
- **Exact vs partial.** Exact match takes priority over substring match.
- **Station count tie-breaker.** Substring matches are sorted by descending `stationCount`, so countries with more reported stations win when several contain the input.
- **Code-only input.** Entering just `DE` or `FR` can skip full-name matching and try the country code directly when the string length is two.
- **Code presence guard.** Only the matched country’s non-blank code is used. If a match exists but has no code, the method falls through to fuzzy search instead of throwing.
- **Fuzzy endpoint.** `stationsByCountryFuzzy(country, limit)` is called through `withFallback` and then `.clean()`. Even if no stations match, this branch returns an empty list rather than raising an error.

```mermaid
flowchart TD
    Start(["stationsByCountryName(country)"]) --> Normalize["Trim And Lowercase"]
    Normalize --> Alias{"Alias Maps To GB Or US?"}
    Alias -->|Yes| LoadIso["Load Stations By Mapped Code"]
    Alias -->|No| FetchDir["Fetch Up To 500 Countries"]
    FetchDir --> Exact{"Exact Name Match?"}
    Exact -->|Yes| UseCode["Use Matching Code"]
    Exact -->|No| Partial{"Substring Match?"}
    Partial -->|Yes| PickBest["Pick Highest Station Count"]
    Partial -->|No| ShortTwo{"Length Equals 2?"}
    ShortTwo -->|Yes| TryCodeShortcut["Match Two-Letter Country Code"]
    ShortTwo -->|No| Fuzzy["Fuzzy Stations Endpoint"]
    UseCode --> HasCode{"Non-Blank Code?"}
    TryCodeShortcut --> HasCode
    HasCode -->|Yes| LoadIso
    HasCode -->|No| Fuzzy
    LoadIso --> Done(["Return Station List"])
    Fuzzy --> Clean["Clean And Sort Results"]
    Clean --> Done
```

**Diagram sources**
- [RadioRepository.kt:85-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L85-L136)

### Error Propagation and Empty Results
Errors from `runCatching` in the ViewModel surface as plain text above the list. The UI renders the field only when `error` is non-null, so an empty list does not create a confusing error row.

Empty results follow these rules:

- When no search term exists yet, the UI shows that location detection is expected or the user may enter a country.
- After a successful but empty search, the UI shows that no stations were found for the requested country.
- A terminal network exception still sets `error` text.
- A successful fuzzy response can legitimately return an empty list without setting an error.

Network-level failures use the repository’s `withFallback` loop. It tries available mirrors for transient I/O errors and server-side HTTP status codes 500 or higher. Client errors and decoding problems break out of the loop immediately because they would fail identically on every mirror. If no mirror succeeds, the first non-retriable exception or the last tracked error is thrown outward and eventually converted into UI error text.

Data cleaning removes duplicate stations by trimmed lowercase name, trims or truncates selected fields, and sorts alphabetically when needed. Final station lists therefore start from a stable, canonical base before being filtered locally.

**Section sources**
- [RadioRepository.kt:13-84](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L13-L84)
- [RadioRepository.kt:85-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L85-L136)
- [CountryStationsScreen.kt:200-215](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L200-L215)

### Edge Cases
- **Ambiguous country names.** Multiple entries containing the same substring are resolved by picking the country with the highest `stationCount`. This makes larger directories more likely to be selected without requiring perfect spelling.
- **Diacritics.** There is no special local diacritic normalization step. Accented names are compared using ordinary case-insensitive operations. Proper diacritic handling happens through the backend’s fuzzy endpoint rather than client-side Unicode normalization.
- **Missing reverse-geocode country code.** If geocoding returns zero entries or `addresses[0]` lacks a code, nothing is loaded silently. There is no automatic error raised for that specific condition.
- **Locale-sensitive geocoding.** `Locale.getDefault()` controls the platform geocoder. Locale changes between devices can alter reverse-geocoding behavior.
- **Duplicate loading prevention.** The ViewModel guard protects against repeated searches for the same term, and the location effect prevents re-detection when results are already present.
- **Manifest requirements.** Both `android.permission.ACCESS_FINE_LOCATION` and `android.permission.ACCESS_COARSE_LOCATION` are declared. Fine and coarse permission requests are issued together, and either grant satisfies the boolean permission flag.

**Section sources**
- [CountryStationsScreen.kt:70-160](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L70-L160)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Dependency Analysis
The UI depends on the ViewModel, which depends on the repository. The repository depends on the Retrofit service instance chosen from a configured mirror list. Geocoding depends on the Android platform, while result filtering remains entirely inside the UI layer.

```mermaid
classDiagram
    class CountryUiState {
        +List~Station~ results
        +boolean loading
        +String? error
        +String? currentSearchTerm
        +String? detectedCountry
    }

    class CountryViewModel {
        -MutableStateFlow~CountryUiState~ ui
        +loadByCountryCode(code, countryName) void
        +loadByCountryName(name) void
    }

    class RadioRepository {
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(countryCode, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
    }

    class Country {
        +String name
        +String? code
        +int stationCount
    }

    class CountryStationsScreen {
        +Composable render()
    }

    CountryStationsScreen --> CountryViewModel : "uses"
    CountryViewModel --> CountryUiState : "produces"
    CountryViewModel --> RadioRepository : "delegates"
    RadioRepository --> Country : "reads"
```

**Diagram sources**
- [CountryStationsScreen.kt:50-130](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L50-L130)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

The dependency graph keeps the Compose screen focused on layout and reactive state, isolates business resolution in the repository, and centralizes retry and cleaning logic there as well. The only platform coupling outside the repository is geocoding inside the screen.

## Performance Considerations
- Avoid redundant network work through the shared early-return guard. This is especially useful because automatic location detection is wired before the visible search control.
- Keep expensive operations off the main thread. The ViewModel switches to `Dispatchers.IO` for repository calls, and the older geocoding path wraps its synchronous call in `withContext(Dispatchers.IO)`.
- Prefer alias and direct code lookup whenever possible. They avoid both the country directory request and fuzzy search.
- Local filtering is inexpensive relative to a network round-trip but runs on every keystroke across the current station list. For very large result sets, consider debouncing the local search query.
- Sorting by descending station count avoids additional remote ranking queries and uses the already-fetched directory scores.
- Mirror fallback retries should be considered when diagnosing slow or failed initial loads. Only transient network and server errors rotate mirrors.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely Cause | Where To Look |
|---|---|---|
| Station search appears to repeat when auto-detection runs | Effect ran again after previous search | ViewModel guard comparing `currentSearchTerm` with existing results |
| Location detection never loads stations | Either permission denied, or detection skipped because a search already produced results | Permission result callback and `LaunchedEffect(hasPermission)` guard |
| Detected country silently does nothing | Reverse geocoding returned no address or a blank `countryCode` | Non-empty address check and `countryCode?.let` guard |
| Aliases such as `UK` do not resolve | Aliases are compared case-insensitively after lowercasing; verify exact spellings in the alias table | Repository alias map |
| Ambiguous countries pick the wrong one | Partial match picks the entry with more stations; ambiguous strings cannot select a unique country reliably | Substring match branch and `sortedByDescending { stationCount }` |
| Diacritic names do not match locally | No client-side diacritic normalization | Final fuzzy endpoint behavior |
| Error text is missing but list is empty | Response may have been a valid but empty success, particularly from the fuzzy endpoint | Empty list vs non-null error distinction in ViewModel and UI |
| Permissions show in manifest but app still fails geocoding | Coarse or fine location may be denied at runtime, or the device lacks location services | Permission flow and `getLastKnownLocation` fallback providers |

**Section sources**
- [CountryStationsScreen.kt:70-160](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L70-L160)
- [CountryStationsScreen.kt:220-248](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L220-L248)
- [RadioRepository.kt:85-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L85-L136)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Conclusion
The Country sub-feature connects three complementary discovery paths to a clean UI and a resilient repository layer. Direct code lookup, human-readable alias expansion, directory lookup, two-letter code shortcuts, and fuzzy fallback form a deterministic pipeline. Location detection is intentionally cold and permission-gated, so it only runs once while the screen is fresh.

When designing around this code, prefer explicit ISO codes for predictable routing, reserve fuzzy search for natural-language inputs, and keep local search queries short because they filter the entire in-memory result list. Error messages remain user-visible, while silent geocoding outcomes should not be mistaken for failures unless accompanied by an explicit error or an empty results message.

[No sources needed since this section summarizes without analyzing specific files]