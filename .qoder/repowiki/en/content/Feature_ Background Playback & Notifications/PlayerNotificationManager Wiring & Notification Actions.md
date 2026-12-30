# PlayerNotificationManager Wiring & Notification Actions

<cite>
**Referenced Files in This Document**
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [strings.xml](file://app/src/main/res/values/strings.xml)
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
This document explains how the Media3 `PlayerNotificationManager` is wired inside `PlaybackService`, how it maps notification actions to `PlayerManager`, and how metadata, template style, and custom actions are handled. It also provides practical guidance for registering a notification listener, supplying updated `MediaMetadata` when stations change, adding custom actions via `PendingIntent`, reacting to the notification stop callback, covering accessibility considerations, and keeping playback alive through the system lock screen.

## Project Structure
The wiring relevant to notifications lives primarily in two files:
- `playback/PlaybackService.kt` — declares the foreground service, creates the `PlayerNotificationManager`, builds its channel/notification, and binds it to an `ExoPlayer` instance owned by `PlayerManager`.
- `player/PlayerManager.kt` — owns the shared `ExoPlayer` singleton, exposes `play()` / `pause()` / `stop()` / `togglePlayPause()`, and builds each `MediaItem` with `MediaMetadata` (title + artwork URI).

Supporting resources and UI:
- `data/Station.kt` — the model whose properties (name, favicon, url) feed the player and the notification metadata.
- `res/values/strings.xml` — string resource consumed by the default content title fallback.
- `ui/screens/NowPlayingScreen.kt` — uses `PlayerManager.togglePlayPause()` and `PlayerManager.stop()`, demonstrating the same action contracts that the notification uses.
- `AndroidManifest.xml` — declares the service with `foregroundServiceType="mediaPlayback"`.

```mermaid
graph TB
    subgraph "App Process"
        PM["PlayerManager<br/>ExoPlayer singleton"]
        NS["Network<br/>RadioBrowserClient"]
        Store["SettingsStore<br/>favourites/recents"]
        Screen["NowPlayingScreen"]
        SVC["PlaybackService<br/>(Foreground Service)"]
        NPM["PlayerNotificationManager"]
        CH["NotificationChannel<br/>netradio_playback"]
        NM["NotificationManager"]
        OS["System Notifications<br/>and Lock Screen"]
    end

    Screen --> PM
    PM --> NS
    PM --> Store
    PM --> SVC
    SVC --> CH
    SVC --> NM
    NM --> OS
    SVC -.binds ExoPlayer .-> NPM
    NPM --> OS
    NPM ---|metadata adapter| PM
```

**Diagram sources**
- [PlaybackService.kt:30-90](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L30-L90)
- [PlayerManager.kt:28-120](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L28-L120)

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Core Components
- `PlaybackService`: Creates a low-importance `NotificationChannel`, builds a minimal foreground `Notification`, configures a `PlayerNotificationManager` on the `ExoPlayer` obtained from `PlayerManager.getOrCreatePlayer(this)`, and enables built-in next/previous/stop actions. An idle listener terminates the foreground state once playback reaches `STATE_IDLE`.
- `PlayerManager`: A process-wide `ExoPlayer` holder. When a station plays, it constructs `MediaItem` objects whose `MediaMetadata` carries a title and artwork URI taken from `Station`. Public control points include `play(context, station)`, `playQueue(...)`, `togglePlayPause()`, and `stop(context)`.
- `Station`: Data model whose fields (name, favicon, url, urlResolved) are used both to build streams and metadata.

Key responsibilities:
- Notification lifecycle and channel creation: `PlaybackService`.
- Player ownership, metadata building, and high-level controls: `PlayerManager`.
- Intent-to-activity click payload inside `MediaDescriptionAdapter.createCurrentContentIntent`.

**Section sources**
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)
- [PlayerManager.kt:15-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L182)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

## Architecture Overview
At runtime:
1. The app calls into `PlayerManager.play(...)` or `playQueue(...)`, which prepare `MediaItem`s with `MediaMetadata` derived from `Station`.
2. `startForegroundService(Intent(PlaybackService))` brings `PlaybackService` up. On `onCreate`, it builds the channel/notification and the `PlayerNotificationManager`.
3. The `PlayerNotificationManager` is bound to the `ExoPlayer` instance via `setPlayer(exoPlayer)`. Media3 drives the visible media session and notification content automatically.
4. User interaction on the notification invokes actions bound to next/previous/stop; the default content-title/intent is resolved by `MediaDescriptionAdapter`.

