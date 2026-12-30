# Net Radio

A radio-browser and player for Android: search tens of thousands of internet stations by name, genre, country or location, keep your own lists and favourites, and play in the background.

Data comes from [radio-browser.info](https://www.radio-browser.info/), a free community-maintained directory. No account, no API key.

## What it does

- **Now Playing** — station logo/album art, track info when the station publishes it, transport controls, favourite toggle, and a full-screen/minimised player.
- **Stations** — your custom lists (create, rename, delete, add/remove stations) plus a station detail screen.
- **Search** — by name, tag and country; plus dedicated screens for popular stations, genres, country lists and per-tag results.
- **Favourites** and **Recents** — kept locally.
- **Add by URL** — paste a stream URL for anything the directory doesn't carry.
- **Background playback** — a foreground `Service` with a media notification, so playback survives leaving the app. The service stops itself once playback is stopped or the stream errors.
- **Caching** — `CacheStore` persists the last popular-stations list, the tag list and recent searches in DataStore, so those screens have something to show before (or instead of) a network round trip.
- **Backup** — Settings can export favourites, recents and custom lists to a JSON file, and import one again (merged into whatever is already on the device) via the system file picker.

Implemented screens: NowPlaying, Stations, ListDetail, StationDetail, Search, Genres, CountryStations, PopularStations, Favourites, Recents, Settings, AddByUrl.

## Stack

| | |
|---|---|
| Language / UI | Kotlin, Jetpack Compose (Material 3), Navigation Compose |
| Build | Gradle Kotlin DSL with plugin versions pinned in the root `build.gradle.kts` |
| SDK | minSdk 24, targetSdk 34, compileSdk 34 |
| Playback | Media3 ExoPlayer (`player/PlayerManager.kt`) in a foreground `PlaybackService` |
| Network | Retrofit + kotlinx.serialization converter |
| Storage | DataStore Preferences (`settings`, `cache`), JSON blobs for favourites, recents and custom lists |
| Images | Coil |

## Build and run

```bash
./gradlew assembleDebug
```

There's no `.env` and no signing config: debug builds work as-is, release builds would need a keystore.

## Notes on the API

`RadioBrowserClient.kt` pins four endpoints — `all.api.radio-browser.info` plus the `de1`, `nl1` and `at1` mirrors — because the service is volunteer-run and individual mirrors go down. If the app suddenly returns nothing, checking those hosts is the first step.

`CacheStore` keeps the last successful response for popular stations, tags and recent searches with **no expiry** — whatever was cached is what shows on next launch until a fetch replaces it. There's no time-based invalidation, so stale data can persist indefinitely offline.

## Layout

```
app/src/main/java/com/netradio/app/
  ui/            NetRadioApp (nav host, bottom bar), screens/, components/, theme/
  player/        PlayerManager — ExoPlayer wrapper
  playback/      PlaybackService — foreground service + media session
  data/          Retrofit client, service interface, repository, models (Station, Tag, Country)
  store/         SettingsStore, StationStore, CacheStore (DataStore)
```

## Known gaps

- **`spec.txt` asks for more than was built.** Song history, an idle visualisation and an About screen are all in the spec but not in the app. Reading it as a feature list would mislead.
- **No Room database.** Favourites, recents and custom lists are a JSON string in DataStore preferences — fine at this scale, awkward beyond it, and there's no migration story if the shape changes.
- **Theme support is only a dark boolean** (`dark` key), not the selectable themes the spec describes.
- **No tests, no README until now**, and no signing configuration for release.
