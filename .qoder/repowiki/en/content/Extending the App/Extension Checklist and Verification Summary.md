# Extension Checklist and Verification Summary

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [spec.txt](file://spec.txt)
- [settings.gradle.kts](file://settings.gradle.kts)
- [build.gradle.kts](file://build.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [docs/TESTING.md](file://docs/TESTING.md)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [SanityTest.kt](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Extension Workflows and File-Mapping Checklists](#extension-workflows-and-file-mapping-checklists)
6. [Dependency Analysis](#dependency-analysis)
7. [Performance Considerations](#performance-considerations)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)
10. [Appendices](#appendices)

## Introduction
This document is a single, cross-referential checklist for extending NetRadio. It ties network endpoints, screens, persisted data, mirror servers, theme tokens, and modularisation steps together with the exact tests and Gradle commands needed for each change, plus universal rules and release validation guidance.

NetRadio is an Android internet-radio app that browses stations through radio-browser.info, plays audio in the foreground, keeps favourites/recents/custom lists, supports light/dark themes, and exports or imports user data as JSON. The README describes the feature set, tech stack, build entry points, testing command summary, and data-source attribution. The spec documents the expected screens and playback behaviour.

## Project Structure
The repository contains one application module registered by the root settings file. The `app` module holds production code under `data`, `store`, `player`, `playback`, and `ui`, with JVM unit tests under `src/test` and device instrumented tests under `src/androidTest`. Gradle configuration lives in both project-root and `app/build.gradle.kts`.

```mermaid
graph TB
    Settings["settings.gradle.kts<br/>Root project and module registration"] --> AppBuild["app/build.gradle.kts<br/>Application plugin, dependencies, test options"]
    AppBuild --> Data["data package<br/>Network client, Retrofit service, repository"]
    AppBuild --> Store["store package<br/>DataStore state and backup export/import"]
    AppBuild --> Ui["ui package<br/>Screens, navigation, theme"]
    AppBuild --> TestsJVM["Unit tests on JVM"]
    AppBuild --> TestsDevice["Instrumented UI tests on connected device"]
    Data --> NetworkSpec["Radio-browser mirrors and JSON protocol"]
    Store --> Persistence["Favourites, recents, custom lists, theme token"]
    Ui --> Player["Playback and notification handling checked manually"]
```

**Diagram sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [spec.txt:1-62](file://spec.txt#L1-L62)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [build.gradle.kts:1-16](file://build.gradle.kts#L1-L16)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

## Core Components
The extension surface is narrow enough to describe in one mapping table, but deep enough that every extension must touch three places consistently: implementation, test, and Gradle or resource dependency.

| Area | Primary responsibility | Production files | Automated test files | Notes |
|---|---|---|---|---|
| Network endpoint | One Retrofit request to radio-browser.info | `RadioBrowserService.kt`, `RadioBrowserClient.kt` | `RadioBrowserClientTest.kt` | Reuse a base URL instance; verify headers and decoding; use `MockWebServer`. |
| Mirror behaviour | Retry unreachable or 5xx mirrors; reject 4xx; never swallow cancellation | `RadioRepository.kt`, `RadioBrowserClient.kt` | `RadioRepositoryTest.kt` | Keep all existing mirrors until the new one passes the same fallback checks. |
| Repository logic | Search sanitization, deduplication, tag path fallback, country matching | `RadioRepository.kt` | `RadioRepositoryTest.kt` | Do not break existing sort, blank-search, or idempotent behaviour. |
| Persisted field | New preference stored through DataStore | `*Store*.kt` under `store/` | `SettingsStoreTest.kt` | Add a default value and at least one migrate/persist assertion. |
| Backup import/export | New data shape survives round trip | `UserDataBackup.kt` | `UserDataBackupTest.kt` | Keep unknown fields ignored; keep idempotent import. |
| Screen / navigation | Compose route, destination label, navigation call | `ui/screens/`, `ui/NetRadioApp.kt` | `NetRadioUiTest.kt` or a new `androidTest` class | Label must appear in UI assertions if it is part of top-level behaviour. |
| Theme token | Boolean flag read from stores and used in Material theming | `store/SettingsStore.kt`, `ui/theme/Theme.kt` | `SettingsStoreTest.kt`, manual theme check | A stored boolean survives restarts; add persistence and default assertions. |
| Modularisation step | Move code into another Gradle module without changing runtime flow | `settings.gradle.kts`, `app/build.gradle.kts`, referenced modules | Existing tests must still compile and pass | Keep the original public API unless every caller is moved. |

## Architecture Overview
The data layer uses Retrofit against a fixed list of radio-browser mirrors. The repository iterates those mirrors in order, skipping network errors and server errors while always rethrowing coroutine cancellation. Storage uses DataStore-backed preference flows backed by Robolectric in tests. Backup reads the whole user shape from those stores and writes only what is new on import.

```mermaid
sequenceDiagram
    participant Caller as "Screen or ViewModel"
    participant Repo as "RadioRepository"
    participant Client as "RadioBrowserClient"
    participant Service as "RadioBrowserService"
    participant Mirror as "radio-browser mirror"
    participant Store as "DataStore-based store"

    Caller->>Repo: "Query such as search, top, tag or country"
    Repo->>Client: "Resolve service for first available mirror"
    Client->>Service: "Create or reuse Retrofit instance"
    Service->>Mirror: "GET JSON endpoint"
    alt "Network failure or 5xx"
        Mirror-->>Service: "IOException or HttpException(>=500)"
        Service-->>Repo: "Exception"
        Repo->>Client: "Try next mirror"
    else "Cancellation"
        Repo-->>Caller: "Rethrow CancellationException"
    else "Success"
        Mirror-->>Service: "Station JSON"
        Service-->>Repo: "Deserialised list"
        Repo->>Repo: "Clean, sort or preserve ranking"
        Repo-->>Caller: "List of Station"
    end
```

**Diagram sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Extension Workflows and File-Mapping Checklists

### Universal Rules
1. **Keep existing mirrors intact.** Every new mirror should be added after the established ones. Failover order affects retry behaviour, so do not reorder or remove existing entries without a full repository test pass.
2. **Never swallow `CancellationException`.** Both the repository and any nested operation must rethrow cancellation instead of converting it to a generic exception.
3. **Encode and decode stored JSON through `runCatching`.** Persisted preferences and backup content may contain invalid or future-format strings; always capture failures around serialisation rather than letting them crash normal app startup.
4. **Keep backward-compatible defaults.** New `@Serializable` fields, migration keys, and DataStore values must have sensible defaults so older or partially written data does not fail import or first load.
5. **Do not reference production endpoints in automated tests.** Use local `MockWebServer` or Robolectric DataStore directories; production endpoints belong only in production constants or behind non-test code paths.

### Network Endpoint Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Declare the request in the Retrofit interface with a stable query or path contract. | `RadioBrowserService.kt` | New property in `RadioBrowserClientTest` verifying method, path, parameters, User-Agent, and model decoding. | `./gradlew testDebugUnitTest` |
| 2 | Decide whether the endpoint needs mirror fallback. If it does, expose it from `RadioRepository` through `withFallback`; otherwise keep it narrow. | `RadioRepository.kt` | Verify success, mirror move, cancellation rethrow, and any additional sorting/cleaning. | `./gradlew testDebugUnitTest` |
| 3 | Wire the repository function to the caller. | Any `ui` or `data` consumer | Instrumentation test if the screen or hub lists become reachable. | `./gradlew connectedDebugAndroidTest` |

Cross-reference: [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76), [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136).

### Mirror Server Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Append the new hostname to the mirror list in the network client. | `RadioBrowserClient.kt` | Keep every existing mirror test; add a mock response and confirm identical decoding. | `./gradlew testDebugUnitTest` |
| 2 | Confirm the repository still reaches the last mirror when earlier mirrors fail. | `RadioRepository.kt` | Add a `FakeService` for the new mirror index or extend the existing two-mirror arrangement. | `./gradlew testDebugUnitTest` |
| 3 | Confirm 4xx still fails fast and cancellation still short-circuits every mirror. | Same repository and client files | Extend the cancellation and client-error tests. | `./gradlew testDebugUnitTest` |

Cross-reference: [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58), [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122).

### Screen or Navigation Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Create the Compose screen and string resources. | `ui/screens/` and `res/values/strings.xml` | Add text assertions if the destination appears in bottom-bar or hub coverage. | `./gradlew connectedDebugAndroidTest` |
| 2 | Register the route and update navigation. | `ui/NetRadioApp.kt` and navigation entry points | If the route changes visible destinations, update `bottomBarShowsEveryDestination` or add a specific assertion. | `./gradlew connectedDebugAndroidTest` |
| 3 | Verify labels survive rotation and reachability without leaving empty screens. | Same screen files | No extra automated snapshot exists; include this in the manual rotation pass. | Manual verification |

Cross-reference: [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76), [README.md:1-79](file://README.md#L1-L79).

### Persisted Field Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Add a key, default value, getter, setter, and migration guard if the schema changes. | `store/*Store*.kt` | Assert default, write/read identity, toggling behaviour, and legacy migration where applicable. | `./gradlew testDebugUnitTest` |
| 2 | Add a Robolectric DataStore file per test run so previous runs cannot corrupt results. | Test setup only | Follow the existing temporary-`preferences_pb` pattern. | `./gradlew testDebugUnitTest` |
| 3 | Expose the value to the UI and theme layer. | `ui/` and `ui/theme/` | Include one UI assertion or manual check depending on visibility. | `./gradlew connectedDebugAndroidTest` or manual |

Cross-reference: [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97).

### Backup and Import Token Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Add the field to the exported model with a default. | `UserDataBackup.kt` | Export now includes the field; import ignores, merges, or applies it depending on intent. | `./gradlew testDebugUnitTest` |
| 2 | Preserve unknown fields and reject unreadable content explicitly. | Backup JSON creation and decode calls | Add malformed-string and valid-non-duplicate tests. | `./gradlew testDebugUnitTest` |
| 3 | Confirm existing lists, favourites and recents remain untouched when importing. | Existing merge logic | Duplicate-list and duplicate-favourite tests must still pass. | `./gradlew testDebugUnitTest` |

Cross-reference: [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73), [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123).

### Theme Token Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Store a new boolean or colour token with a default and setters. | `store/SettingsStore.kt` | Default, persistence, and toggle test. | `./gradlew testDebugUnitTest` |
| 2 | Read the token inside the theme provider used by Compose. | `ui/theme/Theme.kt` | If the token affects rendered colours, assert visual outcome or complete the manual theme pass. | `./gradlew connectedDebugAndroidTest` or manual |
| 3 | Record survival across restart as manual verification. | No file change | Include theme survival in the before-release checklist. | Manual verification |

Cross-reference: [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97).

### Modularisation Step Extension
| Step | Action | Files to edit | Test addition | Gradle command |
|---|---|---|---|---|
| 1 | Move the chosen code into a Gradle module declared in the root settings file. | `settings.gradle.kts`, `app/build.gradle.kts`, module build files | Ensure every current import still compiles; do not rename public APIs first. | `./gradlew assembleDebug` then `./gradlew testDebugUnitTest` |
| 2 | Keep calling sites unchanged if possible. | Module consumers | Existing unit tests must remain green on the JVM. | `./gradlew testDebugUnitTest` |
| 3 | Re-run instrumentation tests so navigation and activity startup are validated. | Module entry points | Only re-run if module movement touched launch order or package names. | `./gradlew connectedDebugAndroidTest` |

Cross-reference: [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19), [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116).

### Cross-Workflow Master Checklist
| Workflow type | Must touch implementation | Must update test | Must verify with command | Release gate |
|---|---|---|---|---|
| New network endpoint | `RadioBrowserService.kt`, possibly `RadioRepository.kt` | Client or repository test | `./gradlew testDebugUnitTest` | Yes |
| New mirror | `RadioBrowserClient.kt` | Repository mirror test | `./gradlew testDebugUnitTest` | Yes |
| New screen | `ui/screens/`, navigation, strings | UI assertion or new `androidTest` class | `./gradlew connectedDebugAndroidTest` | Yes |
| New persisted field | DataStore helper class | Local Robolectric test | `./gradlew testDebugUnitTest` | Yes |
| New theme token | Store + theme provider | Store test, optional UI/manual theme check | `./gradlew testDebugUnitTest` plus manual | Yes |
| Backup shape change | `UserDataBackup.kt` | Round-trip and malformed-import tests | `./gradlew testDebugUnitTest` | Yes |
| Modularity change | Gradle files and import statements | Existing suite, plus assemble | `./gradlew assembleDebug` and `./gradlew testDebugUnitTest` | Yes |

## Dependency Analysis
The single `app` module registers itself through the root settings file. Its build script enables Compose, serialization, test resources, Android JUnit runner, Robolectric, MockWebServer, and the DataStore and navigation dependencies required by the extension types above.

```mermaid
graph LR
    Root["settings.gradle.kts"] --> App["app module"]
    AppGradle["app/build.gradle.kts"] --> Retrofit["Retrofit + Kotlinx Serialization Converter"]
    AppGradle --> DataStore["DataStore Preferences"]
    AppGradle --> Compose["Compose + Navigation Compose"]
    AppGradle --> TestJvm["JUnit + Coroutines Test + Robolectric"]
    AppGradle --> TestDevice["AndroidX Test + Compose UI Test"]
    Retrofit --> Repo["RadioRepository"]
    DataStore --> Store["Store and Backup classes"]
    Compose --> Screens["UI Screens"]
    TestJvm --> UnitTests["JVM test classes"]
    TestDevice --> DeviceTests["Instrumentation tests"]
```

**Diagram sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

**Section sources**
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

## Performance Considerations
- Reuse Retrofit instances per base URL; the existing mirror cache already avoids recreating OkHttp clients repeatedly.
- Keep repository operations off the main thread and avoid blocking I/O during screen composition.
- Prefer small pagination limits for discovery screens and rely on existing caching semantics for repeated visits.
- Do not expand DataStore snapshots unnecessarily; read only the flows used by the current screen.
- Mirror retries should remain bounded by the mirror list length; adding many mirrors increases worst-case startup latency if every upstream is unreachable.

## Troubleshooting Guide

| Symptom | Likely cause | What to check | Where the code or documentation points |
|---|---|---|---|
| Test fails only offline | A production API was called instead of the mock or stubbed repository. | Verify `MockWebServer`, fake services, and Robolectric DataStore usage. | [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48), [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122), [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47) |
| Migration overwrote existing data | Import replaced rather than merged stored state, or a non-default DataStore key caused reset. | Confirm import unions for favourites, recents, and custom lists and that existing IDs survive. | [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73), [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123) |
| New screen has no title | The destination is registered but its label is not asserted, or the screen is not on the bottom-bar list. | Compare the destination name against `bottomBarShowsEveryDestination` and hub-link assertions. | [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76) |
| Cancellation silently stops retry | Cancellation became a generic caught exception. | Look for broad catch blocks replacing `CancellationException` with another error type. | [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136), [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122) |
| UI test hangs on MIUI | Background-start app-op or notification permission missing for the instrumented process. | Confirm granted permissions and `appops` allow rule inside the test rules chain. | [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76), [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47) |
| Backup import crashes on old format | Stored JSON lacks a newer field or is malformed. | Wrap deserialization in `runCatching` and ensure unknown fields are ignored with a backward-compatible default. | [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73), [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123) |

**Section sources**
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)
- [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Conclusion
Use this checklist whenever you add anything that touches mirrors, storage, serialisation, routes, or module boundaries. The fastest path to a passing change is: implement against the existing interfaces, add the smallest failing test, wire the caller, run the appropriate Gradle command, and complete the manual release pass. Keep mirrors and cancellation contracts unchanged unless a dedicated failure test explains why the old behaviour is no longer correct.

## Appendices

### Exact Commands
- Run JVM unit tests: `./gradlew testDebugUnitTest`
- Run instrumented UI tests: `./gradlew connectedDebugAndroidTest`
- Build the debug APK: `./gradlew assembleDebug`
- Run one JVM test class: replace `testDebugUnitTest` with the fully qualified test class using Gradle's `-P` test filter or run the class from Android Studio. Example shape: `./gradlew -Dtests="com.netradio.app.store.SettingsStoreTest" testDebugUnitTest`
- Run one instrumented test class: append the test selector to the connected test task, for example `./gradlew connectedDebugAndroidTest -P android.testInstrumentationRunnerArguments.class=com.netradio.app.NetRadioUiTest#bottomBarShowsEveryDestination`

### Release Validation Summary
The release validation pass follows the structure of section 3 of the project testing document: cold start, browse, playback, favourites/lists, backup/import, theme, and rotation. Playback, notifications, and the system file picker require a physical device; the remaining automated levels cover mirror fallback, store behaviour, backup round trips, and navigation layout. Contributors should treat the manual seven-step sequence as a pre-release requirement even when all automated tests pass.

[No sources needed since this section summarises existing documented behaviour without analysing new code]

### Minimal Commit Message Convention
Format the subject with the affected workflow and include one test or verification sentence.

- Scope options: `network`, `mirror`, `screen`, `storage`, `backup`, `theme`, `module`
- Subject template: `feature(network): add tag-path fallback`
- Body should contain: the production files touched, the test class updated, the Gradle command executed, and the manual check if the change is not fully automated.
- Avoid vague verbs like `update` or `fix`; name the endpoint, store key, screen, or mirror instead.

### Frequently Asked Questions

**Q: My test fails only when offline or without a device.**
A: The failure usually means production networking reached the real API, Robolectric could not find generated Android resources, or the test did not create an isolated DataStore file. Add or extend `RadioBrowserClientTest` or `RadioRepositoryTest` with `MockWebServer`, and follow the Robolectric setup used by `SettingsStoreTest` and `UserDataBackupTest`. See [docs/TESTING.md](file://docs/TESTING.md).

**Q: My migration overwrote existing data instead of merging it.**
A: Import must add missing items, keep existing favourites, retain existing recents within the cap, merge or create lists, and apply a theme only when present. Validate the result by asserting both the import counts and the final stored collections, as done in `UserDataBackupTest`. See [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt) and [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt).

**Q: The new screen has no title.**
A: Confirm the destination label exists in strings, that the bottom bar asserts every destination, and that the Stations hub lists the new section if it belongs there. If the label is intentionally hidden or conditional, record why and test the alternative visual outcome. See [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt).

**Q: Which changes need a physical device?**
A: Changes to playback, notifications, the file picker, and confirmed runtime theme colour behaviour should be validated manually on a device because ExoPlayer and foreground services behave unrealistically under ordinary automation. Everything else — network models, repository fallback, store defaults, backup shapes, and navigation layout — can be verified with the Gradle commands listed above. See [docs/TESTING.md](file://docs/TESTING.md).

**Section sources**
- [RadioBrowserClientTest.kt:1-48](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L1-L48)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [SettingsStoreTest.kt:1-97](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L1-L97)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47)