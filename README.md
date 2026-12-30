# NetRadio

![NetRadio playing a station, dark theme](docs/screenshots/dark-now-playing.png)

**Internet radio for Android, powered by the radio-browser.info community directory.** Browse tens of thousands of stations by name, genre, country or popularity, keep favourites and custom lists, play in the background, and take your data with you. No account, no API key, no tracking — it's all on your device.

Published by **CaldeFoc**.

## Features

- **Now Playing** — station artwork, live track information when a station publishes it, play/pause/stop, a favourite toggle, and share.
- **Discover** — search by name, tag or country; dedicated screens for the most popular stations, genres and countries, each loading from the directory with automatic mirror failover.
- **Your library** — favourites and custom lists for every mood or road trip, plus a recents list that remembers the last twenty stations you played.
- **Mini-player** — when you leave Now Playing, a compact player with play/pause/stop stays above the tab bar so the music never gets in the way.
- **Background playback** — a foreground service with a media notification keeps the stream running when the app is in the background, and stops itself when playback stops.
- **Add by URL** — paste a stream address for anything the directory doesn't carry.
- **Backup and restore** — export favourites, recents and lists to a JSON file and import it on another device; imports merge into what is already there.
- **Light and dark themes** — a calm green palette derived from the logo, following your preference and the system.
- **Caching** — the last popular list, tag list and recent searches are kept on the device, so screens have content before the network answers.

## Screenshots

| | |
|---|---|
| ![Now Playing, light theme](docs/screenshots/light-now-playing.png) | ![Now Playing, dark theme](docs/screenshots/dark-now-playing.png) |
| ![Stations hub with the mini-player, light theme](docs/screenshots/light-stations.png) | ![Popular stations, dark theme](docs/screenshots/dark-popular.png) |
| ![Search, light theme](docs/screenshots/light-search.png) | ![Genres, dark theme](docs/screenshots/dark-genres.png) |
| ![Settings with backup and custom lists](docs/screenshots/light-settings.png) | ![Favourites, dark theme](docs/screenshots/dark-favourites.png) |

## Tech stack

| | |
|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| Playback | Media3 ExoPlayer inside a foreground `Service` |
| Network | Retrofit with a kotlinx.serialization converter, OkHttp |
| Storage | DataStore Preferences with JSON blobs |
| Images | Coil |
| Build | Gradle Kotlin DSL, AGP 8, minSdk 24 / targetSdk 34 |

The app is a single module with a clear split: `data/` talks to the directory, `store/` owns everything persisted, `player/` and `playback/` own the stream, and `ui/` renders it.

## Getting started

```bash
git clone https://github.com/caldefoc/NetRadio.git
cd NetRadio
./gradlew assembleDebug
```

Open the project in Android Studio (Ladybug or later), pick a device or emulator running Android 7.0 or newer, and press Run. The debug build needs no configuration.

### Release build

Release builds are signed from a git-ignored `keystore.properties` in the project root:

```properties
storeFile=netradio-release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

With that file in place, `./gradlew assembleRelease` produces a signed APK (`com.caldefoc.netradio`) at `app/build/outputs/apk/release/`. Without it the task still runs and leaves an unsigned APK.

## Testing

```bash
./gradlew testDebugUnitTest            # logic: mirror failover, storage, backup (JVM, no device)
./gradlew connectedDebugAndroidTest    # Compose UI tests on a connected device or emulator
```

The suite covers the directory fallback logic, the network client against a mock server, the DataStore-backed stores on Robolectric, the backup round trip, and the main navigation and Settings screens on a device. Playback, notifications and the file picker are checked with a short manual pass described in [docs/TESTING.md](docs/TESTING.md).

## Data source and attribution

Station data comes from [radio-browser.info](https://www.radio-browser.info/), a free, community-maintained directory of internet radio stations. The app pins the main endpoint plus three mirrors and moves to the next one if a server is unreachable, so a single mirror going down does not take the app with it.

NetRadio is © 2026 CaldeFoc.
