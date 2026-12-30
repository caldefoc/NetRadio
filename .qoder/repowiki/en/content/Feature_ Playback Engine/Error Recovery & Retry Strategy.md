# Error Recovery & Retry Strategy

<cite>
**Referenced Files in This Document**   
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
- [ListDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt)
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

This document explains the error recovery and retry strategy implemented around `PlayerManager`. It is written for both developers who need to modify playback behaviour and product owners who want to understand why a station may fail to play and how the UI surfaces that failure.

The core design goal is **no infinite retry loops**. A failed radio stream can be caused by many different things — a bad URL, an unreachable host, an HTTP 500 from a directory mirror, or a codec the device cannot decode. Some of these are temporary (transient network errors), while others are permanent (a permanently broken stream URL). Because the player cannot know which one it is until it has already tried, the manager deliberately limits itself to a single preparation attempt and then hands control back to the caller so the user can decide whether to retry.

A second key principle is that failures are surfaced through a `StateFlow` named `error`, and that this value is cleared on every successful subsequent `play()` call. This prevents stale "Stream unavailable" banners from persisting when the user switches stations or presses Play again.

## Project Structure

Playback logic is concentrated in four small, single-responsibility files:

| Responsibility | File | Role |
| --- | --- | --- |
| Player lifecycle and error state | `player/PlayerManager.kt` | Owns the `ExoPlayer` instance, emits `currentStation`, `isPlaying`, `nowPlaying`, and `error` |
| Foreground service and notification | `playback/PlaybackService.kt` | Keeps the process alive while streaming and terminates when playback reaches `STATE_IDLE` |
| Directory mirror failover | `data/RadioRepository.kt` | Retries across radio-browser mirrors for network and 5xx failures; does not touch the media pipeline |
| Data source definition | `data/RadioBrowserClient.kt` | Maintains the mirror endpoint list and Retrofit service factories |

The two screens that drive playback are `StationDetailScreen.kt` and `ListDetailScreen.kt`; they simply invoke `PlayerManager.play(...)` or `PlayerManager.playQueue(...)` and observe its flows through Compose.

```mermaid
graph TB
    StationDetail["StationDetailScreen"] --> PM["PlayerManager"]
    ListDetail["ListDetailScreen"] --> PM
    PM --> Exo["ExoPlayer (Media3)"]
    PM --> Service["PlaybackService"]
    Service --> Notification["Android MediaNotification"]
    Service --> Exo
    PM -.-> Settings["SettingsStore recents"]
```

**Diagram sources** 
- [PlayerManager.kt:31-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L31-L182)
- [PlaybackService.kt:11-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L11-L97)
- [StationDetailScreen.kt:35-78](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L35-L78)
- [ListDetailScreen.kt:32-77](file://app/src/main/java/com/netradio/app/ui/screens/ListDetailScreen.kt#L32-L77)

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)

## Core Components

### PlayerManager responsibilities

`PlayerManager` is a Kotlin `object` holding a singleton `ExoPlayer` instance plus four published `StateFlow` values:

| State flow | Type | Emitted by | Consumed by |
| --- | --- | --- | --- |
| `currentStation` | `Station?` | Successful `play()` / `playQueue()` | Now Playing screen, detail navigation |
| `isPlaying` | `Boolean` | `Player.Listener.onIsPlayingChanged` | Play/Pause button icon |
| `nowPlaying` | `String?` | `Player.Listener.onMediaMetadataChanged` | Live track title under the station name |
| `error` | `String?` | `onPlayerError` listener, `play()` entry guard, `playQueue()` guard, catch block | Now Playing error banner |

`PlayerManager` also performs three ancillary duties that affect error handling:

1. `ensurePlayer(context)` lazily builds the `ExoPlayer` once, configures audio attributes as music with usage `USAGE_MEDIA`, and registers the `Player.Listener`.
2. `startService(context)` attempts to start `PlaybackService` and swallows any failure.
3. `stop(context)` stops the player, clears `isPlaying` and `nowPlaying`, and calls `context.stopService(...)`.

**Section sources**
- [PlayerManager.kt:28-104](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L28-L104)

### PlaybackService responsibilities

