# NetRadio

**Internet radio for Android, powered by the radio-browser.info community directory.**

Android 7.0+ (minSdk 24) · Kotlin + Jetpack Compose · GPL-3.0-only · package `com.caldefoc.netradio`

Browse tens of thousands of stations by name, genre, country or popularity, keep favourites and custom lists, play in the background, and take your data with you. No account, no API key, no tracking — it's all on your device.

Published by **CaldeFoc**.

## Download

- **[Latest release](https://github.com/caldefoc/NetRadio/releases/latest)** — signed APK, currently `NetRadio-v1.0.apk` (version 1.0, versionCode 1).
- **Obtainium** — add `https://github.com/caldefoc/NetRadio` as an app source; it picks the APK asset from the newest GitHub release. If you add a regex filter, `NetRadio-.*\.apk$` is enough.

## Screenshots

Click any screenshot to open it at full size.

<table>
  <tr>
    <td align="center"><a href="docs/screenshots/light-now-playing.png"><img src="docs/screenshots/light-now-playing.png" width="180" alt="Now Playing, light theme"></a><br><sub>Now Playing · light</sub></td>
    <td align="center"><a href="docs/screenshots/dark-now-playing.png"><img src="docs/screenshots/dark-now-playing.png" width="180" alt="Now Playing, dark theme"></a><br><sub>Now Playing · dark</sub></td>
    <td align="center"><a href="docs/screenshots/light-stations.png"><img src="docs/screenshots/light-stations.png" width="180" alt="Stations hub with the mini-player, light theme"></a><br><sub>Stations hub + mini-player</sub></td>
    <td align="center"><a href="docs/screenshots/dark-popular.png"><img src="docs/screenshots/dark-popular.png" width="180" alt="Popular stations, dark theme"></a><br><sub>Popular stations · dark</sub></td>
  </tr>
  <tr>
    <td align="center"><a href="docs/screenshots/light-search.png"><img src="docs/screenshots/light-search.png" width="180" alt="Search, light theme"></a><br><sub>Search · light</sub></td>
    <td align="center"><a href="docs/screenshots/dark-genres.png"><img src="docs/screenshots/dark-genres.png" width="180" alt="Genres, dark theme"></a><br><sub>Genres · dark</sub></td>
    <td align="center"><a href="docs/screenshots/light-settings.png"><img src="docs/screenshots/light-settings.png" width="180" alt="Settings with backup and custom lists"></a><br><sub>Settings · backup &amp; lists</sub></td>
    <td align="center"><a href="docs/screenshots/dark-favourites.png"><img src="docs/screenshots/dark-favourites.png" width="180" alt="Favourites, dark theme"></a><br><sub>Favourites · dark</sub></td>
  </tr>
</table>

## Features

- **Now Playing** — station artwork, live track information when a station publishes it, play/pause/stop, a favourite toggle, and share. Add the station to any custom list straight from this screen.
- **Discover** — search by name, tag or country; dedicated screens for the most popular stations, genres and countries, each loading from the directory with automatic mirror failover. The Country screen offers to detect your country once, or you can type one.
- **Your library** — favourites and custom lists for every mood or road trip, plus a recents list that remembers the last twenty stations you played.
- **Station detail** — favicon, country, tags, bitrate, codec and resolved stream URL, with Play and Share actions.
- **Mini-player** — when you leave Now Playing, a compact player with play/pause/stop stays above the tab bar so the music never gets in the way.
- **Background playback** — a foreground service with a media notification keeps the stream running when the app is in the background, and stops itself when playback stops.
- **Add by URL** — paste a stream address for anything the directory doesn't carry.
- **Backup and restore** — export favourites, recents and lists to a JSON file and import it on another device; imports merge into what is already there and skip duplicates.
- **Light and dark themes** — a calm green palette derived from the logo, following your preference and the system.
- **Caching** — the last popular list, tag list and recent searches are kept on the device, so screens have content before the network answers.

## How it works

The app is a single module split into four responsibilities:

| Package | Role |
|---|---|
| `data/` | Talks to radio-browser.info: `Station` / `Country` / `Tag` models, `RadioBrowserClient` (Retrofit + OkHttp + kotlinx.serialization), `RadioBrowserService` endpoints, `RadioRepository` (failover, sanitising, de-duplication). |
| `store/` | Everything persisted: `SettingsStore` (favourites, recents, custom lists, theme), `CacheStore` (popular stations, tags, recent searches), `StationStore` (the station currently open in detail), `UserDataBackup` (JSON export/import). |
| `player/`, `playback/` | `PlayerManager` wraps a single Media3 ExoPlayer instance (including HLS); `PlaybackService` runs it as a foreground service with a media notification and stops itself when playback goes idle. |
| `ui/` | Jetpack Compose + Material 3 + Navigation Compose: `NetRadioApp` hosts the scaffold, top bar, mini-player, six-tab bottom navigation and the `NavHost`; `ui/screens/` holds each screen; `ui/theme/` the green light/dark schemes. |

A few details that matter when changing the code:

- **Mirror failover.** `RadioBrowserClient` pins `all.api.radio-browser.info` plus `de1`, `nl1` and `at1`. `RadioRepository` moves to the next mirror on a network error or a 5xx response, but not on a 4xx or a decoding failure — every mirror would fail the same way. Requests carry a `NetRadio/1.0 (Android)` User-Agent, which radio-browser.info asks clients to send.
- **Station identity.** Favourites, recents and lists key a station by `stationuuid`, falling back to name, then resolved URL, then the original URL — so the same stream listed with different URLs is still one station.
- **Recents** are newest-first, de-duplicated and capped at 20. Duplicate stations in a list are rejected by UUID or URL-plus-name equality.
- **Backup format** is plain JSON (`UserDataBackup` / `BackupData`) carrying favourites, recents, custom lists and the dark-theme flag; imports only add what is missing.
- **Caches have no expiry** — `CacheStore` holds the last popular list, tags and recent searches until they are overwritten by a fresh response.

## Permissions and privacy

NetRadio has no accounts, no analytics and no advertising SDKs. Nothing is uploaded anywhere; the only network traffic is to the radio-browser.info directory and to the stream URLs you choose to play.

| Permission | Why |
|---|---|
| `INTERNET` | Fetching the station directory and playing streams. Plain-HTTP streams are allowed (`usesCleartextTraffic="true"`) because parts of the directory still serve them. `ACCESS_NETWORK_STATE` arrives from the Media3/Coil libraries. |
| `POST_NOTIFICATIONS` | Android 13+ asks once at first launch so the playback notification can be shown. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background playback (`mediaPlayback` service type; Android 14+ requires the type-specific permission). |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Only used by the Country screen to guess your country from your last known location via Android's `Geocoder`. You can decline and type a country instead. |

What is stored on the device: favourites, recents, custom lists and the theme in a DataStore Preferences file under the app's private storage, plus the screen caches above. `allowBackup="true"`, so if you have Android device backup enabled the system may include that DataStore file in your own backup — the app itself never sends it anywhere. Export writes a plain JSON file to a location you pick.

## Getting started

Requirements:

- **Android Studio Ladybug** or later
- **JDK 17** for the app target (source/target compatibility is Java 17; the Gradle daemon itself uses JDK 21, declared in `gradle/gradle-daemon-jvm.properties` and fetched by the Foojay resolver)
- **Android SDK platform 34** with build tools and platform tools
- A device or emulator on **Android 7.0 (API 24)** or newer

```bash
git clone https://github.com/caldefoc/NetRadio.git
cd NetRadio
./gradlew assembleDebug
```

Open the project in Android Studio, pick a device or emulator, and press Run. The debug build needs no configuration.

Toolchain pinned by the build: AGP 8.13.2, Kotlin 1.9.22, Compose compiler 1.5.10, Compose BOM 2024.02.00, Gradle wrapper 9.0-milestone-1, compileSdk/targetSdk 34, minSdk 24. `settings.gradle.kts` sets `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, so every dependency must come from `google()` or `mavenCentral()`.

### Release build

Release builds are signed from a git-ignored `keystore.properties` in the project root:

```properties
storeFile=netradio-release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Match `keyAlias` against `keytool -list -v -keystore <file>`; a mismatch fails at signing time. With the file in place, `./gradlew assembleRelease` produces a signed APK (`com.caldefoc.netradio`) at `app/build/outputs/apk/release/app-release.apk`. Without it the task still runs and leaves an unsigned APK. `netradio-release.keystore` is git-ignored as well.

Release builds currently leave minification off (`isMinifyEnabled = false`), which keeps the build simple but makes the APK larger (~17 MB) than R8 would.

## Testing

```bash
./gradlew testDebugUnitTest            # logic: mirror failover, storage, backup (JVM, no device)
./gradlew connectedDebugAndroidTest    # Compose UI tests on a connected device or emulator
```

The JVM suite runs on Robolectric and MockWebServer and covers mirror failover and response cleaning (`RadioRepositoryTest`), the network client and its User-Agent (`RadioBrowserClientTest`), station identity (`StationTest`), DataStore-backed storage and migration (`SettingsStoreTest`) and the backup round trip (`UserDataBackupTest`). The Compose UI tests check the bottom bar, the Stations hub and the Settings screen on a device; they grant themselves the notification permission and the MIUI background app-op so they can run on Xiaomi devices. Playback, notifications and the file picker are checked with a short manual pass described in [docs/TESTING.md](docs/TESTING.md).

## Project layout

```
app/
  src/main/java/com/netradio/app/
    MainActivity.kt          theme switch + NetRadioTheme
    ui/                      NetRadioApp (navigation, mini-player), screens, components, theme
    data/                    Station, Country, Tag, RadioBrowserClient, RadioBrowserService, RadioRepository
    store/                   SettingsStore, CacheStore, StationStore, UserDataBackup
    player/PlayerManager.kt  Media3 ExoPlayer singleton
    playback/PlaybackService.kt  foreground service + media notification
  src/test/                  JVM unit tests (Robolectric, MockWebServer)
  src/androidTest/           Compose UI tests
docs/
  TESTING.md                 test plan and manual release pass
  screenshots/               README screenshots
.qoder/repowiki/             generated technical wiki (architecture, data layer, features, extending)
spec.txt                     original design specification (not everything in it shipped)
```

## Documentation

The full technical wiki lives beside the code in [`.qoder/repowiki/en/content/Project Overview.md`](.qoder/repowiki/en/content/Project%20Overview.md) — architecture, data layer and endpoints, feature breakdowns, persistence schema, testing strategy, troubleshooting and guides for extending the app (new screens, endpoints, mirrors, settings fields).

## Known limitations

- **No song or listening history** beyond the last 20 recents; the spec's bookmark and history screens were not built.
- **No visualiser** when playback is inactive, and no separate About screen (version and last-updated date are shown in Settings).
- **Cached lists don't expire**; they refresh the next time the relevant screen loads.
- **Streams are third-party.** A station can disappear or go offline at any time; the app reports a playback error rather than retrying endlessly.
- **`PlayerManager` and `PlaybackService` have no automated tests** — ExoPlayer and foreground services are exercised by the manual pass.

## Data source and attribution

Station data comes from [radio-browser.info](https://www.radio-browser.info/), a free, community-maintained directory of internet radio stations. The app pins the main endpoint plus three mirrors and moves to the next one if a server is unreachable, so a single mirror going down does not take the app with it.

## Licence

NetRadio is free software, released under the **GNU General Public License v3.0 only** — see [LICENSE](LICENSE).

NetRadio is © 2026 CaldeFoc.
