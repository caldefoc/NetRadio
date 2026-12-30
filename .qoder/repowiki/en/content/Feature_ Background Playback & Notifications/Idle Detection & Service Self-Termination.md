# Idle Detection & Service Self-Termination

<cite>
**Referenced Files in This Document **
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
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
This document explains how `PlaybackService` self-terminates when playback becomes idle. When the underlying Media3 player transitions into `STATE_IDLE` — which happens after an explicit stop or an unrecoverable error — the service cleans up the media notification, clears the foreground status, and stops itself so the OS can reclaim the process. The lifecycle is driven by a registered `Player.Listener` that observes `onPlaybackStateChanged`, making the teardown logic entirely event-driven rather than poll-based.

## Project Structure
The relevant source files for this feature are small and focused:

```mermaid
graph TB
    subgraph "ui"
        NPS["NowPlayingScreen.kt"]
    end
    subgraph "player"
        PM["PlayerManager.kt"]
    end
    subgraph "playback"
        PS["PlaybackService.kt"]
    end
    subgraph "manifest"
        AM["AndroidManifest.xml"]
    end

    NPS --> PM
    PM --> PS
    AM --> PS
```

**Diagram sources **
- [NowPlayingScreen.kt:1-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L229)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components
- `PlaybackService`: A `Service` that owns the media notification and the bound `ExoPlayer` instance via `PlayerNotificationManager`. It registers a single `Player.Listener` (`idleListener`) whose callback is responsible for shutdown.
- `PlayerManager`: An object exposing the shared `ExoPlayer`, plus play/pause/stop APIs. `stop()` calls `player.stop()`, which causes the player to enter the idle state.
- `NowPlayingScreen`: The UI entry point for the Stop action. Its Stop button invokes `PlayerManager.stop(context)`.
- `AndroidManifest.xml`: Declares `PlaybackService` as `android:exported="false"` and sets `android:foregroundServiceType="mediaPlayback"`. `startForegroundService` is used throughout; there is no `android:stopWithTask` attribute, so the process can be killed while still foreground.

