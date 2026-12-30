# Android 13+ Notification Permission Handling

<cite>
**Referenced Files in This Document**
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [strings.xml](file://app/src/main/res/values/strings.xml)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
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

This document describes how the NetRadio app handles the `POST_NOTIFICATIONS` runtime permission required on Android 13 (API level 33) and above. When users press a station to play, the app starts `PlaybackService` as a foreground service so that media controls appear in the system notification shade even when the user is not inside the app. Starting a foreground service without holding the `POST_NOTIFICATIONS` permission causes `startForegroundService(...)` to throw an exception at runtime.

A second prerequisite applies on Android 14 (API level 34): starting a foreground service that performs `mediaPlayback` requires both the manifest `uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"` declaration **and** the `foregroundServiceType="mediaPlayback"` attribute on the `<service>` element. Both are declared in `AndroidManifest.xml`, making this the mandatory precondition for background playback notifications on API 34+.

The permission prompt is launched from `NetRadioApp` during its first composition via `rememberLauncherForActivityResult`, using the standard `ActivityResultContracts.RequestPermission()` contract for `Manifest.permission.POST_NOTIFICATIONS`. On API levels below 33, the prompt is skipped entirely because Android does not enforce this permission, allowing playback and foreground notification behavior to remain functional. The service itself declares `foregroundServiceType="mediaPlayback"` in the manifest, which satisfies the stricter foreground service type requirement introduced in Android 14.

Because the permission request currently fires on every first composition with no success check or result callback handling, a user who has already granted it may still see the prompt, and a user who permanently declines it may experience a blocked foreground service on their next playback attempt. The following sections explain the full flow — from app launch through permission check and prompt, to blocking and degrading gracefully — including diagrams and practical examples derived from the real code paths in `PlayerManager.startService`.

## Project Structure

The runtime permission logic spans four small source files plus the manifest and strings resources:

| File | Responsibility |
| --- | --- |
| `MainActivity.kt` | Hosts Compose UI; creates `NetRadioApp` |
| `NetRadioApp.kt` | Top-level Composable; launches the `POST_NOTIFICATIONS` permission prompt on API 33+ |
| `PlayerManager.kt` | Manages ExoPlayer lifecycle and calls `startForegroundService(Intent(…))` |
| `PlaybackService.kt` | Runs the media playback in a foreground service with a `PlayerNotificationManager` |
| `AndroidManifest.xml` | Declares `INTERNET`, `ACCESS_COARSE_LOCATION`/`ACCESS_FINE_LOCATION`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, and `FOREGROUND_SERVICE_MEDIA_PLAYBACK`; registers `PlaybackService` with `foregroundServiceType="mediaPlayback"` |
| `strings.xml` | Application display strings (`app_name`, navigation labels) |

```mermaid
graph TB
    A["MainActivity<br/>Compose host"] --> B["NetRadioApp<br/>UI root + permission prompt"]
    B --> C["PlayerManager<br/>ExoPlayer + startForegroundService"]
    C --> D["PlaybackService<br/>Foreground service + NotificationChannel"]
    D --> E["System Notification Shade<br/>Media controls"]
    C --> F["SettingsStore<br/>Recent stations"]
    C --> G["PlayerNotificationManager<br/>Media description adapter"]
    H["AndroidManifest.xml<br/>FOREGROUND_SERVICE<br/>FOREGROUND_SERVICE_MEDIA_PLAYBACK<br/>foregroundServiceType=mediaPlayback"] --> D
```

**Diagram sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)
- [PlaybackService.kt:55-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L97)
- [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30)

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30)
- [strings.xml:1-10](file://app/src/main/res/values/strings.xml#L1-L10)

## Core Components

### NetRadioApp — Permission Prompt Entry Point

`NetRadioApp` is the top-level Composable rendered by `MainActivity`. It configures navigation, status bar appearance, and the bottom playback control bar. Crucially, it contains the block that requests the `POST_NOTIFICATIONS` permission on devices running API 33 or higher:

- The version guard is implemented inline as `android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU`.
- The launcher is created with `rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission())`.
- Inside a `LaunchedEffect(Unit)`, the launcher launches `Manifest.permission.POST_NOTIFICATIONS`.

Note two important characteristics of the current implementation:

1. The launcher lambda passed to `launcher.launch(...)` is empty — i.e., the result is ignored. There is no follow-up action such as restarting playback or surfacing guidance to the user.
2. Because `rememberLauncherForActivityResult` is scoped to the composable, and there is no state that would re-compose the effect conditionally, the prompt may be shown again when the composition tree is recomposed before the user answers.

A consequence of ignoring the result is that there is no native branching path in `NetRadioApp` today that blocks playback after a permanent denial. Blocking currently happens implicitly at the OS layer, because `startForegroundService` throws when the permission is missing.

**Section sources**
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)

