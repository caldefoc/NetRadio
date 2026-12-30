# Feature: Background Playback & Notifications

<cite>
**Referenced Files in This Document**
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [NetRadioApp.kt](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
</cite>

## Table of Contents
1. Introduction
2. Project Structure
3. Core Components
4. Architecture Overview
5. Detailed Component Analysis
6. Dependency Analysis
7. Performance Considerations
8. Troubleshooting Guide
9. Conclusion

## Introduction

This document explains how NetRadio plays radio streams while running in the background and how its media notification subsystem works. The central component is `PlaybackService`, an Android foreground service that owns a persistent Media3 notification and keeps the app visible even when the user leaves the app. It cooperates with `PlayerManager`, a process-wide wrapper around a shared `ExoPlayer` instance, so playback survives activity navigation and system UI transitions.

The subsystem handles:

- Creating a stable playback notification channel on service start.
- Publishing a low-importance ongoing notification.
- Updating the notification title and artist from the current stream metadata.
- Responding to notification actions such as play/pause toggle, previous track, next track, and stop.
- Self-terminating when playback reaches the idle state.
- Declaring required Android permissions.
- Requesting the Android 13+ `POST_NOTIFICATIONS` runtime permission through `NetRadioApp`.

The documentation focuses on how these pieces connect, what each boundary guarantees, and how to extend or troubleshoot them.

## Project Structure

Background playback lives under three main locations:

- **playback**: Foreground service implementation and notification wiring.
- **player**: Shared media player lifecycle, queue handling, and public controls.
- **ui**: App shell where playback starts, where permissions are requested, and where top-level play/stop buttons delegate to `PlayerManager`.

```mermaid
graph TB
    NETRADIO_APP["NetRadioApp<br/>Compose shell"] --> PLAYER_MANAGER["PlayerManager<br/>shared ExoPlayer + StateFlow"]
    PLAYER_MANAGER --> PLAYBACK_SERVICE["PlaybackService<br/>foreground Service"]
    PLAYER_MANAGER --> EXO["Media3 ExoPlayer"]
    PLAYBACK_SERVICE --> NOTIFICATION_MANAGER["PlayerNotificationManager<br/>media-style notification"]
    PLAYBACK_SERVICE --> ANDROID_NM["NotificationManager<br/>channel + foreground notification"]
    NOTIFICATION_MANAGER --> EXO
```

**Diagram sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NetRadioApp.kt:100-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L100-L444)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components

### PlaybackService

`PlaybackService` is declared as an exported=false service with `foregroundServiceType="mediaPlayback"`. Its responsibilities include:

| Responsibility | Implementation detail |
|---|---|
| Notification channel | Created inside `onCreate` using a stable ID `netradio_playback` and `IMPORTANCE_LOW`. |
| Foreground entry | `startForeground(1001, buildNotification(channelId))` is called during both `onCreate` and sticky restart. |
| Sticky restart | `onStartCommand` returns `START_STICKY`, allowing Android to restart the service after process death. |
| Channel importance | `setChannelImportance(NotificationManager.IMPORTANCE_LOW)` avoids interrupting the user while retaining visibility. |
| Metadata display | `MediaDescriptionAdapter` sets content title to the track title and content text to the artist from `player.mediaMetadata`. |
| Player binding | Obtains the shared `ExoPlayer` through `PlayerManager.getOrCreatePlayer(...)`, registers an `idleListener`, and binds it to `PlayerNotificationManager`. |
| Idle shutdown | When the player reports `STATE_IDLE`, it stops the foreground notification with `STOP_FOREGROUND_REMOVE` and calls `stopSelf()`. |
| Destruction cleanup | Removes the listener, nulls out stored references, and detaches the player from `PlayerNotificationManager`. |

A small legacy fallback notification is built through `NotificationCompat.Builder` for the initial foreground status, while the rich media controls come from `PlayerNotificationManager`.