`PlaybackService` attaches an `idleListener` that looks for `Player.STATE_IDLE`. When the player reaches idle state — because playback completed, a stream errored out, or `stop()` was called — the service removes itself from the foreground and stops itself with `stopSelf()`. This is what makes the system notification disappear without leaving a zombie service running.

It also guards `onStartCommand`: if a sticky restart happens with no media items left, it tears itself down immediately rather than re-broadcasting an empty notification.

**Section sources**
- [PlaybackService.kt:11-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L11-L97)

## Architecture Overview

The following diagram shows how the three layers involved in a playback attempt interact when the stream cannot be prepared or decoded.

```mermaid
sequenceDiagram
    participant User as "User Tap"
    participant Detail as "StationDetailScreen"
    participant PM as "PlayerManager.play"
    participant Exo as "ExoPlayer"
    participant Svc as "PlaybackService"
    participant UI as "NowPlayingScreen"

    User->>Detail: tap Play
    Detail->>PM: play(context, station)
    PM->>PM: setStationItem(station)
    alt URL is null or blank
        PM->>PM: _error = "Stream unavailable"
        PM-->>Detail: return
        Detail->>UI: nothing plays, banner appears
    else URL valid
        PM->>Exo: setMediaItem(...)
        PM->>Exo: prepare()
        alt prepare fails
            Exo->>PM: onPlayerError(PlaybackException)
            PM->>PM: _error = "Stream unavailable"
            PM-->>UI: isPlaying stays false
            Note over UI,Svc: no notification started, nothing changes
        else prepare ok
            PM->>Exo: playWhenReady = true; play()
            PM->>Svc: startForegroundService(...)
            PM->>PM: _currentStation, clear _error
            PM-->>UI: isPlaying becomes true
        end
    end
```

**Diagram sources**
- [PlayerManager.kt:106-133](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L106-L133)
- [PlayerManager.kt:45-65](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L45-L65)
- [PlaybackService.kt:18-29](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L29)
- [NowPlayingScreen.kt:171-173](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L171-L173)

## Detailed Component Analysis

### Class layout of PlayerManager and collaborators

```mermaid
classDiagram
    class PlayerManager {
        +stateFlow currentStation
        +stateFlow isPlaying
        +stateFlow nowPlaying
        +stateFlow error
        +getOrCreatePlayer(context) ExoPlayer
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        -setStationItem(player, station) boolean
        -ensurePlayer(context) ExoPlayer
        -startService(context) void
        +togglePlayPause() void
        +stop(context) void
    }

    class PlaybackService {
        +Player player
        -idleListener
        +onCreate() void
        +onStartCommand(intent, flags, startId) int
        +onDestroy() void
    }

    class Station {
        +string id
        +string name
        +string url
        +string urlResolved
        +string favicon
    }

    class SettingsStore {
        +addRecent(context, station) void
    }

    PlayerManager --> PlaybackService : "starts as foreground service"
    PlayerManager --> Station : "reads url and metadata"
    PlayerManager --> SettingsStore : "records recently played"
    PlaybackService --> PlayerManager : "obtains ExoPlayer"
```

**Diagram sources**
- [PlayerManager.kt:28-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L28-L182)
- [PlaybackService.kt:11-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L11-L97)

### The single automatic retry path inside `play(context, station)`

There is exactly one asynchronous attempt to prepare the media item:

```mermaid
flowchart TD
    Start(["play(context, station)"]) --> Ensure["ensurePlayer(context)"]
    Ensure --> SetItem["setStationItem(player, station)"]
    SetItem --> UrlOk{"urlResolved<br/>or url present?"}
    UrlOk -- "No" --> FailEntry["_error = 'Stream unavailable'<br/>return"]
    UrlOk -- "Yes" --> Prepare["player.prepare()"]
    Prepare --> PrepareOk{"prepare() threw?"}
    PrepareOk -- "No" --> Play["playWhenReady = true<br/>player.play()"]
    Play --> Success["_currentStation updated<br>_error = null<br>startService"]
    PrepareOk -- "Yes" --> Listener["onPlayerError sets<br>_error = 'Stream unavailable'"]
    Listener --> StopFail["Caller returns with no change<br>caller offers Retry button"]
    Success --> Done(["done"])
    StopFail --> Done
    FailEntry --> Done
```

