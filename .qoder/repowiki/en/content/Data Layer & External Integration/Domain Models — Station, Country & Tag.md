# Domain Models — Station, Country & Tag

<cite>
**Referenced Files in This Document**
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [RadioBrowserClientTest.kt](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)
- [StationTest.kt](file://app/src/test/java/com/netradio/app/data/StationTest.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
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

This document describes the three domain models that travel through nearly every layer of NetRadio:

| Model | Primary purpose | Layer boundaries it crosses |
|---|---|---|
| `Station` | Describes one streamable radio station | Network deserialization, repository normalization, persistence, player queue, and Compose screens |
| `Country` | Describes a geographic region for country search | Repository client, fallback matching, and `CountryStationsScreen` |
| `Tag` | Describes a genre or category | Repository client, `CacheStore`, and `GenresScreens` |

These types are deliberately small Kotlin `data class` values annotated with Kotlinx Serialization. The design goal is correctness under an unpredictable external API: Radio Browser returns different fields depending on which endpoint produced the response, so nullability acts as the schema contract rather than runtime exceptions.

A key insight is that identity is not stored as a field constraint. Instead, `Station.favouriteKey()` derives a stable string from whatever identifiers the server supplied. All downstream systems—favourites, recents, custom lists, player media IDs, and backup deduplication—agree on that same resolution order.

## Project Structure

The three models live in the shared data package and are consumed by three other directories:

```mermaid
graph TB
    Data["com.netradio.app.data<br/>Station, Country, Tag"]
    Repo["RadioRepository"]
    Store["SettingsStore<br/>UserDataBackup"]
    Player["PlayerManager"]
    Screens["Compose screens"]
    Tests["Unit tests"]

    Screen1["AddByUrlScreen"]
    Screen2["CountryStationsScreen"]
    Screen3["GenresScreens"]

    Data --> Repo
    Data --> Store
    Data --> Player
    Data --> Screen1
    Data --> Screen2
    Data --> Screen3
    Repo --> Tests
    Store --> Tests
    Data --> Tests
```

**Diagram sources**
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)

The models themselves contain no validation attributes, caching, persistence keys, or UI presentation rules. That boundary is important: callers are responsible for input validation and sanitization, while the models only describe shape and derived identity.

## Core Components

### Station

`Station` is a serializable Kotlin `data class`. Every property defaults to `null`, which makes constructors safe for synthetic object creation.

| Property | Kotlin type | SerialName | Nullable | Default | Notes |
|---|---|---:|---:|---:|---|
| `id` | `String?` | `stationuuid` | Yes | `null` | Directory UUID; preferred identity when present |
| `name` | `String?` | `name` | Yes | `null` | Display name; may be missing or whitespace-only |
| `url` | `String?` | `url` | Yes | `null` | Original URL; used as last fallback |
| `urlResolved` | `String?` | `url_resolved` | Yes | `null` | Canonical stream URL; preferred over `url` |
| `favicon` | `String?` | `favicon` | Yes | `null` | Optional artwork URL; parsed inside `runCatching { Uri.parse(it) }` |
| `tags` | `String?` | `tags` | Yes | `null` | Server tag string; sanitized but not split into arrays |
| `country` | `String?` | `country` | Yes | `null` | Free-text country value |
| `bitrate` | `Int?` | `bitrate` | Yes | `null` | Missing from many endpoints |
| `codec` | `String?` | `codec` | Yes | `null` | Missing from most directory results |
| `geoLat` | `Double?` | `geo_lat` | Yes | `null` | Latitude, renamed because `geo.lat` is invalid Kotlin |
| `geoLong` | `Double?` | `geo_long` | Yes | `null` | Longitude, renamed for the same reason |

Every field is nullable for the same architectural reason. Radio Browser returns a minimal payload from endpoints such as top stations and search results, and reserves richer metadata for detail-oriented endpoints. If any field were non-null, JSON deserialization would throw immediately when the field was absent, rather than propagating useful partial information into the app. This also means screens can safely read `station.name ?: "Radio"` without defensive checks at every call site.

