# Foreground Service Lifecycle Integration

<cite>
**Referenced Files in This Document**
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [MainActivity.kt](file://app/src/main/java/com/netradio/app/MainActivity.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [build.gradle.kts](file://app/build.gradle.kts)
- [strings.xml](file://app/src/main/res/values/strings.xml)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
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
10. [Appendices](#appendices)

## Introduction
This document describes the foreground service lifecycle integration behind NetRadio’s background playback. It focuses on `PlaybackService`: how it is registered, how it creates its notification channel exactly once with low importance and a badge-free notification, how it enters and exits foreground mode, how it survives Android process restarts, how it listens to `ExoPlayer` events and writes state back through `PlayerManager`, and how Android 13+ permissions influence behavior.

The goal is to make the flow understandable even without deep Android experience while keeping enough detail for implementers.

## Project Structure
Foreground playback involves four layers:

- Manifest declares the network and service permissions, the launcher activity, and an exported-disabled service with `mediaPlayback` foreground type.
- `PlayerManager` owns or retrieves a single `ExoPlayer` instance, exposes state as `StateFlow`s, and requests the service via `startForegroundService`.
- `PlaybackService` starts foreground with a low-importance notification channel, binds a `PlayerNotificationManager`, and terminates itself when playback becomes idle.
- Instrumentation tests grant `POST_NOTIFICATIONS` so notifications survive automated checks; the manual testing checklist confirms end-to-end lifecycle behavior.

```mermaid
graph TB
    subgraph "App Layer"
        Activity["MainActivity<br/>Compose UI"]
        PlayerMgr["PlayerManager<br/>ExoPlayer owner + StateFlows"]
    end

    subgraph "System Layer"
        Service["PlaybackService<br/>Service / Foreground"]
        Notification["Notification Channel + Media Notification"]
    end

    Activity --> PlayerMgr
    PlayerMgr --> Service
    Service --> Notification
    Notification -. "updates" .-> PlayerMgr
```

**Diagram sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlayListManager.kt is not present; see PlaybackService and PlayerManager sections]

## Core Components

### PlaybackService
`PlaybackService` is a plain `android.app.Service` that keeps foreground playback visible while a stream is active. Its responsibilities are:

- Create a single notification channel named `Playback` with `IMPORTANCE_LOW`.
- Build a persistent notification using the app name string from resources.
- Attach `PlayerNotificationManager` to the shared `ExoPlayer` retrieved through `PlayerManager.getOrCreatePlayer`.
- Start as foreground before binding player events.
- Stop foreground and call `stopSelf()` when the player reaches `STATE_IDLE`.

A process-owned `idleListener` detects idle transitions and triggers cleanup. The notification builder flags `setOngoing(true)` and `setOnlyAlertOnce(true)`, so the notification does not spam the shade.

**Section sources**
- [PlaybackService.kt:15-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L15-L97)
- [strings.xml:2](file://app/src/main/res/values/strings.xml#L2)

### PlayerManager
`PlayerManager` is a singleton-like Kotlin object exposing `currentStation`, `isPlaying`, `nowPlaying`, and `error` `StateFlow`s. Internally:

- A private `ExoPlayer` is created lazily once and reused across calls.
- The internally attached listener writes into those `StateFlow`s on `onIsPlayingChanged`, `onMediaMetadataChanged`, and `onPlayerError`.
- Public methods prepare and play items, write `_currentStation`, clear `_error`, and request the foreground service through `startService(context)`.
- A helper wrapper uses `startForegroundService` with a broad try/catch so UI code remains resilient if permission or OS constraints prevent immediate start.
- `togglePlayPause` handles re-preparation after stop or error and reloads the current station when the queue has been cleared by the notification Stop action.
- `stop` pauses, resets UI state flows, and stops the service.

Because `PlayerManager` writes directly to its own internal listeners instead of duplicating logic inside `PlaybackService`, the service primarily observes `Player` lifecycle rather than owning every event handler.

**Section sources**
- [PlayerManager.kt:15-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L182)

### Activity
`MainActivity` is a thin Compose host. Playback entry points come from screens elsewhere in the UI, which use `PlayerManager` functions such as `playQueue`, `play`, `togglePlayPause`, and `stop`. These functions drive both ExoPlayer and the foreground service.

**Section sources**
- [MainActivity.kt:9-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L9-L19)
- [PlayerManager.kt:89-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L89-L182)

## Architecture Overview

### Registration and declaration
The manifest registers:

- Network, coarse/fine location, `POST_NOTIFICATIONS`, and `FOREGROUND_SERVICE` permissions.
- The launcher activity with `exported="true"` and a normal intent-filter.
- `.playback.PlaybackService` with `exported="false"` and `foregroundServiceType="mediaPlayback"`.

An exported-disabled service cannot be started by unrelated apps, limiting exposure. Declaring `mediaPlayback` tells the system this service performs audio work.

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

### Sequence: Activity → Service → Notification → Idle termination
The following sequence shows the intended lifecycle path during normal playback startup, system restart, and idle termination.

```mermaid
sequenceDiagram
    participant Activity as "App UI via PlayerManager"
    participant PlayerMgr as "PlayerManager"
    participant System as "Android System"
    participant Svc as "PlaybackService"
    participant Player as "ExoPlayer"
    participant Notif as "PlayerNotificationManager"

    Activity->>PlayerMgr: playQueue or play(station)
    PlayerMgr->>PlayerMgr: ensurePlayer()<br/>prepare()
    PlayerMgr->>Svc: startForegroundService(Intent)
    activate Svc
    Svc->>System: createNotificationChannel(IMPORTANCE_LOW)
    Svc->>Notif: build with channelId and descriptionAdapter
    Notif->>Player: setPlayer()
    Svc->>System: startForeground(channelId, notification)
    Svc->>Player: addListener(idleListener)
    Notif-->>PlayerMgr: media metadata updated
    PlayerMgr-->>UI: update StateFlows

    Note over Svc,Player: If Android kills and restarts the process
    System->>Svc: onStartCommand(intent = null)
    Svc->>Player: getOrCreatePlayer()
    alt player.mediaItemCount == 0
        Svc->>System: stopForeground(REMOVE) + stopSelf()
    else queue exists
        Svc->>System: startForeground again
    end

    Note over Player,Notif: Stream finishes or fails
    Player->>Svc: onPlaybackStateChanged(IDLE)
    Svc->>System: stopForeground(REMOVE)
    Svc->>Svc: stopSelf()
```

**Diagram sources**
- [PlayerManager.kt:89-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L89-L182)
- [PlaybackService.kt:30-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L30-L97)

## Detailed Component Analysis

### Registration and Notification Channel Creation
Registration behavior is governed by both manifest declarations and `onCreate`.

| Aspect | Implementation detail | Why it matters |
|---|---|---|
| Service export | `android:exported="false"` | Prevents third-party components from invoking the service. |
| Foreground type | `foregroundServiceType="mediaPlayback"` | Identifies this service as media work for system policy and battery optimization. |
| Notification permission | `<uses-permission ... POST_NOTIFICATIONS />` | Required for Android 13+; denied at runtime degrades gracefully. |
| Service foreground permission | `<uses-permission ... FOREGROUND_SERVICE />` | Must be granted on newer platforms. |
| Channel creation | Exactly once per process start inside `onCreate` with `IMPORTANCE_LOW` | Low importance prevents intrusive banners and locks down alertness. |
| Badge flag | Badge is not enabled by default | Keeps the app quiet until explicitly requested elsewhere. |

`NotificationManager.createNotificationChannel` is idempotent in practice on modern Android versions; however, creating the same channel on every process start is still intentional here because each `onCreate` needs the channel available before `startForeground` runs.

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlaybackService.kt:52-70](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L52-L70)

### Starting as Foreground
`PlaybackService` establishes foreground status after constructing the notification channel and attaching `PlayerNotificationManager`:

1. `onCreate` obtains the channel ID.
2. It builds `PlayerNotificationManager` with `IMPORTANCE_LOW`, a media description adapter, and actions for previous/next/stop.
3. `setPlayer(exoPlayer)` wires notification updates to the shared player.
4. `startForeground` receives a stable channel identifier and a small persistent notification built from the app string.

`onStartCommand` returns `START_STICKY` unless the process was restarted without an intent and the player currently holds zero items, in which case it immediately removes foreground status and stops itself. Returning `START_NOT_STICKY` in that guard avoids a stale playback loop.

When stopping naturally, the service uses `stopForeground(STOP_FOREGROUND_REMOVE)` followed by `stopSelf()`. In contrast, `START_STICKY` controls only whether the system relaunches the component after an OOM kill; it does not decide whether a running instance should display a notification while active. The combination ensures the notification disappears when no content is queued, while the system may still restart a valid queue.

**Section sources**
- [PlaybackService.kt:30-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L30-L97)

### START_STICKY Semantics
`START_STICKY` allows Android to restart `PlaybackService` after an OOM kill. Because the implementation relies on `PlayerManager.getOrCreatePlayer`, a restarted process shares the application-wide `ExoPlayer` reference rather than receiving a newly prepared player instance automatically:

- If the player has no media items left, `onStartCommand` removes foreground mode and stops the service.
- If media is present, it re-establishes foreground mode and leaves the existing player driving playback.
- If the user previously pressed Stop through the notification, `PlayerNotificationManager` configured with `setUseStopAction(true)` clears the player queue. On restart, the queue is empty and the service shuts down instead of attempting to resume playback silently.

This design makes sticky restart safe: Android may bring the service back, but it will not restart audio that should have ended.

**Section sources**
- [PlaybackService.kt:30-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L30-L97)
- [PlayerManager.kt:89-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L89-L182)

### Listener Registration Lifecycle
The service maintains two listener responsibilities:

- The service-level idle listener is added in `onCreate` and removed in `onDestroy`. It reacts specifically to `Player.STATE_IDLE` by removing foreground mode and calling `stopSelf()`.
- `PlayerManager` adds an internal listener when `ensurePlayer` first creates the `ExoPlayer`. That listener updates the exposed `StateFlow`s used by UI composable states.

This separation keeps responsibility clean:

| Concern | Owner | Target |
|---|---|---|
| Playing vs idle service lifecycle | `PlaybackService.idleListener` | `Player.STATE_IDLE` |
| Play/pause state, now-playing title, errors | `PlayerManager.internal listener` | `StateFlow` values consumed by Compose screens |
| Notification text/icon/actions | `PlayerNotificationManager` bound to the same `ExoPlayer` | System media notification |

`onDestroy` also detaches `notificationManager.setPlayer(null)` and clears references, allowing garbage collection after the service ends.

**Section sources**
- [PlaybackService.kt:22-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L97)
- [PlayerManager.kt:38-57](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L38-L57)

### Permission Handling on Android 13+
On Android 13 and later, posting notifications requires `POST_NOTIFICATIONS`. The app declares the permission in the manifest and relies on the standard runtime prompt from the host activity chain. `PlayerManager.startService` wraps the call in a try/catch block so a missing permission does not crash the UI thread.

If the user denies the permission:

- The foreground service request may fail at the system boundary.
- Audio can still play within the process because `ExoPlayer` is owned separately from the notification layer.
- The user-visible result is background-only playback without a persistent media notification, plus the possibility of the service terminating sooner because foreground mode could not be established.

The automated instrumentation test grants `POST_NOTIFICATIONS` on Android 13+, which means the automated coverage assumes the notification permission is approved. Users who deny it observe degraded behavior intentionally.

Regarding `android:enableOnBackInvokedCallback`, this project does not override system back navigation behavior in the analyzed files, so it does not interfere with the launcher icon’s back-invoked behavior.

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlayerManager.kt:156-163](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L156-L163)
- [NetRadioUiTest.kt:31-45](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L31-L45)
- [TESTING.md:40-47](file://docs/TESTING.md#L40-L47)

### Common Failure Paths

| Failure | Cause | Current behavior and risk |
|---|---|---|
| No notification shown | Missing or inaccessible `POST_NOTIFICATIONS` on Android 13+, or `startForeground` denied by the system | Playback can continue in-process without visibility; the service may be considered abandoned if foreground mode never succeeded. |
| Duplicate channel crash on API 26+ | Creating a channel with conflicting attributes under the same ID | `createNotificationChannel` uses the same channel ID throughout this class, so duplicate creation is not expected to crash. However, any other module recreating a channel with mismatched importance would conflict. |
| Service lingering after playback | Missing idle handling or not clearing the player queue | Fixed by `onPlaybackStateChanged` detecting `STATE_IDLE` and calling `stopForeground` plus `stopSelf`; also guarded in `onStartCommand` when `mediaItemCount == 0`. |
| Stale playback after OOM restart | Restarting while no media remains | Guarded by checking `player?.mediaItemCount == 0`. Sticky restart only retains foreground when meaningful content exists. |
| Notification outliving stream | Forgetting to remove foreground mode | Removed explicitly in both idle detection and the empty-queue sticky guard. |

**Section sources**
- [PlaybackService.kt:22-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L97)
- [PlayerManager.kt:126-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L126-L182)
- [NetRadioUiTest.kt:31-45](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L31-L45)

## Dependency Analysis

```mermaid
classDiagram
    class MainActivity {
        +onCreate(bundle)
    }

    class PlayerManager {
        -exoPlayer : ExoPlayer?
        -appContext : Context?
        +isPlaying : StateFlow~Boolean~
        +nowPlaying : StateFlow~String?~
        +currentStation : StateFlow~Station?~
        +playQueue(context, stations, index)
        +play(context, station)
        +togglePlayPause()
        +stop(context)
    }

    class PlaybackService {
        -notificationManager : PlayerNotificationManager?
        -player : Player?
        +onCreate()
        +onStartCommand(intent, flags, id)
        +onDestroy()
        -buildNotification(channelId)
    }

    class ExoPlayer
    class PlayerNotificationManager
    class NotificationManager

    PlayerManager --> ExoPlayer : "owns / retrieves"
    PlaybackService --> ExoPlayer : "binds PlayerNotificationManager"
    PlaybackService --> PlayerNotificationManager : "creates"
    PlaybackService --> NotificationManager : "creates channel"
    MainActivity --> PlayerManager : "observes StateFlows"
```

**Diagram sources**
- [PlaybackService.kt:15-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L15-L97)
- [PlayerManager.kt:15-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L182)
- [MainActivity.kt:9-19](file://app/src/main/java/com/netradio/app/MainActivity.kt#L9-L19)

Key dependencies:

- `PlaybackService` depends on `PlayerManager.getOrCreatePlayer` and `androidx.media3.ui.PlayerNotificationManager`.
- `PlayerManager` depends on Media3 `ExoPlayer` and calls `startForegroundService`.
- Both depend on Android APIs defined in compile SDK 34, as specified in the Gradle config.

**Section sources**
- [build.gradle.kts:12-25](file://app/build.gradle.kts#L12-L25)
- [PlayerManager.kt:1-20](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L20)
- [PlaybackService.kt:1-14](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L14)

## Performance Considerations

- **Single long-lived player.** `PlayerManager` creates one `ExoPlayer` for the process and caches it, avoiding expensive preparation across plays.
- **Low-importance channel.** `IMPORTANCE_LOW` prevents loud or blocking alerts, reducing user friction and perceived performance issues.
- **Badge disabled by default.** Keeping badges off avoids unnecessary launcher icon refresh overhead.
- **Minimal UI work in service listeners.** The service’s listener only watches idle state; heavy UI-related updates happen through already-batched `StateFlow` emission in `PlayerManager`.
- **Notification reuse.** `setOnlyAlertOnce(true)` suppresses repeated heads-up interactions during repeated playback state changes.
- **Lifecycle safety.** Removing the listener and detaching the player in `onDestroy` reduces retained reference risks after service death.

[No sources needed since this section provides general guidance grounded by earlier file analysis]

## Troubleshooting Guide

| Symptom | Likely cause | Fix or verification |
|---|---|---|
| Audio plays but no notification appears on Android 13+ | `POST_NOTIFICATIONS` denied at runtime | Grant in Settings or accept the prompt; verify manifest declaration. Automated tests demonstrate granting behavior. |
| Service starts but notification crashes or is removed immediately | Channel created with conflicting attributes by another component | Ensure every module uses the same channel ID and `IMPORTANCE_LOW`. |
| Notification stays after playback ends | Idle listener not triggered or `stopForeground` missing | Verify `onPlaybackStateChanged` handles `STATE_IDLE`, and confirm `STOP_FOREGROUND_REMOVE` usage. |
| Background playback resumes unexpectedly after reboot or OOM | Process restarted with existing `ExoPlayer` | Confirm `onStartCommand` checks `mediaItemCount == 0`. After Stop, the queue is empty, so the service should terminate itself. |
| Mini-player works but service cannot persist | Foreground start exception swallowed in `PlayerManager.startService` | Inspect logs around service start; confirm `FOREGROUND_SERVICE` permission and OS behavior. |
| Manual tests pass but automated tests do not show notification | Test harness did not grant permission | The provided UI test grants `POST_NOTIFICATIONS` on Android 13+ and sets MIUI app-ops accordingly. |

**Section sources**
- [PlaybackService.kt:22-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L97)
- [PlayerManager.kt:156-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L156-L182)
- [NetRadioUiTest.kt:31-45](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L31-L45)
- [TESTING.md:32-47](file://docs/TESTING.md#L32-L47)

## Conclusion
NetRadio’s foreground service integrates cleanly with Media3 by sharing one `ExoPlayer` across the app and letting `PlaybackService` focus on foreground lifecycle and idle termination. The notification channel uses `IMPORTANCE_LOW` and a non-alerting badge policy to avoid disturbing users. `START_STICKY` survives process loss safely because the service validates the player queue before resuming. Event handling is split between a lightweight idle listener in the service and richer `StateFlow` updates in `PlayerManager`, ensuring the UI refreshes efficiently. Graceful degradation on missing Android 13+ permissions keeps playback functional while making the notification opt-in from the system’s perspective.

[No sources needed since this section summarizes without analyzing additional files]

## Appendices

### End-to-end lifecycle checklist
Use the manual release checklist to validate real-device behavior:

- Cold start prompts for notification permission once on Android 13+.
- Selecting a station starts audio and shows the notification.
- Pressing Home keeps audio playing.
- Pressing Stop in the notification hides it and destroys the service.
- Resuming playback restores the notification.
- App theme, rotation, favorites, search, recents, and backup/restore remain unaffected by these changes.

**Section sources**
- [TESTING.md:40-47](file://docs/TESTING.md#L40-L47)