**Diagram sources**
- [PlayerManager.kt:106-133](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L106-L133)
- [PlayerManager.kt:45-65](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L45-L65)

Key properties of this path:

| Aspect | Behaviour | Rationale |
| --- | --- | --- |
| Number of attempts | Exactly one `prepare()` call per `play()` invocation | Prevents an unbounded retry loop |
| Failure outcome | Method returns without calling `player.play()` | The `isPlaying` flow stays `false` |
| Error value | `_error.value` set by the registered `Player.Listener.onPlayerError` handler | The same channel used for all downstream failures |
| Caller state | No `try/catch` around `prepare()` here | Exceptions propagate to Compose's dispatcher where they log but do not re-invoke `play()` automatically |
| Recovery gate | `togglePlayPause()` detects `PLAYER_STATE_IDLE` and re-calls `prepare()` before `play()` | Allows the user's single retry action to work after an initial failure |
| Post-success clearing | `_error.value = null` is reached only after `play()` | Guarantees the error banner disappears on the next successful attempt |

The critical observation for maintainers is that **the method never catches `IOException`, `HttpException`, `IllegalStateException`, or any other exception thrown during `prepare()`**. Therefore, callers that do not handle this themselves must rely on the global uncaught exception handler and on the fact that the `Player.Listener.onError` callback will have already populated the `_error` flow. In the current code, the outer `try/catch` exists only in `playQueue`, not in `play`, so an exception from `play()` escapes into the coroutine that invokes the Compose click handler.

### Transient versus deterministic failure classification

ExoPlayer reports failures through `PlaybackException` via `Player.Listener.onError`, not through the direct return value of `prepare()`. Inside `ensurePlayer`, the registered listener sets a generic message:

| Failure category | Evidence available today | Handling today | Recommended treatment |
| --- | --- | --- | --- |
| Transient network error | Network socket timeout, DNS lookup failure, connection reset | Treated identically to all other failures | Safe to offer one retry; let the user decide again |
| Bad HTTP status from the stream server | Not captured; `onError` does not expose the raw HTTP code at this boundary | Treated as transient | Retry once; retry again only manually |
| Permanent bad stream URL | Empty `url` or `urlResolved` | Rejected synchronously before `prepare()` with `_error = "Stream unavailable"` | Do not retry |
| Decoder or format unsupported | Reported by `onError` but without a numeric code distinguishable from network errors | Treated as transient | Warn once; do not auto-retry |
| DNS permanently failing | Same path as transient; no retry limit enforced elsewhere | Treated as transient | Manual retry only, guarded by caller |

Two notes matter for accuracy here:

1. The documentation objective references numeric error codes such as `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED` and `ERROR_CODE_IO_BAD_HTTP_STATUS`. Those names belong to the Java/Kotlin constant surface of the *media framework's* exception types, not to string literals in NetRadio's codebase. In `PlayerManager`, the listener assigns the literal `"Stream unavailable"` rather than extracting the integer cause. Any enhancement that promotes the numeric code into the `error` flow should still preserve the nullable-string contract so the existing Compose consumer continues to compile unchanged.

2. `PlaybackException.CATEGORY_SERVER_ERROR` with a 5xx cause is not distinguished from `CATEGORY_IO` in this file. Classification therefore lives conceptually at the repository layer (`RadioRepository.withFallback` explicitly tests `e is HttpException && e.code() >= 500`) rather than here. `PlayerManager` inherits whatever classification the data layer decides and applies the simpler rule of "one attempt, hand back to the caller".

**Section sources**
- [PlayerManager.kt:45-65](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L45-L65)
- [PlayerManager.kt:106-133](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L106-L133)
- [RadioRepository.kt:10-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L29)

### The `STATE_ENDED` / `STATE_IDLE` termination path

Three distinct states reach the idle terminal condition, and each follows a consistent cleanup routine:

| Trigger | Path through code | Cleanup performed |
| --- | --- | --- |
| Natural completion of buffered content | `ExoPlayer` moves to `STATE_IDLE`; `PlaybackService.idleListener` observes it | Removes the foreground notification and calls `stopSelf()` |
| Explicit `stop(context)` | Calls `exoPlayer?.stop()` and sets `playWhenReady = false` | Sets `_nowPlaying = null` and `_isPlaying = false`; calls `stopService` |
| Stream failure | `onPlayerError` populates `_error`; media item remains empty | Nothing resets `isPlaying`, but it is already `false` because playback never began |

