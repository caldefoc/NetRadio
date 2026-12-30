# Foreground Service Lifecycle & Player Binding

<cite>
**Referenced Files in This Document**
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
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

## Introduction

NetRadio plays internet radio streams through a foreground service that keeps audio playing even when the user leaves the app. The `PlaybackService` owns the Media3 notification and lifecycle, while `PlayerManager` is the single shared source of truth for the underlying ExoPlayer instance, current station, play state, now-playing metadata, and error state.

This document explains how the two components cooperate:

- The activity and screens call `PlayerManager.play(...)` or `togglePlayPause()`.
- `PlayerManager` creates or reuses one ExoPlayer, prepares it, and requests a foreground service start.
- `PlaybackService.onCreate()` creates a low-importance notification channel, binds the shared player to `PlayerNotificationManager`, updates media description text from player metadata, and registers an idle listener that stops the service when playback becomes idle.
- `onStartCommand` returns a sticky behavior so Android can restart the service after a memory-pressure kill, but only when there is still something meaningful to play.

The design goal is simple: the stream continues during Home presses, configuration changes, screen navigation, and process restarts until the user taps Stop or playback reaches a terminal idle state.

[No sources needed since this section provides general project context]

## Project Structure

The playback system lives under two packages with one manifest entry:

```mermaid
graph TB
    A["Activity Screens<br/>NowPlayingScreen"] --> B["PlayerManager"]
    B --> C["ExoPlayer Instance"]
    B --> D["Foreground Service Start Request"]
    D --> E["PlaybackService"]
    E --> F["PlayerNotificationManager"]
    F --> C
    E --> G["Idle Listener<br/>Stops on STATE_IDLE"]
```

**Diagram sources**
- [NowPlayingScreen.kt:140-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L140-L200)
- [PlayerManager.kt:140-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L140-L182)
- [PlaybackService.kt:25-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L25-L97)

| Area | Responsibility |
|---|---|
| `ui/screens` | Collects player state flows and forwards user actions to `PlayerManager`. |
| `player` | Owns the singleton ExoPlayer, queue handling, UI-facing state flows, and background-service coordination. |
| `playback` | Owns the foreground lifecycle, notification channel, transport actions, and idle cleanup. |
| Manifest | Declares `INTERNET`, location permissions, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, and the unexported media-playback service. |

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components

### PlaybackService

`PlaybackService` extends Android `Service` and coordinates three resources:

1. A `NotificationChannel` created in `onCreate` with the string constant value `"netradio_playback"`.
2. A `PlayerNotificationManager` bound to the shared ExoPlayer instance obtained from `PlayerManager.getOrCreatePlayer(context)`.
3. An idle listener that calls `stopForeground(STOP_FOREGROUND_REMOVE)` followed by `stopSelf()` when `Player.STATE_IDLE` is observed.

Key responsibilities:

- **Notification creation.** `buildNotification` returns a persistent notification marked as ongoing so it survives normal UI navigation.
- **Media description synchronization.** The adapter reads `player.mediaMetadata.title` and `.artist` so the system notification follows track information published by the stream.
- **Binding to the shared player.** Instead of creating its own player, the service retrieves it from `PlayerManager` and installs the idle listener once.
- **Foreground registration.** `startForeground(1001, notification)` keeps the process alive while playback runs.
- **Sticky restart handling.** When Android calls `onStartCommand` without an intent and no media item remains, the service removes itself rather than restarting into an empty session. Otherwise it re-binds the foreground notification and returns `START_STICKY`.

The returned flag matters: `START_STICKY` tells Android the service should be restarted if killed, while the internal check prevents an endless empty-loop restart.