**Section sources**
- [PlaybackService.kt:18-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L97)
- [AndroidManifest.xml:23-28](file://app/src/main/AndroidManifest.xml#L23-L28)

### PlayerManager

`PlayerManager` is a singleton exposing typed `StateFlow` values for the current station, playing state, now-playing string, and error message. It creates one application-scoped `ExoPlayer` and exposes operations used by screens.

Important behaviors related to background playback:

- `ensurePlayer` builds audio attributes with music content type and media usage before constructing the player.
- Play methods populate media items, call `prepare()`, then start playback.
- `togglePlayPause()` handles the transition between pause, idle-after-stop, and active playback.
- After stop or playback failure, the player can be idle; `togglePlayPause()` reloads the most recent station, prepares again, and restarts the service if necessary.
- Internal `startService(context)` calls `context.startForegroundService(...)` with `PlaybackService::class.java`.
- `stop(context)` calls `p.stop()`, clears the playing flag, and attempts to stop the service.

Because `PlayerManager.playQueue` and `play` invoke `startService`, starting playback automatically activates the foreground service boundary even though the app is still in the foreground.

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)

### Android Manifest Declarations

The manifest adds relevant runtime declarations:

| Declaration | Purpose |
|---|---|
| `android.permission.POST_NOTIFICATIONS` | Declares that Android 13+ requires explicit runtime consent. |
| `android.permission.FOREGROUND_SERVICE` | Declares use of the foreground-service contract. |
| `.playback.PlaybackService` | Registers the service as non-exported with the media playback foreground-service type. |

The launcher activity remains exported because it must receive the LAUNCHER intent. The service itself is intentionally not exported so only the app's own components may start it.

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Architecture Overview

The overall flow connects screen interactions to shared playback state and then to a persistent notification.

```mermaid
sequenceDiagram
    participant Screen as "NowPlaying / stations screen"
    participant App as "NetRadioApp"
    participant PM as "PlayerManager"
    participant FM as "Foreground method layer"
    participant SVC as "PlaybackService"
    participant NNM as "PlayerNotificationManager"
    participant NM as "NotificationManager"
    participant Player as "ExoPlayer"

    Screen->>App: User selects a station
    App->>PM: play(station) or playQueue(stations, index)
    PM->>Player: setMediaItems + prepare + playWhenReady + play
    PM->>FM: startForegroundService(Intent(PlaybackService))
    FM-->>SVC: onCreate
    SVC->>NM: createNotificationChannel(IMPORTANCE_LOW)
    SVC->>NM: startForeground(id, basic notification)
    SVC->>NNM: setPlayer(player)
    SVC->>Player: addListener(idleListener)
    Player->>PM: isPlaying / mediaMetadata change
    Player->>SVC: STATE_IDLE
    SVC->>NM: stopForeground(STOP_FOREGROUND_REMOVE)
    SVC->>SVC: stopSelf()
```

