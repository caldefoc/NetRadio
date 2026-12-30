# Troubleshooting &amp; FAQ

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [settings.gradle.kts](file://settings.gradle.kts)
- [build.gradle.kts](file://build.gradle.kts)
- [app/build.gradle.kts](file://app/build.gradle.kts)
- [gradle.properties](file://gradle.properties)
- [gradle/wrapper/gradle-wrapper.properties](file://gradle/wrapper/gradle-wrapper.properties)
- [app/src/main/AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [docs/TESTING.md](file://docs/TESTING.md)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [app/src/main/java/com/netradio/app/data/Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [app/src/main/java/com/netradio/app/data/Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt)
- [app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Quick Triage Decision Tree](#quick-triage-decision-tree)
3. [Playback Issues](#playback-issues)
4. [Notification and Background Playback Issues](#notification-and-background-playback-issues)
5. [Build and Signing Problems](#build-and-signing-problems)
6. [Data-Layer Issues](#data-layer-issues)
7. [Logcat Filters by Category](#logcat-filters-by-category)
8. [Manual Verification Checklist](#manual-verification-checklist)
9. [Architecture Reference](#architecture-reference)

## Introduction

This document is a symptom-driven troubleshooting and FAQ reference for NetRadio, the Android internet-radio app that consumes the `radio-browser.info` community directory and plays streams through Media3 ExoPlayer inside a foreground service. It is organised so that you can start from what you see on screen — "the stream buffers immediately", "no notification appears", "release build fails to sign", "import dropped my lists" — and land on an actionable fix with the log filters you need.

Every section names the exact component responsible, the typical symptom, the diagnostic step you should perform, and the remediation action. When a behaviour is not covered by automated tests it is called out explicitly so that manual verification stays honest.

The companion guide for reproducing the full set of release checks is `docs/TESTING.md`; this document points back to it whenever a scenario requires a real device pass rather than a Gradle task.

**Section sources**
- [README.md:1-79](file://README.md#L1-L79)
- [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Quick Triage Decision Tree

Answer these questions in order. The first one that matches takes you to the relevant section below.

```mermaid
flowchart TD
    Start(["Something went wrong"]) --> Cold{"Does it happen on cold start,<br/>right after install?"}
    Cold -->|Yes| Build["Build and signing issues<br/>see section 5"]
    Cold -->|No| Background{"Does it happen when the app<br/>goes to the background?"}
    Background -->|Yes| Notification["Notification or background playback issue<br/>see section 4"]
    Background -->|No| Theme{"Does it happen only when changing theme?"}
    Theme -->|Yes| Data["Stale search results or data-layer issue<br/>see section 6"]
    Theme -->|No| Restore{"Does it happen only after a restore?"}
    Restore -->|Yes| Backup["Import silently dropped entries<br/>see section 6"]
    Restore -->|No| Play["Playback or streaming issue<br/>see section 3"]
```

[No sources needed since this diagram shows a conceptual workflow, not actual code structure]

## Playback Issues

### Symptom: Stream unavailable or immediately buffering

**What you observe:** Pressing play either shows "Stream unavailable" or the mini-player shows a spinner and never starts audio.

**Why it happens:** There are two distinct root causes, and they look similar but have very different fixes.

| Cause | How to tell | Where it originates |
|---|---|---|
| Remote station off-air or stream URL dead | A network error surfaces while ExoPlayer is preparing the media source; the repository has already failed over mirrors | ExoPlayer preparation path via `PlayerManager.play()` / `playQueue()` |
| Codec mismatch (player cannot decode the stream format) | Preparation succeeds but no audio arrives, then `onPlayerError` fires; the stream URL resolves successfully | `PlayerManager`'s listener on `onPlayerError`, which sets `_error.value = "Stream unavailable"` |

In both cases the observable string is the same because `setStationItem` returns `false` when the resolved URL is blank, and `togglePlayPause` reports `STATE_IDLE` after a stream error and re-prepares. The important distinction is whether the failure happened *before* the player ever reported idle (preparation failure) or *after* (playback error).

**How to force reload:** Stop the player, which clears the queue and resets state, then call `play()` again. `PlayerManager.stop()` invokes `stop()` on the underlying `ExoPlayer` and stops the `PlaybackService`. After a stop, `togglePlayPause` detects `STATE_IDLE` with an empty queue and reloads `_currentStation` before calling `prepare()` and `play()`. Calling `play()` directly on a freshly created player also works because `ensurePlayer` lazily builds one per process, but `stop()` + `play()` is the safe round trip that guarantees a clean state.

**Remediation steps:**
1. Confirm the station's URL still resolves to something playable outside the app. If the URL is dead, report it to radio-browser.info so the mirror flags it.
2. If the URL resolves but no audio plays, try a different version of the same station — often a station publishes both an MP3 endpoint and an AAC/OPUS endpoint, and one of them is newer.
3. Use **Stop** from the notification, then press play again. This forces the `stop()` → re-prepare cycle described above.
4. If the problem persists across stations, check your network stack (VPN, strict TLS, captive portal) — a blanket transport failure looks exactly like "all stations off-air".

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:34-70](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L34-L70)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:72-130](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L130)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:132-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L132-L182)

### Symptom: A previously working URL fails on a newer Android version

**Why this pattern appears:** Some directories expose older codecs such as MP2 or non-standard container variants that newer versions of Android's media framework refuse to decode, or that require an explicit HLS configuration. The app declares support for HLS through the `media3-exoplayer-hls` dependency, but the decision about *which* codec to use is made by ExoPlayer, not by NetRadio.

**How to confirm:** Compare the same station on an older device versus a new Android release. If the old device plays and the new one does not, the failure is in the decoder path rather than the network path.

**Remediation steps:**
1. Prefer stations whose listing exposes `url_resolved` rather than the raw redirect URL. `PlayerManager` prefers `urlResolved` over `url`, so a pre-resolved stable URL avoids redirect chains that OEM media stacks sometimes mishandle.
2. Try a different entry for the same station name — the directory lists one station once per stream.
3. If the stream is MPEG-DASH/HLS, the separate HLS extension module must be present at runtime, which the dependencies block already includes. A missing HLS capability surface manifests as preparation failure followed by the same generic error state.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:72-100](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L72-L100)
- [app/src/main/java/com/netradio/app/data/Station.kt:7-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L7-L22)
- [app/build.gradle.kts:100-116](file://app/build.gradle.kts#L100-L116)

### Symptom: Distinguishing ExoPlayer preparation failure from a bad `radio-browser.info` response

**Diagnosis tree:**

```mermaid
flowchart TD
    Fail(["Playback or list load failed"]) --> Which{"Did a list (search, country, genres)<br/>fail too?"}
    Which -->|No| Player["Failure is local to playback<br/>check ExoPlayer path"]
    Which -->|Yes| Repo["Failure came from the repository layer"]
    Player --> Idle{"Did the player reach STATE_IDLE<br/>with mediaCount zero?"}
    Idle -->|Yes| PrepFail["Preparation could not obtain a usable track<br/>stream offline or codec rejected"]
    Idle -->|No| DecFail["Started then errored during decode<br/>codec or transport failure mid-stream"]
    Repo --> Mirror{"Did other mirrors succeed?"}
    Mirror -->|Yes| SingleMirror["Only one mirror was unreachable<br/>retry later"]
    Mirror -->|No| ClientErr["Client error (4xx) or malformed JSON<br/>not retried on other mirrors"]
```

**Explanation:** `RadioRepository.withFallback` iterates the pinned server list (`RadioBrowserClient.serverList()`), catching `IOException` and 5xx `HttpException` and moving to the next mirror. A 4xx or a JSON decoding failure is not network-recoverable and stops the loop immediately, because every mirror would return the same client or payload error. Cancellation exceptions are rethrown without touching the remaining mirrors.

If a single station fails while all other screens work, the origin is the playback path. If *every* discovery screen fails, the origin is the repository or its mirrors.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:12-38](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L12-L38)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:12-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L12-L58)
- [app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt:59-79](file://app/src/test/java/com/netradio/app/data/RadioRepositoryTest.kt#L59-L79)

## Notification and Background Playback Issues

### Symptom: The notification never appears

**Root cause checklist:**

1. **`POST_NOTIFICATIONS` denied.** Starting with Android 13, the app must request the permission declared in the manifest. `docs/TESTING.md` states that the notification prompt appears once on Android 13+. If the user dismissed it with "Don't allow", the app calls `startForeground` with a channel ID that is legal but whose notifications are suppressed by the system.
2. **Channel created before Android 8 but the app was reinstalled.** On Android 8 and above, a notification channel must be created on process start. `PlaybackService.onCreate()` unconditionally calls `createNotificationChannel(channel)` with ID `"netradio_playback"`, importance `IMPORTANCE_LOW`, and label `"Playback"`. Reinstalling does not preserve a previously configured channel's visibility settings — some OEM overlays retain a stale policy. Granting the notification permission again after reinstall usually restores visibility.
3. **OEM battery optimiser killing the foreground service.** MIUI and several other OEM launchers treat `FOREGROUND_SERVICE` aggressively. They may keep the process alive while discarding the notification or stopping the service shortly after it starts. `docs/TESTING.md` documents that the UI test grants the "start in background" app-op specifically for Xiaomi devices, because without it the activity start is refused and the run never completes.
4. **Missing `FOREGROUND_SERVICE_MEDIA_PLAYBACK` on Android 14+ at runtime.** Starting with Android 14, starting a foreground service whose declared type is `mediaPlayback` requires the matching permission even if the caller holds the generic `FOREGROUND_SERVICE` permission. The manifest declares both `android.permission.FOREGROUND_SERVICE` and `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK`, and the service is registered with `foregroundServiceType="mediaPlayback"`. If a build ships without that manifest declaration (as before this permission was added), Android 14+ throws a `SecurityException` from `startForeground(1001, …)`. The call site in `PlaybackService.onCreate()` is not wrapped in a try/catch, so this becomes a fatal crash of the service instead of a silent drop-out — which is why the symptom is "the notification never appears and nothing in the app crashes". If you reproduce this by installing or updating the app, check logcat for a `SecurityException` naming `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. The permission is an install-time normal permission with no Settings toggle — it cannot be "granted" by the user, so the fix is a manifest/build fix (the declaration is present in the current manifest) followed by reinstalling the app. Note that `PlayerManager.startService` wraps `startForegroundService(...)` in a catch-all that swallows the exception, so if `startForegroundService` itself were throwing before `onCreate` runs, you would see no crash and only a dead service.
5. **Permission granted but process killed before `onCreate` ran.** If the OS kills the process between `startForegroundService` and `onStartCommand`, the sticky restart path in `onStartCommand` decides whether to revive based on `mediaItemCount`. If nothing was being played, `onStartCommand` calls `stopForeground` and `stopSelf`, returning `START_NOT_STICKY`. This is deliberate — a restarted process with no queued media should not leave a ghost notification behind.

**Remediation steps:**
1. Open Settings → Apps → NetRadio → Notifications and ensure the channel is enabled. If it is, toggle it off and on again to recreate it.
2. Verify the `POST_NOTIFICATIONS` runtime grant under App permissions. Re-prompt if necessary. (For the Android 14+ `FOREGROUND_SERVICE_MEDIA_PLAYBACK` path, confirm the installed build's manifest declares the permission — it is an install-time permission with no Settings toggle, so rebuild/reinstall rather than granting anything.)
3. For MIUI / Xiaomi: enable "Start in background" and disable battery optimisation for NetRadio, then reboot the launcher.
4. If the notification returns only briefly and disappears, that is the idle lifecycle: `idleListener` responds to `STATE_IDLE` with `stopForeground(STOP_FOREGROUND_REMOVE)` and `stopSelf()` so the service does not outlive the stream.

**Section sources**
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:14-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L14-L97)
- [app/src/main/AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [docs/TESTING.md:22-33](file://docs/TESTING.md#L22-L33)

### Symptom: Playback resumes unexpectedly after a process kill

**Behaviour in the code:** `PlaybackService.onStartCommand` returns `START_STICKY` after successfully calling `startForeground`. On Android, `START_STICKY` instructs the system to resurrect the service when it is reclaimed by the memory manager. The guard at the top of `onStartCommand` checks whether the incoming intent is null and whether `mediaItemCount == 0`; if both hold, it tears itself down and returns `START_NOT_STICKY` instead.

**Interpretation:** Resumption is intended behaviour — a foreground media service is expected to survive process death. If playback resums unexpectedly, the reason is that the exoplayer retained a queued item before the process died. In practice this means the last used item was still enqueued in `exoPlayer`, so the guarded path was not taken and the service came back with content to play.

**Remediation steps:**
1. Stop playback explicitly before leaving the app if you do not want it to resume. `PlayerManager.stop()` clears `_nowPlaying`, sets `_isPlaying` to false, and calls `context.stopService(...)`. Note that the stop call is wrapped in a try/catch swallowing exceptions, so a stray rejection will not prevent the rest of cleanup from running.
2. If the notification lingers after the stream ended normally, that is correct: the idle listener removes the foreground state and the service self-stops. If the stream ends with an error, ExoPlayer transitions to `STATE_IDLE` and the listener triggers the same teardown.
3. If resumption occurs and you want it disabled permanently, the change belongs in `onStartCommand` — the current design chooses to preserve playback for a genuinely interrupted stream, which matches standard media-app expectations.

**Section sources**
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:60-80](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L60-L80)
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:168-181](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L168-L181)

## Build and Signing Problems

### Symptom: AGP 8 fails to find a compatible JDK 17

**Why:** The application module targets Java 17 and Kotlin JVM target 17. `compileOptions.sourceCompatibility` and `targetCompatibility` are both `VERSION_17`, and `kotlinOptions.jvmTarget` is `"17"`. AGP 8.x requires a matching JDK toolchain, and the wrapper now pins Gradle 9 milestone distributions through the `org.gradle.toolchains.foojay-resolver-convention` plugin declared in the root `settings.gradle.kts`.

**Remediation steps:**
1. Ensure the project root's `settings.gradle.kts` keeps `pluginManagement.repositories` pointing at Google, Maven Central and Gradle Plugin Portal. Adding an arbitrary local repository there breaks plugin resolution.
2. Verify that an JDK 17 toolchain is available on PATH or configured through the gradle-toolchain convention. The `foojay-resolver-convention` plugin is responsible for bootstrapping it automatically.
3. Do not pin a hard-coded `JAVA_HOME` to an incompatible version. Let the convention resolve it against the source/target declarations in `app/build.gradle.kts`.

**Section sources**
- [app/build.gradle.kts:56-64](file://app/build.gradle.kts#L56-L64)
- [build.gradle.kts:1-7](file://build.gradle.kts#L1-L7)
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

### Symptom: `minCompileSdk` mismatches between modules

**Why:** `compileSdk` in `app/build.gradle.kts` is `34`, while `minSdk` is `24` and `targetSdk` is `34`. Any additional module brought into the project must declare a `compileSdk` no lower than the platform API level its code references, otherwise AGP rejects the build with a compile SDK mismatch.

**Remediation steps:**
1. Keep `compileSdk` aligned at the module boundary. Because this is a single-module project, only the app module matters today, but any future feature module must adopt the same value.
2. Confirm the wrapper distribution being used. The properties file pins a Gradle 9 milestone; verify that your Android Studio installation is compatible with that Gradle release before diagnosing SDK problems as JDK problems.

**Section sources**
- [app/build.gradle.kts:18-27](file://app/build.gradle.kts#L18-L27)
- [gradle/wrapper/gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)

### Symptom: `settings.gradle.kts FAIL_ON_PROJECT_REPOS` refuses a local `.gradle` cache repo

**Why:** The root script sets `dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS) }`. That mode forbids `repositories { ... }` blocks inside individual module build scripts. It also centralises `google()`, `mavenCentral()`, and the plugin management repos. If someone added a `local .gradle` cache as a `mavenLocal()` or `flatDir` entry, the build aborts at configure time.

**Remediation steps:**
1. Remove any `repositories { ... }` block from module build files. Put everything in the centralised block.
2. If you need a truly local artefact, publish it to a proper repository managed by `dependencyResolutionManagement`, or add it to the root block.
3. Remember that `FAIL_ON_PROJECT_REPOS` is intentional: it prevents accidental private repositories from leaking into shared builds. Treat the failure as a correctness check, not a nuisance.

**Section sources**
- [settings.gradle.kts:1-19](file://settings.gradle.kts#L1-L19)

### Symptom: Missing `keystore.properties` leaves a release build unsigned

**Why:** `app/build.gradle.kts` reads `keystore.properties` from the project root, which is git-ignored. If the file exists, it loads `storeFile`, `storePassword`, `keyAlias` and `keyPassword` into the `signingConfigs.release` block. If the file does not exist, the properties map is empty and the signing block simply skips assignment — the task runs, but produces an unsigned APK.

**Symptom wording matters here:** the build **succeeds**, so it is easy to assume everything signed correctly when it did not.

**Remediation steps:**
1. Create `keystore.properties` in the project root with exactly the four keys above.
2. Do not commit the file. `README.md` describes the release workflow explicitly and confirms the unsigned-APK behaviour.
3. Always inspect `app/build/outputs/apk/release/` and sign the produced artifact separately if you do not intend to ship the debug key.

**Section sources**
- [app/build.gradle.kts:14-43](file://app/build.gradle.kts#L14-L43)
- [README.md:60-72](file://README.md#L60-L72)

### Symptom: Debug vs release manifest differences

**Why:** There is only one `AndroidManifest.xml`, so manifest-level configuration is shared. Differences between debug and release behaviour therefore come from `build.gradle.kts`, not from alternate manifest files.

Key divergence points:
- `debug.buildFeatures.buildConfig` makes `BuildConfig.DEBUG` available, which `RadioBrowserClient` uses to install the OkHttp logging interceptor at `BASIC` level. Release builds do not log outbound requests.
- `debug.isDebuggable = true` applies only to the debug build type.
- Release enables minification and applies ProGuard rules even though `isMinifyEnabled` is currently false; the ProGuard file is still referenced.

**Remediation steps:**
1. If you suspect release-only behaviour, reproduce with `assembleRelease` and add the logging interceptor conditionally for a controlled debug variant rather than committing instrumentation into production.
2. Check `app/build/intermediates/manifests/` for the merged manifest of each variant when diagnosing unexpected permissions or exported components.

**Section sources**
- [app/src/main/AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:28-41](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L28-L41)
- [app/build.gradle.kts:44-54](file://app/build.gradle.kts#L44-L54)

## Data-Layer Issues

### Symptom: Stale search results

**Why:** `SearchScreen` collects `CacheStore.recentSearches(ctx)` as the initial list shown when the query text is blank, and it renders `state.value.results` inside the `itemsIndexed` block driven by the ViewModel state. If the screen is kept alive while the network response arrives later, Compose may render the cached history alongside stale results until recomposition settles. More commonly, stale content comes from the popular-tags or popular-stations caches: `CacheStore.popular(context)` and `CacheStore.tags(context)` read JSON blobs from the `"cache"` preferences store, decoded with `runCatching … getOrElse { emptyList() }`, so a corrupt blob degrades to empty rather than propagating.

**Remediation steps:**
1. Clear recent searches from the search screen to confirm the cache path. If results reappear, the issue is in the cache read branch.
2. Force a fresh load by clearing the cache datastore, or rebuild the app to reset it.
3. Note that `CacheStore.addRecentSearch` guards blank queries and deduplicates into a capped 20-entry list, so a runaway history is not caused by repeated identical searches.

**Section sources**
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:22-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L22-L61)

### Symptom: Country listing returns no matches

**Why:** `stationsByCountryName` performs three ordered attempts:

1. Direct alias mapping for well-known aliases such as "uk", "usa", "united kingdom", "great britain", "england", "scotland", "wales", "northern ireland", "us", "u.s.a.", "u.s.", "united states", "america".
2. Exact case-insensitive match against the `name` field returned by `getCountries("", 500)`, followed by a case-insensitive substring match over the same list sorted by descending `stationCount`.
3. If the entered string is exactly two characters long, a case-insensitive match against the ISO `code` field.
4. Finally, a fuzzy fallback through `stationsByCountryFuzzy(country, limit)`.

The result is only handed to `stationsByCountry(code, limit)` when the matched object exposes a non-blank `code`. A country returned with a null or empty `iso_3166_1` field falls through the pipeline and ultimately hits the fuzzy endpoint, which may itself return nothing.

**Remediation steps:**
1. Try the official two-letter code (for example "GB" or "US") — the direct alias table handles the human-readable synonyms already, and the two-character code shortcut handles anything else.
2. Search with the exact displayed country name rather than a translated or truncated form. Substring matching is case-insensitive but requires the characters to actually appear in the directory's stored name.
3. If none of the above helps, the remote directory may have renamed or removed the country; the fuzzy fallback is the last resort and behaves like a plain text query.

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:89-128](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L89-L128)
- [app/src/main/java/com/netradio/app/data/Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)

### Symptom: Duplicate favourites appearing after a legacy `fav_set` migration

**Why:** `decodeFavourites` prefers the new JSON blob, `FAV_JSON`, and only falls back to the legacy `FAV_SET` id-only set when the blob is absent. Every write path — `setFavourites`, `toggleFavourite`, and the migration on first access — writes `FAV_JSON` and removes `FAV_SET` afterwards. A duplicate therefore arises only if a write failed after populating `FAV_JSON` but before removing `FAV_SET`, leaving both populated simultaneously. Reading then decodes only the JSON blob, so duplicates visible in the UI typically indicate that an older version of the app wrote `FAV_SET` entries without ever migrating, or that external manipulation of the DataStore file introduced a second copy.

**Remediation steps:**
1. Toggle the favourite twice; `toggleFavourite` finds the entry by `favouriteKey()` and removes it if present, writing a fresh single-source JSON blob.
2. Re-add the station once to confirm the write path is single-sourced.
3. If duplicates persist, clear the app's data so the DataStore is recreated. The migration logic is exercised by `SettingsStoreTest`, which asserts that toggling a favourite twice removes it.

**Section sources**
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:39-70](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L39-L70)

### Symptom: Backup import silently drops entries

**Why:** Import is designed to be additive and idempotent, but identity comparison is narrow. The decisions in `UserDataBackup.import` are:

| Entry type | Matching rule | What is dropped |
|---|---|---|
| Favourites | `Station.favouriteKey()` compared with the existing set | Any entry whose `id`, then `name`, then `urlResolved`, then `url` equals an already-present key |
| Recents | `RecentEntry.id` compared with the existing set | Any recent sharing an `id` with one already present |
| Custom lists | Case-insensitive `CustomList.name` comparison | Whole lists with a name equal to an existing list, *except* their non-duplicate stations |

For lists, the matching compares names only — not list IDs. Two lists with the same name on different devices merge their station contents using `Station.sameAs`. `SettingsStore.Station.sameAs` returns true only when **both** `id` values are non-null and equal, or when **both** `url` values are non-null and equal together with equal names. Two stations exported from different devices that carry different UUIDs therefore never match on id, and if neither carries a `url`, `sameAs` is always false and both are appended.

A silent drop happens most frequently when the backup contains stations whose identity keys collide with locally present ones. This is the intended design — importing twice changes nothing — but it is surprising when you expect a full overwrite.

**Remediation steps:**
1. Inspect the returned `ImportResult` fields (`favourites`, `recents`, `lists`, `stationsInLists`). A zero count is the signal that an entry matched something already present.
2. Compare the backup's `stationuuid` against the local list. Mismatched UUIDs mean the stations originated from different sources and cannot be deduplicated by `sameAs`.
3. To perform a true refresh, remove the local entries first, then import.
4. Verify with the unit tests: `importing twice changes nothing`, `import adds only what is missing and reports counts`, and `import merges stations into a list with the same name`.

**Section sources**
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:36-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L36-L73)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:138-148](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L138-L148)
- [app/src/main/java/com/netradio/app/data/Station.kt:20-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L20-L22)
- [app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt:62-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L62-L123)

## Logcat Filters by Category

Use Android Studio's Logcat filters to isolate the origin of each category of failure. These are starting points, not exhaustive patterns.

| Symptom category | Filter expression | What to look for |
|---|---|---|
| ExoPlayer preparation failure | `tag:E  com.android.exoplayer2` | `onPlayerError` callbacks showing the underlying `MediaSourceException` and `RendererException` |
| Network transport errors | `tag:E  okhttp` | Interceptor output emitted only when `BuildConfig.DEBUG` is true |
| Repository mirror failover | `E Retrofit` or the Retrofit tag | Failed request followed by another request to the next mirror URL |
| `radio-browser.info` HTTP response | `E ok` | Response body and headers printed by the logging interceptor |
| Notification / foreground service lifecycle | `tag:A  Service` | `onCreate` channel creation, `startForeground` success or exception |
| Permission denial | `W PackageManager` | Denial of `android.permission.POST_NOTIFICATIONS` or `FOREGROUND_SERVICE` |
| Foreground media type denied (Android 14+) | `E AndroidRuntime` or `E ActivityManager` | `SecurityException` naming `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` thrown from `startForeground` |
| Battery optimizer interference | `I ActivityManager` | Forced stop or process kill of the media service |
| DataStore corruption | `W kotlinx` | JSON decode failures surfacing from `runCatching` branches in stores |
| Backup import merging | Application log under `com.netradio.app` | Counts reported by the import path |

**Section sources**
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:28-41](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L28-L41)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:30-58](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L30-L58)
- [app/src/main/AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)

## Manual Verification Checklist

Playback, notifications and the system file picker require a real device. Follow the sequence in `docs/TESTING.md` before declaring anything fixed:

1. **Cold start** — splash logo blends into the background; the app lands on Now Playing; the notification permission prompt appears once on Android 13+.
2. **Browse** — Stations → Popular loads in vote order; Genres → a tag loads stations; Country lists stations; Search returns results and keeps a recent-search list.
3. **Playback** — tap a station: audio starts, the mini-player appears on other tabs, the notification has play/pause/stop. Press Home: audio continues. Press Stop in the notification: the notification disappears and the service is gone. Press play on the mini-player: playback resumes and the notification returns.
4. **Favourites and lists** — favourite a station from Search and one added by URL; both appear under Favourites and play. Create a list, add and remove stations, rename/delete it.
5. **Backup** — Settings → Export saves `netradio-backup.json`; delete a list; Import the file; the list is back and nothing else changed. Import a random text file: a clear error is shown, nothing changes.
6. **Theme** — toggle Dark theme in Settings: colours, status-bar icons and the mini-player update immediately and the choice survives a restart.
7. **Rotation** — all tabs keep their labels in landscape.

Anything in this list that fails is not a code defect to be ignored — it is a regression that must be reproduced manually because `PlayerManager` and `PlaybackService` have no automated tests.

**Section sources**
- [docs/TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Architecture Reference

The following overview maps the failure symptoms in this document to the components you should inspect first.

```mermaid
graph TB
    subgraph UI
        Search["SearchScreen<br/>collects CacheStore and VM state"]
        Stations["Stations screens"]
        Settings["Settings screen<br/>backup export and import"]
    end

    subgraph Playback
        Player["PlayerManager<br/>ExoPlayer holder and StateFlow state"]
        Service["PlaybackService<br/>foreground service and notification"]
    end

    subgraph Data
        Repo["RadioRepository<br/>mirror fallback and cleaning"]
        Client["RadioBrowserClient<br/>OkHttp + Retrofit per mirror"]
        Store["SettingsStore<br/>DataStore persisted state"]
        Cache["CacheStore<br/>preferences cache blobs"]
        Backup["UserDataBackup<br/>export and merge-on-import"]
    end

    subgraph Remote
        Directory["radio-browser.info endpoints<br/>plus four mirrors"]
    end

    Search --> Repo
    Stations --> Repo
    Repo --> Client
    Client --> Directory
    Search --> Player
    Player --> Service
    Player --> Store
    Player --> Cache
    Settings --> Backup
    Backup --> Store
    Store --> Cache
```

**Diagram sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [app/src/main/java/com/netradio/app/playback/PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:1-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L1-L136)
- [app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [app/src/main/java/com/netradio/app/store/SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [app/src/main/java/com/netradio/app/store/CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

When tracing a bug, follow the data along the path it actually took:

- A stream failure flows **UI → `PlayerManager.play` / `playQueue` → `setStationItem` → ExoPlayer prepare**. Check the ExoPlayer side if the URL passed through `setStationItem` non-null and blank filtering succeeded.
- A directory failure flows **UI → repository → `withFallback` → Retrofit service → OkHttp → mirror**. Check the retry boundary in `withFallback` before assuming every mirror is broken.
- A storage issue flows **UI → store method → DataStore edit**. Check `runCatching` branches because they swallow decode failures and degrade to empty collections.
- An import flow flows **UI → `UserDataBackup.import` → merge logic per entry kind**. Check the identity comparator used for that specific entry kind.

**Section sources**
- [app/src/main/java/com/netradio/app/player/PlayerManager.kt:132-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L132-L182)
- [app/src/main/java/com/netradio/app/data/RadioRepository.kt:12-38](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L12-L38)
- [app/src/main/java/com/netradio/app/store/UserDataBackup.kt:36-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L36-L73)