Null defaults also enable local station construction. `AddByUrlScreen.buildStation()` builds a playable `Station` from user text without calling the network. It assigns the raw URL to both `url` and `urlResolved`, uses the trimmed user-provided name or falls back to the URL itself, and intentionally assigns the whole URL as `id`. This produces a valid entry that can play, be favourited, and survive serialization—even though its `id` is not a real UUID.

#### Identity and the favouriteKey priority chain

The module-level function `favouriteKey()` resolves the following precedence:

1. `id` if it is non-null
2. Otherwise `name`
3. Otherwise `urlResolved`
4. Otherwise `url`
5. Otherwise `null`

This order matches how each consumer compares objects:

- Favourites use the resolved key as the persisted identifier and use equality on the same key during toggle operations.
- Recents encode the key directly as `RecentEntry.id`.
- Custom list duplicate checks compare the resolved key through `sameAs()`, which is stricter than plain Kotlin equality.
- Backup import filters duplicates by comparing the resolved key before adding favourites and before merging stations into existing lists.
- Player queue selection searches for the first station whose own `(id ?? urlResolved ?? url ?? name)` chain matches the target’s same chain.

There is deliberate asymmetry between `favouriteKey()` and `sameAs()`. The public function favors readability and guarantees a single stable key for storage and display. The private `sameAs()` avoids matching two id-less stations when both `id` values are null: it requires `id != null && id == other.id`, then falls back to exact `url` equality combined with `name` equality. A test confirms that changing favicon does not change whether an object is considered equal for list membership.

Kotlin `data class` equality therefore applies field-by-field: two `Station` instances created separately with identical non-null fields are equal. This is convenient for filtering and duplicate detection, but it also means two responses describing the same stream with different `favicon` values are not equal unless callers use `sameAs()`. Likewise, hashing is derived from all fields, so `Set` and `HashMap` behavior depends on the full snapshot rather than the derived key. Callers should therefore prefer the explicitly documented comparison helpers and identity chains instead of assuming the default hash is suitable as a persistent identifier.

A missing UUID is already handled by the priority chain: if `id` is absent, the chain continues to `name` and then URLs. Two independent servers could return the same station with different `id` values, but both will resolve to the same key provided they agree on at least one downstream field. This is why the repository normalizes names and tags before applying `distinctBy`: canonical text reduces accidental duplicates caused by trailing spaces or case differences.

### Country

`Country` has a stricter shape because it represents enumeration-like metadata rather than a resource instance.

| Property | Kotlin type | SerialName | Nullable | Default | Notes |
|---:|---:|---:|---:|---:|---|
| `name` | `String` | `name` | No | none | Non-null discriminator used for display and name-based lookup |
| `code` | `String?` | `iso_3166_1` | Yes | `null` | Canonical ISO code used only when present and not blank |
| `stationCount` | `Int` | `stationcount` | No | `0` | Local count displayed in genre listings |

Unlike `Station`, `name` is required because it doubles as UI label and fallback matching key. However, `stationsByCountryName()` first attempts an exact match, then a substring match across all returned countries sorted by descending `stationCount`, then a two-character code lookup using `code?.equals(..., ignoreCase = true)`, and finally a fuzzy endpoint. The presence or absence of `code` therefore affects only the deterministic path; a null code simply causes the code branch to skip while leaving later branches available.

The distinction between `name` and `code` matters for consistency: users frequently type aliases such as “US” or “United Kingdom”, so `stationsByCountryName()` must normalize those inputs against known codes and names before issuing a final request. `stationsByCountry(countryCode, ...)` expects a normalized two-character code and performs the straightforward lookup.

### Tag

`Tag` carries genre metadata with deliberately loose typing.

| Property | Kotlin type | SerialName | Nullable | Default | Notes |
|---:|---:|---:|---:|---:|---:|
| `name` | `String?` | `name` | Yes | `null` | Some tag responses lack a readable name |
| `stationCount` | `Int?` | `stationcount` | Yes | `null` | Count is optional and often absent |