### PlayerManager — Service Startup and Degrade Path

`PlayerManager` owns the shared ExoPlayer instance and exposes flows for the current station, playing state, and error messages. The methods relevant to the notification permission are:

- `playQueue(context, stations, startIndex)` — builds the media item queue, prepares the player, then calls `startService(context)`.
- `play(context, station)` — sets a single media item, prepares and plays it, then calls `startService(context)`.
- `togglePlayPause()` — restarts idle playback and calls `startService` after preparing the player.
- `startService(context)` — wraps `context.startForegroundService(Intent(context, PlaybackService::class.java))` in a try/catch that silently swallows the exception.

On Android 13+ without `POST_NOTIFICATIONS`, the call inside `startService` raises a `SecurityException`. The current `catch (_: Exception)` clause hides it entirely, which means playback appears to "not start" rather than fail loudly. This silent swallowing is the primary place where graceful degradation can be inserted if desired (for example, logging, setting an error state, or showing a one-shot message).

Note also that `startForegroundService` is used instead of `startService`. This is the correct API on Android 14+ but requires both the `POST_NOTIFICATIONS` runtime permission and the `FOREGROUND_SERVICE_MEDIA_PLAYBACK` manifest permission to create the initial foreground notification reliably.

**Section sources**
- [PlayerManager.kt:60-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L135)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)

### PlaybackService — Foreground Service and Media Controls

`PlaybackService` extends `android.app.Service` and implements the foreground service contract for playback:

- In `onCreate()`, it creates a `NotificationChannel` named `netradio_playback` with `IMPORTANCE_LOW`, builds a `PlayerNotificationManager` with the channel ID `1001`, wires the media description adapter to show the track title and artist, and calls `startForeground(1001, buildNotification(channelId))`.
- The `idleListener` stops the foreground service and `stopSelf()` when `Player.STATE_IDLE` is reached, ensuring the notification and service do not outlive the stream.
- `onStartCommand` handles sticky restarts when the process was killed: if `intent` is null and the player queue is empty, it tears itself down immediately and returns `START_NOT_STICKY`. Otherwise it recreates the foreground notification and returns `START_STICKY`.
- `buildNotification` constructs a minimal `NotificationCompat.Builder` with the app icon and title, set to `setOngoing(true)`.

The service's manifest entry uses `android:foregroundServiceType="mediaPlayback"`, which tells the OS that this is a legitimate media playback service and satisfies the stricter foreground service requirements introduced in Android 14. Combined with the `FOREGROUND_SERVICE_MEDIA_PLAYBACK` permission declaration in the manifest, these two settings form the Android 14+ prerequisite for background playback notifications.

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [AndroidManifest.xml:20-30](file://app/src/main/AndroidManifest.xml#L20-L30)

### MainActivity and Manifest

`MainActivity` is a thin `ComponentActivity` that only sets the Compose content to `NetRadioApp` inside `setContent`. All navigation and permission prompting live in `NetRadioApp`.

`AndroidManifest.xml` declares the permissions relevant to this feature: `INTERNET`, `ACCESS_COARSE_LOCATION`/`ACCESS_FINE_LOCATION` (unused by playback), `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, and `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. It also registers `PlaybackService` with `android:exported="false"` and `android:foregroundServiceType="mediaPlayback"`.

**Section sources**
- [MainActivity.kt:1-20](file://app/src/main/java/com/netradio/app/MainActivity.kt#L1-L20)
- [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30)

## Architecture Overview

The end-to-end flow for starting playback involves the Compose UI, `PlayerManager`, and `PlaybackService`, with the OS enforcing the `POST_NOTIFICATIONS` runtime permission on API 33+ and the `FOREGROUND_SERVICE_MEDIA_PLAYBACK` manifest permission enforced on API 34+.

```mermaid
sequenceDiagram
    participant User as "User"
    participant App as "NetRadioApp / MainActivity"
    participant Manager as "PlayerManager"
    participant OS as "Android OS"
    participant Service as "PlaybackService"

    User->>App: Open app / tap Station
    App->>App: LaunchedEffect triggers on API 33+
    App->>OS: requestPermission(POST_NOTIFICATIONS)
    alt Permission granted (or API < 33)
        User->>Manager: play(station)
        Manager->>Manager: ensurePlayer(...)
        Manager->>Manager: prepare() + play()
        Manager->>OS: startForegroundService(Intent...)
        OS-->>Service: onCreate()
        Service->>OS: NotificationChannel + startForeground()
        Service->>Manager: PlayerNotificationManager wired
        OS-->>User: Notification with Play/Pause/Stop controls
    else Permission denied
        OS-->>Manager: startForegroundService throws SecurityException
        Manager-->>Manager: catch swallows exception
        Note over User,Service: Playback may not reach foreground state
    end
```

**Diagram sources**
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:60-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L135)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)
- [PlaybackService.kt:55-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L97)

