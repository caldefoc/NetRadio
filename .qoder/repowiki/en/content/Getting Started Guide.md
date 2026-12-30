# Getting Started Guide

<cite>
**Referenced Files in This Document **
- [README.md](file://README.md)
- [settings.gradle.kts](file://settings.gradle.kts)
- [build.gradle.kts](file://build.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [gradle.properties](file://gradle.properties)
- [gradle/wrapper/gradle-wrapper.properties](file://gradle/wrapper/gradle-wrapper.properties)
- [gradle/gradle-daemon-jvm.properties](file://gradle/gradle-daemon-jvm.properties)
- [.gitignore](file://.gitignore)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [docs/TESTING.md](file://docs/TESTING.md)
</cite>

## Table of Contents

1. [Introduction](#introduction)
2. [Prerequisites](#prerequisites)
3. [Repository Setup](#repository-setup)
4. [Building the App](#building-the-app)
5. [Debug vs Release Builds](#debug-vs-release-builds)
6. [First Run Notes](#first-run-notes)
7. [Testing Commands](#testing-commands)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)

## Introduction

NetRadio is an internet radio application for Android that lets you browse tens of thousands of stations through the `radio-browser.info` directory, keep favourites and custom lists, play streams in the background, and export your data. It targets a single module with four clear responsibilities — `data/` talks to the directory, `store/` owns persisted state, `player/` and `playback/` own playback, and `ui/` renders the interface.

This getting started guide walks a new contributor through installing everything needed, cloning the repository, resolving dependencies, building debug and release variants, running tests, and launching the app for the first time. Refer to the repository's own ["Getting started" section in `README.md`](file://README.md) and the "Testing" section there rather than reading duplicate build steps here; this document focuses on environment setup, build semantics, release signing, first-run behaviour, and troubleshooting failures specific to a brand-new machine.

## Prerequisites

Before cloning anything, confirm the following tooling is available on your machine. NetRadio uses Kotlin DSL Gradle configuration, Android Gradle Plugin 8.13.2, Kotlin 1.9.22, compile SDK/target SDK 34, minimum API level 24, and Java 17 source and target compatibility.

| Requirement | Why it matters | Where it is declared or used |
|---|---|---|
| Android Studio Ladybug or later | Provides a compatible AGP 8.x, layout previewers, Compose compiler tooling, and an updated SDK manager UI. | Stated in the project's getting-started instructions |
| JDK 17 installed on the machine | `minCompileSdk`, `targetCompatibility`, and `jvmTarget` are all pinned to 17 in the application build script. | Declared in `app/build.gradle.kts` |
| `org.gradle.java.installations.paths` configured if JDK 17 is not auto-detected | AGP 8 requires Java 17 but may not find it automatically; point it at the JDK 17 installation location instead. | Not added by default — set per installation as described below |
| Android SDK with API level 34 platform, build tools, and platform tools | Required to compile against `compileSdk 34` and run tests or install artifacts on emulators/devices. | Used implicitly by Gradle during compilation |
| Emulator or physical device running Android 7.0 (API 24) or newer | `minSdk = 24`; instrumented tests and real playback cannot run on lower versions. | Declared in `app/build.gradle.kts` |
| Stable internet connection | Gradle must download the distribution, plugins, and every runtime dependency from Google and Maven Central. | Declared in `settings.gradle.kts` |
| Git client | Cloning the repository and inspecting history. | Command-line or IDE-based workflow |

Because the project enables `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, no submodule or nested build can override repositories. Every dependency resolution path therefore flows through the top-level `google()`, `mavenCentral()`, and `gradlePluginPortal()` declarations, which makes firewall-related problems easy to isolate to network access alone.

A subtle detail: the Gradle daemon itself is supplied by the Foojay resolver convention (`org.gradle.toolchains.foojay-resolver-convention` version `1.0.0`) and ships with a JetBrains-managed JDK 21 toolchain entry in [`gradle/gradle-daemon-jvm.properties`](file://gradle/gradle-daemon-jvm.properties). That file controls the *daemon* toolchain, not the compiled application target. Compiling the application still uses Java 17 through `sourceCompatibility` and `kotlinOptions.jvmTarget`.

**Section sources**
- [app/build.gradle.kts:13-96](file://app/build.gradle.kts#L13-L96)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [gradle/gradle-daemon-jvm.properties:1-13](file://gradle/gradle-daemon-jvm.properties#L1-L13)

## Repository Setup

Clone the repository into a fresh directory, then open it as a Gradle/Kotlin project so Android Studio can read the Kotlin build scripts and resolve the AGP/Kotlin plugins.

```bash
git clone https://github.com/caldefoc/NetRadio.git
cd NetRadio
./gradlew --version
```

Running `--version` first forces wrapper bootstrap, resolves the pinned Gradle distribution URL, and downloads the first cache layer without triggering a full build. You will see the wrapper properties in [`gradle/wrapper/gradle-wrapper.properties`](file://gradle/wrapper/gradle-wrapper.properties); note that it currently points at a milestone distribution, so keep your local network stable for that initial fetch.

When the project opens, Android Studio will ask about configuring a JDK. Point it at the JDK 17 installation found earlier, because `app/build.gradle.kts` enforces `JavaVersion.VERSION_17` on both the source and target side and sets `kotlinOptions.jvmTarget = "17"`. If Android Studio cannot locate it automatically, add `org.gradle.java.installations.paths` to your Gradle user properties or configure the toolchain inside the IDE's **Gradle → Build, Execution, Deployment → Toolchains** preferences so that paths containing your JDK 17 home directories take priority over other detected toolchains.

Next, accept the SDK license agreements through Android Studio (**Tools → SDK Manager → SDK Tools → Show Package Details**) or from the command line; otherwise compilation under `compileSdk = 34` fails before any source is touched. After licenses are accepted, trigger a Gradle sync so the central repository declarations in [`settings.gradle.kts`](file://settings.gradle.kts) are evaluated:

- `pluginManagement { repositories { google(), mavenCentral(), gradlePluginPortal() } }` supplies the AGP and Kotlin plugins.
- `dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(), mavenCentral() } }` restricts downstream resolution to those two endpoints.
- `include(":app")` registers the only application module.

Because `FAIL_ON_PROJECT_REPOS` is active, Gradle refuses to silently fall back to `~/.m2`, `~/.ivy2`, or a `repositories` block hidden in a child script. Any missing artifact therefore fails loudly and immediately instead of downloading some arbitrary copy from an untracked location — an intentional safeguard for reproducible builds.

After a successful sync, the three most important tasks appear in the Gradle tool window: `assembleDebug`, `testDebugUnitTest`, and `connectedDebugAndroidTest`. Do not edit `local.properties` manually unless you intend to pin an SDK path explicitly; Android Studio writes its SDK reference there automatically.

```mermaid
flowchart TD
    A["Open NetRadio as a Gradle/Kotlin project"] --> B["Configure JDK 17 in IDE or via org.gradle.java.installations.paths"]
    B --> C{"SDK licenses accepted?"}
    C -->|"No"| D["Accept licenses through SDK manager"]
    D --> E["Trigger Gradle sync"]
    C -->|"Yes"| E["Trigger Gradle sync"]
    E --> F["Resolve plugins from pluginManagement"]
    F --> G["Resolve app dependencies from google() and mavenCentral()"]
    G --> H{"Any repo outside settings.gradle.kts?"}
    H -->|"Yes"| I["Build fails due to FAIL_ON_PROJECT_REPOS"]
    H -->|"No"| J["Sync complete — run assembleDebug"]
```

**Diagram sources **
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [app/build.gradle.kts:13-96](file://app/build.gradle.kts#L13-L96)

**Section sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)

## Building the App

There is one primary build for development and two testing-oriented tasks that complement it.

| Command | What it does | When to use it |
|---|---|---|
| `./gradlew assembleDebug` | Compiles Kotlin and Compose, processes resources, merges assets, and produces the unsigned debug APK under `app/build/outputs/apk/debug/`. | Everyday development, IDE-driven runs, ad-hoc debugging. No signing keys required. |
| `./gradlew testDebugUnitTest` | Compiles `src/test/java`, runs them on the host JVM using Robolectric, MockWebServer, JUnit 4, and `androidx.test.core-ktx`. | Validating logic changes without a device. |
| `./gradlew connectedDebugAndroidTest` | Compiles instrumentation tests, installs the debug build on a connected device or emulator, and executes the Compose UI tests. | Verifying navigation, branding, and settings screens end to end. |

The debug build is intentionally minimal: `defaultConfig` sets `applicationId = "com.caldefoc.netradio"`, `minSdk = 24`, `targetSdk = 34`, and `versionCode/versionName = 1`, while `buildTypes.debug.isDebuggable = true`. Nothing in `build.gradle.kts` signs the debug artifact, so you do not need a keystore. This is the variant you should select in Android Studio when pressing **Run**; the same variant is what `connectedDebugAndroidTest` installs, since the task name contains `Debug`.

Note that `buildFeatures.buildConfig = true` is enabled in `app/build.gradle.kts`, meaning a generated `BuildConfig` class becomes available to your source code during compilation. This does not change your public manifest, but remember not to treat generated code as authored source when adding imports.

For faster iteration between edits and runs, prefer `./gradlew :app:installDebug` after the initial assemble, or use the IDE's **Run** button, which reuses the resolved task graph.

```mermaid
flowchart TD
    A["Source and compose files"] --> B["Kotlin + Compose compilation"]
    B --> C["Resource processing and Manifest merging"]
    C --> D["Proguard rules loaded for release"]
    D --> E{"Variant"}
    E -->|"debug"| F["Debug APK signed by Android studio debug keystore"]
    E -->|"release"| G{"keystore.properties exists?"}
    G -->|"Yes"| H["Release APK signed with storeFile"]
    G -->|"No"| I["Unsigned release APK produced"]
```

**Diagram sources **
- [app/build.gradle.kts:13-96](file://app/build.gradle.kts#L13-L96)
- [.gitignore:1-10](file://.gitignore#L1-L10)

**Section sources**
- [app/build.gradle.kts:13-96](file://app/build.gradle.kts#L13-L96)
- [README.md:44-51](file://README.md#L44-L51)

## Debug vs Release Builds

The two variants differ mainly in signing, debuggability, and optimization. Understanding this distinction matters whenever a contributor adds a keystroke-heavy feature (navigation, backup/import) and wants to compare performance or verify release packaging.

| Aspect | Debug | Release |
|---|---|---|
| Signing | Automatic developer keystore created by the Android build system | Requires `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` |
| `isMinifyEnabled` | Inherited (false by default) | Explicitly `false` in `app/build.gradle.kts`; ProGuard rule files are still consumed |
| `proguardFiles` | Not applied | Applied, including `getDefaultProguardFile("proguard-android-optimize.txt")` and `proguard-rules.pro` |
| `isDebuggable` | `true` | Inherited default behavior |
| Output path | `app/build/outputs/apk/debug/` | `app/build/outputs/apk/release/` |
| Purpose | Development, profiling, and ad-hoc debugging | Signed distribution and publishing |

The release signing logic in `app/build.gradle.kts` creates a `release` signing configuration, reads `keystoreProperties` from a `rootProject.file("keystore.properties")`, and only assigns `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` when the loaded properties object is non-empty. If the file is absent, `keystoreProperties` stays empty and none of those four values are assigned; the task still completes, producing an *unsigned* APK at the expected release path. That design means `./gradlew assembleRelease` never blocks a contributor who forgot to create the property file — it simply warns by leaving an unreadable binary instead of failing hard.

The properties file is already covered by the root `.gitignore` entry `keystore.properties`, so credentials must never be committed directly. Keep the generated `.keystore` alongside it and ignore it too, as the `.gitignore` list confirms. If your machine has multiple key stores, match `keyAlias` exactly against the alias returned by `keytool -list -v -keystore <path>`; a mismatch surfaces as a signing-time error rather than a silent mis-sign.

Do not assume `isMinifyEnabled = false` in release means obfuscation is disabled entirely. ProGuard rules are still imported; if you add reflection-like calls to `player/` or `playback/`, add explicit keep rules or risk a runtime `NoSuchMethodError` in release-only scenarios.

```mermaid
flowchart TD
    A["assembleRelease"] --> B["Read keystore.properties from project root"]
    B --> C{"File exists and loaded?"}
    C -->|"Yes"| D["Populate storeFile, storePassword, keyAlias, keyPassword"]
    D --> E["Sign release APK with matching keystore"]
    C -->|"No"| F["Leave signing fields unset"]
    F --> G["Write unsigned APK to app/build/outputs/apk/release/"]
```

**Diagram sources **
- [app/build.gradle.kts:15-47](file://app/build.gradle.kts#L15-L47)
- [.gitignore:1-10](file://.gitignore#L1-L10)

**Section sources**
- [app/build.gradle.kts:15-47](file://app/build.gradle.kts#L15-L47)
- [.gitignore:1-10](file://.gitignore#L1-L10)
- [README.md:53-60](file://README.md#L53-L60)

## First Run Notes

After a successful `assembleDebug`, launch from the IDE or install the resulting APK. Three behaviors require attention on a fresh device.

1. **Notification permission appears on Android 13 and later.** The manifest requests `POST_NOTIFICATIONS`, so the runtime prompt fires on first launch. Until granted, foreground-media notifications from `PlaybackService` may fail to construct. Confirming the prompt is normal and expected; deny it only to reproduce the failure mode.
2. **Emulator media codecs may be unavailable.** Playback depends on Media3 ExoPlayer with HLS support, declared as dependencies. Some emulator AVD images ship without hardware codec libraries, causing playback to hang at the loading state even though the build succeeds. Prefer a Pixel-type image with system images that include media codecs, or a physical device, when validating stream start-up. Network connectivity also needs to be permitted by the AVD network profile.
3. **MIUI and Xiaomi app-ops cause instrumentation tests to hang.** Instrumented UI tests grant `android.permission.POST_NOTIFICATIONS` themselves and request MIUI's "start in background" app-op before launching the activity. Without it, MIUI silently rejects the activity start and the test runner waits indefinitely until a timeout occurs. Because the app-op resets on reinstall, the test handles the grant internally instead of requiring one-off manual configuration. Contributors should not assume this grant survives a clean OS restore.

Other practical notes for first run:

- The splash screen blends into the theme color defined in `res/values/themes.xml`, so a brief blank frame is intended rather than a crash.
- Location permissions (`ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`) are declared for geographically aware station browsing; they will prompt on Android 6+.
- Clear text traffic is allowed in the manifest through `usesCleartextTraffic="true"`, which is necessary because several radio directories serve unencrypted streams.
- Backup JSON files are written under the app's private storage; import and export round-trips are exercised by both automated tests and the manual pass.

If playback works in the app but the notification does not appear, check the following checklist rather than assuming a build problem: Android 13+ notification permission was denied, the device OEM background-execution policy blocks foreground services, audio focus failed before ExoPlayer obtained it, or the emulator AVD has no audio output route selected.

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [docs/TESTING.md:29-35](file://docs/TESTING.md#L29-L35)
- [README.md:61-68](file://README.md#L61-L68)

## Testing Commands

NetRadio exercises three levels of verification. The first two run through Gradle; the third is a short manual validation performed before publishing.

| Level | Command or action | Scope |
|---|---|---|
| Unit tests | `./gradlew testDebugUnitTest` | Runs on the host JVM. Mirror-fallback logic, network client encoding/decoding, DataStore-backed stores, and backup import/export round trips. |
| Instrumented tests | `./gradlew connectedDebugAndroidTest` | Runs Compose UI tests on a connected device or emulator after installing the debug build. |
| Manual pass | Device or emulator walkthrough | Playback, notifications, file picker, rotation, and theme persistence. See `docs/TESTING.md` for the seven-step procedure. |

The JVM suite depends on JUnit 4, `kotlinx-coroutines-test`, Robolectric 4.11.1, `androidx.test.core-ktx`, and OkHttp's `mockwebserver`. Robolectric allows DataStore-backed stores to execute without the Android framework, and MockWebServer lets `RadioBrowserClientTest` assert request headers and JSON decoding without touching the production directory endpoint. The integration suite deliberately never touches a real mirror; `RadioRepositoryTest` simulates each mirror response directly.

A useful ordering discipline is to run `testDebugUnitTest` first. It finishes in seconds and catches regressions in `StationTest`, `SettingsStoreTest`, `UserDataBackupTest`, `RadioRepositoryTest`, and `RadioBrowserClientTest` before any emulator is attached. Only proceed to `connectedDebugAndroidTest` once the JVM suite passes, because emulator attach and ABI translation often introduce noise unrelated to your change.

```mermaid
sequenceDiagram
    participant Dev as "Contributor"
    participant Gradle as "Gradle Daemon"
    participant JVM as "Unit Test Runtime"
    participant Device as "Device or Emulator"
    Dev->>Gradle: ./gradlew testDebugUnitTest
    Gradle->>JVM: Compile src/test/java and link dependencies
    JVM-->>Gradle: Report pass/fail without network
    Gradle-->>Dev: Finish quickly with deterministic results
    Dev->>Gradle: ./gradlew connectedDebugAndroidTest
    Gradle->>Device: Install debug variant
    Gradle->>Device: Grant notification permission and MIUI app-op
    Device-->>Gradle: Compose UI test outcomes
    Gradle-->>Dev: Finish after device teardown
```

**Diagram sources **
- [app/build.gradle.kts:98-116](file://app/build.gradle.kts#L98-L116)
- [docs/TESTING.md:5-36](file://docs/TESTING.md#L5-L36)

**Section sources**
- [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47)
- [app/build.gradle.kts:98-116](file://app/build.gradle.kts#L98-L116)
- [README.md:61-68](file://README.md#L61-L68)

## Troubleshooting Guide

### SDK or Platform Tooling Mismatch

Symptoms: `Failed to apply plugin 'com.android.application'`, incorrect AGP version errors, or compilation under a legacy language level.

Causes and fixes:

- The root `build.gradle.kts` pins AGP `8.13.2` and Kotlin `1.9.22` as `apply false` for child modules, and `app/build.gradle.kts` applies both plugins directly. If a fork updates either, update the sibling declaration consistently.
- Android Studio's bundled AGP can drift ahead of the version declared in the project. Open **Preferences → Plugins → Android**, ensure the correct platform-tooling channel, and let the editor reload the project.
- Always sync Gradle after changing these versions rather than trusting cached bytecode.
- Verify the SDK manager contains a platform matching `compileSdk 34`; without it, the first compile step fails before any Kotlin file is parsed.

### `minCompileSdk` Failure

Symptom: a failure mentioning `minCompileSdk` or `compileSdk` being unsupported or lower than the installed platform.

`app/build.gradle.kts` sets `compileSdk = 34` and `minSdk = 24`. Confirm that the installed SDK platform is at least 34, that SDK license acceptance completed, and that no local `gradle.properties` override attempts to force a different value. Note also that `minCompileSdk` is an older naming convention; modern configurations rely on `compileSdk`. Prefer keeping `compileSdk` as the authoritative setting rather than duplicating the constraint.

### Dependency Resolution Blocked by Firewall or Proxy

Symptom: timeouts or SSL handshakes hanging against `dl.google.com`, `repo.maven.apache.org`, or `plugins.gradle.org`.

Work through the repository surface rather than guessing where blocking occurs:

1. The plugin management repository list is limited to `google()`, `mavenCentral()`, and `gradlePluginPortal()`.
2. Application dependency resolution is locked down by `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, so `google()` and `mavenCentral()` are the only possible hosts.
3. The Wrapper itself pulls Gradle from `services.gradle.org`; if that endpoint is blocked, the project cannot bootstrap.
4. Corporate proxies typically need `https.proxyHost`, `https.proxyPort`, `https.proxyUser`, and `https.proxyPassword`, or an HTTP(S)_PROXY environment variable visible to the Gradle daemon.
5. Inspect the build log for the exact hostname that times out. The Foojay resolver URLs listed in `gradle/gradle-daemon-jvm.properties` are distinct from the two project repositories; a proxy allowing `api.foojay.io` but not Maven Central will produce confusing asymmetric failures.

A helpful diagnostic sequence is to temporarily enable verbose logging, then run `./gradlew --no-daemon dependencies :app:dependencies` to print the dependency tree without invoking compilation. Narrow the failed node before deciding whether the issue lives at the network, proxy, or certificate-validation layer.

### Emulator Lacking Audio Output

Symptom: the player loads visually but no audio plays, or ExoPlayer throws a decoder/media-session initialization error.

ExoPlayer with HLS is a core runtime dependency, and playback depends on real system media codecs. Resolve this by:

- Using a Pixel or Nexus-style AVD with a system image that includes media codecs, not a minimal headless image.
- Enabling the audio track in the emulator's extended controls and confirming output goes to PulseAudio/WASCore/CoreAudio depending on the host.
- Running `adb shell dumpsys media.coproc` and `adb shell getprop ro.hardware` to confirm the emulation layer reports a supported codec path.
- Trying a physical device to distinguish emulator limitations from genuine app bugs.
- Verifying `FOREGROUND_SERVICE` is present in the manifest, since background playback relies on it.
- Remembering that the manual pre-release walkthrough explicitly treats playback, notifications, and the file picker as manual-only checks because automation cannot reliably model ExoPlayer lifecycle interactions.

If playback behaves correctly in debug but not release, suspect ProGuard or the absence of native libraries in a stripped AVD rather than a bug in `PlayerManager`, which the automated suites intentionally leave uncovered.

### Release Build Leaves an Unsigned APK

Symptom: `assembleRelease` finishes successfully, but the output APK is reported as unsigned.

This is expected when `keystore.properties` is absent or incomplete. Validate the file contents by comparing it against the four keys `app/build.gradle.kts` reads: `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`. Missing any one of them leaves the corresponding field unset and prevents successful signing. Confirm the referenced file actually exists relative to the project root, then sign again. Never commit the file — `[.gitignore](file://.gitignore)` already tracks the exclusion.

### Common Gradle-Only Errors Checklist

| Symptom | Likely cause | Quick check |
|---|---|---|
| `Could not resolve com.android.tools.*` | SDK platform missing or licenses unaccepted | Reopen SDK manager and accept all packages |
| `Could not resolve kotlinx-serialization-converter` | Wrong Kotlin or serialization plugin versions | Cross-check `build.gradle.kts` root and `app/build.gradle.kts` |
| `Toolchain version X does not match Y` | IDE JDK differs from `sourceCompatibility` / `jvmTarget` | Align both to 17 or supply `org.gradle.java.installations.paths` |
| `BUILD FAILED` mentioning a repository outside `settings.gradle.kts` | A hidden `repositories {}` block | Remove it; `FAIL_ON_PROJECT_REPOS` will block it again otherwise |
| `connectedDebugAndroidTest` hangs for minutes | MIUI app-op denial or emulator without audio | Check logs for activity-launch denial or playback errors |
| `testDebugUnitTest` passes but `connectedDebugAndroidTest` fails | Real-device permissions or service lifecycles | Compare against the documented permission grants and manual pass |

**Section sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [app/build.gradle.kts:13-116](file://app/build.gradle.kts#L13-L116)
- [.gitignore:1-10](file://.gitignore#L1-L10)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [gradle/gradle-daemon-jvm.properties:1-13](file://gradle/gradle-daemon-jvm.properties#L1-L13)
- [docs/TESTING.md:29-47](file://docs/TESTING.md#L29-L47)

## Conclusion

A new contributor's first successful build path is: install Android Studio Ladybug plus JDK 17, point `org.gradle.java.installations.paths` at that JDK if it is not auto-detected, configure and accept the SDK, clone the repository, sync Gradle so `settings.gradle.kts` locks down repositories, and run `assembleDebug`. From there, validate business changes with `testDebugUnitTest`, then exercise the Compose UI with `connectedDebugAndroidTest` on an emulator or device. For distributions, place a git-ignored `keystore.properties` file at the project root containing `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`; without it, `assembleRelease` still completes but produces an unsigned APK.

Most early failures are environmental rather than algorithmic: an outdated AGP/Kotlin pair, a missing SDK platform, an unexpected repository source blocked by `FAIL_ON_PROJECT_REPOS`, a corporate proxy preventing the Gradle Wrapper or Foojay resolver from fetching toolchains, or an emulator without audio codecs. When a failure occurs, read the failing hostname or library name from the Gradle stack trace first, then confirm whether it originates in `pluginManagement`, the `repositories` block, or a transient network condition. With those sorted, the remaining work maps cleanly onto the documented unit and UI test suites and the manual playback pass described in `README.md` and `docs/TESTING.md`.