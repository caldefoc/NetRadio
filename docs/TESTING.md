# Testing plan

NetRadio is checked at three levels. The first two run from Gradle; the third is a short manual pass done before a release on a real device.

## 1. Unit tests (JVM) — `./gradlew testDebugUnitTest`

Fast, no device. Business logic that must not depend on the network or the UI.

| Area | Test class | What is covered |
|---|---|---|
| Station identity | `StationTest` | The key used for favourites and recents prefers the directory UUID, then name, then stream URL. |
| Directory access | `RadioRepositoryTest` | Mirror fallback: a network error or a 5xx moves to the next mirror, a 4xx is not retried, coroutine cancellation is never swallowed, and the last error is reported when every mirror fails. Also: Popular keeps vote order, search results are sorted and sanitised, a station listed once per stream appears once, a blank search makes no request, and the tag query falls back to the path form. |
| Network client | `RadioBrowserClientTest` | Requests carry the app's User-Agent, JSON is decoded into the model (unknown fields ignored), and one Retrofit instance is reused per mirror. Uses MockWebServer; nothing touches the real API. |
| Local storage | `SettingsStoreTest` | Legacy id-only favourites migrate on first write, toggling a favourite twice removes it, recents are newest-first / de-duplicated / capped at 20, custom lists reject duplicate stations and remove by identity, the dark-theme flag persists. Runs on Robolectric with a fresh DataStore file per test. |
| Backup | `UserDataBackupTest` | Export contains favourites, recents, lists and the theme flag; import only adds what is missing, is idempotent, merges stations into a same-named list, appends older recents, applies the theme, and rejects files that are not backups. |

## 2. UI tests (device) — `./gradlew connectedDebugAndroidTest`

Compose tests that launch the real activity on a connected phone or emulator.

| Test | Checks |
|---|---|
| `bottomBarShowsEveryDestination` | After the splash, all six tabs render with their labels, including the shortened "Playing". |
| `stationsScreenLinksToEverySection` | The Stations hub lists Popular, Country, Genres, Favourites, Recents and Add by URL. |
| `settingsShowsBrandingAndBackupActions` | Settings shows the CaldeFoc attribution, the Backup section with Export and Import, and the Create New List button. |

These are read-only: they never change the favourites, lists or theme on the device they run on.

The test grants itself the notification permission and, on Xiaomi devices, the MIUI "start in background" app-op before launching the activity; without it MIUI silently refuses the activity start and the run never completes. The app-op is reset on every reinstall, so the grant happens inside the test rather than once per device.

## 3. Manual pass before a release

Playback, notifications and the system file picker need a real device and are checked by hand.

1. **Cold start** — splash logo blends into the background; the app lands on Now Playing; the notification permission prompt appears once on Android 13+.
2. **Browse** — Stations → Popular loads in vote order; Genres → a tag loads stations; Country lists stations; Search returns results and keeps a recent-search list.
3. **Playback** — tap a station: audio starts, the mini-player appears on other tabs, the notification has play/pause/stop. Press Home: audio continues. Press Stop in the notification: the notification disappears and the service is gone. Press play on the mini-player: playback resumes and the notification returns.
4. **Favourites and lists** — favourite a station from Search and one added by URL; both appear under Favourites and play. Create a list, add and remove stations, rename/delete it.
5. **Backup** — Settings → Export saves `netradio-backup.json`; delete a list; Import the file; the list is back and nothing else changed. Import a random text file: a clear error is shown, nothing changes.
6. **Theme** — toggle Dark theme in Settings: colours, status-bar icons and the mini-player update immediately and the choice survives a restart.
7. **Rotation** — all tabs keep their labels in landscape.

## Not covered

- **`PlayerManager` / `PlaybackService`** have no automated tests: ExoPlayer and foreground services only behave realistically on a device, so they are covered by the manual pass above.
- **Real network responses** are not exercised by automation; the mirror behaviour is simulated in `RadioRepositoryTest`.
- **Screenshot regression** — there is no visual snapshot testing; the theme is checked by eye.