The most important interaction for the UI is that `stop()` sets `_isPlaying.value = false`. The Now Playing screen reads that flow through `collectAsState()`, so a Compose recomposition renders the paused icon and hides the overlay's implied active state. Separately, `PlaybackService` removes the foreground service when `STATE_IDLE` is observed, which is what causes the persistent Android notification to vanish.

There is a subtlety worth noting: neither `togglePlayPause()` nor `stop()` clears `_currentStation` when stopping. If a user taps Stop and then Open Detail again, `setStationItem` rebuilds the media item from `_currentStation` inside the `STATE_IDLE` branch of `togglePlayPause`, so the last remembered station is reloaded automatically.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing : "play()"
    Preparing --> Idle : "prepare() fails, onError fires"
    Preparing --> Buffering : "prepare() succeeds"
    Buffering --> Playing : "exposed buffers enough"
    Playing --> Buffered : "stream buffering fills"
    Buffered --> Playing : "more data arrives"
    Playing --> Stopped : "stop() or stream ends"
    Stopped --> Idle : "player.release state"
    Idle --> Buffering : "togglePlayPause() detects idle, prepare()"
    note right of Stopped
        IsPlaying becomes false
        Notification removed by service
    end note
```

**Diagram sources**
- [PlayerManager.kt:153-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L153-L182)
- [PlaybackService.kt:18-29](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L29)

**Section sources**
- [PlayerManager.kt:153-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L153-L182)
- [PlaybackService.kt:18-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L97)

### How `error` is populated and cleared

The `error` flow is populated from three entry points and cleared from two:

| Action | Populated when | Cleared when |
| --- | --- | --- |
| `play(context, station)` fails URL check | Yes, `"Stream unavailable"` | Never in this method — cleared by the next successful attempt |
| `play(context, station)` completes preparation | No, only `onPlayerError` sets it | After `play()`, before `startService` |
| `playQueue` fails validation | Yes, `"Stream unavailable"` or `"Playback error: ..."` | Next successful queue |
| `OnPlayerError` listener fires | Always, `"Stream unavailable"` | Every successful `play()` / `playQueue()` |

The consumer side, `NowPlayingScreen`, collects `_error` with `collectAsState()` and renders a non-empty value as red text below the track title. There is no dedicated "Retry" button wired to this screen currently; the primary recovery mechanism is the Play/Pause toggle, which re-invokes the idle branch and ultimately `player.prepare()` again.

For the Next/Previous controls referenced in the documentation objective, the relevant requirement is that a fresh successful `play()` clears `_error` **before** any downstream success UI is painted. In the current implementation, `_error.value = null` runs on the main thread before `startService`, so the composable that collects the flow receives the clean state synchronously with the station update.

```mermaid
flowchart LR
    Sub["Subsequent successful play(context)"] --> Clear["_error = null"]
    Clear --> Render["Compose recomposes NowPlayingScreen"]
    Render --> BannerHidden["Error text node removed"]
    PrevErr["Previous error banner"] -.->|"replaced"| BannerHidden
    Clear --> Ready["Next/Previous controls see clean state"]
