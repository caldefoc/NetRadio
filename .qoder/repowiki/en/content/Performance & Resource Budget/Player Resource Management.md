# Player Resource Management

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [StationListItem.kt](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt)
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
10. [Appendices](#appendices)

## Introduction
This document explains how NetRadio manages media playback resources using a single shared ExoPlayer instance owned by PlayerManager and exposed through a foreground PlaybackService. It focuses on lifecycle coupling, state transitions, foreground service behavior, artwork and metadata handling, profiling guidance, and common failure modes. The goal is to make the playback subsystem robust and predictable while minimizing allocation churn and avoiding resource leaks.

## Project Structure
At a high level, the playback subsystem centers on two Kotlin objects/classes:
- PlayerManager: process-wide owner of the single ExoPlayer instance and public control surface (play, queue, toggle, stop) plus observable StateFlows.
- PlaybackService: foreground service that decorates playback with a system notification and integrates Media3’s PlayerNotificationManager.

Supporting types carry station data and persistence:
- Station: model parsed from radio-browser payloads and converted to MediaItem for ExoPlayer.
- SettingsStore: recents and favourites persistence backed by DataStore Preferences.
- StationStore: transient selection state for UI navigation.
- UI screens consume PlayerManager StateFlows and trigger playback commands.

```mermaid
graph TB
    subgraph "App Process"
        PM["PlayerManager<br/>owns ExoPlayer singleton"]
        PS["PlaybackService<br/>foreground notification controller"]
        ST["Station<br/>data model"]
        SETS["SettingsStore<br/>recents & favourites"]
        NSTORE["StationStore<br/>selected station"]
        NP["NowPlayingScreen<br/>controls & art"]
        SLI["StationListItem<br/>list rows"]
    end
    EXO["ExoPlayer<br/>single shared instance"]
    NCH["Notification Channel & Service"]

    ST --> PM
    ST --> NP
    ST --> SLI
    PM --> EXO
    PM --> PS
    PM --> SETS
    PSPN["PlayerNotificationManager"] -. binds .-> PS
    PS --> NCH
    NP --> PM
    SLI --> PM
```

**Diagram sources**
- [PlayerManager.kt:20-181](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L181)
- [PlaybackService.kt:18-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L96)
- [Station.kt:7-21](file://app/src/main/java/com/netradio/app/data/Station.kt#L7-L21)
- [SettingsStore.kt:120-157](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L120-L157)
- [NowPlayingScreen.kt:51-170](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L51-L170)

**Section sources**
- [AndroidManifest.xml:2-6](file://app/src/main/AndroidManifest.xml#L2-L6)
- [AndroidManifest.xml:18-21](file://app/src/main/AndroidManifest.xml#L18-L21)

## Core Components
- PlayerManager owns the single ExoPlayer created once in ensurePlayer and exposed through getOrCreatePlayer. It exposes StateFlows for current station, playback status, now-playing metadata, and error messages.
- PlaybackService creates the notification channel once in onCreate, registers exactly one Player.Listener to detect STATE_IDLE, builds a PlayerNotificationManager, and maintains START_STICKY behavior.

Key responsibilities and contracts:
- Single-instance policy: Only one ExoPlayer is ever created; subsequent calls reuse the same instance. This avoids repeating expensive setup steps such as codec discovery and instantiation, audio track/session configuration, and worker/thread startup for the entire app lifetime.
- State guarding: The UI-facing “play/pause” action relies on Player’s isPlaying and playback state. When idle, the manager restores the last item or prepares before playing. Redundant prepare calls are avoided by gating work on playback state.
- Foreground service coupling: PlaybackService ties service lifetime to the shared player’s idle transition and removes its own notification when idle.

**Section sources**
- [PlayerManager.kt:20-65](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L65)
- [PlaybackService.kt:24-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L31)
- [PlaybackService.kt:44-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L44-L88)

## Architecture Overview
The following sequence illustrates how a play request flows from the UI to the shared ExoPlayer and to the foreground service. The service observes the same ExoPlayer instance and controls notification presence.

```mermaid
sequenceDiagram
    participant UI as "UI (Now Playing)"
    participant PM as "PlayerManager"
    participant EXO as "ExoPlayer (shared)"
    participant SVC as "PlaybackService"
    participant SYS as "OS Services"

    UI->>PM: "togglePlayPause() or play(station)"
    PM->>PM: "ensurePlayer(context)"
    PM->>EXO: "setMediaItem(s), prepare(), play()"
    PM->>SVC: "startForegroundService()"
    SVC->>SYS: "createNotificationChannel (once)"
    SVC->>PM: "getOrCreatePlayer(context)"
    PM-->>SVC: "same ExoPlayer instance"
    SVC->>EXO: "addListener(idleListener)"
    SVC->>SYS: "startForeground(1001)"
    Note over EXO,SYS: "While playing, service shows ongoing notification"
    EXO-->>SVC: "onPlaybackStateChanged(STATE_IDLE)"
    SVC->>SYS: "stopForeground(REMOVE)"
    SVC->>SVC: "stopSelf()"
```

**Diagram sources**
- [PlayerManager.kt:61-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L61-L125)
- [PlaybackService.kt:24-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L31)
- [PlaybackService.kt:44-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L44-L88)

**Section sources**
- [PlayerManager.kt:109-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L109-L125)
- [PlaybackService.kt:44-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L44-L88)

## Detailed Component Analysis

### Singleton ExoPlayer: Construction Cost and Reuse Strategy
Why one instance:
- Constructing ExoPlayer allocates decoders, configures audio tracks/sessions, initializes media codecs, networking stacks, and worker threads. These are non-trivial costs incurred per player instance.
- Creating a new player per station would trigger repeated codec allocation, audio session renegotiation, and additional memory churn, degrading responsiveness during rapid switching.

How reuse works:
- ensurePlayer constructs once and stores the result in a private field. All play paths funnel through this method.
- Item replacement on the same player (setMediaItems or setMediaItem) preserves infrastructure and reduces overhead compared to reconstructing the player.

Benefits:
- Eliminates repeated setup across stations and app sessions.
- Simplifies state: one place holds audio attributes and a single listener hub for StateFlows.

Potential trade-offs:
- Long-lived decoders remain allocated even when not actively decoding; ensure proper stop() is called to release decoders and reduce retention when leaving playback.

**Section sources**
- [PlayerManager.kt:32-57](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L32-L57)
- [PlayerManager.kt:59-107](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L59-L107)

### State Transitions and Guards Around isPlaying
Control behaviors:
- Toggle action: If Player.isPlaying is true, pause. Otherwise, when the player is idle, restore items if necessary and prepare before play. Play always resumes from the player’s current position.
- Queue play: Builds a list of MediaItems and seeks to a chosen index, then sets playWhenReady true and calls play. This is suitable for switching or queue navigation without recreating the player.
- Single-station play: Replaces the single item with setMediaItem, then prepares and starts playback.

Observed implications:
- Avoids redundant prepare calls for an already prepared/running player in typical flows.
- After Stop or errors, when idle, the manager ensures media items exist and prepares again before resuming.

Edge cases:
- If an external component (or system media controls) stops or resets the player without updating PlayerManager._currentStation, recovery relies on restoring from _currentStation when mediaItemCount is zero.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Buffering : "setMediaItem(s), prepare()"
    Buffering --> Playing : "stream connected, decoding starts"
    Playing --> Paused : "pause()"
    Paused --> Playing : "play()"
    Playing --> Error : "onPlayerError()"
    Error --> Idle : "stop() or recover/reload"
    Playing --> Idle : "stop()"
    Paused --> Idle : "stop()"
    Idle --> Buffering : "resume via toggle or play()"
```

**Section sources**
- [PlayerManager.kt:61-107](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L61-L107)
- [PlayerManager.kt:109-165](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L109-L165)

### Foreground Service Lifecycle Coupling
Behavior in PlaybackService:
- Notification channel is created once in onCreate.
- A single Player.Listener is registered to the shared ExoPlayer to observe STATE_IDLE and tear down the foreground service.
- Uses START_STICKY so the OS may recreate the service after process death; onStartCommand handles a null intent by verifying the player’s mediaItemCount and stopping if empty.
- On destroy, the service removes its listener and disconnects PlayerNotificationManager from the player.

Intended shutdown flow:
- UI stop: PlayerManager.stop calls ExoPlayer.stop(), sets playWhenReady false, updates StateFlows, then invokes stopService(PlaybackService).
- System media controls: If they trigger stop/reset causing STATE_IDLE, the service observer stops the foreground notification and calls stopSelf.

Leak scenario addressed:
- If the service were stopped without transitioning the player to idle (e.g., stopping the service directly or killing the process without cleaning), the shared ExoPlayer could remain active with decoders, audio focus, and network connections. The code mitigates this by:
  - Listening for STATE_IDLE inside the service and removing the foreground notification when reached.
  - Explicitly calling ExoPlayer.stop() in PlayerManager.stop.
  - Removing listeners and unregistering PlayerNotificationManager binding in onDestroy.

Remaining considerations:
- PlayerManager’s internal listener intentionally lives for process lifetime; it should not hold onto Activity or View contexts. Ensure callers pass applicationContext, which the manager does in ensurePlayer.
- If a caller terminates the service abruptly, the service will self-stop once the player becomes idle; however, until then, the player remains live and audible.

```mermaid
classDiagram
    class PlayerManager {
        -ExoPlayer exoPlayer
        -Context appContext
        +getOrCreatePlayer(context) ExoPlayer
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        +togglePlayPause() void
        +stop(context) void
    }
    class PlaybackService {
        -Player player
        -PlayerNotificationManager notificationManager
        -idleListener: Player.Listener
        +onCreate() void
        +onStartCommand(intent, flags, startId) int
        +onDestroy() void
    }
    class ExoPlayer
    class PlayerNotificationManager
    class MediaDescriptionAdapter

    PlayerManager --> ExoPlayer : "owns singleton"
    PlaybackService --> ExoPlayer : "attaches Player.Listener"
    PlaybackService --> PlayerNotificationManager : "builds and binds"
    PlayerNotificationManager --> MediaDescriptionAdapter : "uses"
```

**Diagram sources**
- [PlayerManager.kt:20-181](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L181)
- [PlaybackService.kt:18-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L96)

**Section sources**
- [PlaybackService.kt:24-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L31)
- [PlaybackService.kt:44-88](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L44-L88)
- [PlayerManager.kt:169-180](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L169-L180)

### Artwork and Metadata Handling from Station
Station provides fields such as id, name, URLs, favicon, and other descriptive properties used to build MediaItem and MediaMetadata.

Artwork treatment:
- Both the queue and single-item play paths parse the favicon string defensively (wrap in runCatching) and pass it as artworkUri when available.
- UI displays artwork with Coil at render sizes: 40dp in lists and 128dp in the Now Playing screen. Placeholder and error fallback show the launcher icon when favicon is absent or fails to load.
- Because radio-browser entries frequently omit logos, artwork is treated as best-effort and never blocks playback or UI rendering.

Metadata propagation:
- MediaMetadata title and artworkUri are set for the player. PlaybackService’s MediaDescriptionAdapter reads title/artist for the notification and returns null for large icon, so the player-side artwork is not fetched by the notification layer.
- PlayerManager exposes nowPlaying text derived from player metadata changes, letting the UI surface richer titles if present.

Implications:
- Missing favicon does not degrade stream availability or performance.
- Defensive parsing prevents crashes from malformed URLs.

**Section sources**
- [Station.kt:7-21](file://app/src/main/java/com/netradio/app/data/Station.kt#L7-L21)
- [PlayerManager.kt:76-86](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L76-L86)
- [PlayerManager.kt:127-141](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L127-L141)
- [NowPlayingScreen.kt:116-134](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L116-L134)
- [StationListItem.kt:46-55](file://app/src/main/java/com/netradio/app/ui/components/StationListItem.kt#L46-L55)
- [PlaybackService.kt:50-60](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L50-L60)

### Recents Persistence Cost on Every Play
What happens today:
- Both play paths schedule an async call to SettingsStore.addRecent on Dispatchers.IO.
- addRecent reads preferences, decodes JSON to a list, filters out duplicates by id, inserts at the front, truncates to 20 entries, encodes back to JSON, and writes preferences.

Coalescing:
- There is no explicit batching, throttling, or coalescing layer. Rapid successive plays result in multiple independent edits. Each edit serializes the recents list (up to 20 entries) and triggers a preferences write.

Performance impact:
- Writes are off the main thread but still incur JSON encode/decode and file writes. During fast station switching, this increases I/O and CPU usage proportionally to interaction speed.
- Since DataStore serializes edits internally, correctness is preserved even under bursts, but throughput and battery cost can rise with frequent switching.

Recommendations (informational):
- Coalesce recent adds with a short delay (debounce) per station id.
- Batch multiple station selections into a single atomic edit if multiple changes occur in quick succession.

**Section sources**
- [PlayerManager.kt:97-106](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L97-L106)
- [PlayerManager.kt:121-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L121-L124)
- [SettingsStore.kt:120-157](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L120-L157)

## Dependency Analysis
High-level relationships:
- PlayerManager depends on ExoPlayer and Media3 models to build playlists and metadata. It also depends on SettingsStore to persist recents and uses a Context solely for applicationContext and service management.
- PlaybackService depends on PlayerManager to obtain the shared player and on the system’s Notification Manager to manage channels and foreground notifications.
- UI screens depend on PlayerManager StateFlows to render Now Playing status and on Station to populate artwork and names.

```mermaid
graph LR
    PM["PlayerManager"] --> EXO["ExoPlayer"]
    PM --> STATION["Station"]
    PM --> SETS["SettingsStore"]
    PM --> MANIFEST_PERMS["FOREGROUND_SERVICE & INTERNET perms"]
    PM --> SVC["PlaybackService"]
    SVC --> PNMGMT["PlayerNotificationManager"]
    SVC --> NOTIF_CHANNEL["NotificationChannel"]
    UI_NP["NowPlayingScreen"] --> PM
    UI_LIST["StationListItem"] --> STATION
```

**Diagram sources**
- [PlayerManager.kt:1-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L125)
- [PlaybackService.kt:1-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L96)
- [Station.kt:7-21](file://app/src/main/java/com/netradio/app/data/Station.kt#L7-L21)
- [AndroidManifest.xml:2-6](file://app/src/main/AndroidManifest.xml#L2-L6)

**Section sources**
- [PlayerManager.kt:20-125](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L20-L125)
- [PlaybackService.kt:18-96](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L96)

## Performance Considerations
Guidance for profiling with Android Studio Profiler:
- CPU: Observe player-related threads (decoder worker, audio track, and ExoPlayer internal workers). Look for sustained decode loops or unexpected contention when switching items.
- Memory: Track Java/Native allocations around ExoPlayer construction, decoder initialization, and MediaItem setup. Check audio buffer allocations and native codec memory to spot growth over time, especially during repeated station switches.
- Binder transactions: Monitor IPC volume from your process to system services (notification manager, audio services) to confirm expected frequency and detect abnormal chatter.

Logcat filtering:
- Filter by Media3/ExoPlayer tags to review prepare/connect/decode events, state changes, and errors. Pair with app-specific logs to correlate user actions and service lifecycle.

Tuning hints informed by design:
- Reusing a single ExoPlayer eliminates repeated decode setup. Prefer setMediaItem(s) and seekTo for station changes.
- Avoid unnecessary prepare() calls: only prepare when loading new items or recovering from idle.
- Offload recents writes to IO (already done). Consider debouncing if users switch very quickly.

**Section sources**
- [PlayerManager.kt:32-107](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L32-L107)
- [PlayerManager.kt:97-124](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L97-L124)

## Troubleshooting Guide
Common issues and their likely causes/resolutions in this implementation:
- Silent stops (no sound but app seems responsive)
  - Possible reasons: stream unreachable, transient network failures, or device-side audio routing. The player’s error callback surfaces a generic error in PlayerManager.error; the service remains until STATE_IDLE occurs. Verify connectivity and retry by invoking play again.
- Notification not appearing
  - Permission issues: The app declares POST_NOTIFICATIONS (required for runtime grant on newer OS versions). If denied by the user, notifications cannot appear even if the service starts in the foreground. Confirm runtime permission and channel creation.
  - Immediate teardown: If the player transitions to STATE_IDLE shortly after startForeground, the service removes the notification. Investigate why the player reaches idle (e.g., immediate stop or error).
- Memory pressure after long background sessions
  - Retained decoder buffers/audio resources can grow if players are not properly stopped. Ensure PlayerManager.stop() is called when exiting playback contexts and that services remove listeners and unregister from PlayerNotificationManager in onDestroy. Watch for repeated play cycles without corresponding stops.

Additional checks:
- Verify FOREGROUND_SERVICE permission and correct service declaration with foregroundServiceType=mediaPlayback.
- Inspect logs for ExoPlayer error/state transitions correlated with user actions.

**Section sources**
- [AndroidManifest.xml:5-6](file://app/src/main/AndroidManifest.xml#L5-L6)
- [AndroidManifest.xml:18-21](file://app/src/main/AndroidManifest.xml#L18-L21)
- [PlaybackService.kt:24-31](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L24-L31)
- [PlaybackService.kt:80-95](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L80-L95)
- [PlayerManager.kt:32-57](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L32-L57)

## Conclusion
NetRadio’s playback subsystem adopts a deliberately conservative resource strategy: one process-wide ExoPlayer instance managed by PlayerManager and coordinated by a foreground PlaybackService. This avoids repeated codec/audio setup and minimizes allocation churn when switching stations, while the service ties visibility (notification) to actual playback state and self-stops when the player becomes idle. UI layers treat artwork as best-effort to prevent any failure from blocking streams. Recent-history writes are simple and robust but not coalesced; applications experiencing heavy station-switching should consider adding debouncing. Proper shutdown paths—explicit stop(), state-driven cleanup, and listener removal—are essential to prevent lingering decoders, audio resources, and stale notifications.

## Appendices
- Key APIs in PlayerManager:
  - getOrCreatePlayer(context)
  - playQueue(context, stations, startIndex)
  - play(context, station)
  - togglePlayPause()
  - stop(context)

- Integration checklist:
  - Declare and declare INTERNET and FOREGROUND_SERVICE permissions.
  - Handle POST_NOTIFICATIONS runtime prompt on applicable OS versions.
  - Always invoke stop() when leaving playback contexts.
  - Prefer setMediaItem(s) over creating new ExoPlayer instances.