```mermaid
sequenceDiagram
    participant App as "App Code / NowPlayingScreen"
    participant PM as "PlayerManager"
    participant Svc as "PlaybackService"
    participant PNM as "PlayerNotificationManager"
    participant Sys as "System Notifications"

    App->>PM: play(context, station) / playQueue(...)
    PM->>PM: Build MediaItem(s) + MediaMetadata
    PM->>Svc: startForegroundService(Intent(SVC))
    Svc->>Sys: createNotificationChannel("netradio_playback", IMPORTANCE_LOW)
    Svc->>Sys: startForeground(id, notification)
    Svc->>PNM: setPlayer(exoPlayer)
    PNM->>Sys: publish persistent media notification
    App->>PNM: setUseNextAction(true), setUsePreviousAction(true), setUseStopAction(true)
    Note over PNM,Sys: Next / Previous / Stop buttons appear automatically
```

**Diagram sources**
- [PlayerManager.kt:56-98](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L56-L98)
- [PlaybackService.kt:52-86](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L52-L86)

**Section sources**
- [PlayerManager.kt:56-98](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L56-L98)
- [PlaybackService.kt:45-90](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L45-L90)

## Detailed Component Analysis

### Notification Manager Construction in PlaybackService
The service obtains the `ExoPlayer` once per process via `PlayerManager.getOrCreatePlayer(this)`, attaches an idle listener, then constructs the manager using `PlayerNotificationManager.Builder(serviceContext, notificationId = 1001, channelId)`.

Important wiring details:
- Service context is passed to the builder so that the notification renders within the service process.
- The notification ID (`1001`) is used consistently in `Builder(..., 1001, ...)` and `startForeground(1001, ...)`.
- Channel importance is `IMPORTANCE_LOW` and matches the channel created manually.
- `setSmallIconResourceId(android.R.drawable.ic_media_play)` defines the small icon shown in the status bar.
- `setMediaDescriptionAdapter(descriptionAdapter)` supplies the title, secondary text, and the click intent for the notification body.
- Built-in actions are enabled: `setUseStopAction(true)`, `setUseNextAction(true)`, `setUsePreviousAction(true)`.
- The service calls `startForeground(1001, buildNotification(channelId))` so the OS considers the service a media playback service (`foregroundServiceType="mediaPlayback"` declared in manifest).

```mermaid
flowchart TD
    Start(["onCreate"]) --> Chan["Create NotificationChannel<br/>id='netradio_playback', IMPORTANCE_LOW"]
    Chan --> Desc["Build MediaDescriptionAdapter"]
    Desc --> PmGet["player = PlayerManager.getOrCreatePlayer(this)"]
    PmGet --> AddListener["player.addListener(idleListener)"]
    AddListener --> Builder["PlayerNotificationManager.Builder(this, 1001, channelId)"]
    Builder --> Flags["setUseStopAction / setUseNextAction / setUsePreviousAction"]
    Flags --> SetPlayer["notificationManager.setPlayer(player)"]
    SetPlayer --> Foreg["startForeground(1001, buildNotification(channelId))"]
    Foreg --> Running([Service running])
```

**Diagram sources**
- [PlaybackService.kt:52-86](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L52-L86)

**Section sources**
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)

### Metadata Provider Behavior
The default `MediaDescriptionAdapter` implementation reads from the currently active `ExoPlayer`:
- Title: `player.mediaMetadata.title ?: getString(R.string.app_name)`.
- Subtitle text: `player.mediaMetadata.artist?.toString()`. In this codebase no `artist` is ever set, so the collapsed secondary line may be empty unless `artist` is populated elsewhere.
- Large icon: returns `null`, so the notification uses the small icon only.
- Content intent: launches `MainActivity` via a `FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT` `PendingIntent`.

Because the title ultimately comes from `MediaMetadata.title`, you supply the track name through `MediaMetadata.Builder().setTitle(...)`. Artwork should be supplied via `.setArtworkUri(...)`, which Media3 surfaces into the expanded big template.