```

**Diagram sources**
- [PlayerManager.kt:96-101](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L96-L101)
- [PlayerManager.kt:117-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L117-L122)
- [NowPlayingScreen.kt:63-72](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L63-L72)
- [NowPlayingScreen.kt:171-173](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L171-L173)

**Section sources**
- [PlayerManager.kt:28-32](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L28-L32)
- [PlayerManager.kt:45-65](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L45-L65)
- [PlayerManager.kt:66-122](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L66-L122)
- [NowPlayingScreen.kt:63-72](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L63-L72)

### Guidelines for avoiding infinite retry loops

The repository layer contains the only automatic multi-mirror retry loop in the project, and it is deliberately bounded. `RadioRepository.withFallback` iterates over `servers` and continues to the next mirror only when the exception is:

- a network-layer `IOException`, **or**
- a Retrofit `HttpException` whose status code is 500 or greater.

Any other exception — including `HttpURLConnection` responses in the 4xx range, timeouts interpreted as client errors, malformed responses, decoding exceptions, and cancellation — causes an immediate `break` out of the loop, so the last captured exception is thrown upward.

```mermaid
flowchart TD
    Start(["withFallback(block)"]) --> TryFirst["Try current mirror"]
    TryFirst --> Ok{"Success?"}
    Ok -- "Yes" --> Return(["Return result"])
    Ok -- "No" --> Cat{"Exception type"}
    Cat -- "CancellationException" --> ReThrow(["Rethrow immediately"])
    Cat -- "IOException" --> NextMirror["lastError = e; try next mirror"]
    Cat -- "HttpException >= 500" --> NextMirror
    Cat -- "Anything else" --> BreakLoop["break out of mirror loop"]
    NextMirror --> MoreMirrors{"More mirrors?"}
    MoreMirrors -- "Yes" --> TryFirst
    MoreMirrors -- "No" --> ThrowLast(["Throw lastError or Unknown error"])
    BreakLoop --> ThrowLast
```

**Diagram sources**
- [RadioRepository.kt:10-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L29)

Guidelines derived from this behaviour and from `PlayerManager`'s own structure:

1. **Never wrap `PlayerManager.play()` in a while-true retry loop.** Because `play()` mutates shared singleton state (`_currentStation`, `_error`, `_nowPlaying`) and starts a foreground service, repeated retries can race with itself and leave stale UI state.

2. **Limit application-level retries to one additional attempt**, then show a retry affordance. One attempt matches the single `prepare()` already performed inside `play()`, so retrying once reproduces the intended semantics without changing player internals.

3. **Treat 5xx from a mirror as transient at the repository level only.** Mirror-level failures do not mean the radio stream itself is dead — the user may have selected a station whose upstream server returned 500. Leave the decision about whether to keep trying to the user or to a short, bounded policy (for example, one extra attempt with a ten-second backoff).

4. **Distinguish URL-level failures from remote failures at the edge.** `setStationItem` rejects a station with no `url` or `urlResolved` before any networking happens. These should always be surfaced as invalid input, not retried.

5. **Do not propagate raw numeric codes into the existing `error` flow without updating consumers.** The consumer renders `${error.value}` directly; widening the type would break compilation unless `NowPlayingScreen` is adapted. Keep the signature `StateFlow<String?>` and convert codes to human-friendly strings inside `PlayerManager`.

**Section sources**
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [RadioBrowserClient.kt:17-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L17-L58)
- [PlayerManager.kt:106-133](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L106-L133)

## Dependency Analysis

```mermaid
graph LR
    NS["NowPlayingScreen"] --> Pm["PlayerManager"]
    SD["StationDetailScreen"] --> Pm
    LD["ListDetailScreen"] --> Pm
    Pm --> Ep["ExoPlayer"]
    Pm --> PS["PlaybackService"]
    Pm --> SS["SettingsStore"]
    PS --> EP2["ExoPlayer"]
    RM["RadioRepository"] --> RB["RadioBrowserClient"]
    RM --> RS["RadioBrowserService"]