**Section sources**
- [PlaybackService.kt:25-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L25-L97)
- [AndroidManifest.xml:20-28](file://app/src/main/AndroidManifest.xml#L20-L28)

### PlayerManager

`PlayerManager` is declared as an object, making it a singleton available across activities, fragments, services, and background work within the application lifetime. It exposes four read-only state flows:

| State Flow | Purpose |
|---|---|
| `currentStation` | Most recently selected station. |
| `isPlaying` | Mirror of player playing state. |
| `nowPlaying` | Title extracted from latest media metadata. |
| `error` | Last error message shown on-screen. |

Internal lifecycle details:

- `ensurePlayer(context)` builds one `ExoPlayer` the first time it is requested and caches it.
- Three listeners keep `_isPlaying`, `_nowPlaying`, and `_error` synchronized with player events.
- `getOrCreatePlayer(context)` is the entry point used by `PlaybackService`.
- `playQueue` and `play` prepare items, set `playWhenReady = true`, call `play()`, update flows, record recents, and request the foreground service.
- `togglePlayPause` handles both pause-to-stop and resume-from-idle paths; when the player is idle after a stop or error, it reloads the last known station before calling `prepare()` and `play()`.
- `startService` wraps `context.startForegroundService(Intent(...))` so callers do not need try-catch plumbing around foreground permission rules.
- `stop` clears player state and requests `stopService`.

Because all state flows are centralized here, every UI collects from `PlayerManager` instead of owning local player references. That is what makes the service survive activity recreation, orientation changes, and back-stack navigation while the stream continues uninterrupted.

**Section sources**
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)

## Architecture Overview

The following diagram maps the runtime interaction between screen, manager, service, notification, and player.

```mermaid
sequenceDiagram
    participant Screen as "NowPlayingScreen"
    participant Manager as "PlayerManager"
    participant Service as "PlaybackService"
    participant Notification as "PlayerNotificationManager"
    participant Player as "Shared ExoPlayer"

    Screen->>Manager: "play(station)"
    Manager->>Player: "setMediaItem + prepare"
    Manager->>Player: "play()"
    Manager->>Service: "startForegroundService"
    Service->>Notification: "bind player"
    Service->>Player: "register idle listener"
    Note over Service,Player: "Foreground session active"
    Player-->>Service: "STATE_PLAYING"
    Player-->>Notification: "mediaMetadata updates"
    Player-->>Screen: "isPlaying and nowPlaying flows"
    Player->>Service: "onPlaybackStateChanged(STATE_IDLE)"
    Service->>Service: "stopForeground + stopSelf"
```

**Diagram sources**
- [PlayerManager.kt:95-135](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L95-L135)
- [PlayerManager.kt:146-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L146-L182)
- [PlaybackService.kt:42-93](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L93)
- [NowPlayingScreen.kt:165-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L165-L200)

## Detailed Component Analysis

### Service Lifecycle Flow

The foreground lifecycle starts when the service is constructed and ends when either the user stops playback or playback naturally reaches `STATE_IDLE`.

```mermaid
flowchart TD
    Start(["App goes foreground"]) --> Play["Call PlayerManager.play(...)"]
    Play --> EnsurePlayer["Ensure shared ExoPlayer exists"]
    EnsurePlayer --> Prepare["Set media item and prepare"]
    Prepare --> StartService["Request startForegroundService"]
    StartService --> CreateService["PlaybackService.onCreate"]
    CreateService --> Channel["Create netradio_playback channel"]
    Channel --> Bind["Bind PlayerNotificationManager"]
    Bind --> AddListener["Register idle listener"]
    AddListener --> Active(["Foreground session active"])
    Active --> IdleCheck{"Player reaches STATE_IDLE?"}
    IdleCheck -->|"Yes"| Remove["Stop foreground, remove notification, stop self"]
    IdleCheck -->|"No"| Continue["Keep playing"]
    Continue --> IdleCheck
    Remove --> End(["Process is no longer required"])
```

**Diagram sources**
- [PlaybackService.kt:42-93](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L93)
- [PlayerManager.kt:146-160](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L146-L160)

#### Lifecycle Phase Reference

| Phase | Where Defined | Behavior |
|---|---|---|
| `onCreate` | `PlaybackService` | Creates low-importance channel, adapts media metadata, binds notification manager, adds idle listener, enters foreground. |
| `onStartCommand` | `PlaybackService` | Stops immediately on an empty sticky restart; otherwise registers foreground and returns sticky. |
| `onDestroy` | `PlaybackService` | Removes the idle listener, releases references, and detaches the notification player. |
| `ensurePlayer` | `PlayerManager` | Builds ExoPlayer once, attaches UI-side listeners, and caches the instance. |
| `playQueue` | `PlayerManager` | Converts stations to `MediaItem`s, prepares the queue, and starts foreground service. |
| `play` | `PlayerManager` | Adds one station, prepares, plays, updates flows, and requests foreground service. |
| `togglePlayPause` | `PlayerManager` | Handles pause, idle restore, prepare, and final `play()` call. |
| `stop` | `PlayerManager` | Clears player state and requests service stop. |