## Detailed Component Analysis

### Sequence: App Launch → Permission Check → Prompt or Block → Resume Playback

The diagram below traces the concrete call chain from `NetRadioApp` through `PlayerManager` into `PlaybackService`.

```mermaid
flowchart TD
    Start(["App launch"]) --> BuildMain["MainActivity.onCreate -> setContent"]
    BuildMain --> ShowApp["NetRadioApp composition"]
    ShowApp --> VersionCheck{"SDK_INT >= TIRAMISU?"}
    VersionCheck -->|No| SkipPrompt["Skip prompt; continue normally"]
    VersionCheck -->|Yes| RequestPerm["launcher.launch(POST_NOTIFICATIONS)"]
    SkipPrompt --> NextStep["User selects a station"]
    RequestPerm --> NextStep
    NextStep --> PlayerCall["PlayerManager.play / playQueue / togglePlayPause"]
    PlayerCall --> EnsurePlayer["ensurePlayer(context)"]
    EnsurePlayer --> Prepare["player.prepare() + player.play()"]
    Prepare --> StartSvc["startService(context)"]
    StartSvc --> CallFS["startForegroundService(Intent)"]
    CallFS --> HasPerm{"POST_NOTIFICATIONS granted?"}
    HasPerm -->|Yes| SvcOnCreate["PlaybackService.onCreate"]
    SvcOnCreate --> Channel["Create NotificationChannel"]
    Channel --> Foreground["startForeground(id, notification)"]
    Foreground --> Controls["PlayerNotificationManager shows media controls"]
    HasPerm -->|No| ThrowErr["SecurityException thrown"]
    ThrowErr --> Swallow["catch swallows exception"]
    Swallow --> EndDegraded["Playback continues without foreground notification"]
    Controls --> EndOk(["Playback active with controls"])
    EndOk --> Idle["Player.STATE_IDLE reached"]
    Idle --> StopFg["stopForeground + stopSelf"]
```

**Diagram sources**
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:60-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L135)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)
- [PlaybackService.kt:55-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L97)

### Blocking Logic: Why Playback Needs the Permission

Starting a foreground service requires a visible notification. On Android 13+, delivering that notification at runtime requires `POST_NOTIFICATIONS`. If the app calls `startForegroundService(Intent(...))` without the permission, the call fails and the background work cannot transition into a visible foreground state. `PlaybackService.onCreate()` is never reached, so `NotificationChannel` creation and `startForeground(1001, ...)` never occur.

A further blocking gate exists on Android 14+: even if `POST_NOTIFICATIONS` is granted, the manifest must declare `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` and the `<service>` element must carry `android:foregroundServiceType="mediaPlayback"`. These declarations are present in `AndroidManifest.xml`, but removing either would cause Android 14+ to reject the `startForegroundService` call regardless of the notification permission.

In this project, the runtime permission blocking is implemented implicitly:

- `PlayerManager.startService` attempts `startForegroundService(...)` and catches any `Exception` without inspecting it. The caller receives no explicit failure signal, though `_error` is not mutated in that path either.
- Therefore, on a device that denies the permission, the UI may show the station label updating while no notification and no audible playback appear — a classic "silent degradation" scenario worth surfacing to the user.