Both properties being nullable allows `GenresScreen` to render gracefully. It treats `it.name ?: ""` as the compose item key and renders `tag.stationCount ?: 0` in the supporting content. Because `name` can be null, the `LazyColumn` key expression includes an empty-string fallback so duplicate nulls produce distinct composable keys even though two null names should not normally occur.

## Architecture Overview

```mermaid
sequenceDiagram
    participant User as "User"
    participant AddByUrl as "AddByUrlScreen"
    participant Store as "SettingsStore"
    participant Player as "PlayerManager"
    participant Remote as "Radio Browser"

    User->>AddByUrl: "Enter name and URL"
    AddByUrl->>AddByUrl: "buildStation()"
    AddByUrl->>AddByUrl: "Validate non-blank URL"
    AddByUrl->>Store: "toggleFavourite(station)"
    Store->>Store: "Encode Station JSON"
    Note over Store: "Stores list and migrates legacy id set"

    AddByUrl->>Player: "onPlay(station)"
    Player->>Player: "Filter and resolve urlResolved ?= url"
    Player->>Remote: "Open URL directly"
    Player->>Store: "addRecent(station)"
    Store->>Store: "Map to RecentEntry(id = favouriteKey())"
```

**Diagram sources**
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)

Two data flow patterns emerge clearly. First, `Station` flows directly into player playback and recent-entry creation, where it is converted into `RecentEntry` with the computed `favouriteKey()` as `id`. Second, `Station` never reaches persistence unchanged: `RadioRepository.clean()` replaces `name` and `tags` before deduplication and sorting. This means the shapes seen by the player, store, and repository differ intentionally—a convenience transformation rather than schema drift.

`Country` follows a simpler path: repository query → repository fallback lookup → `CountryUiState.results` → `CountryStationsScreen`. Only the name/code pair participates in matching; the object itself is not persisted.

`Tag` flows through cache layers more heavily than the other models. `GenresViewModel.load()` fetches tags from the repository, then stores them in `CacheStore`. On subsequent launches, `GenresScreen` prefers cached tags until the network call completes. Tags are never duplicated by name alone in this pipeline—the list operation creates a new `CustomList`, so uniqueness belongs to `SettingsStore.addCustomList`, not to `Tag`.

```mermaid
flowchart TD
    Input["Network Response"]
    Normalize["RadioRepository.clean()<br/>Sanitize name and tags"]
    Deduplicate["distinctBy name lowercase"]
    Sort["Sort alphabetically<br/>unless sort=false"]
    Output["Normalized List&lt;Station&gt;"]

    Input --> Normalize
    Normalize --> Deduplicate
    Deduplicate --> Sort
    Sort --> Output
```

**Diagram sources**
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)

## Detailed Component Analysis

### Station Deep Dive

#### Construction paths

| Source | `id` value | `name` value | `url` value | `urlResolved` value | Intended behavior |
|---:|---|---|---|---|---|
| Top-station JSON | `"abc"` | `"Test Radio"` | possibly absent | `"https://stream"` | Normalized server object |
| Add-by-URL screen | Entire URL string | Trimmed name or URL | Trimmed URL | Trimmed URL | Playable synthetic entry |
| Legacy migration | Direct ID string | Same ID string | absent | absent | Old `fav_set` compatibility |
| Test helper | Generated ID | ID or supplied name | `"https://$id"` | absent | Controlled unit testing |

The add-by-URL path is the strongest evidence for why nullability and defaults matter. Its `buildStation()` function guards against blank input with a `return null`, shows a toast prompt otherwise, and constructs a fully usable object. `ToggleFavourite` and `addRecent` both short-circuit when the key is null, so the guard prevents creating records with no resolvable identifier.

#### Equality, hashing, and null consequences

Because `Station` is a `data class`, generated equals and hashCode include every declared property. Consequences visible in tests and callers:

- A `Station(null, "My Stream", "https://mystream")` equals another instance with the same three fields regardless of `favicon`.
- Replacing `favicon` changes equality, so a naive `toSet().toList()` conversion could remove entries that refer to the same logical station.
- `sameAs()` exists precisely to avoid relying on the auto-generated comparator where business meaning is narrower than field equality.
- `SettingsStore.toggleFavourite` relies on `indexOfFirst { it.favouriteKey() == key }`, so the public key—not Kotlin `==`—determinates toggle behavior.
- `SettingsStore.addStationToList` and `removeStationFromList` use `sameAs()` instead of the key.

The null name problem deserves explicit attention because `RadioRepository.clean()` calls `distinctBy { it.name?.trim()?.lowercase() }`. When multiple entries have a null name, `distinctBy` treats every null result as the same key, so only the **first** null-named station survives. The remaining null-named stations are silently discarded. This is a genuine edge case: a directory response containing several stations without names collapses to one. Tests do not assert null-name behavior, so this remains an implicit invariant callers should remember when designing new endpoints that accept arbitrary station lists.

#### Validation performed by callers

Validation lives outside the model because annotation processors cannot express these application rules cleanly:

- Blank query guard: `searchByName(query, ...)` returns an empty list immediately when `query.isBlank()`.
- Empty UUID guard: `stationsByUuids(uuids, ...)` returns an empty list instead of sending an invalid comma-separated request.
- Name sanitization caps `name` at 75 characters after removing leading non-alphanumeric characters.
- Tag sanitization caps `tags` at 100 characters after trimming.
- Leading character stripping targets stray prefix symbols, but a completely blank result falls back to plain trimming.
- Whitespace-only names after stripping become `trim()` rather than the original prefixed form, preventing a pure-space identifier from reaching deduplication.

None of these transformations alter nullability, preserving the model’s permissive contract while still producing database-safe strings.

#### Sample payloads and deserialized outcomes

The unit test for `topStations` enqueues a response containing `"stationuuid"`, `"name"`, `"url_resolved"`, and one extra unknown field. After deserialization, only mapped fields appear, and `station.uuid` correctly contains `"abc"`. This demonstrates two behaviors worth documenting:

1. Unknown JSON properties are ignored rather than throwing.
2. Renamed Kotlin properties map reliably to underscored JSON keys.

Additional expected test payloads include:

| Scenario | Expected JSON shape | Resulting object behavior |
|---|---|---|
| Missing UUID | Response with `"name"` and `"url"` | `id` is `null`; `favouriteKey()` returns `name` or `url` |
| Whitespace-only name | Response with `"name": "   "` | Sanitized name becomes the whitespace content trimmed to length 75; duplicates treated identically |
| Zero station count | Tag response with `"stationcount": 0` | Renders as `0 stations` without throwing |
| Empty tag string | Tag response with `"name": ""` | Appears as an empty-card item keyed by `""` |
| Only URL station | Response with `"url"` and absent `url_resolved` | `favouriteKey()` returns `url`; player plays through `url` |
| Both URLs absent | Response with no `urlResolved` or `url` | Filtered out from queue; `setStationItem` rejects the item |

These cases confirm that every null path in the models is exercised indirectly through repository processing and store logic.