**Section sources**
- [PlaybackService.kt:25-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L25-L97)
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)

### Service Contract Details

#### Notification Channel

The channel identifier is the literal string value `"netradio_playback"`. Its label is `"Playback"` and importance is `IMPORTANCE_LOW`. Low importance means the stream stays visible without requiring immediate user attention.

A common misunderstanding is that IMPORTANCE controls whether a process is kept alive. Importance controls alerting behavior and visibility. Foreground survival is controlled by `startForeground` and the sticky start policy.

#### Sticky Restart Policy

`onStartCommand` performs an intentional guard before honoring stickiness:

1. If Android calls `onStartCommand` without an intent and the shared player has zero queued media, the service removes itself.
2. Otherwise it re-registers the foreground notification.
3. It returns `START_STICKY`.

This guard is important because Android can reconstruct a service after an OutOfMemory event. Without the guard, a rebuilt service would attempt to stay foreground without any playable content.

#### Binding Through PlayerManager

`PlaybackService` does not implement binder communication. Instead it calls:

- `PlayerManager.getOrCreatePlayer(this)`
- `exoPlayer.addListener(idleListener)`

This keeps exactly one `ExoPlayer` alive for the whole application. Activity recreation, navigation, Home button press, and configuration changes cannot create additional players because `PlayerManager.ensurePlayer` returns the cached instance after the first build.

#### UI Observation

Screens observe `PlayerManager` flows:

- `PlayerManager.currentStation`
- `PlayerManager.isPlaying`
- `PlayerManager.nowPlaying`
- `PlayerManager.error`

The Now Playing screen converts these flows into Compose state and calls `PlayerManager.togglePlayPause()` and `PlayerManager.stop(context)` from buttons. No screen holds a direct reference to the service or player.

**Section sources**
- [PlaybackService.kt:42-93](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L42-L93)
- [PlayerManager.kt:32-60](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L32-L60)
- [PlayerManager.kt:95-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L95-L182)
- [NowPlayingScreen.kt:64-82](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L64-L82)
- [NowPlayingScreen.kt:165-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L165-L200)

## Dependency Analysis

```mermaid
classDiagram
    class PlaybackService {
        -notificationManager
        -player
        -idleListener
        +onCreate()
        +onStartCommand(intent, flags, startId) int
        +onDestroy()
        +buildNotification(channelId) Notification
        +onBinder() IBinder
    }

    class PlayerManager {
        -exoPlayer
        -appContext
        -_currentStation
        -_isPlaying
        -_nowPlaying
        -_error
        +ensurePlayer(context) ExoPlayer
        +getOrCreatePlayer(context) ExoPlayer
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        +togglePlayPause() void
        +stop(context) void
        -startService(context) void
    }

    class ExoPlayer {
        +setMediaItems(items)
        +prepare()
        +play()
        +pause()
        +stop()
        +addListener(listener)
    }

    class PlayerNotificationManager {
        +setPlayer(player)
        +setSmallIconResourceId(res)
        +setMediaDescriptionAdapter(adapter)
    }

    PlaybackService --> PlayerManager : "gets shared player"
    PlaybackService --> PlayerNotificationManager : "updates notification"
    PlayerManager --> ExoPlayer : "owns single instance"
    PlaybackService --> ExoPlayer : "observes idle state"
```

**Diagram sources**
- [PlaybackService.kt:25-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L25-L97)
- [PlayerManager.kt:20-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L182)

### Coupling Summary