The design trade-off here is deliberate: the try/catch prevents the app from crashing on a transient or permission-related failure, at the cost of hiding the exact cause unless logs or error state are surfaced explicitly.

**Section sources**
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)
- [PlaybackService.kt:55-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L97)
- [AndroidManifest.xml:5-7](file://app/src/main/AndroidManifest.xml#L5-L7)

### Permanent Denial Handling

When the user selects "Don't allow", the OS remembers that choice. Two consequences follow:

1. The app must detect that the permission is permanently denied. At present, `NetRadioApp` ignores the result of `launcher.launch(...)`, so there is no built-in handler for the declined case.
2. Any future call to `startForegroundService` will throw again until the user goes to Settings and enables Notifications for the app.

Practical guidance for surfacing permanent denial to the user, consistent with the existing code structure:

- Use `ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)` to detect that the user has previously rejected the dialog and will not be prompted again by the OS.
- When `shouldShowRequestPermissionRationale` is true, open the system Settings screen for the app: `Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)`, passing a data URI pointing to the package name. On some OEM skins this lands directly under Settings > Apps > NetRadio > Notifications; on others it lands on the general app info page from which notifications can be enabled.
- Display a friendly explanation that notifications provide media controls and enable background playback, which require the permission.

None of these steps exist yet in the repository; they are recommended next steps grounded in the current layout of `NetRadioApp` and `PlayerManager`.

**Section sources**
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)

### Graceful Degradation to Foreground-Only Playback

A sensible fallback is to keep the app usable when the user declines: play through the ExoPlayer instance in memory while the foreground service and its notification simply do not start.

Existing behavior already approximates this: `PlayerManager` constructs the `ExoPlayer`, calls `prepare()` and `play()`, and records the current station via `SettingsStore.addRecent(...)`. Only the service-start step is affected by the denied permission. Consequently, audio output continues if the audio session was successfully created, but there is no persistent notification and no media-controls bridge once the app is backgrounded.

To make this intentional, `startService` could distinguish between a `SecurityException` and other failures, set `_error` with a user-facing message, and skip the foreground service call when the permission is permanently denied. The rest of the pipeline — player preparation, state updates, and recent-station persistence — would continue unchanged.

```mermaid
flowchart TD
    Request["startService(context)"] --> Attempt["startForegroundService(Intent)"]
    Attempt --> Ok{"No exception?"}
    Ok -->|Yes| Svc["PlaybackService.onCreate + startForeground"]
    Ok -->|No| Inspect{"Is SecurityException?"}
    Inspect -->|Yes| Guide["Show 'Notifications required' guidance<br/>and link to Settings"]
    Inspect -->|No| ErrorState["_error = 'Playback error...'"]
    Guide --> KeepPlaying["Continue local playback without foreground service"]
    ErrorState --> KeepPlaying
    Svc --> Playing["Foreground playback with media controls"]
```

**Diagram sources**
- [PlayerManager.kt:60-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L135)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)

### Practical Examples Derived From the Codebase

The following examples reference the real locations of the relevant code rather than reproducing it verbatim.

**Example 1 — Checking permission state before calling `startForegroundService`**

Instead of relying on the OS exception alone, a call site such as `PlayerManager.startService` can query `ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)` and decide whether to proceed with `startForegroundService` or take a degraded path. Replace the unconditional call with a branch that guards the foreground service startup. See the call site at [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172).

**Example 2 — Launching the launcher with a result callback**

Currently `rememberLauncherForActivityResult(...)` is given an empty lambda. Add the `it` parameter and branch on `if (it == true)` to resume playback, or fall back to the permanent-denial settings flow described above. See [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140).

**Example 3 — Directly checking permission via `ContextCompat` from an Activity**

Because `NetRadioApp` is a Composable, the cleanest approach is to check the permission from `MainActivity` using `ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)` and pass a boolean flag or flow down into `NetRadioApp` so the Composable knows whether to prompt. This avoids repeated prompts tied to recomposition and makes the permission state part of the app's observable state.

**Example 4 — Resuming playback once granted**

