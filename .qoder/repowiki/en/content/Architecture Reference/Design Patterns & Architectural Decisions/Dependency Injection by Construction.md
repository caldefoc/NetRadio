# Dependency Injection by Construction

<cite>
**Referenced Files in This Document **
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [SearchViewModel.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [FavouritesScreen.kt](file://app/src/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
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
10. [Appendices](#appendices)

## Introduction

NetRadio is a single-module Android application that streams internet radio stations from the community-maintained radio-browser.info directory. Its data layer depends on an HTTP API, and the repository that wraps that API takes two constructor arguments instead of using a dependency injection framework such as Dagger, Hilt, or Koin.

This document explains the explicit dependency injection by construction used in the project:

- `RadioRepository` receives its server list and a service factory directly through its constructor parameters.
- The production application creates a real repository instance with real network dependencies.
- Unit tests create a real repository instance whose constructor parameters point at fake services.
- The absence of an object graph means there is no runtime configuration step, but also no automatic scoping or validation.

The goal is to make this design transparent for contributors who add collaborators to `RadioRepository` without introducing a framework they do not yet need.

## Project Structure

The relevant code is organised by feature rather than by technical layer:

| Path | Responsibility |
|---|---|
| `data/` | Domain models, the Retrofit service interface, the Retrofit client factory, and the failover repository |
| `store/` | DataStore-based preferences and in-process state such as the currently selected station |
| `player/` and `playback/` | Media playback and background playback service |
| `ui/screens/` | Compose view models and composable screens |
| `MainActivity.kt` | Activity entry point that installs theme content |

The NetRadio application tree shows that all navigation lives inside `NetRadioApp`, while each screen owns its own ViewModel. Repository instances are obtained by calling `RadioRepository()` directly in most view models; production behaviour therefore comes from default values rather than from an injected graph.

```mermaid
graph TB
    MainActivity["MainActivity<br/>Compose host"]
    NetRadioApp["NetRadioApp<br/>Navigation root"]
    SearchViewModel["SearchViewModel"]
    PopularViewModel["PopularStationsViewModel"]
    FavouritesViewModel["FavouritesViewModel"]
    CountryViewModel["CountryViewModel"]
    GenresViewModel["GenresViewModel"]
    TagViewModel["TagStationsViewModel"]
    RadioRepository["RadioRepository"]
    ClientFactory["RadioBrowserClient"]
    ServiceInterface["RadioBrowserService"]
    SettingsStore["SettingsStore"]
    StationStore["StationStore"]

    MainActivity --> NetRadioApp
    NetRadioApp --> SearchViewModel
    NetRadioApp --> PopularViewModel
    NetRadioApp --> FavouritesViewModel
    NetRadioApp --> CountryViewModel
    NetRadioApp --> GenresViewModel
    NetRadioApp --> TagViewModel
    SearchViewModel --> RadioRepository
    PopularViewModel --> RadioRepository
    FavouritesViewModel --> RadioRepository
    CountryViewModel --> RadioRepository
    GenresViewModel --> RadioRepository
    TagViewModel --> RadioRepository
    RadioRepository --> ClientFactory
    ClientFactory --> ServiceInterface
    SearchViewModel --> SettingsStore
    PopularViewModel --> SettingsStore
```

**Diagram sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [SearchViewModel.kt:24-27](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L27)
- [PopularStationsScreen.kt:50-54](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L54)
- [FavouritesScreen.kt:44-48](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L48)
- [CountryStationsScreen.kt:59-63](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L63)
- [GenresScreens.kt:58-62](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L62)
- [GenresScreens.kt:139-143](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L139-L143)
- [RadioRepository.kt:1-6](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L6)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [README.md:1-20](file://README.md#L1-L20)

## Core Components

### RadioRepository

`RadioRepository` is the single integration point between UI logic and the radio-browser.info API. Its constructor accepts:

| Parameter | Kotlin type | Runtime contract | Default behaviour |
|---|---|---|---|
| `servers` | `List<String>` | One base URL per mirror. Each element must be a valid Retrofit `baseUrl`, typically ending with `/`. No null elements are accepted because the caller iterates them directly. | `RadioBrowserClient.serverList()`, which contains four production mirrors |
| `serviceFor` | `(String) -> RadioBrowserService` | A lambda receiving a base URL and returning a fresh or cached `RadioBrowserService` instance. Every public repository method invokes exactly one call path inside the retry loop through this parameter. | `RadioBrowserClient::serviceFor`, which caches one service per base URL |

The class does not reference any dependency-injection framework. It is a plain Kotlin class with two private constructor fields, a private retry helper, input sanitization helpers, and public suspend queries.

### Service factory and client cache

`RadioBrowserClient` is an object that owns the shared OkHttp client and a concurrency-safe map of Retrofit services. Its documented role here is twofold:

1. Provide the production mirror list through `serverList()`.
2. Create and reuse one `RadioBrowserService` per base URL through `serviceFor(baseUrl)`.

Because the factory returns the same instance for identical base URLs, retries across mirrors never rebuild networking objects unnecessarily, while different mirrors retain separate endpoints.

### View models as explicit dependency holders

All public ViewModels that use the repository hold a constructor parameter of type `RadioRepository`. Their defaults are literal `RadioRepository()` calls. This keeps the production code readable while allowing unit tests to substitute constructors during test construction rather than through reflection or registration.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [SearchViewModel.kt:24-27](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L27)
- [PopularStationsScreen.kt:50-54](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L54)
- [FavouritesScreen.kt:44-48](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L48)
- [CountryStationsScreen.kt:59-63](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L63)
- [GenresScreens.kt:58-62](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L62)
- [GenresScreens.kt:139-143](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L139-L143)

## Architecture Overview

The application resolves its only configurable collaborator — the repository — explicitly at the point of construction. Production behaviour flows from passing real values into `RadioRepository` constructor parameters. Testing behaviour flows from passing mock values into the same constructor parameters.

```mermaid
sequenceDiagram
    participant Activity as "MainActivity"
    participant App as "NetRadioApp"
    participant ViewModel as "SearchViewModel"
    participant Repository as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Service as "RadioBrowserService"
    participant Test as "RadioRepositoryTest"

    Activity->>App: compose application tree
    App->>ViewModel: obtain ViewModel via viewModel()
    ViewModel->>ViewModel: construct with default RadioRepository()
    ViewModel->>Repository: searchByName(query)
    Repository->>Repository: iterate configured servers
    Repository->>Client: serviceFor(base)
    Client-->>Repository: RadioBrowserService
    Repository->>Service: remote query
    Service-->>Repository: results or error
    Repository-->>ViewModel: cleaned station list
    Test->>Repository: construct with fake services
    Test->>Repository: topStations()
    Repository->>Test: execute FakeService behaviour
```

**Diagram sources**
- [MainActivity.kt:12-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L19)
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [RadioRepository.kt:8-45](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L8-L45)
- [RadioBrowserClient.kt:40-52](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L40-L52)
- [RadioRepositoryTest.kt:34-44](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L34-L44)

## Detailed Component Analysis

### Explicit construction versus framework-based DI

The project deliberately avoids annotation-based or container-based frameworks. The comparison below is grounded in how the existing classes are declared and consumed.

| Aspect | Explicit construction by constructor | Annotation-based DI (Dagger, Hilt, Koin) |
|---|---|---|
| Boilerplate | Constructor declares every collaborator visibly in one place. | Requires modules, providers, component interfaces, qualifiers, and possibly generated code. |
| Compile-time safety | Kotlin verifies every required constructor parameter and call site when a new dependency is added. | Annotations can delay part of the graph check until compilation or test setup time; mismatches often surface as graph configuration errors. |
| Testability | Tests pass lambdas, lists, and doubles directly through normal function calls. | Tests usually need a dedicated test module, test bindings, or test doubles wired into the same container. |
| Lifetime control | Callers decide whether instances are created per screen, cached globally, or reused. | Scoping annotations or session keys manage lifetime; accidental singleton scope is easy if misconfigured. |
| Debugging | Dependencies are visible in stack traces and editor tooltips. | Object graphs may hide where a value was supplied. |
| Suitability | Small to medium projects with a handful of clear collaborators. | Large projects with many interchangeable components, third-party subsystems, or complex scopes. |

For NetRadio, the dependency graph has two main directions:

1. Multiple ViewModels depend on one repository.
2. The repository depends on a small, clearly named factory function and a list of URLs.

Adding another collaborator means changing one constructor signature and updating the single production call site plus tests. There is no second copy maintained in a generator-generated graph file. That makes the change fast and reviewable for this project size.

### Production construction sites

`MainActivity` creates the composition root and installs `NetRadioTheme` followed by `NetRadioApp`. Screens inside the app tree are composed after activity creation, so the repository can be constructed where it is needed.

The current repository consumers take one of two approaches:

| Consumer | Construction site | Current responsibility |
|---|---|---|
| `SearchViewModel` | Default constructor parameter | Calls `repository.searchByName(...)`, debounces input, and updates UI state |
| `PopularStationsViewModel` | Default constructor parameter | Loads popular stations and writes cache |
| `FavouritesViewModel` | Default constructor parameter | Refreshes stored favourites using `stationsByUuids(...)` |
| `CountryViewModel` | Default constructor parameter | Loads stations by country code or name |
| `GenresViewModel` | Default constructor parameter | Loads tags |
| `TagStationsViewModel` | Default constructor parameter | Loads tag-based stations with pagination tracking |

Every one of these view models is obtained through Jetpack Compose’s `viewModel()`, which relies on Android’s ViewModel provider. Under the default ViewModel behavior, a new instance is created the first time the property is accessed unless an Android-provided ViewModel store supplies one. Because the repository parameter has a default value, those calls compile and run without manual wiring today.

To move toward true production wiring without adding a framework, a contributor should:

1. Resolve `RadioRepository` once near the composition root.
2. Supply `servers = RadioBrowserClient.serverList()`.
3. Supply `serviceFor = RadioBrowserClient::serviceFor`.
4. Replace the `viewModel()` call with a custom ViewModelSupplier, a retained holder created by the application, or a thin factory that forwards those resolved values into the target ViewModels.

The important contract is that every ViewModel constructor still accepts `RadioRepository`; only the resolution step changes.

```mermaid
flowchart TD
    Start(["Application start"]) --> Host["Create NetRadioApp"]
    Host --> Screen{"Which screen?"}
    Screen -->|"Popular"| PopularVM["PopularStationsViewModel()"]
    Screen -->|"Genres"| GenresVM["GenresViewModel()"]
    Screen -->|"Country"| CountryVM["CountryViewModel()"]
    Screen -->|"Favourites"| FavouritesVM["FavouritesViewModel()"]
    Screen -->|"Tags"| TagVM["TagStationsViewModel()"]
    Screen -->|"Search"| SearchVM["SearchViewModel()"]
    PopularVM --> Repo["RadioRepository(servers, serviceFor)"]
    GenresVM --> Repo
    CountryVM --> Repo
    FavouritesVM --> Repo
    TagVM --> Repo
    SearchVM --> Repo
    Repo --> Factory["RadioBrowserClient.serviceFor(baseUrl)"]
    Factory --> Service["Retrofit RadioBrowserService"]
    Repo --> Query["Remote API call with mirror fallback"]
    Query --> Cleanup["Sanitize, deduplicate, sort"]
    Cleanup --> State["Update ViewModel state"]
```

**Diagram sources**
- [NetRadioApp.kt:78-95](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L78-L95)
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [PopularStationsScreen.kt:50-72](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L72)
- [FavouritesScreen.kt:44-66](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L66)
- [CountryStationsScreen.kt:59-90](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L90)
- [GenresScreens.kt:58-75](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L75)
- [GenresScreens.kt:139-160](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L139-L160)
- [RadioRepository.kt:45-135](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L45-L135)

### Repository fallback flow

The repository implements mirror fallback through `withFallback`. It preserves cancellation, stops retrying for local client or decoding errors, continues for I/O failures and server-side HTTP status 500 or above, and rethrows the last observed error when all mirrors have been exhausted.

```mermaid
flowchart TD
    Entry([Public repository method]) --> TryServer["Get service for next server"]
    TryServer --> Attempt("Execute service block")
    Attempt --> Cancellation{"CancellationException?"}
    Cancellation -->|"Yes"| Propagate["Throw cancellation immediately"]
    Cancellation -->|"No"| Error{"Is IOException or HTTP error >= 500?"}
    Error -->|"No"| FailFast["Stop retrying and return failure"]
    Error -->|"Yes"| Record["Record last error"]
    Record --> MoreServers{"More configured servers?"}
    MoreServers -->|"Yes"| TryServer
    MoreServers -->|"No"| ThrowLast["Throw last recorded error"]
    Attempt --> Success["Return result"]
    Success --> Clean["Sanitize and clean results"]
    Clean --> Return([Result])
    FailFast --> Return
    ThrowLast --> Return
    Propagate --> Return
```

**Diagram sources**
- [RadioRepository.kt:10-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L30)
- [RadioRepository.kt:45-135](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L45-L135)

### Test double usage

`RadioRepositoryTest` demonstrates the exact mechanism that makes explicit construction useful. The test helper builds `FakeService` implementations, then constructs a `RadioRepository` with an indexable array of services and a lambda that maps a constructed mirror URL back to the corresponding fake service.

Each verification observes both returned results and call counts. For example:

- Network failures trigger movement to the next mirror.
- Server-level HTTP errors also trigger movement.
- Client-side HTTP errors do not retry other mirrors.
- Cancellation is propagated before reaching later mirrors.
- The final error message belongs to the last attempted mirror.
- Top-station ordering is preserved.
- Search names are sanitized and alphabetized.
- Duplicate stream entries are reduced to the first occurrence.
- Blank search input avoids calling the network.
- Tag fallback switches to the path endpoint when the query form rejects it.

These cases would be far harder to express if repository collaborators were hidden behind global factories, static accessors, or annotation-resolved fields.

```mermaid
classDiagram
    class RadioRepository {
        +List~String~ servers
        +(String)->RadioBrowserService serviceFor
        +searchByName(query, limit) List~Station~
        +topStations(limit) List~Station~
        +tags(limit) List~Tag~
        +stationsByTag(tag, limit, offset) List~Station~
        +stationsByCountry(code, limit) List~Station~
        +stationsByCountryName(country, limit) List~Station~
        +stationsByUuids(uuids) List~Station~
    }

    class RadioBrowserService {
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
        +serviceFor(baseUrl) RadioBrowserService
        +serverList() List~String~
    }

    class FakeService {
        +behaviour() List~Station~
        +calls int
    }

    RadioRepository --> RadioBrowserService : "created through serviceFor"
    RadioBrowserClient --> RadioBrowserService : "caches Retrofit service"
    RadioRepository ..> FakeService : "test uses identical interface"
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [RadioBrowserClient.kt:40-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L40-L58)
- [RadioRepositoryTest.kt:16-35](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L16-L35)

**Section sources**
- [RadioRepositoryTest.kt:36-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L36-L122)
- [RadioBrowserClientTest.kt:18-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L18-L48)
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)

## Dependency Analysis

The dependency direction is intentionally shallow and one-directional:

```mermaid
graph LR
    SearchViewModel["SearchViewModel"]
    PopularViewModel["PopularStationsViewModel"]
    FavouritesViewModel["FavouritesViewModel"]
    CountryViewModel["CountryViewModel"]
    GenresViewModel["GenresViewModel"]
    TagStationsViewModel["TagStationsViewModel"]
    RadioRepository["RadioRepository"]
    RadioBrowserClient["RadioBrowserClient"]
    RadioBrowserService["RadioBrowserService"]
    SettingsStore["SettingsStore"]

    SearchViewModel --> RadioRepository
    PopularViewModel --> RadioRepository
    FavouritesViewModel --> RadioRepository
    CountryViewModel --> RadioRepository
    GenresViewModel --> RadioRepository
    TagStationsViewModel --> RadioRepository
    RadioRepository --> RadioBrowserClient
    RadioRepository -.uses.-> RadioBrowserService
    SearchViewModel -.reads.-> SettingsStore
    PopularViewModel -.reads.-> SettingsStore
```

**Diagram sources**
- [SearchViewModel.kt:24-72](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L72)
- [PopularStationsScreen.kt:50-85](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L85)
- [FavouritesScreen.kt:44-70](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L70)
- [CountryStationsScreen.kt:59-90](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L90)
- [GenresScreens.kt:58-160](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L160)
- [RadioRepository.kt:1-45](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L45)
- [SettingsStore.kt:1-25](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L25)

The repository has low coupling beyond its own network collaborator. Each ViewModel depends only on the repository abstraction and a well-defined interface, so replacing or faking network behaviour stays local.

No class introduces a circular import. Retrofit generates `RadioBrowserService` implementations from an interface, so implementation types are confined to the network boundary.

**Section sources**
- [RadioRepository.kt:1-45](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L45)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Performance Considerations

Explicit construction does not impose extra runtime cost compared to annotation-based DI. In fact, this project gains two direct performance benefits from its structure:

1. **Service caching.** `RadioBrowserClient.serviceFor` stores one Retrofit service per base URL in a concurrent map. Repeated calls with the same URL reuse the compiled interceptor chain, converter factory, and model adapters.
2. **Mirror short-circuit.** `withFallback` exits immediately for non-retryable exceptions instead of iterating unused servers.

Additional considerations worth keeping in mind when extending dependencies:

| Change | Potential cost | Recommended mitigation |
|---|---|---|
| New repository constructor parameter | Larger constructor; potentially heavier production construction | Add the parameter explicitly and pass the same value to every call site |
| Expensive collaborator per ViewModel | Multiple independent object graphs per screen | Cache the collaborator outside the ViewModel while letting the ViewModel keep only lightweight references |
| Many related collaborators | Harder-to-read constructor signatures | Group them in a thin factory that captures the shared graph |
| Mutable global state | Hidden side effects across screens | Prefer passing state or flows rather than sharing mutable globals |
| Retrofit conversion work | JSON decoding on every network result | Keep domain models minimal and avoid repeated string processing in tight loops |

The repository already limits some work: blank searches return early, duplicate stream rows are deduplicated by lowercased name, and `stationsByCountryName` handles common English aliases before making further requests.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### When a newly added repository dependency breaks multiple call sites

**Symptom:** Adding a constructor parameter causes dozens of “missing argument” compiler errors.

**Cause:** Every place constructing `RadioRepository` must receive the new collaborator. There is no graph to supply it.

**Resolution steps:**

1. Add the parameter with an immutable `val` field if the collaborator needs to be read from more than one repository method.
2. Choose a clear, purpose-oriented parameter name. Avoid generic names such as `config` or `manager`.
3. Update every production construction site.
4. Update every test that constructs a `RadioRepository` or uses it indirectly.
5. Decide whether production should receive a real collaborator, a lazy delegate, or a narrow interface.

A stable pattern is to accept the smallest interface actually needed. If `RadioRepository` reads settings, ask for a settings reader rather than full `Context` or `SettingsStore`.

### When mirror fallback behaves unexpectedly

**Symptom:** Only one mirror is tried, or an error disappears.

**Likely causes:**

- A `CancellationException` propagates immediately.
- An `IOException` causes the loop to try the next mirror.
- An `HttpException` with status below 500 fails fast.
- All mirrors throw without ever completing successfully, leaving the last recorded exception as the result.

**Diagnostic approach:**

1. Check whether the coroutine was cancelled upstream.
2. Verify the concrete exception thrown by the collaborator.
3. Confirm that at least one server entry is non-null and ends with a slash-compatible base path.
4. Review the failing request in debug logs provided by `HttpLoggingInterceptor` under `BuildConfig.DEBUG`.

**Section sources**
- [RadioRepository.kt:10-30](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L30)
- [RadioBrowserClient.kt:20-38](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L20-L38)

### When tests pass locally but production behaviour differs

**Symptom:** A test passes with a mock but the app falls back to wrong mirrors or uses stale data.

**Likely cause:** The test constructs a repository with one base URL mapping, while production still uses the default mirror list. Or a ViewModel is obtaining its repository through a default value instead of a resolved graph.

**Resolution:** Ensure the same base URL appears in both the test lambda and the expected service index. For production, resolve `RadioRepository` explicitly once per intended lifetime.

**Section sources**
- [RadioRepositoryTest.kt:34-44](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L34-L44)

## Conclusion

NetRadio applies an explicit dependency injection by construction strategy throughout its small data layer. `RadioRepository` receives a server list and a service factory as constructor parameters, never referencing an external DI container. This produces three practical outcomes:

1. **Visible contracts.** A developer reading `RadioRepository` immediately learns what it requires to operate.
2. **Simple test doubles.** Tests construct real repository instances that accept fake implementations with ordinary Kotlin syntax.
3. **Cheap evolution.** Adding one collaborator adds one constructor parameter and forces update at its real call sites instead of in a separate object graph definition.

The trade-offs are equally explicit. There is no automatic lifetime management, no validation of the complete object graph, and no protection against forgotten call-site updates. Mitigations are straightforward: keep constructor parameters shallow, give collaborators precise interface types, and introduce a thin factory when a class grows beyond roughly four distinct collaborators. At that point, the factory can capture shared instances while preserving the same constructor-driven API.

For future contributors, the safest rule is to prefer constructor parameters over static accessors, global singletons, or hidden resolution methods. This project already demonstrates that simple, explicit ownership is sufficient for a modest Android app and scales cleanly into testability.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Public constructor reference table

| Class | Location | Required constructor parameters | Runtime contract |
|---|---|---|---|
| `RadioRepository` | [RadioRepository.kt:1-6](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L6) | `servers: List<String>`, `serviceFor: (String) -> RadioBrowserService` | Mirrors are iteration targets. `serviceFor` must return a functional `RadioBrowserService` for each base URL. Both can safely default to production values when constructed without arguments. |
| `SearchViewModel` | [SearchViewModel.kt:24-27](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L27) | `repository: RadioRepository` with default `RadioRepository()` | ViewModel manages search state and delegates network I/O to the repository. Tests must supply a repository whose internal service factory returns a safe fake. |
| `PopularStationsViewModel` | [PopularStationsScreen.kt:50-54](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L54) | `repository: RadioRepository` with default `RadioRepository()` | Loads top stations, writes cache, and surfaces loading and error state. |
| `FavouritesViewModel` | [FavouritesScreen.kt:44-48](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L48) | `repository: RadioRepository` with default `RadioRepository()` | Enriches stored favourites using UIDs where available. |
| `CountryViewModel` | [CountryStationsScreen.kt:59-63](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L63) | `repository: RadioRepository` with default `RadioRepository()` | Loads stations by country code or human-readable country name. |
| `GenresViewModel` | [GenresScreens.kt:58-62](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L62) | `repository: RadioRepository` with default `RadioRepository()` | Loads genre tags. |
| `TagStationsViewModel` | [GenresScreens.kt:139-143](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L139-L143) | `repository: RadioRepository` with default `RadioRepository()` | Loads tagged stations with offset tracking and has-more logic. |

Note that `SettingsStore` and `StationStore` are Kotlin `object` singletons and do not define public constructors. They expose `static`-like members rather than constructed instances, and they remain separate from the constructor-based dependency style applied to `RadioRepository`.

**Section sources**
- [RadioRepository.kt:1-6](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L6)
- [SearchViewModel.kt:24-27](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L27)
- [PopularStationsScreen.kt:50-54](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L54)
- [FavouritesScreen.kt:44-48](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L48)
- [CountryStationsScreen.kt:59-63](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L63)
- [GenresScreens.kt:58-62](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L62)
- [GenresScreens.kt:139-143](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L139-L143)
- [SettingsStore.kt:21-25](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L21-L25)
- [StationStore.kt:8-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L8-L12)

### Contributor guide: adding a new collaborator to RadioRepository

Follow these steps to extend `RadioRepository` while preserving explicit injection.

| Step | Action | Reason |
|---|---|---|
| 1 | Define the collaborator interface, even for one-method collaborators. | Keeps tests decoupled from Retrofit and concrete implementation details. |
| 2 | Add the parameter to the `RadioRepository` constructor with an explicit name. | Preserves the explicit-by-construction contract. |
| 3 | Store the collaborator as an immutable field only if multiple methods need it. | Limits visibility and makes the lifecycle obvious. |
| 4 | Update production construction sites. | Without a DI graph, call sites must supply the value. |
| 5 | Update `SearchViewModel`, `PopularStationsViewModel`, `FavouritesViewModel`, `CountryViewModel`, `GenresViewModel`, and `TagStationsViewModel` where they construct repositories. | These are the primary consumer locations identified in the codebase. |
| 6 | Update `RadioRepositoryTest` with matching fake implementations. | Fakes are built through the same constructor, so consistency is guaranteed. |
| 7 | Add at least one regression case for the collaborator's observable behaviour. | Verifies that the replacement does not break existing retry, cleaning, or fallback logic. |
| 8 | Re-run JVM unit tests under `./gradlew testDebugUnitTest`. | Confirms that no production build dependency leak reached test code. |

If the collaborator is expensive or thread-sensitive, prefer creating one instance in production and passing it through the constructor instead of allowing `RadioRepository` or its callers to construct it repeatedly. Keep constructor parameters focused on collaborators rather than configuration strings.

If `RadioRepository` eventually needs more than about four unrelated collaborators, group them into a purpose-specific factory near `RadioRepository`. Name the factory after the collaboration set rather than around `RadioRepository`, for example a network configuration factory that provides the server list, service factory, and related data collaborators. The factory becomes the only production construction site, while public constructors remain unchanged.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioRepositoryTest.kt:34-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L34-L122)
- [SearchViewModel.kt:24-27](file://app/src/main/java/com/netradio/app/ui/screens/SearchViewModel.kt#L24-L27)
- [PopularStationsScreen.kt:50-54](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L50-L54)
- [FavouritesScreen.kt:44-48](file://app/src/main/java/com/netradio/app/ui/screens/FavouritesScreen.kt#L44-L48)
- [CountryStationsScreen.kt:59-63](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L59-L63)
- [GenresScreens.kt:58-62](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L58-L62)
- [GenresScreens.kt:139-143](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L139-L143)
- [README.md:60-74](file://README.md#L60-L74)