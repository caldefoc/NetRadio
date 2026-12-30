# Security & Privacy Considerations

<cite>
**Referenced Files in This Document**   
- [AndroidManifest.xml](file://app/src/main/AndroidManifest.xml)
- [RadioBrowserClient.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt)
- [RadioBrowserService.kt](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt)
- [PlaybackService.kt](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [build.gradle.kts](file://app/build.gradle.kts)
- [.gitignore](file://.gitignore)
- [README.md](file://README.md)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Security and Privacy Principles](#core-security-and-privacy-principles)
4. [Network Boundary and Authentication Model](#network-boundary-and-authentication-model)
5. [Data Locality and Export Risk](#data-locality-and-export-risk)
6. [Signing, Release Hygiene, and Build Hardening](#signing-release-hygiene-and-build-hardening)
7. [Runtime Permissions and Background Playback](#runtime-permissions-and-background-playback)
8. [Hardening Recommendations](#hardening-recommendations)
9. [Vulnerability and Incident Reporting](#vulnerability-and-incident-reporting)
10. [Conclusion](#conclusion)

## Introduction
NetRadio is a community-radio player with an intentionally minimal trust boundary: it discovers stations through the radio-browser.info directory, stores user selections on the device, and streams media from third-party endpoints controlled by radio stations. This document establishes a baseline for security and privacy reviewers, developers, and release engineers. It explains what the app does not collect, where its data lives, how network traffic leaves the device, which permissions are requested, how releases are signed, and what should be hardened before distribution.

The application declares `com.netradio.app` as its namespace but uses `com.caldefoc.netradio` as its Android application ID. The released APK package identity follows the application ID rather than the Gradle source namespace.

## Project Structure
The repository is a single Android module whose security-relevant concerns are grouped consistently:

- `data/` performs network calls to radio-browser.info mirrors and exposes Retrofit interfaces.
- `store/` writes all user-selected data into DataStore-backed preferences files named `settings` and `cache`.
- `playback/` and `player/` own Media3 playback, foreground service lifecycle, and notification presentation.
- `ui/` screens accept stream URLs directly and coordinate store operations.

```mermaid
graph TB
    App["Android App Process"]
    Client["RadioBrowserClient<br/>OkHttp + Retrofit"]
    Service["RadioBrowserService<br/>Retrofit interface"]
    Store["SettingsStore<br/>DataStore settings"]
    Cache["CacheStore<br/>DataStore cache"]
    Backup["UserDataBackup<br/>JSON export/import"]
    Player["PlayerManager<br/>Media3 ExoPlayer"]
    Foreground["PlaybackService<br/>Foreground media notification"]
    Remote["radio-browser.info API"]
    Station["Third-party station stream endpoint"]

    App --> Client
    App --> Store
    App --> Cache
    App --> Backup
    App --> Player
    Client --> Service
    Client --> Remote
    Store --> Station
    Cache --> Station
    Backup --> Store
    Player --> Foreground
    Player --> Station
```

**Diagram sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [PlayerManager.kt:1-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L1-L182)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [README.md:1-79](file://README.md#L1-L79)

## Core Security and Privacy Principles

### No account or authentication model
The application has no login flow, no credentials form, and no session storage. Directory searches use query parameters without authentication values, and station streaming is performed directly against the station URL stored by the app.

### No telemetry or analytics integration
The dependency graph includes Retrofit, OkHttp, kotlinx-serialization, Coil, Media3, and DataStore Preferences. There is no analytics SDK, crash-reporting provider configured at the release build level, or background reporting task visible in the manifest or build script.

### Minimal outbound identifier
Outbound network requests include a single intentional header attached by `RadioBrowserClient`:

| Header | Value | Purpose |
|---|---|---|
| `User-Agent` | `NetRadio/1.0 (Android)` | Identifies the client to radio-browser.info while remaining intentionally minimal. |

No other request headers inject user identifiers, email addresses, device advertising tokens, IP-derived profile fields, or analytics cookies. Because OkHttp's default behavior is used beyond this interceptor, additional headers must not be added without explicit privacy review.

**Section sources**
- [RadioBrowserClient.kt:22-46](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L22-L46)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)

## Network Boundary and Authentication Model
The only API boundary under direct app control is the radio-browser.info directory. `RadioBrowserClient` maintains a fixed list of the primary endpoint plus three mirrors and selects the first one unless the UI explicitly asks for another mirror. The Retrofit interface defines search, popular stations, tags, country endpoints, geo lookup, UUID lookup, and country lists.

Station discovery is authenticated-free. Each returned station carries a stream URL, and that URL is treated as authoritative for playback. Consequently:

- The app does not authenticate with radio-browser.info.
- The app trusts the URL published by the directory entry.
- Third-party stream endpoints are outside the app's trust boundary.
- A malicious or compromised radio server can serve arbitrary content over HTTP if the stream permits it.

Debug builds enable OkHttp's basic logging. Release builds do not activate that logging in the current code path, but any future interceptor that adds diagnostics must avoid capturing stream URLs, hostnames belonging to private networks, or user-entered search terms.

```mermaid
flowchart TD
    Request["Search or list request"]
    Client["RadioBrowserClient<br/>adds User-Agent header"]
    Api["radio-browser.info API"]
    Result["Station metadata and stream URL"]
    Play["PlayerManager<br/>uses station.urlResolved or station.url"]
    Stream["Third-party radio stream endpoint"]

    Request --> Client
    Client --> Api
    Api --> Result
    Result --> Play
    Play --> Stream
```

**Diagram sources**
- [RadioBrowserClient.kt:9-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L9-L58)
- [RadioBrowserService.kt:5-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L5-L76)
- [PlayerManager.kt:63-129](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L63-L129)

**Section sources**
- [RadioBrowserClient.kt:1-58](file://app/src/main/java/com/netradio/app/data/RadioBrowserClient.kt#L1-L58)
- [RadioBrowserService.kt:1-76](file://app/src/main/java/com/netradio/app/data/RadioBrowserService.kt#L1-L76)
- [PlayerManager.kt:129-182](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L129-L182)

## Data Locality and Export Risk

### Private app-sandbox storage
All user-owned state is written through DataStore Preferences backed by private preference files:

| Storage location | Key name | Responsibility |
|---|---|---|
| App sandbox DataStore file `settings` | Application settings | Dark mode, favourites, recents, and custom lists. |
| App sandbox DataStore file `cache` | Cached content | Popular stations, tag lists, and recent search queries. |

Because these files live under the application sandbox, other apps on the same device cannot access them unless they share the signing key and UID or exploit a system vulnerability. The README describes the design goal of keeping data on the device.

The `addRecent` path persists resolved URLs when available, so the local JSON blob may contain absolute stream addresses. These should be treated as sensitive because they identify particular public endpoints selected by the user.

### Manifest backup allowance
The manifest sets `allowBackup="true"`. This affects platform-level developer tools and manufacturer backup agents; it does not make `SharedPreferences`-backed DataStore files directly readable by every third-party application. Backups should still be considered potentially recoverable depending on the device vendor and OS version.

### Export writes to user-selected storage
Export creates a pretty-printed JSON representation containing:

- Application name and schema version
- Export timestamp
- Favourite stations
- Recents list, including recent entries that may retain stream URLs
- Custom lists and their stations
- Theme preference

Import merges new items into existing storage. Duplicate resolution compares favourite keys and recent IDs. Existing lists receive only non-duplicate stations, and at most twenty recents are retained after import.

Because `ContentResolver`-based export is designed to reach public or cloud-connected storage locations chosen by the user, exported backups must never be committed to version control unreviewed. A backup can reveal every stream URL the user has saved.

**Recommended handling for exported backups:**
1. Treat `netradio-backup.json` like a credential or personal-data export.
2. Do not stage it through Git.
3. Scan for stream URLs and user-provided metadata before uploading or sharing.
4. Delete temporary exports after successful transfer.
5. Verify imported backups before accepting stations from unknown sources.

```mermaid
flowchart LR
    Context["App context"]
    Settings["SettingsStore"]
    Cache["CacheStore"]
    Json["Kotlinx serialization JSON"]
    ExportFile["Exported netradio-backup.json"]

    Context --> Settings
    Context --> Cache
    Settings --> Json
    Cache --> Json
    Json --> ExportFile

    Note["Warning: exported file can contain stream URLs.<br/>Do not commit to version control without review."]
    ExportFile --- Note
```

**Diagram sources**
- [SettingsStore.kt:20-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L158)
- [CacheStore.kt:15-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L15-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [AndroidManifest.xml:11-22](file://app/src/main/AndroidManifest.xml#L11-L22)
- [README.md:1-15](file://README.md#L1-L15)

## Signing, Release Hygiene, and Build Hardening

### Keystore material must remain out of the repository
The release build reads keystore configuration from a file named `keystore.properties` located at the project root. That filename is excluded by `.gitignore`, along with generated build output, `.hprof` profiles, `.iml` modules, and `local.properties`. Developers should confirm that no copy has been accidentally pushed before reviewing release artifacts or CI history.

### Package identity and produced artifact
- Application ID: `com.caldefoc.netradio`
- Gradle source namespace: `com.netradio.app`
- Expected release output path: `app/build/outputs/apk/release/com.caldefoc.netradio-release.apk`
- Default release signing configuration is conditionally applied only when the properties file exists.

If `keystore.properties` is absent, the signing block loads empty properties and the release build produces an unsigned APK. An unsigned APK may install during manual testing, but it cannot be installed via normal Google Play channels and will fail signature checks where a signed package is expected.

### Consequences of releasing an unsigned APK
- The manifest application ID remains signed or unsigned according to whether a keystore was applied; an unsigned APK changes its runtime identity expectations.
- Device resigining may allow installation, but Google Play verification requires a compatible certificate chain.
- Users who previously installed the same application ID cannot reliably upgrade from a different-signing-key APK.
- Manual sideloaded signed releases and Google Play releases must never reuse incompatible signing configurations unless a full uninstall and reinstall strategy is approved.

### R8 and ProGuard defaults
AGP enables shrinking and resource optimization by default for release builds. The script currently sets `isMinifyEnabled = false` and supplies default `proguard-android-optimize.txt` together with `proguard-rules.pro`. No custom ruleset is actively maintained, so renaming:

- Retrofit interface names or methods,
- `@GET` path segments or query annotations,
- Kotlin extension functions used at call sites,
- kotlinx-serializable types referenced through reflection or serialization,
- DataStore key constants if consumed indirectly,
- Class names used by reflection, tests, or navigation arguments

can break the release build or fail at runtime when R8 becomes enabled.

```mermaid
flowchart TD
    Dev["Developer adds keystore.properties"]
    Gradle["Gradle release build"]
    Signer["Android signing step"]
    Apk["Unsigned APK if missing keystores"]
    SignedApk["Signed com.caldefoc.netradio APK"]
    Upload["Manual sideload or platform submission"]

    Dev --> Gradle
    Gradle --> Signer
    Signer -->|"Keystores present"| SignedApk
    Signer -->|"Keystores missing"| Apk
    Apk --> Upload
    SignedApk --> Upload
```

**Diagram sources**
- [build.gradle.kts:1-54](file://app/build.gradle.kts#L1-L54)
- [.gitignore:1-10](file://.gitignore#L1-L10)
- [README.md:59-71](file://README.md#L59-L71)

**Section sources**
- [build.gradle.kts:1-116](file://app/build.gradle.kts#L1-L116)
- [.gitignore:1-10](file://.gitignore#L1-L10)
- [README.md:55-71](file://README.md#L55-L71)

## Runtime Permissions and Background Playback
The manifest declares these network and system permissions:

| Permission | Scope | Reason in NetRadio |
|---|---|---|
| `INTERNET` | Outbound HTTP | Access radio-browser.info and external station streams. |
| `ACCESS_COARSE_LOCATION` | Location | Declared in manifest; ensure callers do not treat coarse location as required unless audio features depend on it. |
| `ACCESS_FINE_LOCATION` | Location | Declared in manifest; ensure callers do not treat fine location as required unless audio features depend on it. |
| `POST_NOTIFICATIONS` | Notification permission on Android 13+ | Required for displaying and continuing the media playback notification. |
| `FOREGROUND_SERVICE` | Foreground service | Required to start `PlaybackService` as a media playback foreground service. |

Granting `POST_NOTIFICATIONS` is essential because background playback relies on a persistent media notification launched through a foreground service. Without it, Android 13+ may restrict notification creation, leaving users without the play controls shown by the media notification. The service sets `foregroundServiceType="mediaPlayback"` and keeps itself bound to the active player, stopping itself when playback reaches the idle state.

The `PlaybackService` is declared `android:exported="false"`, which prevents other applications from invoking it directly through intent actions. `MainActivity` is launcher-exported as intended.

**Recommendation:** Review `ACCESS_COARSE_LOCATION` and `ACCESS_FINE_LOCATION`. If radio browsing does not require geolocation at runtime, remove these declarations and rely exclusively on geo query parameters supplied explicitly by the user. Otherwise, keep only the minimum scope and justify retention in a peer review.

**Section sources**
- [AndroidManifest.xml:1-29](file://app/src/main/AndroidManifest.xml#L1-L29)
- [PlaybackService.kt:1-97](file://app/src/main/java/com/netradio/app/playback/PlaybackService.kt#L1-L97)

## Hardening Recommendations
These improvements strengthen the current posture without changing the no-account, no-telemetry philosophy.

### Enable strict minification and obfuscation for release
Turn on `isMinifyEnabled` for the release build type and maintain verified R8 rules for:
- Retrofit interface and annotation references.
- kotlinx-serializable data classes consumed through reflection or serialization config.
- Any class name passed to Intent extras or Navigation arguments.
- Retrofit converter and Gson/Json configuration classes.
- Media3 notification bridge types used indirectly.

### Add Retrofit-specific shrinkage rules
Protect annotated interfaces and the generated concrete implementations that Retrofit instantiates through reflection. Protect `kotlinx.serialization.json.Json` usage when object shapes vary across API versions.

### Consider certificate pinning for production endpoints
Pinning radio-browser.info and critical mirror hosts would reduce downgrade and man-in-the-middle risks during release distribution. A production policy should also define a safe fallback or update mechanism when pins change, avoiding hard lockout from legitimate operator updates.

### Validate checksums on imported backups
Import currently decodes trusted JSON and merges results. Before applying the payload, validate:
- File length and parsing success.
- Application name and schema version.
- Optional SHA-256 or HMAC carried inside or beside the exported file.
- Upper bounds on favourite count, list count, and total station count.
- Reject or quarantine unexpectedly large payloads.

This mitigates accidental or intentional bulk insertion of stations crafted by a transferred backup.

### Enforce HTTPS for outgoing connections
The manifest allows cleartext traffic. For production, restrict HTTP to an explicit allowed-host list and prefer HTTPS-only network security configuration. Station-originated URLs may still require graceful failure when a server lacks TLS, but that exception should be narrowly scoped and audited.

### Sanitize user-supplied stream URLs
The “Add by URL” screen accepts a stream URL, plays it through Media3, stores it locally, and offers to open it in an external browser. External launches use an action view with a parsed URI, which delegates authority to the operating system and browser. Treat incoming URLs as untrusted input:

- Normalize and reject obviously malformed values where possible.
- Avoid storing unsanitized display text next to URLs without review.
- Warn users before launching external handlers.
- Consider blocking known dangerous schemes if the UX supports it.

### Limit diagnostic logging
Keep debug-mode OkHttp logging disabled on production releases. If telemetry-like diagnostics are later introduced, exclude headers, paths, hosts, filenames, and user data from logs before writing them anywhere.

## Vulnerability and Incident Reporting
Follow these steps when reporting a privacy or security issue:

1. Do **not** post confidential details publicly.
2. Record the affected build number and Android version.
3. Identify whether the finding involves local storage, permissions, network traffic, import validation, signing, or streamed media.
4. Describe the attack surface, reproduction steps, and impact without embedding exported backups or real stream URLs.
5. Report the issue through the project maintainer’s preferred channel listed in the repository’s main documentation or release page.
6. Include a suggested mitigation when feasible, such as checksum validation, pinning, stricter permission declarations, or release-profile shrinkage rules.
7. Expect that the maintainer will evaluate the risk against the project’s deliberate privacy goals, especially the decision to have no authentication and no telemetry.

For immediate operational response:
- Revoke or rotate any accidentally committed keystore secret.
- Rebuild the signed release artifact.
- Remove or scan staged backups before distribution.
- Freeze imports from untrusted sources until checksum validation is implemented.

## Conclusion
NetRadio achieves strong privacy through design rather than enforcement: there is no account, no API key, no analytics SDK, and no tracking pipeline. The only outbound identifier is a minimal `User-Agent` header required by the community directory it depends on. All durable user state remains in private `settings` and `cache` DataStore files, while deliberately exported JSON backups carry stream URLs and must be handled as potentially sensitive data.

Release integrity depends on keeping keystores out of version control, understanding that Google Play signing conflicts with unrelated manual keystore material, and maintaining R8 rules once minification is enabled for release. Finally, remember that third-party radio servers are outside the app's trust boundary, even though station discovery is authenticated-free and local.