After the user grants the permission in the prompt, re-invoking the same play action (`play`/`playQueue`/`togglePlayPause`) will succeed on the subsequent attempt. No special retry logic is required beyond the normal composable recomposition that surfaces the updated UI. The service is started fresh on each call. See the service invocation points at [PlayerManager.kt:60-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L135).

### Permissions Matrix

| Scenario | API level | Permission | Observed Behavior |
| --- | --- | --- | --- |
| First launch, never prompted | < 33 | Not enforced | Playback works; notification not needed |
| First launch, grant allowed | ≥ 33 | Granted | `startForegroundService` succeeds; notification shows |
| First launch, deny allowed | ≥ 33 | Denied | `startForegroundService` throws; foreground service not started |
| Permanently denied | ≥ 33 | Deny checked | Same as above; only change is `shouldShowRequestPermissionRationale` becomes true |
| Android 14+ with both declarations present | ≥ 34 | `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Foreground service type accepted; depends on `POST_NOTIFICATIONS` |
| Test harness | ≥ 33 | Explicitly granted | Tests call `pm grant $pkg android.permission.POST_NOTIFICATIONS` before running |

**Section sources**
- [AndroidManifest.xml:3-7](file://app/src/main/AndroidManifest.xml#L3-L7)
- [NetRadioUiTest.kt:20-36](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L20-L36)

## Dependency Analysis

The notification permission boundary separates three layers:

1. **Presentation layer** — `NetRadioApp` decides whether to prompt, based on `Build.VERSION.SDK_INT`.
2. **Controller layer** — `PlayerManager` decides what to play and when to bring up the foreground service.
3. **Runtime layer** — `PlaybackService` depends on the OS granting both `FOREGROUND_SERVICE` (manifest declaration) and `POST_NOTIFICATIONS` (runtime check), and on API 34+ additionally requiring `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (manifest declaration) alongside `foregroundServiceType="mediaPlayback"`.

```mermaid
graph LR
    Manifest["AndroidManifest.xml<br/>uses-permission POST_NOTIFICATIONS<br/>uses-permission FOREGROUND_SERVICE<br/>uses-permission FOREGROUND_SERVICE_MEDIA_PLAYBACK<br/>foregroundServiceType mediaPlayback"] --> PS["PlaybackService"]
    PM["PlayerManager<br/>play / playQueue / togglePlayPause"] --> PS
    NRB["NetRadioApp<br/>Version SDK_INT >= TIRAMISU<br/>ActivityResultLauncher"] --> PM
    MA["MainActivity<br/>setContent(NetRadioApp)"] --> NRB
    PS --> Sys["System Notification Service<br/>NotificationChannel + startForeground"]
```

**Diagram sources**
- [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30)
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)
- [PlaybackService.kt:55-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L97)

There is no direct `ContextCompat.checkSelfPermission` call in the codebase today; the permission gate is expressed through the OS-level enforcement and the implicit catch in `PlayerManager.startService`. This keeps the component graph shallow and localized, but it also means the app currently lacks visibility into the actual permission outcome without adding instrumentation.

**Section sources**
- [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30)
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)

## Performance Considerations

- The permission prompt is triggered once per composition via `LaunchedEffect(Unit)`. Because effects with `Unit` key run on every recomposition, the prompt may be requested repeatedly until the user responds or the composition is destroyed. This is acceptable in the current small-scale app, but for larger screens it is preferable to guard the effect with a `remember`-stored booleans flag.
- `startForegroundService` is always called from a Composable-triggered play action, so it runs on the main thread. The underlying binder call is short and synchronous-ish; the heavy work (stream buffering, network I/O) occurs in ExoPlayer and is scheduled off-main internally. No additional performance tuning is needed for the permission path itself.
- Creating the `NotificationChannel` and `PlayerNotificationManager` in `PlaybackService.onCreate` is cheap and only happens once per process lifetime because `getOrCreatePlayer` caches the `ExoPlayer` in a process-wide object scope.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Symptom: The notification dialog disappears and never reappears

The OS treats a "Don't allow" selection as a permanent refusal on most devices. The app will keep receiving exceptions on every `startForegroundService` call until the user manually enables notifications.

- Diagnose with `ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)` returning `true`.
- Provide a link to `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` with the app's package name so the user can navigate to Settings > Apps > NetRadio > Notifications.
- Explain why notifications are necessary: they deliver media controls and allow playback to continue in the background when the user leaves the app.