Practical code example — supplying updated `MediaMetadata` when station changes:
- For single-station play: update via `setStationItem` → `MediaMetadata.Builder().setTitle(station.name).setArtworkUri(faviconAsUri)`.
- For queues: update via the `map { ... }` loop in `playQueue` where every `MediaItem` receives a `MediaMetadata` containing its own title and artwork URI.
These locations are defined in `PlayerManager.kt`.

**Section sources**
- [PlaybackService.kt:56-77](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L56-L77)
- [PlayerManager.kt:74-92](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L74-L92)
- [PlayerManager.kt:138-151](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L138-L151)
- [strings.xml:1-10](file://app/src/main/res/values/strings.xml#L1-L10)

### Action Mapping and Queue Indexing
Built-in actions are enabled, but their underlying behavior is provided by Media3's internal media controller logic, which operates against the current `ExoPlayer` queue and position:
- Play/pause toggle on the notification corresponds to `PlayerManager.togglePlayPause()`. That method flips between pause and play, and handles the `STATE_IDLE` case by reloading the current station if the queue is empty, preparing the player, restarting the service, and calling `play()`.
- Next and previous map to the current queue index. Media3 advances/rewinds within the `MediaItem` list assembled from `stations`, wrapping around the ends of the list. Because each item carries `MediaMetadata` and a unique `mediaId` built from `id`/`urlResolved`/`url`/`name`, Media3 can correctly advance without losing position.
- Stop/cancel is surfaced because `setUseStopAction(true)`. Internally Media3 stops playback and clears the player state; `PlaybackService` observes this via the idle listener: when `onPlaybackStateChanged` reports `Player.STATE_IDLE`, it calls `stopForeground(STOP_FOREGROUND_REMOVE)` followed by `stopSelf()`.

```mermaid
flowchart TD
    Tap{"User taps notification action"} --> Which{"Which action?"}
    Which -->|Play/Pause| Toggle["PlayerManager.togglePlayPause()"]
    Which -->|Next| Advance["MediaController.next()<br/>move to next MediaItem"]
    Which -->|Previous| Rewind["MediaController.previous()<br/>move to previous MediaItem"]
    Which -->|Stop| StopCall["MediaController.stop()"]
    Advance --> Notify["Media3 updates media session<br/>and notification metadata"]
    Rewind --> Notify
    StopCall --> IdleCheck["PlaybackService.idleListener.onPlaybackStateChanged(IDLE)"]
    Toggle --> UpdateUI["Update isPlaying / nowPlaying flows"]
    Notify --> Running([Continue playing])
    IdleCheck --> Clean["stopForeground(REMOVE) + stopSelf()"]
    UpdateUI --> Running
```

**Diagram sources**
- [PlaybackService.kt:24-30](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L30)
- [PlayerManager.kt:152-175](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L152-L175)

**Section sources**
- [PlaybackService.kt:24-30](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L30)
- [PlaybackService.kt:80-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L80-L88)
- [PlayerManager.kt:152-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L152-L182)

### Big-Style Expanded Template and Collapsed Compact Layout
- Expanded template: Media3's big-style layout shows the title line, artwork, and subtitle. The title comes from `player.mediaMetadata.title`; artwork comes from the artwork URI in the same metadata; the subtitle comes from `player.mediaMetadata.artist`. In this codebase no `artist` is set, so the collapsed secondary text is typically empty unless `artist` is provided.
- Collapsed compact layout: shows the title line and small icon. Since `getCurrentLargeIcon` returns `null`, there is no large bitmap in the compact row.

Customization options available today:
- Override `MediaDescriptionAdapter.getCurrentContentText` to change the subtitle (for example to show bitrate or tags from `Station`).
- Replace `getCurrentLargeIcon` with a Bitmap returned asynchronously via the provided `BitmapCallback` to display the station favicon in the notification art slot.

**Section sources**
- [PlaybackService.kt:58-77](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L58-L77)

### Registering a Notification Listener
To react when the user dismisses the notification or taps an action beyond what Media3 supplies:
- Define an object implementing `PlayerNotificationManager.NotificationListener`.
- Attach it to the manager via `setNotificationListener(listener)` after `build()`.
- Important: `setNotificationListener` is the documented entry point; ensure you do not call unrelated setter names. In this repository, no notification listener is currently attached, so any callback must be added during the builder chain.

Practical code example — attaching a listener in the builder chain:
- Call `setNotificationListener(yourListenerObject)` inside the `.build().apply { ... }` block in `PlaybackService.onCreate`.

**Section sources**
- [PlaybackService.kt:80-86](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L80-L86)

### Customizing Actions: Adding an 'Open App' Button
Built-in actions come from `setUseNextAction/setUsePreviousAction/setUseStopAction`. To add a custom action such as "Open App":
- Use `PlayerNotificationManager.Builder.setActions(...)` to inject additional actions, each backed by a `PendingIntent`.
- Example approach: create an activity-launching `PendingIntent` pointing at `MainActivity` with a flag like `FLAG_UPDATE_CURRENT`, then pass it alongside the built-in actions.
- Alternatively, replace the whole default action set with `setActions(actionList)` so you fully control what appears.

In this codebase, the existing content click intent already opens `MainActivity` via `createCurrentContentIntent`; the custom action would appear as an extra button rather than replacing that click region.

**Section sources**
- [PlaybackService.kt:62-77](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L62-L77)

### Reacting to the Notification Stop Callback
To synchronize UI/service state when the user hits Stop from the notification:
- If you need explicit reaction beyond what the idle listener already does, implement a `NotificationListener` and observe the stop-related callback path, then call `PlayerManager.stop(context)` from your callback.
- Today, the idle listener already removes the foreground state and stops the service when playback ends, regardless of whether it was triggered by the user pressing Stop, seeking past the end, or an error clearing state.

Where to add this logic:
- Attach your `setNotificationListener(...)` in `PlaybackService.onCreate` next to the other `.apply {}` configuration, and inside the listener invoke `PlayerManager.stop(context)` or perform cleanup.

**Section sources**
- [PlaybackService.kt:24-30](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L30)
- [PlaybackService.kt:80-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L80-L88)
- [PlayerManager.kt:176-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L176-L182)

### Practical Code Examples Summary
- Registering a notification listener:
  - Add `setNotificationListener(...)` inside the manager's `apply { }` block in `PlaybackService.onCreate`. See the build block at lines ~80–86.
- Supplying updated `MediaMetadata` when station changes:
  - Use `MediaMetadata.Builder().setTitle(station.name).setArtworkUri(faviconUri)` before building each `MediaItem` in `setStationItem` or `playQueue`. See `PlayerManager.kt` lines ~74–92 and ~138–151.
- Adding a custom action "Open App" via `PendingIntent`:
  - Create an activity `Intent` targeting `MainActivity`, wrap it with `PendingIntent.getActivity`, and pass it via `setActions([...])` on the builder. See the existing `createCurrentContentIntent` usage pattern at `PlaybackService.kt` ~66–72.
- Reacting to notification stop callback to trigger `PlayerManager.stop()`:
  - Inside your `NotificationListener`, call `PlayerManager.stop(context)`. The idle listener will still remove the foreground state when the player reaches `STATE_IDLE`.

**Section sources**
- [PlaybackService.kt:56-86](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L56-L86)
- [PlayerManager.kt:74-98](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L74-L98)
- [PlayerManager.kt:138-151](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L138-L151)
- [PlayerManager.kt:176-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L176-L182)

## Dependency Analysis
- `PlaybackService` depends on:
  - `androidx.media3.ui.PlayerNotificationManager` and its `MediaDescriptionAdapter` for notification rendering.
  - `PlayerManager.getOrCreatePlayer(this)` for the player instance.
  - `androidx.core.app.NotificationCompat` and `android.app.Notification*` for channel and foreground notifications.
  - `com.netradio.app.MainActivity` inside the content `PendingIntent`.
- `PlayerManager` depends on:
  - `androidx.media3.exoplayer.ExoPlayer`.
  - `androidx.media3.common.MediaItem` and `MediaMetadata`.
  - `com.netradio.app.data.Station` for URL, name, favicon.
  - `com.netradio.app.store.SettingsStore` for recents/favourites.
  - `com.netradio.app.playback.PlaybackService` to start the foreground service.

Coupling notes:
- The service is tightly coupled to `PlayerManager` for player access, and to `MainActivity` for its default click target.
- Media3 manages the media session integration; manual binding is minimal, mostly limited to `setPlayer(...)`.

```mermaid
classDiagram
    class PlaybackService {
        +onCreate()
        +onStartCommand(intent, flags, startId)
        +onDestroy()
        -idleListener
        -buildNotification(channelId)
    }
    class PlayerNotificationManager
    class MediaDescriptionAdapter {
        +getCurrentContentTitle(player)
        +createCurrentContentIntent(player)
        +getCurrentContentText(player)
        +getCurrentLargeIcon(player, callback)
    }
    class PlayerManager {
        +getOrCreatePlayer(context)
        +play(context, station)
        +playQueue(context, stations, startIndex)
        +togglePlayPause()
        +stop(context)
    }
    class Station {
        +id
        +name
        +url
        +urlResolved
        +favicon
    }
    class MainActivity
    class NotificationManager
    class NotificationChannel

    PlaybackService --> PlayerNotificationManager : "creates and binds"
    PlaybackService --> MediaDescriptionAdapter : "implements"
    PlaybackService --> PlayerManager : "uses getOrCreatePlayer()"
    PlayerNotificationManager --> MediaDescriptionAdapter : "queries"
    PlayerManager --> Station : "consumes"
    MediaDescriptionAdapter --> MainActivity : "launches"
    PlaybackService --> NotificationManager : "registers channel"
    PlaybackService --> NotificationChannel : "configures IMPORTANCE_LOW"
```

**Diagram sources**
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)
- [PlayerManager.kt:15-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L182)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [AndroidManifest.xml:21-27](file://app/src/main/AndroidManifest.xml#L21-L27)

**Section sources**
- [PlaybackService.kt:16-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L16-L97)
- [PlayerManager.kt:15-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L15-L182)

## Performance Considerations
- Single-player architecture: `PlayerManager` holds one global `ExoPlayer` instance. Reusing it avoids re-buffering costs and keeps metadata stable across navigation.
- Avoid frequent player recreation: always go through `getOrCreatePlayer` instead of constructing new players.
- Background work scope: recents/favourites persistence runs off `Dispatchers.IO`. Keep metadata and notification updates on the UI/media thread side (already automatic with Media3).
- Bitmap loading for notification art: avoid heavy image decoding synchronously; load asynchronously and return via the provided `BitmapCallback`.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- Notification shows no artwork: the adapter's `getCurrentLargeIcon` returns `null`. Implement it to decode and return the station favicon bitmap.
- Subtitle is blank: `getCurrentContentText` returns `player.mediaMetadata.artist`, but no `artist` is set. Populate `MediaMetadata.artist` or override `getCurrentContentText` to use another field (e.g., bitrate or tags).
- Stop button does nothing: confirm `setUseStopAction(true)` is present in the builder chain and that `Player.stop()` is reachable. Verify `PlayerNotificationManager` has a valid player bound via `setPlayer`.
- Service remains after playback ends: verify `onPlaybackStateChanged` triggers for `STATE_IDLE` and that `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()` run. Ensure `idleListener` is removed in `onDestroy` and not left dangling.
- Restarted service loses playback: `onStartCommand` checks `intent == null && player?.mediaItemCount == 0` and exits early; otherwise it re-attaches the foreground. After Stop/clear, the queue is cleared, so the next start should reload the current station.
- Permission problems: the manifest declares `POST_NOTIFICATIONS` and `FOREGROUND_SERVICE`; grant these at runtime for the app label to surface notifications.

**Section sources**
- [PlaybackService.kt:33-41](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L33-L41)
- [PlaybackService.kt:45-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L45-L97)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Conclusion
`PlaybackService` wires Media3's `PlayerNotificationManager` to a globally owned `ExoPlayer` managed by `PlayerManager`. Metadata (title/artwork) originates from `Station`, injected via `MediaMetadata` when items are built. Built-in next/previous/stop actions operate on the player queue index and terminate the foreground service when playback reaches idle. You can customize the template by overriding the `MediaDescriptionAdapter`, enrich `MediaMetadata.artist` for the subtitle, provide a large icon bitmap callback, register a `NotificationListener` for callbacks like stop, and add custom actions through `setActions` with a `PendingIntent`. Accessibility and lock-screen survival come for free once the service is started as `foregroundServiceType="mediaPlayback"` with a valid channel and `setOngoing` behavior — the service stays alive while the stream plays.

[No sources needed since this section summarizes without analyzing specific files]