**Diagram sources**
- [PlayerManager.kt:83-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L83-L182)
- [PlaybackService.kt:36-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L36-L97)
- [AndroidManifest.xml:23-28](file://app/src/main/AndroidManifest.xml#L23-L28)

## Detailed Component Analysis

### PlaybackService Lifecycle and Notification Wiring

`onCreate` performs five major steps:

1. Creates the `netradio_playback` notification channel with `IMPORTANCE_LOW`.
2. Builds a `MediaDescriptionAdapter` returning the player title as content title, artist as subtitle, and launching `MainActivity` when the content area is tapped.
3. Obtains the shared `ExoPlayer` through `PlayerManager.getOrCreatePlayer(this)`.
4. Registers the `idleListener` and wires the player into `PlayerNotificationManager`.
5. Calls `startForeground(1001, ...)` with a stable ID and a basic notification builder.

`onStartCommand` protects against a destructive sticky restart. If the incoming intent is null and the player has no media items, the service removes its foreground notification and stops itself. Otherwise it re-establishes the foreground notification and returns `START_STICKY`.

`onDestroy` removes the idle listener and detaches the player from the notification manager to avoid leaking callbacks after the service is destroyed.

#### Notification action behavior

`PlayerNotificationManager.Builder` enables:

- Stop action via `setUseStopAction(true)`.
- Next action via `setUseNextAction(true)`.
- Previous action via `setUsePreviousAction(true)`.

The current implementation does not override those default action handlers, so action dispatch depends on default Media3 behavior. To obtain deterministic control, callers should intercept actions through Media3's action-dispatch APIs or customize `PlayerNotificationManager`. The codebase already provides the corresponding higher-level operations in `PlayerManager.togglePlayPause()` and `PlayerManager.stop(context)`.

```mermaid
flowchart TD
    Start(["App starts playback"]) --> CreateChannel["PlaybackService.onCreate creates netradio_playback channel"]
    CreateChannel --> BuildPlayer["Get shared ExoPlayer from PlayerManager"]
    BuildPlayer --> RegisterIdle["Register idleListener"]
    RegisterIdle --> BindNotification["Bind player to PlayerNotificationManager"]
    BindNotification --> StartForeground["startForeground(1001, notification)"]
    StartForeground --> Playing{"Player is playing?"}
    Playing -->|"Yes"| UpdateMeta["PlayerNotificationManager updates title and artist"]
    UpdateMeta --> Controls["User interacts with notification controls"]
    Controls --> Toggle{"Toggle play/pause?"}
    Toggle -->|"Play"| PMPlay["PlayerManager.togglePlayPause()"]
    Toggle -->|"Pause"| PMPause["PlayerManager.togglePlayPause()"]
    PMPlay --> UpdateMeta
    PMPause --> UpdateMeta
    Controls --> Stop{"Stop pressed?"}
    Stop -->|"Yes"| PMStop["PlayerManager.stop()"]
    PMStop --> ClearState["Clear flows and remove service"]
    UpdateMeta --> StateCheck{"Player reached STATE_IDLE?"}
    StateCheck -->|"Yes"| RemoveFG["stopForeground(STOP_FOREGROUND_REMOVE)"]
    RemoveFG --> SelfStop["stopSelf()"]
    SelfStop --> End(["Process can be reclaimed"])
    StateCheck -->|"No"| KeepRunning(["Keep foreground service alive"])
```

**Diagram sources**
- [PlaybackService.kt:36-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L36-L97)
- [PlayerManager.kt:144-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L144-L182)

**Section sources**
- [PlaybackService.kt:36-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L36-L97)

### Binding Between PlaybackService and PlayerManager

The binding is intentionally loose but reliable:

| Boundary | Direction | Rule |
|---|---|---|
| PlaybackService → PlayerManager | Service reads and registers a listener | Uses `getOrCreatePlayer(context)` once during `onCreate`. |
| PlaybackService → ExoPlayer | Service registers the same `idleListener` for self-termination | Listens for `STATE_IDLE`. |
| PlayerManager → PlaybackService | Playback helpers call `startForegroundService` internally | Avoids making every UI path responsible for service startup. |
| PlayerManager → ExoPlayer | All player construction and control goes through `PlayerManager` | Prevents duplicate players. |

There is one notable coupling gap worth understanding: `PlayerManager.ensurePlayer` is not bound to the same service instance used by `PlaybackService`. Consequently, calling `getOrCreatePlayer` from outside the service can construct another `ExoPlayer` when run from an unbound caller context. For this feature's intended flow, UI screens route through `play` or `playQueue`, which already start `PlaybackService`; the service then reuses the same shared instance through its own `getOrCreatePlayer(this)` call.

#### Player lifecycle states around playback

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "prepare()"
    Preparing --> Buffering : "playWhenReady = true"
    Buffering --> Playing : "play()"
    Buffering --> Error : "stream unavailable"
    Playing --> Paused : "pause()"
    Paused --> Playing : "play()"
    Playing --> Idle : "stop()"
    Error --> Idle : "recover or clear"
    Idle --> LoadingStation : "togglePlayPause after stop"
    LoadingStation --> Playing : "station available"
    Idle --> [*] : "process terminated"
```

[No sources needed since this diagram shows conceptual media3 state transitions rather than exact source mappings]

**Section sources**
- [PlayerManager.kt:35-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L35-L182)
- [PlaybackService.kt:18-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L97)

### Android 13+ Notification Permission Gate

In `NetRadioApp`, a launcher effect requests `POST_NOTIFICATIONS` on API level 33 and above. The launcher uses `ActivityResultContracts.RequestPermission()` and is created through `rememberLauncherForActivityResult`.

Current gate characteristics:

| Aspect | Current behavior | Guidance |
|---|---|---|
| Detection | `Build.VERSION.SDK_INT >= TIRAMISU` | Stable detection approach. |
| Prompt target | `Manifest.permission.POST_NOTIFICATIONS` | Correct permission constant. |
| Launch timing | Inside `LaunchedEffect(Unit)` | Runs when the composable enters composition. |
| Completion callback | Empty lambda `{ }` | No rejection path is surfaced currently. |
| Backward compatibility | Guard prevents prompt below Android 13 | Does not affect older devices. |
| Blocking behavior | None | `play` and `playQueue` proceed regardless of grant result. |

A robust production extension would keep the launcher reference alive beyond `Unit` launch so repeated configuration changes do not show redundant dialogs, store the permission check in a reusable scope, return a boolean from the permission request flow, and block `play` until granted while showing a user-facing reason explaining why notifications are required.

```mermaid
flowchart TD
    AppCompose["NetRadioApp composition"] --> VersionCheck{"SDK ≥ 33?"}
    VersionCheck -->|"No"| Continue["Continue without runtime prompt"]
    VersionCheck -->|"Yes"| CreateLauncher["Create ActivityResultLauncher for POST_NOTIFICATIONS"]
    CreateLauncher --> ShowPrompt["launcher.launch(permission)"]
    ShowPrompt --> Result{"Grant?"}
    Result -->|"Granted"| Continue
    Result -->|"Denied"| ShowReason["Explain why notifications are required"]
    ShowReason --> ManualSettings["Guide user to open Settings"]
    ManualSettings --> Continue
```

[No sources needed since this diagram shows the conceptual permission gate and suggested improvement rather than exact file mappings]

**Section sources**
- [NetRadioApp.kt:112-133](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L112-L133)
- [AndroidManifest.xml:4-7](file://app/src/main/AndroidManifest.xml#L4-L7)

### Self-Termination Logic

Self-termination is driven by the player reaching `STATE_IDLE`:

1. `PlaybackService.idleListener.onPlaybackStateChanged` compares the reported state against `Player.STATE_IDLE`.
2. If equal, it calls `stopForeground(STOP_FOREGROUND_REMOVE)` to remove the foreground notification.
3. It then calls `stopSelf()` so Android can reclaim the service process.
4. `onStartCommand` adds a second guard: a null intent plus an empty media queue means there is nothing to resume after a sticky restart, so it exits immediately.
5. `onDestroy` removes the listener, clears player and notification-manager fields, and lets the base service finish teardown.

The combination ensures the service does not survive indefinitely after playback ends. The `STOP_FOREGROUND_REMOVE` flag makes removal permanent instead of temporarily hiding the notification.

```mermaid
flowchart TD
    IdleEvent["Player.onPlaybackStateChanged"] --> Check{"State == STATE_IDLE?"}
    Check -->|"No"| Ignore["Keep service running"]
    Check -->|"Yes"| RemoveNotification["stopForeground(STOP_FOREGROUND_REMOVE)"]
    RemoveNotification --> StopSelf["stopSelf()"]
    StopSelf --> DestroyOnCall["onDestroy runs"]
    DestroyOnCall --> Unregister["Remove listener and detach PlayerNotificationManager"]
    Unregister --> Reclaim["Process eligible for garbage collection"]
    DestroyOnCall --> ProcessDead["System kills service"]
```

**Diagram sources**
- [PlaybackService.kt:24-34](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L34)
- [PlaybackService.kt:81-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L81-L96)

**Section sources**
- [PlaybackService.kt:24-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L96)

### Practical Usage Examples

#### Starting the service from a screen

A screen can start playback through `PlayerManager` instead of directly touching `PlaybackService`:

- Call `PlayerManager.play(context, station)` for single-stream playback.
- Call `PlayerManager.playQueue(context, stations, startIndex)` for queue playback.
- Both methods internally call `startService(context)`, which invokes `startForegroundService` for `PlaybackService`.
- After navigation, users can press the toolbar play/pause icon, which calls `PlayerManager.togglePlayPause()`.
- Pressing the stop icon calls `PlayerManager.stop(context)`.

These paths are demonstrated by `AddByUrlScreen.onPlay`, `StationDetailScreen.onPlay`, and the bottom bar inside `NetRadioApp`.

**Section sources**
- [NetRadioApp.kt:200-232](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L200-L232)
- [NetRadioApp.kt:360-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L360-L444)
- [PlayerManager.kt:63-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L63-L182)

#### Observing permission state

To observe the current permission state, read Android's package permissions for `POST_NOTIFICATIONS` at the point where playback is requested. Return early with a user-friendly explanation when denied, and offer a Settings redirect so the user can enable notifications manually. Do not block all app features—only playback-dependent UI such as the media notification should remain inactive until permission is granted.

Currently, `NetRadioApp` launches the request without inspecting the outcome. Add a local permission state holder, cache the launcher reference across recomposition, and surface the denial state before calling `PlayerManager.play`.

**Section sources**
- [NetRadioApp.kt:112-133](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L112-L133)

#### Overriding notification actions for custom control

To make notification controls map deterministically to app logic:

| Action | Recommended mapping | Required hook |
|---|---|---|
| Play/Pause | Call `PlayerManager.togglePlayPause()` | Custom `setActions` or action dispatcher on `PlayerNotificationManager`. |
| Next | Advance queue index and call `playQueue(stations, newIndex)`. | Override next-action handler. |
| Previous | Decrease queue index and call `playQueue(stations, newIndex)`. | Override previous-action handler. |
| Stop/Cancel | Call `PlayerManager.stop(context)` and let the idle listener remove the notification. | Override stop-action handler. |

The current `PlaybackService` enables these actions but does not override their handlers, so extending them requires adding action configuration into `onCreate` before `startForeground` runs. Always bind the updated player to the notification manager after replacing the action dispatcher.

**Section sources**
- [PlaybackService.kt:48-79](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L48-L79)
- [PlayerManager.kt:144-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L144-L182)

## Dependency Analysis

```mermaid
graph LR
    MANIFEST["AndroidManifest.xml"] --> SVC["PlaybackService"]
    APP["NetRadioApp"] --> PM["PlayerManager"]
    SCREENS["Stations / Search / NowPlaying"] --> PM
    PM --> SVC
    PM --> EXO["Media3 ExoPlayer"]
    SVC --> PM
    SVC --> NNM["PlayerNotificationManager"]
    SVC --> ANM["NotificationManager"]
    ANM --> CHANNEL["netradio_playback channel"]
```

**Diagram sources**
- [AndroidManifest.xml:23-28](file://app/src/main/AndroidManifest.xml#L23-L28)
- [PlaybackService.kt:18-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [NetRadioApp.kt:100-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L100-L444)

Dependency characteristics:

| Relationship | Cohesion | Risk |
|---|---|---|
| `PlayerManager` → `PlaybackService` | Medium | Direct class reference couples UI-layer playback logic to a specific service. |
| `PlaybackService` → `PlayerManager` | High | Service needs the singleton to access the shared player. |
| `PlaybackService` → Media3 notification types | Medium | Keeps notification wiring inside the service instead of spreading it. |
| `NetRadioApp` → `PlayerManager` | High | UI delegates control through a single surface. |
| Permission launcher in `NetRadioApp` | Low cohesion | Launcher creation and completion handling live inside the compose function body, limiting reuse. |

Potential circular coupling exists between `PlayerManager` and `PlaybackService`. Breaking it would mean moving `startForegroundService` into a dedicated coordinator or injecting a playback orchestrator interface rather than importing `PlaybackService` directly.

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [NetRadioApp.kt:1-444](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L1-L444)

## Performance Considerations

- Use only one `ExoPlayer`. `PlayerManager.ensurePlayer` caches the instance and audio attributes, avoiding repeated codec allocation.
- Keep the notification channel stable. Changing the ID or importance forces Android to recreate channel semantics and can break existing user settings.
- Attach `PlayerNotificationManager` once in `onCreate` and reuse it. Rebuilding it causes unnecessary Binder calls.
- Do not hold references to activities or short-lived contexts. The service uses `applicationContext` through `PlayerManager`, reducing leak risk.
- Avoid rebuilding the permission launcher on every recomposition. Cache it in a viewmodel or app scope.
- Treat `STATE_IDLE` aggressively. Streaming failures that leave the player idle will terminate the service after this guard; verify that failure recovery does not unintentionally kill a long-running broadcast.
- Wrap `startForegroundService` and `stopService` in try/catch blocks because unexpected permission states can throw. Both places in `PlayerManager` already do this for defensive robustness.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Notification does not appear on first launch

**Likely cause:** The notification channel is created lazily by `PlaybackService.onCreate`, which only runs after the app starts the service. If playback never starts, no channel and no foreground notification exist.

**Diagnosis:** Confirm that `play` or `playQueue` was invoked. Check whether `PlayerManager.startService(context)` executed and whether `onCreate` ran in debug logs.

**Fix:** Ensure playback triggers the service and that the user explicitly attempts to play media before expecting the notification. On Android 13+, also confirm `POST_NOTIFICATIONS` is granted.

**Section sources**
- [PlaybackService.kt:36-79](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L36-L79)
- [PlayerManager.kt:160-179](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L160-L179)
- [AndroidManifest.xml:4-7](file://app/src/main/AndroidManifest.xml#L4-L7)

### Permission dialog dismissed permanently

**Likely cause:** The user selected “Don’t ask again”, leaving the app unable to grant the permission through normal prompts.

**Diagnosis:** Ask the system for the current `POST_NOTIFICATIONS` status instead of assuming denial.

**Fix:** Detect permanent denial and show a friendly explanation pointing to System Settings. Provide an action that opens `ACTION_APPLICATION_DETAILS_SETTINGS` or the Notifications settings page. Update `NetRadioApp`'s launcher callback so it stores and inspects the result instead of ignoring it.

**Section sources**
- [NetRadioApp.kt:112-133](file://app/src/main/java/com/netradio/app/ui/NetRadioApp.kt#L112-L133)
- [AndroidManifest.xml:5](file://app/src/main/AndroidManifest.xml#L5)

### Sound muted by the OS

**Likely cause:** Android mute mode, Do Not Disturb, phone-call volume routing, or incorrect audio attributes.

**Diagnosis:** Check device mute state and `AudioAttributes` settings. In this project, `PlayerManager` builds music content type and media usage, which is normally correct. Verify the user has media volume enabled and that playback actually reached `playing` rather than remaining buffered or idle.

**Fix:** Test media volume independently of alarm or ringtone volume. If streaming fails silently, examine the `_error` flow populated by `PlayerManager.onPlayerError`.

**Section sources**
- [PlayerManager.kt:35-72](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L35-L72)
- [PlayerManager.kt:109-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L109-L122)

### Service survives activity destruction while the activity does not

**Likely cause:** This is expected design. A foreground service with `START_STICKY` can outlive an activity.

**Diagnosis:** Verify the service is started through `PlayerManager.startService`, not through a long-held direct service reference. Observe whether `nowPlaying`, `currentStation`, and `isPlaying` remain observable through `StateFlow` after navigation.

**Fix:** Let `PlayerManager` own the player lifecycle and expose only data flows. Do not assume that destroying a screen destroys playback. If temporary playback is desired, gate it behind a clearly scoped component that knows when to call `stop`.

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)
- [PlaybackService.kt:81-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L81-L96)

### Service restart loses playback position

**Likely cause:** A sticky restart with `intent == null` and `player.mediaItemCount == 0` intentionally stops the service because there is no queue to resume.

**Diagnosis:** Inspect the `onStartCommand` branch guarding `null` intent.

**Fix:** Preserve `currentStation` or queue metadata so the restarted service can rebuild items, or keep the player alive by returning a non-sticky strategy when resuming playback is not possible.

**Section sources**
- [PlaybackService.kt:81-90](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L81-L90)
- [PlayerManager.kt:144-158](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L144-L158)

## Conclusion

`PlaybackService` provides a minimal but complete foreground-playback boundary: stable channel ID, low-impact visibility, sticky restart behavior, metadata-driven notification updates, and self-termination when playback reaches idle. `PlayerManager` centralizes `ExoPlayer` ownership and exposes safe higher-level controls that automatically activate the service. Together they allow the app to continue playing after the user presses Home, while giving the notification panel meaningful media controls.

The most important areas for future hardening are closing the permission-completion loop in `NetRadioApp`, documenting and testing action handlers for `PlayerNotificationManager`, and removing the direct `PlaybackService` import from `PlayerManager` to reduce coupling. The current layout keeps the feature simple, stable, and easy to extend.

[No sources needed since this section summarizes without analyzing specific files]