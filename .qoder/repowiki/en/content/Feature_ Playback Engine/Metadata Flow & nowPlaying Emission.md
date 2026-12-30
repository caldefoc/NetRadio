# Metadata Flow & nowPlaying Emission

<cite>
**Referenced Files in This Document**
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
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
This document explains how `PlayerManager` turns a `Station` into Android Media3 metadata, how that metadata surfaces on the lock screen and notifications, and how the derived `nowPlaying: StateFlow<String?>` is kept in sync with playback events. It also covers edge cases such as missing favicons, malformed artwork URLs, and resolved-url precedence. Finally, it traces the complete call chain from playing a station through ExoPlayer event callbacks back to the UI and Library Recents persistence.

## Project Structure
The relevant implementation lives under three layers:

- Data layer: `Station` models a radio stream entry, including identity fields and optional favicon URL.
- Playback layer: `PlayerManager` builds Media3 `MediaItem` objects, controls ExoPlayer, emits current-station and metadata state, and records recents.
- Presentation layer: `NowPlayingScreen` observes `currentStation`, `isPlaying`, and `nowPlaying`, while `PlaybackService` publishes notification content using the same media metadata supplied by Media3.

```mermaid
graph TB
  subgraph "UI Layer"
    NPS["NowPlayingScreen"]
    RSS["RecentsScreen"]
  end

  subgraph "Playback Layer"
    PM["PlayerManager"]
    EPS["ExoPlayer via PlayerManager"]
  end

  subgraph "System Layer"
    NOTIF["Android Lock Screen / Notification"]
    PNM["PlayerNotificationManager"]
  end

  subgraph "Persistence"
    SS["SettingsStore<br/>favourites & recents"]
  end

  subgraph "Data"
    STA["Station"]
  end

  NPS --> PM
  RSS --> PM
  PM --> EPS
  EPS --> NOTIF
  PM --> PNM
  PM --> SS
  STA --> PM
  STA --> SS
  NOTIF -->|reads media metadata| PNM
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)

## Core Components

- `Station`: holds `id`, `name`, `url`, `urlResolved`, and optional `favicon`. Its stable identity for favourites and recents is provided by `favouriteKey()`, which prefers `id`, then `name`, then `urlResolved`, then `url`.
- `PlayerManager`: creates and configures a singleton ExoPlayer, derives Media3 metadata per station, exposes `currentStation`, `isPlaying`, and `nowPlaying`, starts/stops the foreground service, and writes recent stations.
- `PlaybackService`: binds ExoPlayer to a system notification through `PlayerNotificationManager`, displaying title and artist from `player.mediaMetadata`.
- `NowPlayingScreen`: composes the UI around `currentStation`, `isPlaying`, and `nowPlaying`, rendering album art, station name, derived title, and error text.
- `SettingsStore.persistedRecent`: appends a new entry only when its identifier differs, preserving uniqueness and order.

Key responsibilities:
- Derivation rules for Media3 metadata title and artwork URI.
- Synchronizing `_nowPlaying` with ExoPlayer events.
- Ensuring UI and system surfaces read the same resolved URL and artwork source.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)

## Architecture Overview

The flow begins with either a single-station play or a queue play. In both paths, `setStationItem` (or the inline construction inside `playQueue`) converts `Station` into a Media3 `MediaItem` with:

- Title from `station.name ?: "Radio"`.
- Artwork URI from `station.favicon`, parsed to `android.net.Uri`; failures result in `null`, causing default artwork behavior downstream.
- Media ID formed as `station.id ?: station.name ?: url`.
- Uri set to `station.urlResolved ?: station.url`.

Media3 delivers `onMediaMetadataChanged` when metadata is available; `PlayerManager` reads `mediaMetadata.title` and writes `_nowPlaying.value`.

At the presentation level, `NowPlayingScreen` reads `PlayerManager.nowPlaying`. When the value is non-null and differs from `station.name`, it renders an additional subtitle line representing the richer OS-level description.

```mermaid
sequenceDiagram
  participant Caller as "Caller Code"
  participant PM as "PlayerManager"
  participant MP as "ExoPlayer"
  participant PL as "Player.Listener"
  participant NS as "System Notification"
  participant UI as "NowPlayingScreen"

  Caller->>PM: "play(context, station)"
  PM->>PM: "setStationItem(player, station)"
  PM->>MP: "setMediaItem(MediaItem)"
  PM->>MP: "prepare()"
  PM->>MP: "play()"
  MP-->>PL: "onMediaMetadataChanged(metadata)"
  PL-->>PM: "_nowPlaying.value = metadata.title"
  PM->>NS: "PlayerNotificationManager reflects title"
  UI->>PM: "collectAsState(nowPlaying)"
  UI-->>UI: "render derived title below station name"
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)

## Detailed Component Analysis

### Metadata Derivation Rules

For each `Station`, `PlayerManager` derives media metadata and a playable URI:

- Title: `station.name ?: "Radio"`.
- Artwork URI: the `favicon` string converted with `Uri.parse`; if parsing fails or `favicon` is null, the artwork URI becomes null.
- Playable URI: prefer `station.urlResolved`; fall back to `station.url`. A blank or null final result causes item setup to fail early.
- Media ID: prefer `station.id`; otherwise `station.name`; otherwise the playable URI.

These values are assembled with `MediaMetadata.Builder().setTitle(...).setArtworkUri(...)`. The resulting `MediaMetadata` is attached to a `MediaItem` via `setMediaMetadata(...)`.

```mermaid
flowchart TD
  Start(["Incoming Station"]) --> ResolveUrl["Resolve playable URI<br/>prefer urlResolved, else url"]
  ResolveUrl --> UrlValid{"URL blank or null?"}
  UrlValid -->|Yes| Reject["Reject item<br/>return false"]
  UrlValid -->|No| BuildMeta["Build MediaMetadata:<br/>title = name or 'Radio'<br/>artworkUri = parse(favicon)"]
  BuildMeta --> AttachId["Set MediaItem id:<br/>id or name or url"]
  AttachId --> Attach["Attach to MediaItem"]
  Attach --> Deliver["Deliver to ExoPlayer.setMediaItem"]
  Deliver --> Done(["Ready for playback"])
  Reject --> End(["Exit without setting item"])
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)

### nowPlaying Lifecycle and Sync

`nowPlaying` is emitted in exactly one place within `PlayerManager`: the `onMediaMetadataChanged` listener assigned during player creation. When ExoPlayer obtains rich media metadata, the title is propagated to `_nowPlaying.value`. On explicit play actions, `_nowPlaying` is reset to null before playback so that transient loading states do not interfere with later updates.

- Single-play path: `play` → prepare → play → update `_currentStation`, clear `_nowPlaying`, then listen for metadata change.
- Queue-play path: `playQueue` → build items → seek → play → write `_currentStation` → clear `_nowPlaying` → listen for metadata change.

`NowPlayingScreen` collects `nowPlaying` alongside `currentStation` and conditionally renders the derived title whenever it is non-empty and different from the station name.

```mermaid
stateDiagram-v2
  [*] --> Empty
  Empty --> Preparing : "play(station)"
  Preparing --> Ready : "metadata.title arrives"
  Ready --> Ready : "playing"
  Ready --> Idle : "stop()"
  Idle --> Empty : "_nowPlaying cleared"
  Ready --> Error : "stream unavailable"
  Error --> Ready : "retry after reload"
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)

### System Surfaces and Integration Points

- Android lock screen and notification:
  - `PlaybackService.onCreate` sets `PlayerNotificationManager` on the same ExoPlayer instance obtained via `PlayerManager.getOrCreatePlayer`.
  - Title displayed by the notification comes from `player.mediaMetadata.title`; artist text comes from `player.mediaMetadata.artist`.
  - If no metadata is available yet, it falls back to the application name resource.

- Google Assistant and voice integrations:
  - Media3 provides platform integration surface area through `MediaMetadata`. While this repository does not implement an explicit `MediaSession`, metadata passed through `MediaItem` remains the primary mechanism by which external services discover track information. Current visible integration relies on ExoPlayer/Media3’s standard metadata fields exposed to Android’s media subsystem.

```mermaid
classDiagram
  class PlayerManager {
    +currentStation: StateFlow~Station?~
    +isPlaying: StateFlow~Boolean~
    +nowPlaying: StateFlow~String?~
    +play(context, station): void
    +playQueue(context, stations, index): void
    +togglePlayPause(): void
    -setStationItem(player, station): Boolean
  }

  class ExoPlayer {
    +setMediaItem(item): void
    +setMediaItems(items): void
    +prepare(): void
    +play(): void
  }

  class PlaybackService {
    +onCreate(): void
    +onStartCommand(intent, flags, startId): int
  }

  class PlayerNotificationManager {
    +setPlayer(player): void
  }

  PlayerManager --> ExoPlayer : "creates and owns"
  PlaybackService --> PlayerManager : "binds via getOrCreatePlayer"
  PlayerNotificationManager --> ExoPlayer : "renders metadata"
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)

**Section sources**
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### NowPlayingScreen Observation Path

`NowPlayingScreen` composes three flows:

- `currentStation`: source of station name, favicon, and operations such as favourite toggle or detail navigation.
- `isPlaying`: toggles between play and pause icons.
- `nowPlaying`: displays an extra descriptive line when present and different from the station name.

The screen fetches the favicon from `Station.favicon` directly for local image loading while using `nowPlaying` to display the richer OS-derived title where available.

```mermaid
sequenceDiagram
  participant Screen as "NowPlayingScreen"
  participant PM as "PlayerManager"
  participant UI as "Compose Runtime"

  Screen->>PM: "collectAsState(currentStation)"
  Screen->>PM: "collectAsState(isPlaying)"
  Screen->>PM: "collectAsState(nowPlaying)"
  PM-->>Screen: "Station and flows update"
  Screen->>UI: "update layout with icon, name, derived title"