Key responsibilities:
- `PlaybackService.onCreate` builds the notification channel, adapts player metadata into notifications, attaches the player to `PlayerNotificationManager`, adds `idleListener`, and transitions the service into the foreground via `startForeground`.
- `PlaybackService.onStartCommand` guards against a sticky restart with an empty queue (exiting early), otherwise re-establishing the foreground.
- `PlaybackService.onDestroy` removes the listener, releases the player reference, and detaches the player from the notification manager.

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:180-195](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L180-L195)
- [AndroidManifest.xml:22-29](file://app/src/main/AndroidManifest.xml#L22-L29)

## Architecture Overview
At runtime the following collaboration chain produces self-termination on idle:

```mermaid
sequenceDiagram
    participant User as "User"
    participant UI as "NowPlayingScreen"
    participant PM as "PlayerManager"
    participant PL as "ExoPlayer (Media3)"
    participant SVC as "PlaybackService"
    participant OS as "OS / NotificationManager"

    User->>UI: Tap Stop
    UI->>PM: stop(context)
    PM->>PL: stop() + playWhenReady = false
    Note over PL: Player resets queue<br/>state -> STATE_IDLE
    PL-->>SVC: onPlaybackStateChanged(STATE_IDLE)
    SVC->>OS: stopForeground(STOP_FOREGROUND_REMOVE)
    OS-->>SVC: notification removed
    SVC->>SVC: stopSelf()
    Note over SVC,OS: OS may reclaim the process
```

**Diagram sources **
- [NowPlayingScreen.kt:186-190](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L186-L190)
- [PlayerManager.kt:165-177](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L165-L177)
- [PlaybackService.kt:22-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L31)
- [PlaybackService.kt:55-74](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L74)

## Detailed Component Analysis

### PlaybackService: Idle Listener and Teardown Order
The heart of idle-driven termination is the `idleListener` attached during `onCreate`. When `onPlaybackStateChanged` reports `Player.STATE_IDLE`, the callback executes:
1. `stopForeground(STOP_FOREGROUND_REMOVE)` — removes both the foreground binding and the persistent notification.
2. `stopSelf()` — requests the system to shut down this `Service` (and typically its hosting process).

The ordering of cleanup within the lifecycle matters because it must not touch a detached player or notification manager:
- `onDestroy` unregisters `idleListener`, clears the `player` field, and nulls out `notificationManager`. This guarantees no further callbacks reach a freed resource.
- Note that `stopForeground` + `stopSelf()` in `onCreate`'s listener run before any explicit `onDestroy` has fired, so the same fields must be safely nullable. They are declared with `?` and guarded, which avoids `NullPointerException` across those paths.

Two additional safeguards support the same goal:
- `onStartCommand` short-circuits a sticky restart with an empty queue by stopping the foreground and calling `stopSelf()`, returning `START_NOT_STICKY`.
- The media notification is built once per call of `buildNotification(channelId)` and passed into `startForeground`; changing channels inside `onStartCommand` is harmless but reuses the same id `1001`.

```mermaid
flowchart TD
    Start(["onCreate()"]) --> BuildChannel["Build NotificationChannel 'netradio_playback'"]
    BuildChannel --> CreateNotifMgr["Create PlayerNotificationManager"]
    CreateNotifMgr --> AttachPlayer["Attach ExoPlayer to Manager"]
    AttachPlayer --> AddListener["add idleListener"]
    AddListener --> SetFG["startForeground(1001, buildNotification)"]
    SetFG --> Running(["Service running"])
    Running --> StateIdle{"onPlaybackStateChanged<br/>== STATE_IDLE?"}
    StateIdle -->|Yes| RemoveFG["stopForeground(STOP_FOREGROUND_REMOVE)"]
    RemoveFG --> Exit["stopSelf()"]
    StateIdle -->|No| Running
    Exit --> End(["Process may be reclaimed"])
```

**Diagram sources **
- [PlaybackService.kt:22-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L31)
- [PlaybackService.kt:55-74](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L74)

**Section sources**
- [PlaybackService.kt:22-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L31)
- [PlaybackService.kt:55-74](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L74)
- [PlaybackService.kt:76-85](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L76-L85)
- [PlaybackService.kt:87-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L87-L96)

### PlayerManager.stop(): Driving the Idle Transition
`PlayerManager.stop()` is the programmatic entry point that starts the idle cascade:
- It retrieves the shared `exoPlayer` and calls `p.stop()`, followed by `p.playWhenReady = false`.
- `stop()` on `ExoPlayer` clears the media queue and resets its internal state to idle. Once Media3's scheduler reports back, `onPlaybackStateChanged(STATE_IDLE)` fires on all registered listeners — including the one held by `PlaybackService`.
- After that, `PlayerManager` nulls `_nowPlaying`/`_isPlaying` and calls `context.stopService(...)`, which tells Android to destroy the service if nothing else holds it. In practice, `stopSelf()` from the idle listener does the final kill.

`togglePlayPause()` also checks for `STATE_IDLE` and, if the queue is empty, reloads the last station from `_currentStation` before preparing — this prevents `stopService`-style edge cases from leaving the app stuck.

```mermaid
flowchart TD
    Entry(["PlayerManager.stop(context)"]) --> GetP["Get exoPlayer"]
    GetP --> PNull{"Player present?"}
    PNull -->|No| ExitA(["Return early"])
    PNull -->|Yes| CallStop["p.stop()"]
    CallStop --> ClearWPR["playWhenReady = false"]
    ClearWPR --> ClearState["_nowPlaying = null<br/>_isPlaying = false"]
    ClearState --> StopSvc["stopService(Intent)"]
    StopSvc --> Idling["ExoPlayer enters STATE_IDLE"]
    Idling --> Callback["PlaybackService.idleListener.onPlaybackStateChanged"]
    Callback --> Cleanup["stopForeground + stopSelf()"]
```

**Diagram sources **
- [PlayerManager.kt:165-177](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L165-L177)
- [PlaybackService.kt:22-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L31)

**Section sources**
- [PlayerManager.kt:165-177](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L165-L177)
- [PlayerManager.kt:139-156](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L139-L156)

### NowPlayingScreen: UI Trigger for Stop
The Stop icon in `NowPlayingScreen` invokes `PlayerManager.stop(ctx)`, completing the user-facing half of the flow. Play/Pause uses `togglePlayPause()`, which is aware of idle states and will reload the current station when necessary.

**Section sources**
- [NowPlayingScreen.kt:180-195](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L180-L195)
- [PlayerManager.kt:139-156](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L139-L156)

### State Machine: Notification Side-Effects Across States
The player follows Media3's standard lifecycle. Each transition has a natural effect on the active foreground notification managed by `PlayerNotificationManager`.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "setMediaItems / prepare"
    Preparing --> Playing : "prepared, buffering done"
    Playing --> Paused : "pause()"
    Playing --> Error : "network/stream error"
    Playing --> Preparing : "next/previous"
    Paused --> Playing : "play()"
    Paused --> Preparing : "prepare after stop/idle"
    Error --> Preparing : "setMediaItems / prepare"
    Error --> Idle : "unrecoverable failure"
    Playing --> Idle : "stop() -> reset queue"
    Preparing --> Idle : "stop() -> reset queue"
    Idle --> Idle : "no-op on multiple callbacks"
    note right of Idle : "Notification cleared by stopForeground<br/>Service exits via stopSelf()"
    note right of Playing : "Ongoing notification shows title,<br/>artist, play/pause/prev/next"
    note right of Paused : "Same notification; play action resumes"
    note right of Error : "Notification remains until recovery<br/>or idle teardown"
```

[No sources needed since this diagram illustrates conceptual Media3 state semantics, not exact code structure]

## Dependency Analysis
External integration points:

- `androidx.media3.common.Player` interface: defines `STATE_IDLE` and the `Listener` contract observed by `idleListener`.
- `androidx.media3.ui.PlayerNotificationManager`: manages the persistent notification and responds to play actions; setPlayer binds/unbinds the player for live metadata updates.
- `android.app.Service` + `startForeground`/`stopForeground`: declares and tears down the media foreground service.
- `android.Manifest.permission.FOREGROUND_SERVICE` and `POST_NOTIFICATIONS`: declared in the manifest to allow the behavior.

Coupling notes:
- `PlaybackService` depends on `PlayerManager.getOrCreatePlayer(this)` to obtain the singleton `ExoPlayer`; it does not own construction, only listens and notifies.
- `PlayerManager` knows about `PlaybackService` only through `startService(...)`/`stopService(...)`; it never calls service methods directly beyond those intents.

```mermaid
graph LR
    NPM["PlayerNotificationManager"] -- "setPlayer / update" --> EXO["ExoPlayer"]
    EXO -- "onPlaybackStateChanged" --> SVC["PlaybackService"]
    SVC -- "stopForeground / stopSelf" --> OS["System Server"]
    UI["NowPlayingScreen"] -- "stop()/togglePlayPause()" --> PM["PlayerManager"]
    PM -- "getOrCreatePlayer / stop" --> EXO
    MFX["Android Manifest"] -- "declares service + permissions" --> SVC
```

**Diagram sources **
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NowPlayingScreen.kt:180-195](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L180-L195)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

**Section sources**
- [PlaybackService.kt:55-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L55-L96)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Performance Considerations
- Single global listener per service instance: `PlaybackService` adds exactly one `idleListener` and removes it in `onDestroy`, keeping the `ExoPlayer` listener list minimal.
- No polling: idle detection is callback-driven; there is no timer or repeated check for `playbackState`.
- Foreground cost: notification updates happen only when metadata changes. Because `PlayerNotificationManager` handles media buttons, there is no need for extra broadcast receivers.
- Sticky behavior: `onStartCommand` returns `START_STICKY`, which means Android may recreate the service after a process kill. The guard checking `intent == null && player?.mediaItemCount == 0` makes such a restarted instance exit immediately without holding resources — this is the key mechanism preventing an idle-but-sticky process from lingering.

## Troubleshooting Guide

Common issues and resolutions tied to the idle path:

1. **Notification remains after Stop.**
   - Cause: The service was recreated (sticky restart) and called `startForeground` again before the old instance finished cleaning up.
   - Verify: Log `onStartCommand` and `onDestroyed`, then confirm `stopForeground(STOP_FOREGROUND_REMOVE)` runs inside the idle listener. The guard at `onStartCommand` should exit early if the queue is empty.

2. **Service restarts but nothing plays (process bounces).**
   - Cause: `intent == null` (system-initiated recreation) with an empty queue leads to immediate `stopSelf()`. This is expected safety, not a bug.
   - Verify: Confirm `player.mediaItemCount == 0` on the second start, which triggers `return START_NOT_STICKY`.

3. **Error paths do not stop the service.**
   - Cause: `PLAYER_ERROR` flows through `PlayerManager._error`, but the player already transitions toward idle when it cannot recover (e.g., stream gone). The idle listener still catches the eventual `STATE_IDLE`.
   - Verify: Check whether errors cause queue reset. If a transient network error recovers via `prepare()`, the idle listener is only invoked once playback actually settles idle.

4. **Leaking Player references.**
   - Ensure `onDestroy` always runs; if a crash occurs between `addListener` and `onDestroy`, the process is reclaimed automatically. Explicit `removeListener` here prevents leaks on normal destruction.

Practical examples:

- **Forcing the service to shut down programmatically:** Call `PlayerManager.stop(context)` from your UI or a test harness. Internally this calls `player.stop()` and then `stopService(...)`, after which the idle listener performs `stopForeground` + `stopSelf()`.
- **Verifying the notification disappears after stop:** Trigger stop, observe the media notification vanish, and check that `onDestroyed` logs. Use `adb shell dumpsys activity services | grep PlaybackService` to confirm the process is gone or that the foreground flag is clear.
- **Logging idle transitions during debugging:** Instrument `idleListener.onPlaybackStateChanged` to log the incoming `playbackState`. For full visibility, also log every state emitted by Media3 (`PREPARING`, `BUFFERING`, `PLAYING`, `PAUSED`, `ENDED`, `ERROR`, `IDLE`) — the idle value is what triggers teardown.

**Section sources**
- [PlaybackService.kt:22-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L22-L31)
- [PlaybackService.kt:76-85](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L76-L85)
- [PlaybackService.kt:87-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L87-L96)
- [PlayerManager.kt:165-177](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L165-L177)

## Conclusion
`PlaybackService` achieves robust, event-driven self-termination by observing `Player.STATE_IDLE`. The ordering of cleanup is deliberate: the idle callback first clears the foreground notification, then asks the service to stop itself, while `onDestroy` ensures the player listener is unregistered. `PlayerManager.stop()` initiates the cascade by resetting the queue and forcing the idle state, and `onStartCommand` protects against sticky restarts that would otherwise leave an empty, running service alive. Together these pieces guarantee the notification and process are reclaimed promptly after playback ends, fails, or is stopped by the user.