Reference: the prompt is located in [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140); the service start location is [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172).

### Symptom: Playback does not produce audio despite selecting a station

Two distinct causes are possible:

1. The `POST_NOTIFICATIONS` permission is denied, so `startForegroundService` throws and no foreground notification is created. Audio may still play depending on whether the audio session acquired successfully; otherwise nothing plays.
2. The selected station URL resolved to a blank value. `PlayerManager.playQueue` short-circuits early when the filtered station list is empty and sets `_error.value = "Stream unavailable"`.

Distinguish these by enabling log output around the exception in `PlayerManager.startService` and by verifying that `station.urlResolved` or `station.url` is non-blank. Reference the validation block at [PlayerManager.kt:60-105](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L105).

### Symptom: App crashes when launching the foreground service

A `SecurityException` from `startForegroundService` without the permission is caught and swallowed by the empty catch in `PlayerManager.startService`, so the app does not crash. If you observe a crash elsewhere, confirm that the `uses-permission` and `application/usesCleartextTraffic` entries are intact in [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30).

### Testing behavior across API levels below 33

On API levels below 33, `POST_NOTIFICATIONS` is not enforced, so `net.os.Build.VERSION.SDK_INT >= VERSION_CODES.TIRAMISU` evaluates to false and the prompt code path is skipped entirely. Playback should work the same way as on older Android versions. To verify:

- Run the instrumented tests, which grant `POST_NOTIFICATIONS` via `pm grant $pkg android.permission.POST_NOTIFICATIONS` when `Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU`.
- Verify the bottom bar destinations and station links assert correctly, confirming the UI renders even with the permission absent on lower APIs.

Reference: test permission setup at [NetRadioUiTest.kt:20-36](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L20-L36).

### Verifying the Android 14+ foreground service prerequisites

Ensure the manifest still declares both `android:uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"` and `android:permission android:name="android.permission.FOREGROUND_SERVICE"` alongside the service attribute `android:foregroundServiceType="mediaPlayback"`. Without the `FOREGROUND_SERVICE_MEDIA_PLAYBACK` permission declaration, Android 14+ rejects the `startForegroundService` call regardless of whether `POST_NOTIFICATIONS` is granted. These entries live in [AndroidManifest.xml:6-7](file://app/src/main/AndroidManifest.xml#L6-L7) and [AndroidManifest.xml:28-30](file://app/src/main/AndroidManifest.xml#L28-L30).

**Section sources**
- [NetRadioApp.kt:118-140](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L118-L140)
- [PlayerManager.kt:60-105](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L60-L105)
- [PlayerManager.kt:150-172](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L150-L172)
- [AndroidManifest.xml:1-30](file://app/src/main/AndroidManifest.xml#L1-L30)
- [NetRadioUiTest.kt:20-36](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L20-L36)

## Conclusion

The NetRadio app's notification permission handling is intentionally small and centered on two pieces of code:

- `NetRadioApp` requests `POST_NOTIFICATIONS` on first composition on API 33+ using `rememberLauncherForActivityResult` and `ActivityResultContracts.RequestPermission()`.
- `PlayerManager.startService` calls `startForegroundService`, whose success depends on that permission being granted.

Currently, the permission result is ignored and the service exception is swallowed, which means the app degrades rather than crashes. On API levels below 33 the prompt is skipped entirely and foreground notification behavior remains unaffected.

On Android 14 (API 34+), the app additionally relies on two manifest entries — `uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"` and `android:foregroundServiceType="mediaPlayback"` — as prerequisites for background playback notifications. Removing either breaks `startForegroundService` at runtime even when `POST_NOTIFICATIONS` is granted.

To complete the flow, the recommended enhancements are to branch on `ContextCompat.checkSelfPermission`, surface a user-friendly explanation linking to Settings when the permission is permanently denied, and route the playback retry inside the `ActivityResultLauncher` callback so that playback resumes automatically once the user grants the permission. These changes fit naturally into the existing `NetRadioApp` Composable and the `PlayerManager.startService` call site, without requiring changes to `PlaybackService`, whose job remains limited to creating the `NotificationChannel`, wiring `PlayerNotificationManager`, and maintaining the foreground lifecycle.