| Relationship | Direction | Notes |
|---|---|---|
| Screen → `PlayerManager` | Call + collect | One-directional control; no service reference. |
| `PlayerManager` → ExoPlayer | Ownership | Only one instance exists per application. |
| `PlaybackService` → `PlayerManager` | Lookup | Service obtains the shared player; it does not construct one. |
| `PlaybackService` → `PlayerNotificationManager` | Binding | Notification follows media metadata through the adapter. |
| `PlaybackService` → Service lifecycle | Internal | Idle detection drives self-termination. |

There is no circular dependency between the service and the manager. The service looks up the player, but the manager does not require knowledge of the service except for constructing an `Intent` during `startService(context)`.

## Performance Considerations

The implementation avoids most heavyweight performance pitfalls already:

1. **One ExoPlayer instance.** Repeated `play()` calls reuse the same object instead of allocating new instances per screen.
2. **Notification cost reduction.** Only title, artist, and small icon are used for the default media description. The large icon callback returns null by default, avoiding unnecessary bitmap work unless artwork is explicitly requested.
3. **Flow-based observation.** UI collects `StateFlow` values rather than polling.
4. **Foreground cleanup.** The idle listener removes the foreground notification before `stopSelf`, preventing an orphaned notification after a stopped stream.

Optimization opportunities worth considering:

- Move media artwork fetching off the main thread inside the notification metadata callback.
- Share `PendingIntent` flags across builds using stable constants to avoid redundant object construction.
- Track service lifetime separately from player lifetime when extending the app with multiple concurrent streams.
- Add explicit logging for `STATE_IDLE`, `STATE_READY`, and `STATE_BUFFERING` to distinguish a finished stream from a buffering delay.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### App Starts Service But Nothing Plays

Check for these conditions:

- Station URL may be missing. Both `play()` and `setStationItem()` require a non-blank resolved or original URL.
- The service receives an empty sticky restart. `onStartCommand` detects `intent == null && mediaItemCount == 0` and stops itself.
- `prepare()` was not called. A player must be prepared before `play()` resumes after an idle state.

### Notification Exists But Shows No Metadata

The media description adapter relies on `player.mediaMetadata.title` and `artist`. If the stream publishes no metadata, the fallback uses the app name. Updating `MediaMetadata.Builder` title and artwork in `PlayerManager` will then appear in the notification once playback starts.

### Service Does Not Restart After System Kill

Android may honor `START_STICKY`, but the empty-media guard can prevent restart if no queue exists. Verify that `playQueue` or `play` executed before termination and that the process was not terminated by a forced OOM after `onDestroy` released the player reference.

### Permission Error on Background Start

`PlayerManager.startService` wraps `startForegroundService` in a try-catch block. If Android blocks the foreground start because notifications or foreground-service permission is missing, the exception is caught and playback proceeds without a visible service. Inspect logs and grant `POST_NOTIFICATIONS` and `FOREGROUND_SERVICE` at runtime where required.

### Stream Freezes After Resume

If `togglePlayPause()` finds `STATE_IDLE`, it reloads the last station when `mediaItemCount == 0` before calling `prepare()` and `play()`. Confirm the station flows contain the last selected station. Missing `SettingsStore.addRecent` or corrupted flow state can also make the resume path fail silently.

**Section sources**
- [PlayerManager.kt:80-140](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L80-L140)
- [PlaybackService.kt:70-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L70-L97)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Conclusion

`PlaybackService` and `PlayerManager` divide responsibility cleanly:

- `PlayerManager` owns the single ExoPlayer instance and the authoritative UI-facing state.
- `PlaybackService` owns the foreground lifecycle, notification channel, transport actions, and terminal idle cleanup.
- The service does not duplicate player state; it observes the shared player through `Player.Listener` and stops itself when `STATE_IDLE` indicates that the stream is complete or failed.

The recommended integration pattern is:

1. **Start from a screen** by calling `PlayerManager.play(context, station)` or `playQueue`.
2. **Observe permission state** before initiating playback so users can grant notifications.
3. **Control playback** through `togglePlayPause()` and `stop(context)`.
4. **Read shared state** from the exported `StateFlow` properties rather than querying the service directly.

This separation lets the app survive home presses, activity recreation, and configuration changes while the audio remains audible and the notification reflects real-time media information.

[No sources needed since this section summarizes without analyzing specific files]