```

**Diagram sources**
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

**Section sources**
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

### Library Recents Persistence Relationship

When a station plays, `PlayerManager` schedules `SettingsStore.addRecent(context, station)` on a background scope. Inside `addRecent`, `station.favouriteKey()` determines storage identity:

- `favouriteKey()` returns `id ?: name ?: urlResolved ?: url`.
- The stored entry uses `favouriteKey()` as the unique `id`.
- The recorded URL prefers `urlResolved ?: url`, mirroring playback resolution.

`RecentsScreen` reconstructs `Station` instances from persisted entries and uses the same priority for favourite comparison: `station.id ?: station.name ?: station.urlResolved ?: station.url`. This ensures that a recently played station remains identifiable even when its `url` differs from `url_resolved`.

Identity tests verify precedence across these branches.

```mermaid
flowchart LR
  Station["Station<br/>id / name / url / urlResolved / favicon"] --> Key["favouriteKey()<br/>prefer id > name > urlResolved > url"]
  Station --> Persist["SettingsStore.addRecent"]
  Key --> Id["Unique RecentEntry.id"]
  Station --> Recents["Stored entry"]
  Recents --> RecentsScreen["RecentsScreen reconstruction<br/>same key preference"]
  RecentsScreen --> PlayBack["PlayerManager.playQueue"]
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt)

### Edge Cases

- No favicon:
  - Artwork URI becomes null because `station.favicon` is null or `Uri.parse` fails.
  - Local UI falls back to the launcher placeholder; system notification defaults to default artwork behavior.
- Malformed favicon URL:
  - `runCatching { Uri.parse(it) }.getOrNull()` safely returns null rather than throwing.
- Resolved URL precedence:
  - Both playback and persisted-recency logic use `urlResolved ?: url`.
  - Identity for recents/favorites uses `favouriteKey()`, which includes `urlResolved` before `url`.
- Station with blank or null final URL:
  - `setStationItem` returns false, preventing `setMediaItem` on an invalid item and surfacing a user-facing error.

These behaviors keep lock screens, notifications, and the library stable even when upstream data is incomplete.

[No sources needed since this subsection consolidates earlier analyses]

### Theme and Appearance Notes

`NowPlayingScreen` consumes Material 3 typography and color tokens from `NetRadioTheme`. While theming does not alter metadata derivation, theme colors determine how errors and titles render beside the now-playing text. Favicon rendering uses Coil’s `AsyncImage` with launcher resources as placeholders and error images.

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)

## Dependency Analysis

```mermaid
graph TB
  Station["Station"]
  PM["PlayerManager"]
  PS["PlaybackService"]
  SS["SettingsStore"]
  NPS["NowPlayingScreen"]
  RSS["RecentsScreen"]

  PM --> Station
  PM --> SS
  PM --> PS
  NPS --> PM
  NPS --> SS
  RSS --> SS
  RSS --> PM
  PS --> PM
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [NowPlayingScreen.kt:1-200](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [RecentsScreen.kt:1-77](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)

## Performance Considerations

- Metadata derivation is O(1) per item and happens at enqueue time.
- Media metadata propagation occurs once per stream when ExoPlayer provides it.
- Persisting recents runs off the main thread via `Dispatchers.IO`, avoiding UI jank.
- Filtering stations prior to queue building avoids expensive or invalid media items.

Recommendations if throughput grows:
- Cache resolved URIs per known-good station to avoid repeated parsing.
- Keep artwork parsing lazy; it already returns null on failure without blocking.
- Ensure large playlists avoid excessive re-binding by keeping ExoPlayer lifecycle scoped appropriately.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common symptoms and fixes:

- NowPlaying subtitle never appears:
  - Verify that `onMediaMetadataChanged` executes and contains a non-null title.
  - Ensure the station has a valid name or that a fallback title can be used.

- Lock screen shows “App Name” instead of station info:
  - Confirm `PlaybackService` is running and bound to the same ExoPlayer instance.
  - Check that `player.mediaMetadata.title` is populated after the first `onMediaMetadataChanged`.

- Artwork not showing:
  - Inspect `station.favicon`. Null or malformed values cause null artwork URI, falling back to default.
  - Coil will show launcher resources when loading fails; validate the URL format.

- Stream unavailable error:
  - Occurs when URL resolution yields blank values or queue selection fails.
  - Check `urlResolved` and `url`; ensure at least one is non-blank and resolvable.

- Recent station lost or duplicated:
  - Identity depends on `favouriteKey()`. Confirm expected precedence: `id`, then `name`, then `urlResolved`, then `url`.
  - Stored entries compare by that key; duplicate insertion removes prior identical keys.

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt)

## Conclusion
`PlayerManager` bridges station data and Android’s media stack by deriving a deterministic Media3 title, artwork URI, playable URI, and stable media ID. The resulting metadata reaches the lock screen and notification through ExoPlayer and `PlayerNotificationManager`, while `nowPlaying` carries the most informative human-readable title back to `NowPlayingScreen`. Edge-case handling protects against missing favicons, malformed URLs, and divergent `url` versus `url_resolved` values. Library Recents shares the same identity function used by favourites, ensuring consistent station matching across playback and persistence.