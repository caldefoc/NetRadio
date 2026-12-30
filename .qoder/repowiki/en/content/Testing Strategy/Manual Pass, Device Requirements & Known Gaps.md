# Manual Pass, Device Requirements & Known Gaps

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [TESTING.md](file://docs/TESTING.md)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [NetRadioUiTest.kt](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [Theme.kt](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt)
- [NowPlayingScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt)
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [SanityTest.kt](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt)
</cite>

## Table of Contents

1. [Introduction](#introduction)
2. [Project Structure Relevant to Release Verification](#project-structure-relevant-to-release-verification)
3. [Device and Build Prerequisites](#device-and-build-prerequisites)
4. [Pre-Release Manual Checklist](#pre-release-manual-checklist)
5. [Why PlayerManager and PlaybackService Are Not Automated](#why-playermanager-and-playbackservice-are-not-automated)
6. [Known Automation Gaps](#known-automation-gaps)
7. [Extending the Manual Checklist](#extending-the-manual-checklist)
8. [Conclusion](#conclusion)

## Introduction

NetRadio is a single-module Android radio app backed by `RadioBrowserClient` and served through Compose screens. Its automated coverage intentionally stops at platform-bound behavior: unit tests validate mirror failover, repository sanitization, storage, and backup; connected Compose UI tests verify navigation tabs, section links, and Settings controls without mutating user data. Playback, foreground notifications, system file selection, device permission prompts, MIUI app-op behavior, and theme restart persistence must still be verified by hand on real hardware before every release.

This document consolidates the pre-release manual pass, the exact device prerequisites, the full step-by-step checklist, the rationale for why playback automation is not feasible today, and the gaps that need attention when new features are added. The guidance assumes readers have basic Android development experience but may be less familiar with Media3, foreground services, or Android 13 notification privacy.

**Section sources**
- [README.md:1-40](file://README.md#L1-L40)
- [README.md:60-79](file://README.md#L60-L79)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Project Structure Relevant to Release Verification

Three layers matter for this verification effort:

| Layer | Purpose | Primary locations |
|---|---|---|
| Playback runtime | Media3 player lifecycle, foreground service, notification channel, idle termination, queue reload after Stop | `player/PlayerManager.kt`, `playback/PlaybackService.kt` |
| Platform configuration | Permissions, launcher activity, media playback foreground service type | `AndroidManifest.xml` |
| UI surfaces touched by the manual pass | Splash, Now Playing, Mini-player, Browse tabs, Favourites, Lists, Backup, Settings, Theme | `ui/screens/*` and `ui/theme/Theme.kt` |

The manual pass also exercises the data path exposed by the automated backup suite. Export reads favourites, recents, custom lists, and the dark-theme flag into JSON; import merges missing items and applies the theme. The test suite covers round-trip rules, but only a device-level verification can confirm that an exported file becomes a usable backup on another device.

```mermaid
flowchart LR
    Manifest["AndroidManifest permissions and Service"] --> Player["PlayerManager singleton"]
    Manifest --> Service["PlaybackService foreground service"]
    Player --> Exo["Media3 ExoPlayer instance"]
    Service --> Notification["System media notification"]
    Screen["Compose screens"] --> Player
    Screen --> Store["SettingsStore DataStore"]
    Backup["Export / Import JSON"] --> Store
```

**Diagram sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [NowPlayingScreen.kt:1-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L229)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Device and Build Prerequisites

### Required baseline

- A physical Android device or emulator running Android 7.0 or newer.
- A signed debug build assembled from the repository root.
- Android Studio configured with the module’s target SDK and Kotlin/JVM settings.

The release notes state that `./gradlew assembleDebug` requires no extra configuration, and that running the project needs a device or emulator on Android 7.0+. Production builds require a keystore located in a git-ignored properties file, but the pre-release manual pass should use the signed debug APK so the package identity and signature match the tested installation surface.

### Critical permissions and system restrictions

| Requirement | Why it matters | Where it appears |
|---|---|---|
| `POST_NOTIFICATIONS` granted on Android 13+ | The playback notification cannot appear without runtime notification permission. | `AndroidManifest.xml` declares the permission; the connected test grants it programmatically before launching. |
| MIUI app-op `10021` granted | On Xiaomi/MiUI devices, an instrumented process cannot start activities unless background-start permission is allowed. | `NetRadioUiTest` grants it via `pm grant` / `appops set`. |
| Foreground service permission | `PlaybackService` is declared as a `mediaPlayback` foreground service used by the playback flow. | `AndroidManifest.xml` uses `FOREGROUND_SERVICE` and `foregroundServiceType="mediaPlayback"`. |
| Signed installation matching the manifest package | Tests and device commands assume the same application ID. | `SanityTest` verifies the instrumentation target matches `BuildConfig.APPLICATION_ID`. |

Before starting any manual session, ensure both the app and the testing shell have permission access on the chosen device. On Android 13+ and newer, prefer granting through Settings → Notifications if the runtime prompt was missed during first launch; on MIUI, repeat the `10021` grant because the system resets it per install.

**Section sources**
- [README.md:40-57](file://README.md#L40-L57)
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [NetRadioUiTest.kt:1-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L1-L76)
- [SanityTest.kt:1-15](file://app/src/androidTest/java/com/netradio/app/SanityTest.kt#L1-L15)

## Pre-Release Manual Checklist

Run these steps in order on one clean device installation per release candidate. Start from a fresh app installation or clear app data when a previous manual pass has mutated preferences or caches.

### Step 1 — Cold start

1. Uninstall and reinstall the debug build so permissions and app-op state reset cleanly.
2. Launch the app without touching the screen.
3. Confirm that the splash logo blends into the background rather than remaining isolated or flashing abruptly.
4. Confirm that the app lands on Now Playing instead of Stale content from the previous build.
5. If the device runs Android 13 or newer, confirm that the notification permission prompt appears exactly once during setup.
6. Open any other tab and return to confirm the splash flow does not repeat.

### Step 2 — Browse paths

**Popular.** Navigate to Stations → Popular. Verify that results load and preserve vote rank from highest to lowest rather than being alphabetized.

**Genres.** Open Genres, choose a genre tag, and confirm stations load under that tag. Repeat with at least two tags, including one with a different name casing, because tag handling falls back to the path-based query when the primary request fails.

**Country.** Open Country and either let location detection propose a country or type an accepted alias such as `US` or `uk`. Confirm a station list loads. Filter the visible list using the search box inside the screen, then clear the filter and reconfirm the original result order.

**Search.** Open Search, enter an existing station keyword, and confirm results appear. Return to Search and open the recent-search history to confirm prior searches remain accessible. Enter blank input where possible and confirm no network request occurs.

### Step 3 — Playback core behavior

1. Tap a station in any Browse view.
2. Wait for buffering and confirm audio starts within a realistic delay.
3. Switch to another tab and confirm the mini-player is present above the navigation bar.
4. Open the system notification shade and confirm the playback card shows play/pause/stop actions.
5. Press Home. Keep the app in the background and confirm audio continues.
6. Press Stop from the notification and confirm both the notification entry and the `PlaybackService` stop.
7. Go to Now Playing and press Play again from the mini-player. Audio must resume and the notification must return.
8. While playing, confirm the Now Playing title updates with available track metadata.

```mermaid
sequenceDiagram
    participant User as "Tester"
    participant Screen as "Now Playing"
    participant Manager as "PlayerManager"
    participant Service as "PlaybackService"
    participant System as "Android System"
    participant Exo as "ExoPlayer"

    User->>Screen: "Tap station"
    Screen->>Manager: "play(context, station)"
    Manager->>Exo: "prepare + playWhenReady"
    Manager->>Service: "startForegroundService"
    Service->>System: "create notification channel"
    Service->>Exo: "attach PlayerNotificationManager"
    Exo-->>Manager: "isPlaying changed"
    Exo-->>Manager: "metadata changed"
    User->>System: "Press Home"
    Note over System,Exo: "Audio continues while app is backgrounded"
    User->>System: "Stop from notification"
    System->>Exo: "stop"
    Exo-->>Service: "STATE_IDLE"
    Service->>System: "remove foreground service"
```

**Diagram sources**
- [PlayerManager.kt:68-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L68-L182)
- [PlaybackService.kt:20-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L20-L97)
- [AndroidManifest.xml:20-28](file://app/src/main/AndroidManifest.xml#L20-L28)

### Step 4 — Stop, resume, and notification restoration

After stopping from the notification:

1. Confirm the small playback notification disappears.
2. Open Now Playing and press Play.
3. Verify the queue is restored from `_currentStation` and audio resumes.
4. Verify the notification returns with correct title, artist, and action buttons.
5. Confirm that calling Play twice does not create duplicate queues or multiple identical entries.

### Step 5 — Favourites and lists

1. Add a favourite directly from Search.
2. Add a second item through Add by URL and add it to your favourites there.
3. Open Favourites and confirm both entries exist and play correctly.
4. Create a new custom list from Settings.
5. Add stations to the list, remove at least one station, rename the list, and delete it.
6. Confirm deletion removes the list and its contents rather than leaving empty placeholders.
7. Play the station last removed from the list to ensure removing it did not break playback state.

### Step 6 — Backup

#### Initial snapshot

Record the current number of favourites, recents, lists, and whether Dark mode is enabled. These records make the “nothing else changed” assertion meaningful.

1. In Settings, run Export.
2. Locate the generated `netradio-backup.json`.
3. Verify that favourites, recents, lists, and the theme value are included.

#### Delete-then-restore

1. Delete a nonessential custom list.
2. Run Import and select the previously saved file.
3. Confirm the deleted list is restored.
4. Confirm favourites and recents were merged rather than replaced.
5. Reopen Settings and confirm all unchanged fields, including theme, remain exactly as recorded.

#### Invalid payload

1. Create a random text file such as a plain note.
2. Attempt to Import it.
3. Confirm the error message clearly identifies that the content is not a valid NetRadio backup.
4. Confirm the failure leaves favourites, recents, lists, and theme unmodified.

**Section sources**
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)
- [AddByUrlScreen.kt:1-93](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L1-L93)
- [NowPlayingScreen.kt:1-229](file://app/src/main/java/com/netradio/app/ui/screens/NowPlayingScreen.kt#L1-L229)

### Step 7 — Theme

1. Open Settings and toggle Dark mode on.
2. Confirm colours update immediately on the current screen.
3. Open the system status bar and confirm dark-mode icons are legible.
4. Confirm the mini-player adapts to the new palette.
5. Close the app and reopen it.
6. Confirm Dark remains selected, including after the cold-start splash.
7. Toggle Light mode and repeat until all three observations hold.

```mermaid
flowchart TD
    Start(["Open Settings"]) --> Toggle["Toggle Dark theme"]
    Toggle --> Immediate{"Colours change now?"}
    Immediate -->|No| ReportImmediate["Report theme lag"]
    Immediate -->|Yes| Status["Check status-bar icon contrast"]
    Status --> StatusOK{"Contrast acceptable?"}
    StatusOK -->|No| ReportStatus["Report icon visibility issue"]
    StatusOK -->|Yes| Mini["Check mini-player colours"]
    Mini --> MiniOK{"Mini-player updated?"}
    MiniOK -->|No| ReportMini["Report mini-player stale colors"]
    MiniOK -->|Yes| Restart["Restart the app"]
    Restart --> Persist{"Dark theme preserved?"}
    Persist -->|No| ReportPersist["Report theme persistence failure"]
    Persist -->|Yes| Pass(["Pass"])
    ReportImmediate --> End(["Fail and record device info"])
    ReportStatus --> End
    ReportMini --> End
    ReportPersist --> End
```

[No sources needed since this diagram summarizes workflow steps derived from existing behavior.]

**Section sources**
- [Theme.kt:1-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L1-L89)

### Step 8 — Rotation

1. While playing, rotate the device to landscape.
2. Check every destination label on the bottom bar: Playing, Stations, Search, Favourites, Recents, and Settings.
3. Confirm labels do not overlap, wrap incorrectly, disappear, or fall outside the navigation bar.
4. Inspect Now Playing artwork and title layout.
5. Rotate back to portrait and recheck all tab labels.

The connected UI test already asserts that every destination renders after the splash, so rotation regression must additionally cover landscape rendering of the mini-player and all active screens.

**Section sources**
- [NetRadioUiTest.kt:40-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L40-L76)

### Step 9 — Regression gate

Before signing off, rerun the Gradle suites on a connected device:

| Command | What must pass |
|---|---|
| `./gradlew testDebugUnitTest` | Station identity, mirror fallback, client behavior, store rules, backup export/import contract. |
| `./gradlew connectedDebugAndroidTest` | Bottom-bar destinations, Stations hub links, and Settings branding and backup controls. |

A manual pass should never approve a release candidate whose automated suites fail.

**Section sources**
- [README.md:60-79](file://README.md#L60-L79)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)

## Why PlayerManager and PlaybackService Are Not Automated

Two classes carry the heaviest platform dependency in this codebase:

- `PlayerManager` owns a single application-scoped `ExoPlayer`, exposes `currentStation`, `isPlaying`, `nowPlaying`, and `error` flows, builds `MediaItem` payloads, toggles playback state, and triggers `PlaybackService`.
- `PlaybackService` creates the `netradio_playback` notification channel, registers a `PlayerNotificationManager`, binds the player to system media controls, forwards media descriptions, and terminates itself when the player reaches `Player.STATE_IDLE`.

These behaviors cannot be validated reliably through JVM-only tests for several reasons.

### Lifecycle realism

`ExoPlayer.prepare`, `playWhenReady`, `play`, `pause`, `stop`, idle transitions, and `PlayerListener` callbacks are implementation contracts between App and Android’s media subsystem. An isolated object call cannot prove that a stopped stream is prepared correctly, that idling triggers foreground removal, or that media metadata propagates through the notification.

### Foreground service constraints

Starting a media playback service triggers foreground-notification requirements enforced by the operating system. Emulators differ in how consistently they honor foreground-service rules, and CI environments often lack the display and audio resources required for realistic media control testing. `PlayerManager.startService` wraps the service start in a broad exception handler specifically because background-start policy errors vary across Android versions.

### Notification channels and system controls

`PlayerNotificationManager` constructs actual channels, media descriptions, click intents, and system action handlers. Those components depend on `NotificationManager`, `PendingIntent`, `Binder`, and system media-session integration. Verifying them truly means observing the system notification drawer, clicking system actions, and confirming lifecycle side effects.

### Existing automation boundary

The repository already acknowledges the boundary. The public testing plan places playback, notifications, and the file picker under the pre-release manual pass, while UI tests grant the necessary permissions upfront and deliberately avoid mutating app state. Mirror behavior is simulated by `RadioRepositoryTest`; playback state machines are observed manually.

For future work, the intended home for platform-bound automation is the class pair itself. A future test harness could isolate the manager, inject a controlled player wrapper, mock notification publishing, and assert flow emissions. However, complete fidelity will always require device checks for foreground-service termination and system media integration.

```mermaid
classDiagram
    class PlayerManager {
        -ExoPlayer exoPlayer
        -Context appContext
        -StateFlow currentStation
        -StateFlow isPlaying
        -StateFlow nowPlaying
        -StateFlow error
        +getOrCreatePlayer(context) ExoPlayer
        +playQueue(context, stations, startIndex) void
        +play(context, station) void
        +togglePlayPause() void
        +stop(context) void
        -ensurePlayer(context) ExoPlayer
        -setStationItem(player, station) boolean
        -startService(context) void
    }

    class PlaybackService {
        -PlayerNotificationManager notificationManager
        -Player player
        -Player.Listener idleListener
        +onCreate() void
        +onStartCommand(intent, flags, startId) int
        +onDestroy() void
        -buildNotification(channelId) Notification
    }

    class SettingsStore {
        +addRecent(context, station) void
        +toggleFavourite(context, station) void
        +customLists(context) StateFlow
    }

    PlayerManager --> PlaybackService : "starts via Intent"
    PlaybackService --> PlayerManager : "receives ExoPlayer"
    PlayerManager --> SettingsStore : "records recent station"
    PlaybackService ..> SystemNotification : "uses notification manager"
```

**Diagram sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [TESTING.md:40-47](file://docs/TESTING.md#L40-L47)
- [AndroidManifest.xml:20-28](file://app/src/main/AndroidManifest.xml#L20-L28)

## Known Automation Gaps

### Playback state machine gaps

There are no automated tests for the following behaviors:

| Behavior | Current coverage | Risk |
|---|---|---|
| Idle transition after stream error | Only asserted by observation in the manual pass. | A stray idle or non-idle state can keep the notification alive or prevent resume. |
| Queue reload after Stop | Implemented but not asserted. | Repeated play may create duplicate queues or fail to restore the correct start index. |
| Multiple simultaneous `startForegroundService` calls | Handled silently by a catch block. | Extra exceptions hide real lifecycle failures in logs. |
| Player reuse after service destruction | No explicit recovery test. | Process restarts may attempt to play against a stale reference. |

### Service self-termination gap

`PlaybackService.onStartCommand` skips foreground start when the intent is null and the player has zero items, returning `START_NOT_STICKY`. When playback finishes, the `idleListener` stops the foreground service and calls `stopSelf()`. Because these paths touch the Android framework, they are not exercised by automated logic today. A future platform-bound test should observe the process state and notification drawer rather than only asserting `null` conditions on an in-process object.

### Screenshot regression suite

The project includes sample screenshots, but the public testing documentation states that there is no visual snapshot testing and that theme correctness is checked by eye. Any color scheme change must therefore be reviewed visually across light and dark palettes.

### Concurrency stress coverage

Several operations launch work through coroutines without coordinated test scopes in the manual-facing flows:

- `PlayerManager.play` and `playQueue` emit recent-data writes on `Dispatchers.IO`.
- `PlayerManager.togglePlayPause` may trigger service restart and item rebuild concurrently with playback state changes.
- `RadioRepository.stationsByCountryName` performs nested `withFallback` calls through country mapping.
- `RadioRepository.stationsByTag` switches to the path form after catching an exception.

No automated stress test repeatedly launches, cancels, restarts, rotates, and backgrounds playback during heavy data loading. Coroutines can cancel correctly in unit tests, but cancellation under repeated lifecycle churn remains a manual observation area.

### Negative-path file-picker gap

The manual checklist covers invalid backup imports because those go through the JSON decode path. There is no automated negative-path suite covering:

- Empty or truncated backup files.
- Very large files.
- Malformed UTF-8 or unusual encoding.
- A backup containing unknown or unexpected top-level keys.
- A playlist containing an unsupported version.
- File picker invocations that return no result, return a URI pointing to a directory, or return write-protected storage URIs.

The current backup decoder ignores unknown keys and throws when the payload cannot be decoded as `BackupData`, but end-to-end file-selection failures are not represented in `UserDataBackupTest`.

### Mirror-failure coverage limitation

Mirror behavior is covered well by JVM tests: unreachable servers and 5xx responses advance to the next mirror, 4xx and decoding errors do not, cancellations are rethrown, and the last error survives total failure. However, this relies on `FakeService` implementations and `RadioRepositoryTest`, not live mirror behavior. Only manual testing can observe degraded performance or timeout ordering when real endpoints time out.

**Section sources**
- [PlayerManager.kt:44-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L44-L182)
- [PlaybackService.kt:15-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L15-L97)
- [RadioRepositoryTest.kt:1-122](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L1-L122)
- [RadioRepository.kt:14-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L14-L136)
- [UserDataBackup.kt:38-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L38-L73)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Extending the Manual Checklist

Treat each new screen or persistence feature as an extension to the existing seven-step manual pass. Use this template before approving the release.

### New screen checklist

1. **Cold entry.** Launch the app and open the screen once after a clean build. Confirm content loads or displays a defined loading/error state.
2. **Back-navigation and rotation.** Open the screen, navigate away, rotate, return, and rotate again.
3. **Tab-label sanity.** After returning, confirm all bottom-bar labels stay readable.
4. **Permissions.** If the screen requests location, microphone, storage, notification, or any new permission, verify the prompt appears exactly once and denial leaves the screen functional.
5. **Network resilience.** Force Airplane Mode mid-load, reconnect, and refresh if the screen offers a refresh action. Confirm the repository fallback behavior still holds.
6. **Empty state.** Provide inputs that yield no results and confirm the empty state matches existing screens.
7. **Persistence.** Change the feature, kill the app, and reopen. Confirm the persisted state survived.
8. **Theme.** Toggle Dark and Light. Confirm fonts, icons, background, and any overlay survive restart.
9. **Accessibility and truncation.** Test long names, URLs, and titles, and confirm no overlapping Compose elements.
10. **Regression command.** Rerun unit tests and connected UI tests and include them in the pre-release summary.

### Persistence feature checklist

1. Record initial values for every affected stored field.
2. Add one new item.
3. Kill the app and verify it persists.
4. Change the item again and verify the latest value wins.
5. Remove the item and verify removal persists.
6. Clear application data, reproduce the same sequence, and confirm deterministic behavior.
7. Export and import on a second device. Confirm only new values are merged and old values are unchanged.
8. Import an intentionally malformed file and verify a descriptive error is shown.
9. Confirm that a corrupted preference file is rejected or replaced safely rather than crashing the app on next launch.

### Adding automation later

If the new feature is pure UI state or data transformation, begin with a unit test. Prefer adding Compose UI assertions only after the state logic is stable and after the connected test already proves that the navigation landing path works. Do not replace the manual playback, notification, file-picker, or theme-restart checkpoints with headless assertions until Media3 lifecycle behavior can be simulated deterministically.

**Section sources**
- [NetRadioUiTest.kt:40-76](file://app/src/androidTest/java/com/netradio/app/NetRadioUiTest.kt#L40-L76)
- [CountryStationsScreen.kt:1-248](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L1-L248)
- [UserDataBackupTest.kt:1-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L123)
- [Theme.kt:70-89](file://app/src/main/java/com/netradio/app/ui/theme/Theme.kt#L70-L89)

## Conclusion

The NetRadio quality strategy separates what can be proved from a computer from what must be verified against the platform. Unit tests validate business rules and mirror fallback. Connected Compose UI tests verify destinations and static Settings structure while refusing to mutate user data. Everything involving `ExoPlayer`, foreground services, notification channels, system media controls, Android 13 notification consent, MIUI app-op `10021`, startup animations, theme restart, and file selection belongs in the pre-release manual pass.

The recommended checklist is deliberately short but comprehensive: cold start, browse, playback, favourites and lists, backup import and rejection, theme, rotation, and a final Gradle gate. The largest remaining responsibilities are automated playback-state transitions, service self-termination, screenshot regression, concurrency stress, file-picker negative paths, and live mirror degradation. When new screens or persistence logic are added, extend the manual checklist using the templates provided rather than assuming the current five screens still represent full coverage. Finally, mark `PlayerManager` and `PlaybackService` as the intended targets for future platform-bound automation, recognizing that perfect automation of media lifecycle behavior will always require real-device validation alongside carefully designed unit interfaces.