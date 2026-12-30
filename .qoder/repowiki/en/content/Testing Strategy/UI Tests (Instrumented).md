# UI Tests (Instrumented)

<cite>
**Referenced Files in This Document**
- [SanityTest.kt](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [build.gradle.kts](file://app/build.gradle.kts)
- [TESTING.md](file://docs/TESTING.md)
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

The instrumented Compose UI tests live under `app/src/androidTest/java`. They do not run against a snapshot test runner: each test launches the real `MainActivity`, builds the real Jetpack Navigation graph, applies the theme store, and inspects the actual view tree through `createAndroidComposeRule<MainActivity>()`.

There are two entry points:

- **`SanityTest`** — a minimal smoke check that proves instrumentation ran inside the target package instead of accidentally using another manifest.
- **`NetRadioUiTest`** — the behavioral suite that drives the splash screen to the bottom bar, opens the Stations hub, and opens Settings.

These tests are deliberately read-only. They assert displayed strings and perform clicks only to reach other destinations; they never add favourites, write lists, or change the theme on the device under test.

**Section sources**
- [SanityTest.kt:1-15](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L1-L15)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)

## Project Structure

```mermaid
graph TB
    A["Gradle Test Task"] --> B["AndroidJUnitRunner"]
    B --> C["Instrumentation Process"]
    C --> D["SanityTest"]
    C --> E["NetRadioUiTest"]
    E --> F["devicePermissions Rule"]
    F --> G["Grant POST_NOTIFICATIONS<br/>and MIUI app-op 10021"]
    G --> H["CreateAndroidComposeRule"]
    H --> I["MainActivity"]
    I --> J["NetRadioApp Navigation Graph"]
    J --> K["Bottom Bar"]
    J --> L["Stations Screen"]
    J --> M["Settings Screen"]
    K --> N["Playing<br/>Search<br/>Favourites<br/>Recents<br/>Settings"]
    L --> O["Popular<br/>Country<br/>Genres<br/>Favourites<br/>Recents<br/>Add by URL"]
    M --> P["CaldeFoc Attribution<br/>Backup<br/>Export<br/>Import<br/>Create New List"]
```

**Diagram sources**
- [SanityTest.kt:10-14](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L10-L14)
- [NetRadioUiTest.kt:23-75](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L23-L75)
- [MainActivity.kt:12-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L20)

The task command is `./gradlew connectedDebugAndroidTest`, which invokes `AndroidJUnitRunner` as declared by the module build script. The manifest exposes `MainActivity` as the launcher activity and declares the notifications permission used at runtime.

**Section sources**
- [build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Core Components

| Component | Responsibility | Key Behavior |
|---|---|---|
| `SanityTest` | Confirms instrumentation runs against the correct package | Compares `BuildConfig.APPLICATION_ID` with the instrumentation target context. |
| `NetRadioUiTest.bottomBarShowsEveryDestination` | Verifies all bottom-bar labels render | Polls for `Playing`, then asserts all six tab labels are visible. |
| `NetRadioUiTest.stationsScreenLinksToEverySection` | Clicks Stations and validates the hub | Asserts Popular, Country, Genres, Favourites, Recents, Add by URL appear. |
| `NetRadioUiTest.settingsShowsBrandingAndBackupActions` | Opens Settings and validates branding and actions | Asserts CaldeFoc attribution plus Backup, Export, Import, Create New List. |
| `devicePermissions()` | Prepares platform permissions before the activity starts | Grants notification permission on Android 13+ and MIUI app-op `10021`. |
| `waitForApp()` | Waits for the first visible `Playing` node | Times out after 15 seconds while polling semantic nodes. |

**Section sources**
- [SanityTest.kt:10-14](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L10-L14)
- [NetRadioUiTest.kt:23-75](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L23-L75)

## Architecture Overview

The composition rule owns lifecycle interaction between the test process and the app. The permission helper wraps the rule so every grant happens once per evaluated statement rather than repeating inside individual tests.

```mermaid
sequenceDiagram
    participant Gradle as "Gradle"
    participant Runner as "AndroidJUnitRunner"
    participant Test as "NetRadioUiTest"
    participant Permissions as "devicePermissions()"
    participant Rule as "createAndroidComposeRule"
    participant App as "MainActivity"

    Gradle->>Runner: "connectedDebugAndroidTest"
    Runner->>Permissions: "evaluate()"
    Permissions->>Permissions: "Grant POST_NOTIFICATIONS on Android 13+"
    Permissions->>Permissions: "Set app-op 10021 to allow"
    Permissions->>Rule: "base.evaluate()"
    Rule->>App: "Launch MainActivity"
    App-->>Rule: "Compose tree ready"
    Test->>Rule: "bottomBarShowsEveryDestination()"
    Test->>Rule: "waitForApp()"
    Rule-->>Test: "Waiting completes or times out"
    Test->>Rule: "assertIsDisplayed() for each label"
```

**Diagram sources**
- [NetRadioUiTest.kt:23-58](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L23-L58)
- [MainActivity.kt:12-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L12-L20)

## Detailed Component Analysis

### SanityTest

`SanityTest` is intentionally small. Its single assertion compares the `APPLICATION_ID` generated from `app/build.gradle.kts` against `InstrumentationRegistry.getInstrumentation().targetContext.packageName`. If these differ, the instrumentation process attached to a different package was loaded — an early signal that manifest, runner, or task configuration is wrong.

```mermaid
flowchart TD
    Start(["instrumentationRunsInTheTargetApp"]) --> GetAppId["Read BuildConfig.APPLICATION_ID"]
    GetAppId --> GetTarget["Read targetContext.packageName"]
    GetTarget --> Compare{"Values equal?"}
    Compare -->|No| Fail["Assertion failure<br/>wrong target package"]
    Compare -->|Yes| Pass["Smoke check passes"]
```

**Diagram sources**
- [SanityTest.kt:10-14](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L10-L14)
- [build.gradle.kts:19-31](file://app/build.gradle.kts#L19-L31)

This is useful when adding a new feature module or duplicating test classes into another namespace — it fails fast instead of passing while inspecting stale application data.

**Section sources**
- [SanityTest.kt:1-15](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L1-L15)
- [build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)

### NetRadioUiTest Entry Point and Lifecycle

`NetRadioUiTest` creates the Compose rule as a private property so the launcher instance belongs to the rule rather than a test method. The `@get:Rule val rules` field is a `RuleChain` built with `devicePermissions()` wrapped outside the compose rule. Wrapping outward means the permission block evaluates before any Compose test code runs and again if the base rule re-runs.

```mermaid
classDiagram
    class NetRadioUiTest {
        -compose : CreateAndroidComposeRule~MainActivity~
        -rules : RuleChain
        +bottomBarShowsEveryDestination() void
        +stationsScreenLinksToEverySection() void
        +settingsShowsBrandingAndBackupActions() void
        -devicePermissions() TestRule
        -shell(command) void
        -waitForApp() void
    }

    class RuleChain {
        +outerRule(TestRule) RuleChain
        +around(Rule) RuleChain
    }

    class Statement {
        +evaluate() void
    }

    class TestRule {
        +evaluate(baseStatement, description) Statement
    }

    NetRadioUiTest --> RuleChain : "configures"
    RuleChain --> TestRule : "wraps devicePermissions()"
    TestRule --> Statement : "executes shell grants"
```

**Diagram sources**
- [NetRadioUiTest.kt:23-47](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L23-L47)

**Section sources**
- [NetRadioUiTest.kt:23-47](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L23-L47)

### Permission and Device Preparation

The `devicePermissions()` factory returns a custom `TestRule` whose `Statement.evaluate()` performs three steps before delegating to the wrapped rule:

1. Resolve the running package from the instrumentation target context.
2. On API 33 or higher, call `pm grant <package> android.permission.POST_NOTIFICATIONS`.
3. Always call `appops set <package> 10021 allow`.

Both commands are executed through `uiAutomation.executeShellCommand`, then the original statement runs.

The reason this matters is vendor behavior. The manifest declares `POST_NOTIFICATIONS`, but a connected-device installation does not auto-grant it when the test runner installs and launches the debug variant. More importantly, some Xiaomi devices enforce the MIUI `10021` app-op, which controls whether an application may start activities from a background source. Instrumented processes are effectively background-start sources, so without the explicit allow, MIUI rejects the launch and the test appears to hang forever. Because OEM settings reset the app-op after reinstall, the grant must stay inside the test lifecycle rather than being applied once by hand.

```mermaid
flowchart TD
    Start(["Evaluate TestRule"]) --> Package["Resolve package name"]
    Package --> CheckApi{"API ≥ 33?"}
    CheckApi -->|Yes| Notification["pm grant<br/>POST_NOTIFICATIONS"]
    CheckApi -->|No| SkipNotification["Skip notification grant"]
    Notification --> Miui["appops set<br/>10021 allow"]
    SkipNotification --> Miui
    Miui --> Base["Invoke base.evaluate()"]
    Base --> End(["Activity start succeeds"])
```

**Diagram sources**
- [NetRadioUiTest.kt:26-42](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L26-L42)
- [AndroidManifest.xml:5](file://app/src/main/AndroidManifest.xml#L5)

**Section sources**
- [NetRadioUiTest.kt:26-47](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L26-L47)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

### waitForApp() Helper

`waitForApp()` calls `compose.waitUntil(15_000)` with a lambda that queries `onAllNodesWithText("Playing")` and checks whether any semantics node was found. Twenty-five lines later it acts as the shared readiness gate for every behavioral test.

Using the presence of `Playing` is meaningful because that string comes from the active destination rather than being hard-coded separately for the test. It also avoids guessing which screen loads first after navigation, since the bottom bar is constructed during composable evaluation.

```mermaid
flowchart TD
    Start(["waitForApp()"]) --> Wait["waitUntil timeout = 15,000 ms"]
    Wait --> Query["Query All Nodes With Text 'Playing'"]
    Query --> Found{"Any node found?"}
    Found -->|Yes| Continue["Continue next assertion"]
    Found -->|No| Refresh["Requery semantic nodes"]
    Refresh --> Wait
    Found -->|Timeout Reached| Timeout["Throw TimedOutException"]
```

**Diagram sources**
- [NetRadioUiTest.kt:44-47](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L44-L47)

The current 15-second ceiling can be insufficient on slow emulators or cold-device boots. A practical trade-off is to leave the wait unchanged in normal CI where images are pre-warmed, but increase it conditionally when running locally on fresh virtual hardware.

**Section sources**
- [NetRadioUiTest.kt:44-47](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L44-L47)

### Bottom-Bar Verification

`bottomBarShowsEveryDestination` waits for readiness, then asserts that `Playing`, `Stations`, `Search`, `Favourites`, `Recents`, and `Settings` are all displayed. The first assertion triggers node resolution for the entire bar, so failures here usually indicate that navigation did not complete or that the bottom bar destination list changed.

**Section sources**
- [NetRadioUiTest.kt:50-55](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L50-L55)

### Stations-Hub Verification

`stationsScreenLinksToEverySection` repeats the readiness wait, performs a click on `Stations`, and uses another `waitUntil` with a 15-second timeout waiting for `Popular` to appear. That confirmation is important because clicking a navigation item does not synchronously switch screens in Compose — state changes flow through the navigation controller asynchronously.

After the hub is confirmed, the test collects matching nodes for each required label, selects the first match with `onFirst()`, and asserts visibility. Note that `onAllNodesWithText` returns a collection, so asserting directly would fail when more than one visible node shares the label.

```mermaid
sequenceDiagram
    participant Test as "NetRadioUiTest"
    participant Compose as "Compose Test APIs"
    participant App as "Navigation Graph"

    Test->>Compose: "waitForApp()"
    Test->>Compose: "onNodeWithText('Stations').performClick()"
    Test->>Compose: "waitUntil 15,000 ms for 'Popular'"
    Compose->>App: "Navigate to stations section"
    App-->>Compose: "Hub content composed"
    Compose-->>Test: "Popular visible"
    Test->>Compose: "Verify popular, country, genres,<br/>favourites, recents, add by url"
```

**Diagram sources**
- [NetRadioUiTest.kt:57-65](file://app/src/androidTest/java/com/netRadio/app/NetRadioUiTest.kt#L57-L65)

**Section sources**
- [NetRadioUiTest.kt:57-65](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L57-L65)

### Settings Verification

`settingsShowsBrandingAndBackupActions` waits for readiness, clicks `Settings`, and then asserts five distinct visible strings. This covers both brand attribution and the four backup-related actions that belong to the same screen.

Because the assertion order follows the expected layout, a failing expectation usually narrows quickly to either missing text resources or a navigation failure rather than a general rendering error.

**Section sources**
- [NetRadioUiTest.kt:67-75](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L67-L75)

### Read-Only Design Choice

None of the methods modify DataStore, favourite records, recent records, or custom station lists. No write path touches `SettingsStore.isDark`, so theme toggles do not pollute shared preferences for subsequent tests. This keeps repeated runs deterministic even when tests execute on the same physical device.

**Section sources**
- [NetRadioUiTest.kt:23-75](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L23-L75)

## Dependency Analysis

```mermaid
graph LR
    Gradle["app/build.gradle.kts"] --> JUnit["androidx.test.ext:junit"]
    Gradle --> Runner["androidx.test:runner"]
    Gradle --> Rules["androidx.test:rules"]
    Gradle --> ComposeTest["androidx.compose.ui:ui-test-junit4"]
    Gradle --> Manifest["MainActivity & manifest config"]
    Manifest --> ComposeTest
    Manifest --> Activity["MainActivity"]
    Activity --> Nav["Navigation graph<br/>via NetRadioApp"]
    ComposeTest --> Test["SanityTest and NetRadioUiTest"]
```

**Diagram sources**
- [build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

The instrumentation dependencies declared in `app/build.gradle.kts` supply `AndroidJUnit4`, `AndroidJUnitRunner`, `createAndroidComposeRule`, and Compose node testing utilities. `buildConfig` is enabled, which is why `BuildConfig.APPLICATION_ID` is available to `SanityTest`.

**Section sources**
- [build.gradle.kts:19-31](file://app/build.gradle.kts#L19-L31)
- [build.gradle.kts:88-116](file://app/build.gradle.kts#L88-L116)

## Performance Considerations

These tests share several characteristics worth understanding before adjusting them:

| Characteristic | Effect | Recommendation |
|---|---|---|
| Real device or emulator boot | Cold starts include app startup, theme initialization, and navigation composition. | Keep tests serial when sharing one device image. |
| `waitUntil` polling | Each refresh re-scans semantic nodes. | Keep timeouts proportional to expected network or disk work. |
| Two implicit waits | `waitForApp()` and the Stations hub wait add roughly 30 seconds of ceiling time. | Use shorter warm-device waits and reserve 15 seconds for cold boots. |
| Repeated node collection | `onAllNodesWithText` is used per label. | Prefer stable `testTag` assertions if flakiness becomes measurable. |
| Vendor-specific app-op | Grants run once per statement, not per screen transition. | Do not move MIUI granting inside screen navigation. |
| Network-independent assertions | Assertions target UI strings, not API latency. | Avoid asserting on remote content unless a deterministic label exists. |

The longest expected delay is usually the initial compose pass plus MIUI permission handling, not the network layer, because the tested screens show static labels. However, if a future requirement adds a network-dependent route behind the clicked entry, the 15-second timeout should be increased at that point.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Missing notification permission

If the app still shows its own prompt or hides notification-dependent UI after starting, the automated `pm grant` did not apply to the installed debug variant. Verify:

1. The debug package name matches `com.caldefoc.netradio`.
2. `targetSdk` supports runtime notifications.
3. The manifest contains `android.permission.POST_NOTIFICATIONS`.
4. The test device is on Android 13 or newer for the grant branch to execute.

**Section sources**
- [NetRadioUiTest.kt:28-32](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L28-L32)
- [AndroidManifest.xml:5](file://app/src/main/AndroidManifest.xml#L5)
- [build.gradle.kts:24-30](file://app/build.gradle.kts#L24-L30)

### MIUI silently blocks the activity start

Symptoms typically look like the test hanging after launching rather than a clear error. That occurs because MIUI's `10021` op is checked on activity creation. Confirm that:

- `devicePermissions()` executes before `base.evaluate()`.
- The shell resolves the exact package installed under instrumentation, not a hardcoded string.
- The device has no MIUI policy override that ignores app-op changes.

If you see `Permission Denial` from the app-op command, the test framework lacks system privileges; in practice this happens only when automation attempts to run as a privileged user rather than as the normal instrumentation user.

**Section sources**
- [NetRadioUiTest.kt:26-42](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L26-L42)
- [TESTING.md:29-38](file://docs/TESTING.md#L29-L38)

### Flaky timeout waits on slow emulators

The 15-second limit is conservative but not infinite. Common causes of repeated timeouts are:

- A freshly booted emulator loading the debugger agent.
- A slow root filesystem on the virtual drive.
- An unexpected runtime prompt remaining on screen, which blocks composition until dismissed.
- A previous failed test leaving the session in an inconsistent state.

Mitigations include keeping an emulator image warm, skipping tests explicitly when no device is attached, and avoiding shared mutable state across tests. Adding a separate `isSlowDevice` flag and extending the timeout for CI-only slow machines is safer than universally increasing 15 seconds to minutes.

**Section sources**
- [NetRadioUiTest.kt:44-47](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L44-L47)

### Stale manifest or build configuration forgets the notification permission

If `SanityTest` passes but `NetRadioUiTest` cannot find the right package, the issue is usually in the application ID, not the permission block. Check:

| Configuration | Value | Where to validate |
|---|---|---|
| `applicationId` | `com.caldefoc.netradio` | Module build script `defaultConfig` |
| `targetSdk` | `34` | Module build script `defaultConfig` |
| Notification permission | `android.permission.POST_NOTIFICATIONS` | `AndroidManifest.xml` |
| Instrumentation runner | `androidx.test.runner.AndroidJUnitRunner` | Module build script `defaultConfig` |

A stale signed install can keep an older package name alive on the device, so uninstall before retrying.

**Section sources**
- [SanityTest.kt:10-14](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L10-L14)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [build.gradle.kts:19-31](file://app/build.gradle.kts#L19-L31)

### How to run the tests

Execute the connected debug instrumentation task:

```sh
./gradlew connectedDebugAndroidTest
```

This compiles the `debug` variant and uploads both the application APK and the instrumentation APK to every attached device or emulator. If no device is attached, the task fails immediately, which is preferable to hanging waiting indefinitely.

To restrict execution to a single test class or method, append parameters supported by Gradle’s underlying runner, such as filtering by fully qualified class name or test method.

[No sources needed since this section references standard Gradle workflow already documented in repository materials]

### How to inspect logs

The following artifacts are most useful when debugging instrumentation:

- Full Gradle output near the instrumentation session.
- Logcat filtered by `com.caldefoc.netradio` and the instrumentation runner package.
- System log output showing `pm grant` and `appops set` invocations.
- Compose node inspection logs produced when a node assertion fails.

When MIUI blocks the start, look for messages around permission denial and activity-creation rejection from the system service responsible for the app-op enforcement.

[No sources needed since this section describes general troubleshooting procedure]

## Conclusion

The instrumented UI suite is short but meaningful. `SanityTest` guards the package binding, while `NetRadioUiTest` exercises the real navigation graph, bottom bar, Stations hub, and Settings screen. The permission helper is the smallest and most critical part of the file: it bridges a gap between plain Android runtime permissions and OEM security policies that would otherwise make the test hang silently.

Keeping the suite read-only makes it safe to rerun repeatedly without changing device state. When future requirements add write-heavy flows, the existing separation — preparation rule → compose rule → declarative assertions — still scales, provided those writes are confined to isolated storage paths rather than shared favourites or theme state.