**Section sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [RadioRepository.kt:32-60](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L32-L60)
- [SettingsStore.kt:104-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L104-L158)
- [PlayerManager.kt:79-156](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L79-L156)
- [AddByUrlScreen.kt:34-53](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt#L34-L53)
- [StationTest.kt:1-20](file://app/src/test/java/com/netradio/app/data/StationTest.kt#L1-L20)
- [RadioBrowserClientTest.kt:29-46](file://app/src/test/java/com/netradio/app/data/RadioBrowserClientTest.kt#L29-L46)

### Country Deep Dive

`Country` is used purely as query metadata. There is no dedicated repository method returning a single `Country`; instead, `stationsByCountryName(country, limit)` requests up to 500 countries, finds a best-match entry, and uses its `code` for the real station query.

Matching priority is:

1. Exact comparison of `name` with case-insensitive equality.
2. Containment comparison across countries sorted by descending `stationCount`, giving larger directories higher visibility.
3. Exact case-insensitive match against `code` when the user input is exactly two characters long.
4. Fuzzy station query through `stationsByCountryFuzzy(country, limit)` when no code was found.

The two-character shortcut is important: many users enter `"FR"` instead of `"France"`. Without it, a short numeric input would fail step 3 unless it happened to appear somewhere inside a country name.

`stationCount` is non-null with default `0`, which keeps rendering simple. It is displayed directly by `CountryStationsScreen` and is also used for ranking during name-contains matching. A zero count therefore improves ranking stability without risking a NPE.

The canonical code lookup always uses `code?.takeIf { it.isNotBlank() }`, so an empty-string code behaves like a null code. This protects against malformed responses where the ISO field exists but contains only whitespace.

**Section sources**
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [RadioRepository.kt:95-126](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L95-L126)
- [CountryStationsScreen.kt:40-78](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt#L40-L78)

### Tag Deep Dive

`Tag` is intentionally underspecified so the genre listing survives incomplete server responses. The screen maps null to `""` for the `LazyColumn` key and null to `0` for the counter, so both failure modes degrade to placeholder values rather than crashes.

There are four important implications:

- A tag with `null` name produces a `key("")`, so two null-name entries compete for the same slot. This is unlikely from the production endpoint but possible for mocked or cached data.
- A `null` `stationCount` renders as `0 stations`, which communicates availability without implying accuracy.
- Search filtering uses `it.name?.contains(...)` so null-tagged entries are automatically excluded from filtered results.
- Tags are cached by value, not by identity, because there is no natural unique key besides `name`.

`TagStationsViewModel` additionally URL-decodes the selected tag before querying, catching decode failures and falling back to the raw value. This handles tags containing percent-encoded spaces passed through navigation arguments.

**Section sources**
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [GenresScreens.kt:60-109](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L60-L109)
- [GenresScreens.kt:140-191](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt#L140-L191)

### Backing Type Contracts

Three additional types participate in the same flow.

| Type | Package | Nullable identity field | Role |
|---|---|---|---|
| `RecentEntry` | `store` | `name`, `favicon`, `url` | Persisted recipient shape for added recent items |
| `CustomList` | `store` | `stations` defaults to `emptyList()` | Container holding `Station` snapshots |
| `BackupData` | `store` | `darkTheme` | Full export/import envelope |

`RecentEntry.id` is non-null, which forces callers to convert every `Station` through `favouriteKey()` first. `addRecent(context, station)` returns early when the key is null, so a station with no usable identity cannot corrupt the recent list. The constructed entry maps `station.urlResolved ?: station.url`, `station.name`, and `station.favicon`, discarding location, bitrate, codec, and geometry because those fields are irrelevant for playback history.

`CustomList.id` is generated randomly at write time. `CustomList.name` is non-null, which is appropriate since list names identify user collections.

`BackupData.exportedAt` is mandatory, while `favourites`, `recents`, `customLists`, and `darkTheme` all carry defaults or nullability. The JSON configuration enables `ignoreUnknownKeys` and `encodeDefaults`, making forward-compatible backups feasible even when newer fields are added.

**Section sources**
- [SettingsStore.kt:99-122](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L99-L122)
- [UserDataBackup.kt:10-35](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L35)

### Visual Entity Diagram

The next diagram shows how identity ties the three models together. Only `Station` maintains a relationship through `favouriteKey`; `Country` and `Tag` exist independently as query inputs and display records.

```mermaid
classDiagram
    class Station {
        +String? id
        +String? name
        +String? url
        +String? urlResolved
        +String? favicon
        +String? tags
        +String? country
        +Int? bitrate
        +String? codec
        +Double? geoLat
        +Double? geoLong
        +favouriteKey() String?
        -sameAs(other) Boolean
    }

    class Country {
        +String name
        +String? code
        +Int stationCount
    }

    class Tag {
        +String? name
        +Int? stationCount
    }

    class SettingsStore_RecentEntry {
        +String id
        +String? name
        +String? favicon
        +String? url
    }

    class UserDataBackup_BackupData {
        +String app
        +Int version
        +Long exportedAt
        +List~Station~ favourites
        +List~RecentEntry~ recents
        +List~CustomList~ customLists
        +Boolean? darkTheme
    }

    class PlayerManager {
        -Station? currentStation
        +playQueue(stations, startIndex) void
        +play(context, station) void
    }

    Station o-- SettingsStore_RecentEntry : "becomes id"
    UserDataBackup_BackupData o-- Station : "backups favourites"
    UserDataBackup_BackupData o-- SettingsStore_RecentEntry : "backups recents"
    PlayerManager o-- Station : "creates MediaItem"
    Station --> Station : "sameAs comparison"
```

**Diagram sources**
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)
- [Country.kt:1-11](file://app/src/main/java/com/netradio/app/data/Country.kt#L1-L11)
- [Tag.kt:1-10](file://app/src/main/java/com/netradio/app/data/Tag.kt#L1-L10)
- [SettingsStore.kt:99-122](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L99-L122)
- [UserDataBackup.kt:10-25](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L25)
- [PlayerManager.kt:22-36](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L22-L36)

## Dependency Analysis

```mermaid
graph LR
    Station["Station"]
    Country["Country"]
    Tag["Tag"]

    Repo["RadioRepository"]
    Client["RadioBrowserService"]
    Store["SettingsStore"]
    Backup["UserDataBackup"]
    Player["PlayerManager"]
    AddUrl["AddByUrlScreen"]
    CountryScreen["CountryStationsScreen"]
    GenreScreen["GenresScreens"]

    Station --> Repo
    Station --> Store
    Station --> Backup
    Station --> Player
    Station --> AddUrl
    Station --> CountryScreen
    Station --> GenreScreen

    Country --> Repo
    Country --> CountryScreen

    Tag --> Repo
    Tag --> GenreScreen

    Repo --> Client
    Store --> Station
    Store --> Country
    Store --> Tag
    Backup --> Station
    Player --> Station
```

**Diagram sources**
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [Country.kt](file://app/src/main/java/com/netradio/app/data/Country.kt)
- [Tag.kt](file://app/src/main/java/com/netradio/app/data/Tag.kt)
- [RadioRepository.kt](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [PlayerManager.kt](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt)
- [AddByUrlScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/AddByUrlScreen.kt)
- [CountryStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/CountryStationsScreen.kt)
- [GenresScreens.kt](file://app/src/main/java/com/netradio/app/ui/screens/GenresScreens.kt)

Coupling is strongest around `Station`, which is referenced by seven modules. The design compensates with small read-only data classes and extension/lookup functions rather than behavioral methods. No model references a screen, store, or player, so the dependency graph remains directional and testable.

One subtle indirect coupling deserves attention: `SettingsStore.decodeFavourites` creates legacy entries with `Station(id = it, name = it)`. This constructor call is precisely why every field needs a default and `id` can be non-nullable. Without defaults, the legacy migration would require a second constructor.

## Performance Considerations

Several model-related choices have measurable performance impact.

| Choice | Effect | Trade-off |
|---|---|---|
| Null defaults on all properties | Safer network decoding and flexible constructors | Consumers must tolerate null everywhere |
| `clean()` sanitize then `distinctBy` | Removes near-duplicates caused by whitespace or truncation | Runs allocation and sorting on every repository call |
| `favouriteKey()` chain | Single source of identity truth | Evaluates up to four fields per object; negligible compared to IO |
| `sameAs()` strict equality | Prevents false matches between two untracked stations | Slightly more complex than default `==` |
| `lastOrNull` / `indexOfFirst` scans | Simple linear lookups | Adequate for typical favourite and custom-list sizes; not indexed |
| JSON `ignoreUnknownKeys` | Future-proof decoding | Skips schema validation at runtime |

The dominant cost is the list copy-and-sort in `clean()`, which is called after nearly every network response. For large tag-driven pages this runs twice: once inside `stationsByTag`, once inside `stationsByCountry` or search. `topStations` passes `sort = false` explicitly to preserve vote ordering, showing that ordering decisions are part of the caller’s responsibility.

For very large station collections, replacing `indexOfFirst { it.favouriteKey() == key }` with a precomputed key map would reduce O(n²) behavior during repeated toggles. Current tests exercise only small collections, so this is an optimization opportunity rather than an observed bottleneck.

## Troubleshooting Guide

| Symptom | Likely cause | Resolution |
|---|---|---|
| Playback fails with “Stream unavailable” | Both `urlResolved` and `url` are null or blank | Verify the response contains at least one URL field; the playlist filter removes the item |
| Station appears multiple times in favourites | Response contains unequal instances differing by `favicon` or other fields | Compare using `favouriteKey()` or make the store index by key instead of Kotlin equality |
| Multiple stations disappear | Several responses share `null` names and collide in `distinctBy` | Rely on `id` when available, or ensure the upstream endpoint supplies stable names |
| Duplicate names collapse unexpectedly | Names differ only by case or trailing space | `clean()` lowercases and trims before `distinctBy` |
| Import does not merge expected items | Imported item’s `favouriteKey()` matches an existing record | Check the remote device’s UUID/name/url mapping; duplicates are filtered by identity |
| Empty screen after add-by-URL | Entered URL became blank after trimming | The guard blocks submission and shows a toast |
| Fuzzy country search used unexpectedly | Name and code lookups failed | Provide a recognized country name or two-letter code |
| Genre card shows zero stations | Tag response omitted `stationCount` | Null maps to `0` intentionally |
| Tag item renders with empty headline | Tag response omitted `name` | Use null-key handling; consider filtering unknown tags before display |
| Backup throws on import | Content is not valid `BackupData` JSON | The configuration rejects malformed content explicitly |

For debugging identity problems specifically, print `station.favouriteKey()` rather than `station.toString()`. Two visually identical stations can have different hashes when their auxiliary fields differ.

**Section sources**
- [SettingsStore.kt:44-98](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L44-L98)
- [RadioRepository.kt:46-136](file://app/src/main/java/com/netradio/app/data/RadioRepository.kt#L46-L136)
- [UserDataBackup.kt:37-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L37-L73)
- [PlayerManager.kt:84-156](file://app/src/main/java/com/netradio/app/player/PlayerManager.kt#L84-L156)

## Conclusion

`Station`, `Country`, and `Tag` are small, deliberately permissive models whose correctness comes from explicit contracts rather than compiler-enforced constraints. Their most important shared property is stable identity through `Station.favouriteKey()`, which lets favourites, recents, custom lists, backup imports, and player selection agree on what “the same station” means even when different endpoints return different shapes.

Nullability is the central design decision. Every `Station` field defaults to null because the Radio Browser API omits fields depending on context, and because synthetic stations built locally rarely carry complete metadata. The trade-off is that downstream consumers repeatedly unwrap nullable values, but that unwrap cost buys resilience against partially populated responses.

Validation rules live in callers because they represent application policy rather than wire format. Blank-query guards, UUID emptiness checks, name/tag length caps, and leading-character stripping enforce safety boundaries that the models themselves cannot express. This separation keeps the data layer simple while allowing repository and screen layers to evolve validation independently.

Future maintenance should preserve three principles: keep all three models free of persistence, player, and UI knowledge; keep identity resolution centralized in `favouriteKey()`; and treat nulls as valid network signals, not programming errors. Any new nullable field should receive an explicit null-handling site in the relevant store, player, or screen rather than escaping through unchecked accessors.