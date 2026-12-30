# Extending the App

<cite>
**Referenced Files in This Document**
- [spec.txt](file://spec.txt)
- [README.md](file://README.md)
- [settings.gradle.kts](file://settings.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [app/src/main/java/com/netradio/app/data/Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [app/src/main/java/com/netradio/app/ui/theme/Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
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
This guide shows how to extend NetRadio safely without breaking existing behaviour. You will add a new network endpoint, introduce a new screen and navigation destination, persist a new user field, add an extra mirror server for fault tolerance, and expand app theming—each with a minimal, testable change set and concrete verification steps. It closes with modularisation guidance inspired by the product spec to evolve the codebase into feature modules while preserving current packages.

The repo is organized as a single Android application module. The primary source sets are under app/src/main, unit tests under app/src/test, and instrumentation tests under app/src/androidTest.

## Project Structure
At a glance, the project uses a clear separation of concerns:
- Network access and models live in data/.
- Persistence lives in store/.
- Playback management is split between player/ (player orchestration) and playback/ (Android foreground service).
- Compose UI and navigation are in ui/, including screens and theme.
- Tests cover repositories, stores, backup round-trips, and navigation/UI basics.

```mermaid
graph TB
  A["ui/"] --> B["data/"]
  A --> C["store/"]
  A --> D["player/"]
  A --> E["playback/"]
  B --> F["Retrofit + OkHttp<br/>serialization converter"]
  C --> G["DataStore Preferences"]
  D --> H["Media3 ExoPlayer"]
  E --> H
```

**Diagram sources**
- [app/build.gradle.kts:64-116](file://app/build.gradle.kts#L64-L116)
- [README.md:49-55](file://README.md#L49-L55)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

## Core Components
- RadioBrowserService declares the directory API endpoints with Retrofit annotations and suspend functions. It centralizes all query/path parameters used by the app.
- RadioRepository provides typed convenience methods built on top of RadioBrowserService and implements robust mirror failover via a private withFallback helper that retries on network and 5xx errors while stopping on client errors or cancellation.
- Data models such as Station are Kotlinx Serializable types mapped to directory JSON fields.
- Stores encapsulate persistence: SettingsStore holds user settings and lists; CacheStore caches popular stations, tags, and recent searches; UserDataBackup exports/imports user data to/from JSON.
- UI navigation and bottom bar wiring live in NetRadioApp, with route constants, NavHost destinations, and toolbar title mapping.
- Theming is centralized in Theme.kt with explicit LightColors and DarkColors ColorSchemes.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [app/src/main/java/com/netradio/app/ui/theme/Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

## Architecture Overview
The following diagram maps how requests flow from the UI to the network and storage layers.

```mermaid
sequenceDiagram
  participant UI as "UI Screens"
  participant Repo as "RadioRepository"
  participant Svc as "RadioBrowserService"
  participant Mirrors as "Mirror Base URLs"
  participant Store as "Stores (Settings/Cache)"

  UI->>Repo: call()
  loop iterate mirrors
    Repo->>Svc: request()
    alt success
      Svc-->>Repo: payload
      Repo-->>UI: data / Flow
      break on success
    else IOException or 5xx
      Svc-->>Repo: error
      Note over Repo: try next mirror
    end
  end
  Repo->>Store: update cache/settings when needed
  Store-->>UI: reactive updates
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:10-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L31)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

## Detailed Component Analysis

### Adding a New Network Endpoint
Goal: Introduce a directory endpoint safely and verify it with existing tests or new ones.

Change list (copy-pasteable):
1. In the same package as RadioBrowserService, declare your new suspend fun annotated with @GET, @Query/@Path as appropriate. Ensure the function returns a strongly-typed model.
   - File: app/src/main/java/com/netradio/app/data/RadioBrowserService.kt
2. If the response requires a new shape, define a @Serializable data class in the same package to match the JSON fields exactly. Follow the pattern used for Station.
   - File: app/src/main/java/com/netradio/app/data/Station.kt (as reference)
3. Add a repository convenience method in RadioRepository that wraps the service call through withFallback to honor the established retry policy and sanitization patterns where applicable.
   - File: app/src/main/java/com/netradio/app/data/RadioRepository.kt
4. Cover the new behavior with a unit test:
   - For simple logic, extend the fake-service approach already present in RadioRepositoryTest.
   - When you need realistic HTTP behavior, use MockWebServer at the test level to enqueue responses and assert repository outputs.
   - File: app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt

Smallest viable commit:
- Commit 1: Interface method + model type (if needed) + repository wrapper.
- Commit 2: Unit test asserting normal response path and at least one failure scenario consistent with withFallback.

Expected verification:
- Run unit tests: ./gradlew testDebugUnitTest
- Confirm retry/failover rules hold: ensure client-error paths are not retried across mirrors and 5xx/IOException move to the next mirror, mirroring the current expectations.

Why this works:
- Repository’s withFallback loops through configured servers and differentiates transient vs permanent failures. By adding a new method inside this contract, you automatically inherit correct resilience semantics.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:10-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L31)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [app/src/main/java/com/netradio/app/data/Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [app/build.gradle.kts:100-116](file://app/build.gradle.kts#L100-L116)

### Adding a New Screen and Navigation Destination
Goal: Provide a new composable screen reachable via bottom navigation or another entry point, with proper routing and tests if user-visible state changes.

Change list (copy-pasteable):
1. Create the new composable screen file under ui/screens/.
   - File: app/src/main/java/com/netradio/app/ui/screens/<YourScreen>.kt
2. Declare a stable route string constant (prefer adding to RootDestination if it belongs in the bottom nav).
   - File: app/src/main/java/com/netradio/app/ui/NetRadioApp.kt
3. Register a NavHost node for the new screen. If deep-linking is needed, attach startDeepLink to the node.
   - File: app/src/main/java/com/netradio/app/ui/NetRadioApp.kt
4. If it becomes a top-level destination:
   - Add an entry to RootDestination with a route and label resource.
   - Add it to the destinations list used to render the NavigationBar.
   - Wire a toolbar title mapping so the TopAppBar displays a meaningful title.
   - File: app/src/main/java/com/netradio/app/ui/NetRadioApp.kt
5. If the new screen presents state that users must visually verify (for example, presence of critical controls), add a test case that navigates there and asserts key content.
   - File: app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt

Smallest viable commit:
- Commit 1: Add screen and route + register NavHost node + toolbar title.
- Commit 2 (only if required): Bottom navigation integration and UI test coverage.

Expected verification:
- Run instrumented tests for navigation: ./gradlew connectedDebugAndroidTest
- Manually navigate from bottom bar or entry points to confirm routing, back stack behavior, and titles.

Why this works:
- NetRadioApp already defines the root destinations, bottom NavigationBar rendering, and the toolbar title resolver. Adding entries here follows the existing conventions and ensures consistent visual behavior.

```mermaid
flowchart TD
  Start(["User action"]) --> Tap{"Tapped a bottom tab?"}
  Tap -->|Yes| SetDest["Navigate to RootDestination.<NAME>"]
  Tap -->|No| DeepLink["Use startDeepLink or nested destination"]
  SetDest --> ResolveTitle["Resolve toolbar title"]
  DeepLink --> ShowScreen["Show new composable screen"]
  ResolveTitle --> ShowScreen
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

**Section sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:201-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L201-L444)
- [app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

### Adding a New Persisted Field
Goal: Persist a new user preference or setting while keeping migration and backup correctness intact.

Change list (copy-pasteable):
1. Choose the right store:
   - Use SettingsStore for user choices or structured collections persisted as JSON blobs.
   - Use CacheStore for cached transient items like popular lists, tags, or search history.
   - Files:
     - app/src/main/java/com/netradio/app/store/SettingsStore.kt
     - app/src/main/java/com/netradio/app/store/CacheStore.kt
2. Define a PreferenceKey and implement a typed getter/setter backed by stringPreferencesKey plus Json.encodeToString/decodeFromString, mirroring the current pattern for favourites, recents, and lists.
3. Implement a guarded upgrade path within the first-read migration block to handle legacy values (for example, migrating from legacy set keys to JSON as done for favourites). Ensure decoding never throws to UI consumers.
4. Update backup/restore:
   - Extend UserDataBackup.BackupData to include the new field.
   - Update export/import logic to preserve backward compatibility.
   - File: app/src/main/java/com/netradio/app/store/UserDataBackup.kt
5. Add assertions:
   - SettingsStoreTest: prove defaults, read/write round-trip, and legacy migration.
   - UserDataBackupTest: verify that export contains the new field and import merges correctly without clobbering device-local changes.
   - Files:
     - app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt
     - app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt

Smallest viable commit:
- Commit 1: Key, getters/setters, defensive decode/migrate.
- Commit 2: Backup/export/import updates and tests.

Expected verification:
- Unit tests covering defaults, migration, cap behavior, and backup round-trip:
  - ./gradlew testDebugUnitTest

Why this works:
- Current stores consistently serialize objects to JSON strings under stringPreferencesKey, guarding decodes with runCatching. The backup system uses kotlinx.serialization and encodes defaults, so extending BackupData maintains forward-compatible imports when ignoreUnknownKeys is enabled.

```mermaid
classDiagram
  class SettingsStore {
    +isDark(context)
    +setDark(context, value)
    +favouriteStations(context)
    +toggleFavourite(context, station)
    +recent(context)
    +addRecent(context, station)
  }
  class CacheStore {
    +popular(context)
    +tags(context)
    +recentSearches(context)
    +addRecentSearch(context, query)
  }
  class UserDataBackup {
    +export(context)
    +import(context, content)
  }

  UserDataBackup --> SettingsStore : "reads/writes"
  UserDataBackup --> CacheStore : "does not modify"
  SettingsStore ..> CacheStore : "independent stores"
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)

### Adding a Mirror Server
Goal: Improve reliability by adding another backend mirror in correct failover order.

Change list (copy-pasteable):
1. Append the new base URL to the servers list in RadioBrowserClient. Order matters: earlier entries are tried first.
   - File: app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt
2. Verify failover ordering and selection in repository tests:
   - Assert attempts against multiple mirrors, ensuring that network errors and 5xx progress to the next mirror while client errors stop immediately.
   - File: app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt

Smallest viable commit:
- Commit 1: Add URL to RadioBrowserClient.servers.
- Commit 2 (optional but recommended): Expand repository tests to demonstrate deterministic failover with three or more servers.

Expected verification:
- Run unit tests. Optionally simulate offline scenarios with MockWebServer or toggling DNS/host overrides to ensure graceful progression through mirrors.

Why this works:
- RadioRepository iterates the provided server list and applies its fallback policy uniformly to all calls. Ordering and count are controlled entirely by the list returned by RadioBrowserClient.serverList().

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:12-24](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L24)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:10-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L31)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:38-82](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L38-L82)

### Theming Expansion
Goal: Introduce new semantic colors safely while maintaining contrast requirements.

Change list (copy-pasteable):
1. Add named color tokens to both LightColors and DarkColors schemes. Maintain semantic symmetry: light/dark roles should be consistent and accessible.
   - File: app/src/main/java/com/netradio/app/ui/theme/Theme.kt
2. Document intended semantic role inline (comments adjacent to each token are acceptable per current file style) to keep future contributors aware of usage contexts.
3. Validate Material 3 minimum contrast by reviewing text-on-container and container-on-surface combinations in both themes. Adjust shades until the contrast ratio meets Material criteria.

Smallest viable commit:
- Commit 1: Add tokens for light and dark schemes.
- Commit 2: Replace usages where appropriate and validate visuals.

Expected verification:
- Manual pass in light and dark modes across key screens: Now Playing, Stations hub, Detail views, and Settings.
- Automated UI smoke tests remain green after changes: ./gradlew connectedDebugAndroidTest

Why this works:
- Theme.kt constructs complete ColorSchemes for both light and dark themes. All UI elements obtain colors from MaterialTheme.colorScheme rather than direct literals, so adding tokens here propagates consistently.

**Section sources**
- [app/src/main/java/com/netradio/app/ui/theme/Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

## Dependency Analysis
High-level dependency map between the major layers:

```mermaid
graph LR
  UI["ui/NetRadioApp and screens"] --> REPO["data/RadioRepository"]
  REPO --> SVC["data/RadioBrowserService"]
  SVC --> CLIENT["data/RadioBrowserClient"]
  UI --> SETTINGS["store/SettingsStore"]
  UI --> CACHE["store/CacheStore"]
  SETTINGS --> BACKUP["store/UserDataBackup"]
```

Notes:
- UI depends on repositories and stores for data and persistence.
- Repositories depend on the service interface and the client that supplies mirror base URLs and Retrofit services.
- Backup integrates only with SettingsStore and serializable models; it does not touch transient caches.

**Diagram sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-200](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L200)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [app/src/main/java/com/netradio/app/data/RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [app/src/main/java/com/netradio/app/ui/NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)

## Performance Considerations
- Avoid unnecessary allocations during streaming UI rendering; prefer collecting StateFlow/Flow from stores once and recomposing minimally.
- Keep serialization bounded: caps are enforced for recents and search histories to avoid unbounded growth in DataStore.
- Respect withFallback semantics: do not swallow exceptions outside the helper or bypass retry for ad-hoc network calls.
- Prefer caching via CacheStore for read-heavy, rarely changing lists (e.g., popular/tag lists) before hitting the network.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and how to diagnose them:
- “A client error is retried on other mirrors”:
  - Review repository logic around exception classification. Only IOException and HttpException >= 500 should proceed to the next mirror. Client errors must fail fast.
- “Cancellation is swallowed”:
  - Ensure CancellationException rethrows immediately and is not converted to a generic failure.
- “Legacy favourite format stops working after update”:
  - The migration block in SettingsStore converts legacy id sets into JSON-encoded structures on first write; ensure your new migrations follow similar guardrails and never throw.
- “Import duplicates or overwrites user data”:
  - Import logic is additive and deduplicates by key/id/name rules. Extend carefully so merge semantics continue to apply to new fields.
- “Navigation back-stack behaves unexpectedly after bottom tab tap”:
  - NetRadioApp adjusts popUpTo behavior per destination; mimic the existing pattern when introducing new top-level tabs.

Verification aids:
- Unit tests cover repository retry rules, store migrations, backup merging, and recents limits.
- Instrumentation tests cover basic navigation and bottom bar visibility.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:10-31](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L31)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:26-64](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L26-L64)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:25-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L25-L73)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:38-82](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L38-L82)
- [app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

## Conclusion
You can extend NetRadio confidently by following the existing contracts:
- For networking, always go through RadioRepository.withFallback to inherit consistent retry/failover semantics.
- For UI, add routes and titles consistently in NetRadioApp and protect visible behavior with instrumented tests.
- For persistence, keep stores self-contained, migrate defensively, and maintain backup compatibility.
- For resilience, mirror configuration is centralized and tested; add mirrors and validate with repository tests.
- For theming, extend both color schemes symmetrically and document intended semantics.

These practices ensure your contributions integrate cleanly and keep the app reliable, testable, and ready for future evolution.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Modularisation Guidance Inspired by spec.txt
The project already reflects a clean split across data, store, player, playback, and ui packages, aligning with the spec’s emphasis on low resource usage, strict error handling, and local caching. To evolve further toward feature modules while keeping behavior stable, consider:

Proposed feature modules
- browse: Search results, Popular, Countries, Genres, and related listing screens and their state holders.
- library: Favourites, Recents, Custom Lists, ListDetail.
- playback: PlayerManager APIs, PlaybackService bindings, mini-player state flows.
- settings: Theme preferences, custom lists settings, branding/backup actions.

Shared modules/packages
- data: Directory API models and repository with failover; shared across features.
- store: DataStore-backed SettingsStore, CacheStore, and UserDataBackup; used by library and settings.
- player and playback: Shared across browse/library screens and background controls.

Migration implications (Gradle)
- Add include(":feature:browse"), include(":feature:library"), etc., to settings.gradle.kts alongside include(":app").
- Move relevant classes into the new modules. Keep cross-feature contracts in small, public APIs exposed via interfaces or lightweight view models.
- Ensure dependencies point downward: features may depend on shared modules, but shared modules must not depend on features. app remains the composition root.
- Update build.gradle.kts to configure multi-module targets where needed (AGP version, Java/Kotlin versions).
- Refactor navigation so top-level destinations live in app, and feature modules expose navigable composables with stable routes or typed navigation arguments.
- Re-run the full suite: unit tests for repositories/stores, Robolectric tests for DataStore behaviors, and instrumented tests for navigation and UI.
- Preserve backward compatibility in UserDataBackup; any schema change must be import-safe and tested.

Verification strategy during refactor
- Before moving any code, snapshot failing tests and green runs to serve as baseline.
- After each move, run:
  - ./gradlew testDebugUnitTest
  - ./gradlew connectedDebugAndroidTest
- Ensure that failover tests still cover mirror selection and that theme/token changes compile across all modules.

[No sources needed since this section provides forward-looking guidance, based on the project’s package layout]