```

**Diagram sources**
- [NowPlayingScreen.kt:63-72](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L63-L72)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

| Relationship | Direction | Notes |
| --- | --- | --- |
| Screens → `PlayerManager` | Both `StationDetailScreen` and `ListDetailScreen` call `play()` or `playQueue()`; `NowPlayingScreen` only reads flows | UI depends on manager outputs, not implementation details |
| `PlayerManager` → `PlaybackService` | Manager starts service; service binds to the same `ExoPlayer` obtained via `getOrCreatePlayer` | Tight coupling at the service-start boundary, acceptable given foreground-service requirements |
| `PlayerManager` → `SettingsStore` | Recents written on every successful `play` | Backgrounded on `Dispatchers.IO` so it does not block the playback thread |
| Repository → `RadioBrowserClient` | Client holds mirror list and Retrofit factories | Failover boundary between discovery API and the rest of the app |
| Cross-cutting concern | No circular imports | `PlayerManager` knows nothing about Retrofit; `RadioRepository` knows nothing about ExoPlayer |

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)

## Performance Considerations

- **Singleton player construction.** `ensurePlayer` constructs the `ExoPlayer` only once, so repeated taps within a session do not pay allocator costs. Audio attributes are attached at build time rather than per call.
- **Background recency writes.** `SettingsStore.addRecent` is dispatched onto `Dispatchers.IO` from both `play()` and `playQueue()`, keeping the main thread free for the playback handshake.
- **Idle cleanup matters more than startup speed.** `PlaybackService` removes the foreground notification on `STATE_IDLE`, avoiding a lingering background job. Since streams are long-lived, this path is exercised mainly on explicit Stop or failure, not continuously.
- **State flows avoid unnecessary recomposition.** All UI state goes through `StateFlow`, so each mutation triggers only the subscribers that read it. `_error` is intentionally set to `null` on success, which is the signal that lets the error banner dismount rather than sit behind an invisible placeholder.
- **Retrying outside the player has a cost.** Each additional application-level retry opens another socket and waits for the same timeout chain. Combined with `addRecent` writes, aggressive retries increase disk I/O proportionally.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely cause | Where to look | What to do |
| --- | --- | --- | --- |
| Nothing plays after tapping Play once, and a "Stream unavailable" banner appears | Bad URL, permanent DNS failure, or decoder error | `PlayerManager.setStationItem` and `onPlayerError` | Confirm the station's `urlResolved` is populated; offer a manual Retry that invokes `togglePlayPause` or `play` again |
| Tap Play, get the banner, then tapping Play/Pause actually starts playing | `prepare()` failed initially, `playbackState == STATE_IDLE` | `togglePlayPause()` idle branch | Expected; the single retry path recovered |
| Playback works, but the banner stays visible after switching stations | A previous `error` value was never cleared | `play()` and `playQueue()` clearing lines | Confirmed: successful calls set `_error = null`; add logging if the flow seems to hang non-null |
| Notification remains after playback stops | Service idle listener did not observe `STATE_IDLE` | `PlaybackService.idleListener` | Verify the activity stack has not destroyed the listener reference before `onDestroy()`; check Android version-specific foreground-stopping rules |
| Everything works on one device but not another for the same station | Codec or platform-capability mismatch reported only via `onError` | `Player.Listener.onError` | Show a permanent "Device doesn't support this codec" message rather than offering another retry |
| Discover lists load sometimes, sometimes not | Remote mirror returning 5xx | `RadioRepository.withFallback` | Expect automatic mirror switch; if all mirrors 5xx, surface "Try later" rather than looping |
| Crash on fast double-tap | Two concurrent `play()` calls mutating the same singleton | `play()` and `playQueue()` top blocks | Throttle clicks at the UI layer, or serialize playback requests through a single coroutine |

**Section sources**
- [PlayerManager.kt:45-65](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L45-L65)
- [PlayerManager.kt:106-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L106-L182)
- [PlaybackService.kt:18-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L18-L97)
- [RadioRepository.kt:10-29](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L10-L29)

## Conclusion

`PlayerManager` implements a conservative, user-driven retry model:

- **One attempt.** `play(context, station)` prepares the media item exactly once and relies on ExoPlayer's `onPlayerError` callback to populate `error`.
- **Caller responsibility for recovery.** A failed attempt leaves the player idle with `isPlaying == false` and a populated error flow, letting the caller expose a Retry affordance instead of looping internally.
- **Automatic cleanup on idle.** Both natural completion and `stop()` end in `STATE_IDLE`, and `PlaybackService` removes the foreground notification and terminates itself.
- **Clearing is explicit.** Successful playback paths set `_error = null` before starting the service, guaranteeing that a subsequent station switch or successful replay does not display a stale banner.

The distinction between transient and deterministic failures is intentionally kept at the edges of this module. URL validation rejects permanent mistakes early; network and server errors fall through to the listener and the repository layer, where mirror failover already distinguishes `IOException` and `HttpException >= 500` from everything else. Future work that needs finer-grained classification inside the player should extract `PlaybackException` cause codes into a small enum and map them to user-visible messages, while preserving the `StateFlow<String?>` contract consumed by `NowPlayingScreen`.