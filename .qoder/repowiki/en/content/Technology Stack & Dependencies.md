# Technology Stack & Dependencies

<cite>
**Referenced Files in This Document**
- [settings.gradle.kts](file://settings.gradle.kts)
- [build.gradle.kts](file://build.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [gradle.properties](file://gradle.properties)
- [gradle/wrapper/gradle-wrapper.properties](file://gradle/wrapper/gradle-wrapper.properties)
- [README.md](file://README.md)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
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
This document is a complete technology stack and dependency reference for NetRadio. It records the exact Kotlin, Android Gradle Plugin, toolchain, SDK levels, repository policy, runtime libraries, test dependencies, daemon settings, and version compatibility constraints used by the application module. It also provides actionable guidance on updating versions without breaking the Compose compiler, media stack, or test suites.

## Project Structure
NetRadio is a single-module Android project named `app`. Build configuration lives in the root `build.gradle.kts` and `settings.gradle.kts`, while application-level plugins, SDK options, and dependencies are declared in `app/build.gradle.kts`. Runtime Java and Kotlin targets come from Gradle properties and the app module configuration. Repository access is centralized under `dependencyResolutionManagement` with a failure mode that forbids per-project repositories.

```mermaid
graph TB
    RootBuild["Root build.gradle.kts"]
    Settings["settings.gradle.kts"]
    AppBuild["app/build.gradle.kts"]
    GradleProps["gradle.properties"]
    Wrapper["gradle/wrapper/gradle-wrapper.properties"]

    RootBuild --> AppBuild
    Settings --> RootBuild
    Settings --> AppBuild
    GradleProps --> AppBuild
    Wrapper --> Settings
```

**Diagram sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [gradle.properties:1-4](file://gradle.properties#L1-L4)
- [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)

**Section sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

## Core Components
The app layering splits networking, streaming, persistence, UI, and playback into distinct concerns. The following table summarizes the main components along with where they declare or consume their dependencies.

| Component | Responsibility | Declares Or Uses These Dependencies |
|---|---|---|
| Data client | HTTP calls to radio-browser and mirror failover | Retrofit 2.9.0, `retrofit2-kotlinx-serialization-converter` 1.0.0, kotlinx-serialization-json 1.6.3, OkHttp logging interceptor 4.12.0 |
| Player manager | ExoPlayer lifecycle, queue handling, state flows, service start | Media3 ExoPlayer 1.3.1, kotlinx-coroutines-android 1.7.3 |
| Playback service | Foreground service and notification through Media3 | Media3 ExoPlayer 1.3.1, Media3 UI `PlayerNotificationManager` 1.3.1 |
| DataStore store | User preferences and JSON backup payload | `datastore-preferences` 1.0.0, kotlinx-serialization-json 1.6.3 |
| UI screen layers | Navigation, Material 3 UI, Coil images | `navigation-compose` 2.7.7, Compose BOM 2024.02.00, Coil Compose 2.5.0 |

**Section sources**
- [app/build.gradle.kts:90-116](file://app/build.gradle.kts#L90-L116)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Architecture Overview
The build-time and run-time architecture is coordinated across three Gradle files:

- Root build script registers AGP 8.13.2, Kotlin 1.9.22, and the serialization plugin.
- App build script enables Compose, pins Compose compiler extension 1.5.10, sets compile options to Java 17, and lists every runtime and test dependency.
- Settings script restricts repositories to `google()` and `mavenCentral()`, fails if a subproject defines its own repository block, and includes only the `:app` module.

```mermaid
flowchart TD
    RootPlugins["Root plugins:<br/>com.android.application 8.13.2<br/>Kotlin 1.9.22<br/>Kotlin serialization plugin 1.9.22"]
    AppPlugins["App plugins:<br/>AGP + Kotlin + serialization applied<br/>Compose enabled"]
    CompileOptions["Compile options:<br/>Java 17 source and target<br/>Kotlin JVM target 17"]
    Repos["Repository policy:<br/>google()<br/>mavenCentral()<br/>FAIL_ON_PROJECT_REPOS"]
    Runtimes["Runtime dependencies:<br/>Media3, Navigation Compose,<br/>Retrofit, OkHttp, DataStore, Coil"]

    RootPlugins --> AppPlugins
    AppPlugins --> CompileOptions
    Repos --> AppPlugins
    AppPlugins --> Runtimes
```

**Diagram sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [app/build.gradle.kts:6-88](file://app/build.gradle.kts#L6-L88)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

## Detailed Component Analysis

### Kotlin, Toolchain, and AGP Configuration
- Kotlin language and plugin version is `1.9.22`.
- AGP is `8.13.2` via `com.android.application`.
- `org.jetbrains.kotlin.android` 1.9.22 and `org.jetbrains.kotlin.plugin.serialization` 1.9.22 are registered in the root build file and applied in the app module.
- Source and target Java compatibility are pinned to `JAVA_17`.
- Kotlin JVM target is `17`.
- Compose compiler extension is `1.5.10`.

| Setting | Value | Declared In | Purpose |
|---|---|---|---|
| Kotlin | 1.9.22 | [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7) | Language compiler and Android plugin alignment |
| AGP | 8.13.2 | [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7) | Android compilation and packaging pipeline |
| Serialization plugin | 1.9.22 | [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7) | Adds kotlinx.serialization compilation support |
| `compileOptions.sourceCompatibility` | `JAVA_17` | [app/build.gradle.kts:60-64](file://app/build.gradle.kts#L60-L64) | Matches JDK required by AGP 8.x |
| `kotlinOptions.jvmTarget` | `17` | [app/build.gradle.kts:65-67](file://app/build.gradle.kts#L65-L67) | Emits bytecode compatible with Java 17 class metadata |
| Compose compiler extension | `1.5.10` | [app/build.gradle.kts:71-73](file://app/build.gradle.kts#L71-L73) | Paired with Kotlin 1.9.22 for Compose builds |
| `minSdk` | `24` | [app/build.gradle.kts:15-22](file://app/build.gradle.kts#L15-L22) | Supports Android 7.0 and later devices |
| `targetSdk` | `34` | [app/build.gradle.kts:15-22](file://app/build.gradle.kts#L15-L22) | Targets platform behavior and APIs up to Android 14 |

**Section sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [app/build.gradle.kts:6-88](file://app/build.gradle.kts#L6-L88)

### Runtime Libraries
| Package | Version | Purpose | Declared In |
|---|---:|---|---|
| `androidx.media3:media3-exoplayer` | 1.3.1 | Core ExoPlayer stream playback | [app/build.gradle.kts:100-101](file://app/build.gradle.kts#L100-L101) |
| `androidx.media3:media3-exoplayer-hls` | 1.3.1 | HLS playlist support for internet streams | [app/build.gradle.kts:100-101](file://app/build.gradle.kts#L100-L101) |
| `androidx.media3:media3-ui` | 1.3.1 | Includes `PlayerNotificationManager` for playback notifications | [app/build.gradle.kts:105-105](file://app/build.gradle.kts#L105-L105) |
| `androidx.navigation:navigation-compose` | 2.7.7 | Compose navigation graph routing | [app/build.gradle.kts:96-96](file://app/build.gradle.kts#L96-L96) |
| `androidx.compose.material3:material3` | Managed by BOM 2024.02.00 | Material 3 design system for Compose UI | [app/build.gradle.kts:90-90](file://app/build.gradle.kts#L90-L90) |
| Compose BOM | 2024.02.00 | Platform dependency alignment for all Compose modules | [app/build.gradle.kts:90-90](file://app/build.gradle.kts#L90-L90) |
| `androidx.datastore:datastore-preferences` | 1.0.0 | Type-safe preference storage for user settings | [app/build.gradle.kts:108-108](file://app/build.gradle.kts#L108-L108) |
| `com.squareup.retrofit2:retrofit` | 2.9.0 | Declarative HTTP client for the directory API | [app/build.gradle.kts:98-98](file://app/build.gradle.kts#L98-L98) |
| `com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter` | 1.0.0 | Converts responses to kotlinx.serialization data classes | [app/build.gradle.kts:99-99](file://app/build.gradle.kts#L99-L99) |
| `com.squareup.okhttp3:logging-interceptor` | 4.12.0 | Network request and response logging | [app/build.gradle.kts:100-100](file://app/build.gradle.kts#L100-L100) |
| `io.coil-kt:coil-compose` | 2.5.0 | Asynchronous image loading for Compose screens | [app/build.gradle.kts:103-103](file://app/build.gradle.kts#L103-L103) |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.7.3 | Dispatchers, flows, and coroutine integration | [app/build.gradle.kts:97-97](file://app/build.gradle.kts#L97-L97) |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | 1.6.3 | JSON parsing for datastore payloads | [app/build.gradle.kts:107-107](file://app/build.gradle.kts#L107-L107) |

#### Media3 Usage in Playback
`PlaybackService` constructs `PlayerNotificationManager`, binds it to an ExoPlayer instance obtained from `PlayerManager`, and keeps the foreground service alive until playback reaches `STATE_IDLE`. This confirms that Media3 UI 1.3.1 is the correct version providing `PlayerNotificationManager`.

```mermaid
sequenceDiagram
    participant Service as "PlaybackService"
    participant Manager as "PlayerManager"
    participant ExoPlayer as "ExoPlayer 1.3.1"
    participant Notification as "PlayerNotificationManager"

    Service->>Manager: getOrCreatePlayer(context)
    Manager-->>Service: ExoPlayer instance
    Service->>ExoPlayer: addListener(idle listener)
    Service->>Notification: build with channelId and description adapter
    Notification->>ExoPlayer: setPlayer
    Service->>Service: startForeground
    ExoPlayer-->>Service: STATE_IDLE when playback ends
    Service->>Service: stopForeground and stopSelf
```

**Diagram sources**
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)
- [PlayerManager.kt:40-56](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L40-L56)

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [app/build.gradle.kts:90-116](file://app/build.gradle.kts#L90-L116)

### Test-Only Dependencies
| Package | Version | Purpose | Declared In |
|---|---:|---|---|
| `junit:junit` | 4.13.2 | JVM unit testing framework | [app/build.gradle.kts:112-112](file://app/build.gradle.kts#L112-L112) |
| `org.robolectric:robolectric` | 4.11.1 | Runs Android unit tests on the JVM | [app/build.gradle.kts:114-114](file://app/build.gradle.kts#L114-L114) |
| `com.squareup.okhttp3:mockwebserver` | 4.12.0 | Fake HTTP server for network tests | [app/build.gradle.kts:116-116](file://app/build.gradle.kts#L116-L116) |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | 1.7.3 | Test helpers for coroutines and flows | [app/build.gradle.kts:113-113](file://app/build.gradle.kts#L113-L113) |

These dependencies apply only to `testImplementation`, so they do not become part of release runtime behavior.

**Section sources**
- [app/build.gradle.kts:112-116](file://app/build.gradle.kts#L112-L116)

### Plugin Registry
The root `build.gradle.kts` declares the Android application plugin, the Kotlin Android plugin, and the Kotlin serialization plugin using explicit versions before applying them in the app module. This registry centralizes Gradle tool versions outside of per-module blocks.

| Plugin | Version | Location |
|---|---:|---|
| `com.android.application` | 8.13.2 | [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7) |
| `org.jetbrains.kotlin.android` | 1.9.22 | [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7) |
| `org.jetbrains.kotlin.plugin.serialization` | 1.9.22 | [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7) |

**Section sources**
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)

### Repository Policy
Repository definitions are restricted to a global block. `FAIL_ON_PROJECT_REPOS` prevents any included module from declaring additional repositories, which makes dependency resolution auditable and reproducible.

| Setting | Value | File And Scope | Reason |
|---|---|---|---|
| `pluginManagement.repositories` | `google()`, `mavenCentral()`, `gradlePluginPortal()` | [settings.gradle.kts:1-5](file://settings.gradle.kts#L1-L5) | Resolves plugins centrally |
| `dependencyResolutionManagement.repositoriesMode` | `FAIL_ON_PROJECT_REPOS` | [settings.gradle.kts:10-13](file://settings.gradle.kts#L10-L13) | Disallows per-module repositories |
| Global repositories | `google()`, `mavenCentral()` | [settings.gradle.kts:10-13](file://settings.gradle.kts#L10-L13) | Centralizes artifact sources |

**Section sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

### AndroidX and Jetifier Flags
- `android.useAndroidX=true` is present, enabling the AndroidX ecosystem.
- `android.enableJetifier=true` is present; the objective mentions the `false` form as an alternative option, but this repository configures `true`. Because modern libraries published after AndroidX migration can be shipped as AndroidX artifacts, setting this to `false` may require verifying each affected library before switching.

| Flag | Value | Declared In |
|---|---:|---|
| `android.useAndroidX` | `true` | [gradle.properties:1-4](file://gradle.properties#L1-L4) |
| `android.enableJetifier` | `true` | [gradle.properties:1-4](file://gradle.properties#L1-L4) |
| `org.gradle.jvmargs` | `-Xmx8g -Dfile.encoding=UTF-8` | [gradle.properties:1-4](file://gradle.properties#L1-L4) |

**Section sources**
- [gradle.properties:1-4](file://gradle.properties#L1-L4)

### Compatibility Matrix
| Constraint | Requirement | Evidence |
|---|---|---|
| JDK for AGP 8.13.2 | Java 17 | AGP 8.13.2 requires JDK 17; compiled with `JAVA_17` and Kotlin `jvmTarget = "17"` | [app/build.gradle.kts:60-67](file://app/build.gradle.kts#L60-L67) |
| Compose compiler | Kotlin 1.9.22 ↔ Compose extension 1.5.10 | Bumped together when upgrading either side | [app/build.gradle.kts:71-73](file://app/build.gradle.kts#L71-L73) |
| Navigation Compose | 2.7.7 must align with selected Kotlin and AndroidX | Pinned explicitly alongside other AndroidX entries | [app/build.gradle.kts:96-96](file://app/build.gradle.kts#L96-L96) |
| Media3 for notifications | 1.3.1 supplies `PlayerNotificationManager` used in `PlaybackService` | Direct import and usage inside the service | [PlaybackService.kt:8-22](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L8-L22) |
| Stream types | ExoPlayer plus HLS module needed for HLS playlists | Both Media3 modules are listed together | [app/build.gradle.kts:100-101](file://app/build.gradle.kts#L100-L101) |

### Version Update Checklist
1. Pin every version explicitly. Do not rely on transitive defaults.
2. When bumping Compose dependencies, update both `compose-bom` and `kotlinCompilerExtensionVersion`, then revalidate.
3. Keep Navigation Compose aligned with the selected Kotlin and AndroidX platform versions.
4. Verify Media3 ExoPlayer and Media3 UI versions match before changing playback behavior.
5. Run `testDebugUnitTest` first to validate JVM behavior such as Retrofit, DataStore, and Robolectric integration.
6. Run `connectedDebugAndroidTest` against a device or emulator to validate Compose UI and instrumented behavior.
7. Confirm Gradle still resolves artifacts from `google()` and `mavenCentral()` under `FAIL_ON_PROJECT_REPOS`.

[No sources needed since this section provides general upgrade procedure]

### Gradle Distribution
The wrapper points at Gradle milestone distribution `9.0-milestone-1-bin.zip`. Although the primary objective focuses on AGP, Kotlin, SDK levels, and dependencies, the Gradle version should be treated as part of the environment budget because it participates in compilation, dependency resolution, and task execution.

| Item | Value | File |
|---|---|---|
| Gradle distribution URL | `https\://services.gradle.org/distributions/gradle-9.0-milestone-1-bin.zip` | [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7) |
| Wrapper timeout | 10000 ms | [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7) |
| Wrapper validation | Enabled | [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7) |

**Section sources**
- [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)

## Dependency Analysis
All production dependencies flow from the app module declaration. There are no separate feature modules, so the dependency tree starts from `app/build.gradle.kts`, is constrained by the root plugin registry, and is enforced by the global repository policy.

```mermaid
graph LR
    App["app/build.gradle.kts"]
    Plugins["Root build.gradle.kts<br/>AGP 8.13.2, Kotlin 1.9.22"]
    Policy["settings.gradle.kts<br/>google(), mavenCentral()<br/>FAIL_ON_PROJECT_REPOS"]
    Runtime["Runtime libraries<br/>Media3, Navigation Compose,<br/>Retrofit, OkHttp, DataStore, Coil, Coroutines, Serialization"]
    Tests["Test dependencies<br/>JUnit 4.13.2, Robolectric 4.11.1,<br/>MockWebServer 4.12.0"]

    Plugins --> App
    Policy --> App
    App --> Runtime
    App --> Tests
```

**Diagram sources**
- [app/build.gradle.kts:90-116](file://app/build.gradle.kts#L90-L116)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

**Section sources**
- [app/build.gradle.kts:90-116](file://app/build.gradle.kts#L90-L116)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

## Performance Considerations
- Allocate sufficient Gradle heap memory to avoid slow builds and out-of-memory failures; the repository uses `-Xmx8g`.
- Keep `minSdk` 24 and `targetSdk` 34 aligned with the platform APIs consumed by Compose, Media3, and Lifecycle.
- Avoid unnecessary debug tools in release configurations; `ui-tooling` is already scoped under `debugImplementation`.
- Prefer stable releases of Media3, Retrofit, and OkHttp to keep binary size predictable.
- Validate performance through local unit tests before adding instrumentation tests.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their configuration roots:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Build fails with Java version error | `sourceCompatibility`, `targetCompatibility`, or `jvmTarget` does not equal `17` | Align all three values with AGP 8.13.2 requirements | [app/build.gradle.kts:60-67](file://app/build.gradle.kts#L60-L67) |
| Compose compilation fails after Kotlin upgrade | Mismatch between Kotlin and `kotlinCompilerExtensionVersion` | Sync to Compose compiler 1.5.10 when running Kotlin 1.9.22 | [app/build.gradle.kts:71-73](file://app/build.gradle.kts#L71-L73) |
| Missing `PlayerNotificationManager` class | Media3 UI package missing or version mismatch | Add or pin `androidx.media3:media3-ui:1.3.1` | [app/build.gradle.kts:105-105](file://app/build.gradle.kts#L105-L105) |
| `FAILURE` during dependency resolution | Per-module repository block found despite `FAIL_ON_PROJECT_REPOS` | Move repositories to `settings.gradle.kts` | [settings.gradle.kts:10-13](file://settings.gradle.kts#L10-L13) |
| Unit tests fail due to Robolectric or MockWebServer | Test-only dependencies missing | Add JUnit 4.13.2, Robolectric 4.11.1, and MockWebServer 4.12.0 | [app/build.gradle.kts:112-116](file://app/build.gradle.kts#L112-L116) |
| Gradle process runs out of memory | Daemon heap smaller than build complexity | Retain `-Xmx8g` in `org.gradle.jvmargs` | [gradle.properties:1-4](file://gradle.properties#L1-L4) |

**Section sources**
- [app/build.gradle.kts:60-88](file://app/build.gradle.kts#L60-L88)
- [app/build.gradle.kts:90-116](file://app/build.gradle.kts#L90-L116)
- [settings.gradle.kts:10-13](file://settings.gradle.kts#L10-L13)
- [gradle.properties:1-4](file://gradle.properties#L1-L4)

## Conclusion
NetRadio’s technology stack centers on AGP 8.13.2, Kotlin 1.9.22, Compose with Material 3, Media3 1.3.1 for ExoPlayer streaming, Retrofit with kotlinx.serialization for networking, DataStore Preferences for persistence, and Compose UI driven by Navigation Compose 2.7.7. The project enforces strict repository control through `FAIL_ON_PROJECT_REPOS`, pins runtime and test versions explicitly, and relies on Compose BOM 2024.02.00 for consistent Compose alignment. Maintain these constraints during upgrades: keep Java 17, pair Kotlin with the correct Compose compiler extension, bump BOMs as units, and validate changes through `testDebugUnitTest` followed by `connectedDebugAndroidTest`. To audit unused or transitive dependencies, inspect the Gradle dependency tree for the debug and release variants, remove unused `implementation` declarations, verify transitive pulls from BOM-managed artifacts, and rerun both unit and instrumentation test suites after every change.

[No sources needed since this section summarizes without analyzing specific files]