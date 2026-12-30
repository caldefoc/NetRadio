# Adding a Persisted Field to Settings or Cache Store

<cite>
**Referenced Files in This Document**
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [CacheStore.kt](file://app/src/main/java/com/netradio/app/store/CacheStore.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [StationStore.kt](file://app/src/main/java/com/netradio/app/store/StationStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [SearchScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt)
- [PopularStationsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt)
- [RecentsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt)
- [StationDetailScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt)
- [SettingsStoreTest.kt](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [TESTING.md](file://docs/TESTING.md)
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
9. [Verification Procedure](#verification-procedure)
10. [Conclusion](#conclusion)

## Introduction

This document explains how NetRadio persists user preferences and application state through its **DataStore** persistence layer, and it provides a step-by-step recipe for adding a new persisted field. The project maintains two separate DataStore preference files:

- `settings` — long-lived user configuration owned by the user (dark theme, favourites, recents, custom station lists). Stored via `SettingsStore.kt`.
- `cache` — volatile runtime data that can be regenerated (popular stations, tags, search history). Stored via `CacheStore.kt`.

The central design pattern used throughout both stores is identical:

1. A key is declared with one of `booleanPreferencesKey`, `stringPreferencesKey`, or `stringSetPreferencesKey`.
2. Values are read as `Flow<T>` using `store(context).data.map { prefs -> ... }`, applying a default when the key is absent (`?:`).
3. Values are written through `store(context).edit { prefs -> prefs[KEY] = value }`.
4. Complex or collection values are serialized as JSON strings via `Json.encodeToString` / `Json.decodeFromString`, wrapped in `runCatching` so malformed payloads never crash the app.

Adding a new field means touching three layers consistently: the store's key declaration and typed getters/setters, the backup schema in `UserDataBackup`, and the tests in `SettingsStoreTest` and `UserDataBackupTest`.

**Section sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)

## Project Structure

The persistence layer lives under `com.netradio.app.store`. Three of the four files in this package are relevant to persistence; `StationStore.kt` holds only in-process mutable state (not disk-backed), so it does not participate in this guide.

```mermaid
graph TB
    subgraph "Persistence Layer"
        SS["SettingsStore<br/>file: settings"]
        CS["CacheStore<br/>file: cache"]
        UD["UserDataBackup<br/>export/import"]
        ST["StationStore<br/>in-memory only"]
    end

    subgraph "Domain Models"
        S["Station"]
        R["RecentEntry"]
        CL["CustomList"]
    end

    subgraph "Consumers (UI)"
        SE["SettingsScreen"]
        SR["SearchScreen"]
        PS["PopularStationsScreen"]
        RC["RecentsScreen"]
        SD["StationDetailScreen"]
    end

    SS --> S
    SS --> R
    SS --> CL
    CS --> S
    CS --> T["Tag"]
    UD --> SS
    UD --> ST
    SE --> SS
    SE --> UD
    SR --> CS
    PS --> CS
    RC --> SS
    SD --> SS
```

**Diagram sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

### Key Declaration Patterns

| Pattern | Declaration Site | Read Shape | Write Shape | Example Usage |
|---|---|---|---|---|
| Boolean | `booleanPreferencesKey("key")` | `prefs[KEY] ?: true` | `prefs[KEY] = true` | Dark-theme toggle |
| Plain string | `stringPreferencesKey("key")` | `prefs[KEY] ?: defaultValue` | `prefs[KEY] = json` | Favourites JSON, recents JSON |
| String set | `stringSetPreferencesKey("key")` | Legacy-only, migrated off write | Set of IDs | Old `fav_set` format |

All reads wrap their JSON decoding in `runCatching { ... }.getOrElse { emptyList() }` (or an empty list/string equivalent), so a corrupted payload degrades to the default rather than throwing.

**Section sources**
- [SettingsStore.kt:20-30](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L30)
- [CacheStore.kt:12-20](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L12-L20)

## Core Components

### SettingsStore

`SettingsStore` is an `object` holding `settings`-file persistence. It exposes typed Kotlin flows for reading and `suspend` functions for writing. Notable members:

- Key constants: `DARK`, legacy `FAV_SET`, modern `FAV_JSON`, `RECENT_JSON`, `CUSTOM_LISTS_JSON`.
- `isDark(context): Flow<Boolean>` — defaults to `true`.
- `favouriteStations(context): Flow<List<Station>>` — driven by `decodeFavourites`.
- `favourites(context): Flow<Set<String>>` — projected set of stable keys.
- `setFavourites`, `toggleFavourite` — perform the upgrade by removing `FAV_SET` and writing `FAV_JSON`.
- `customLists(...)`, `addCustomList`, `deleteCustomList`, `addStationToList`, `removeStationFromList`.
- `recent(context)`, `setRecents`, `addRecent` — capped at 20 entries.
- `sameAs(other)` — identity helper excluding null id matching.
- `internal var storeFactory: (Context) -> DataStore<Preferences>` — swappable in tests.

The migration logic is encapsulated in `decodeFavourites`: if `FAV_JSON` exists it is decoded; otherwise `FAV_SET` is treated as a fallback and mapped to id-only `Station` objects. On any decode failure the method returns an empty list.

**Section sources**
- [SettingsStore.kt:20-90](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L20-L90)
- [SettingsStore.kt:92-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L92-L158)

### CacheStore

`CacheStore` mirrors the same pattern against the `cache` file:

- Keys: `POPULAR_JSON`, `TAGS_JSON`, `SEARCH_HISTORY_JSON`.
- `popular(context)`, `setPopular(context, ...)`.
- `tags(context)`, `setTags(context, ...)`.
- `recentSearches(context)`, `addRecentSearch(context, query)` — guards blank queries and keeps at most 20 distinct entries.

Unlike `SettingsStore`, `CacheStore` does not expose a swappable factory; it accesses `context.cacheStore` directly.

**Section sources**
- [CacheStore.kt:12-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L12-L61)

### UserDataBackup

`UserDataBackup` is the bridge between disk state and portable JSON. Its `BackupData` schema includes `app`, `version`, `exportedAt`, `favourites`, `recents`, `customLists`, and `darkTheme`. The import routine is intentionally idempotent:

- Favourites are merged by stable key (existing keys are skipped).
- Recents are appended by id (existing ids are skipped), then capped at 20.
- Custom lists are matched case-insensitively by name; missing lists are created, existing lists have non-duplicate stations added.
- The theme flag is applied only when present in the backup.

**Section sources**
- [UserDataBackup.kt:10-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L10-L73)

### StationStore (in-memory only)

`StationStore` holds `MutableStateFlow<Station?>` for the currently selected station. It has no disk backing and therefore requires no migration or backup changes.

**Section sources**
- [StationStore.kt:1-12](file://app/src/main/java/com/netradio/app/store/StationStore.kt#L1-L12)

## Architecture Overview

The following diagram shows how a persisted field flows from UI down to disk and back up as a reactive stream.

```mermaid
sequenceDiagram
    participant UI as "Compose Screen"
    participant Store as "SettingsStore / CacheStore"
    participant DS as "DataStore Preferences"
    participant Json as "kotlinx.serialization"
    participant Backup as "UserDataBackup"

    UI->>Store: getter flow (e.g. isDark)
    Store->>DS: .data map { prefs -> ... }
    DS-->>Store: Preferences snapshot
    Store->>Store: apply default if absent
    Store-->>UI: Flow<Boolean>

    UI->>Store: setter suspend (e.g. setDark)
    Store->>DS: edit { prefs[key] = value }
    Store->>Json: encodeToString(...) where needed
    Json-->>Store: JSON string
    Store->>DS: write JSON string

    Backup->>Store: export(...) first()
    Store->>DS: collect and serialize fields
    DS-->>Backup: current values
    Backup->>Json: encodeToString(BackupData)
    Json-->>Backup: JSON text
```

**Diagram sources**
- [SettingsStore.kt:24-34](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L24-L34)
- [SettingsStore.kt:92-100](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L92-L100)
- [UserDataBackup.kt:20-35](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L20-L35)

## Detailed Component Analysis

### Recipe: Adding a New Persisted Field to SettingsStore

To add a new integer setting such as `maxItemsPerPage` persisted to the `settings` file, follow these steps. Each step references the real code shape in the repository.

#### Step 1 — Declare the key constant

Add a private constant alongside the existing keys. For an integer you must use `stringPreferencesKey` because DataStore preferences only support primitive string storage; the numeric encoding happens in your code. Place it near `DARK`, `FAV_JSON`, and the other key declarations. The convention used by the codebase is uppercase snake_case identifiers.

**Section sources**
- [SettingsStore.kt:21-25](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L21-L25)

#### Step 2 — Expose a typed getter returning `Flow<Int>`

Create a getter that maps the `Preferences` snapshot into an `Int`, falling back to a sensible default (for example `20`) when the key is absent. Wrap the parsing in `runCatching` so corrupt values become the default instead of crashing. The exact shape mirrors `recent` and `customLists`, which both parse JSON into a list with `runCatching { ... }.getOrElse { emptyList() }`; for a scalar you use `.getOrElse { DEFAULT }` after `parseInt`.

Because the value is read inside `.map { prefs -> ... }`, every write automatically invalidates downstream `collectAsState` subscribers.

**Section sources**
- [SettingsStore.kt:24-28](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L24-L28)
- [SettingsStore.kt:136-145](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L136-L145)

#### Step 3 — Add a setter that persists the encoded value

Write a `suspend fun setMaxItemsPerPage(context: Context, value: Int)` that opens a transaction via `store(context).edit { prefs -> prefs[MAX_ITEMS_PER_PAGE] = value.toString() }`. Following the repository's style, convert the integer to a string representation during write and back to `Int` during read.

If the value is part of a serializable structure (as `favourites` and `recents` are), the setter should update the entire structure and re-encode the whole thing — see `setFavourites`, which sets `FAV_JSON` and removes `FAV_SET` in one edit block.

**Section sources**
- [SettingsStore.kt:29-32](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L29-L32)
- [SettingsStore.kt:59-65](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L59-L65)

#### Step 4 — Implement the guarded upgrade path

When introducing a new stored form that supersedes an older one, implement the conversion inside the first-read migration block, modelled on `decodeFavourites`. That function detects whether the modern key (`FAV_JSON`) exists; if it does not, it falls back to the legacy key (`FAV_SET`) and converts each legacy ID into a `Station(id = it, name = it)`. Apply the same pattern here: if the old storage location or format is detected, translate it into the new form on the first read, and clear the legacy payload if appropriate. Any exception during translation is swallowed and yields an empty result, keeping the user's experience intact.

**Section sources**
- [SettingsStore.kt:34-45](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L34-L45)

#### Step 5 — Wire the field into the backup schema

Add the new field to `BackupData.BackupData` in `UserDataBackup.kt`. If it is a boolean or simple scalar, give it a nullable type with a default of `null` (as `darkTheme` does) so that absence is distinguishable from a real value. In `import`, conditionally apply the value only when it is non-null, exactly like `data.darkTheme?.let { SettingsStore.setDark(context, it) }`. In `export`, read it through the store's getter.

**Section sources**
- [UserDataBackup.kt:11-20](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L11-L20)
- [UserDataBackup.kt:22-35](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L22-L35)
- [UserDataBackup.kt:64-72](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L64-L72)

#### Step 6 — Update the tests

Two test classes require updates:

- `SettingsStoreTest` — add assertions covering: the default value when the key is absent, persistence across a fresh read, and round-tripping through the exported backup (if applicable). Follow the pattern of `dark theme defaults to on and persists`, which uses `assertTrue(SettingsStore.isDark(context).first())` plus a write and re-read.
- `UserDataBackupTest` — add an assertion in `export contains everything the app stores for the user` verifying the new field appears in the exported JSON, and add an assertion in `import applies the theme when the backup has one`-style form verifying conditional import. Also cover the idempotency requirement (importing twice changes nothing) and absent-field handling.

Both tests run on Robolectric and inject a fresh `PreferenceDataStoreFactory` per test, so they exercise an isolated `settings` file.

**Section sources**
- [SettingsStoreTest.kt:50-56](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L50-L56)
- [SettingsStoreTest.kt:92-96](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L92-L96)
- [UserDataBackupTest.kt:57-66](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L57-L66)
- [UserDataBackupTest.kt:78-82](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L78-L82)

### Concrete Example: `maxItemsPerPage`

The concrete example described above follows this flow:

```mermaid
flowchart TD
    Start(["Read maxItemsPerPage"]) --> HasKey{"Key present?"}
    HasKey -->|No| Default["Return default value (e.g. 20)"]
    HasKey -->|Yes| Parse["runCatching { parseInt }"]
    Parse --> OK{"Parse succeeded?"}
    OK -->|No| Default
    OK -->|Yes| Return["Return parsed Int"]

    Default --> End(["End"])
    Return --> End

    subgraph "Writer path"
        WStart(["setMaxItemsPerPage(ctx, value)"]) --> Edit["open edit block"]
        Edit --> Write["prefs[KEY] = value.toString()"]
        Write --> WEnd(["commit"])
    end
```

This diagram is conceptual and illustrates the general algorithm rather than specific source lines.

### Backward Compatibility Rules

The persistence layer enforces two rules that keep old installations safe:

1. **Missing key → default.** Because every reader uses `?: default` or `runCatching { ... }.getOrElse { emptyList() }`, an installation whose `settings` file lacks the key simply receives the default value. No migration is required at startup.
2. **Malformed JSON → silently discarded.** Every JSON decode is wrapped in `runCatching` around `decodeFromString`. A truncated or garbage payload becomes an empty list or the scalar default, and the rest of the app continues normally. This is visible across `decodeFavourites`, `customLists`, `recent`, `setRecents`, `addRecent`, and all of `CacheStore`'s readers.

**Section sources**
- [SettingsStore.kt:34-45](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L34-L45)
- [SettingsStore.kt:104-115](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L104-L115)
- [SettingsStore.kt:136-150](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L136-L150)
- [CacheStore.kt:16-30](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L16-L30)
- [CacheStore.kt:34-48](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L34-L48)

## Dependency Analysis

The stores depend only on `androidx.datastore.preferences.core`, `kotlinx.serialization.json.Json`, and the domain models in `com.netradio.app.data`. Consumers live in `ui/screens`.

```mermaid
graph LR
    subgraph "Stores"
        SS["SettingsStore"]
        CS["CacheStore"]
    end
    subgraph "Models"
        STN["Station"]
        RENT["RecentEntry"]
        CLIST["CustomList"]
        TAG["Tag"]
    end
    subgraph "Backups"
        UDB["UserDataBackup"]
    end
    subgraph "Screens"
        SSN["SettingsScreen"]
        SCN["SearchScreen"]
        PSN["PopularStationsScreen"]
        RSN["RecentsScreen"]
        SDN["StationDetailScreen"]
    end

    SS -- "uses keys + Flow" --> STN
    SS -- "uses keys + Flow" --> RENT
    SS -- "uses keys + Flow" --> CLIST
    CS -- "uses keys + Flow" --> STN
    CS -- "uses keys + Flow" --> TAG
    UDB -- "reads & writes" --> SS
    SSN -- "reads dark, lists" --> SS
    SSN -- "calls export/import" --> UDB
    SCN -- "reads history" --> CS
    PSN -- "reads popular" --> CS
    RSN -- "reads recents" --> SS
    SDN -- "reads favourites" --> SS
```

**Diagram sources**
- [SettingsStore.kt:1-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L1-L158)
- [CacheStore.kt:1-61](file://app/src/main/java/com/netradio/app/store/CacheStore.kt#L1-L61)
- [UserDataBackup.kt:1-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L73)

### Consumer Reference

| Consumer | Store access | Purpose |
|---|---|---|
| `SettingsScreen.kt` | `SettingsStore.isDark`, `customLists`, `setDark`, `setFavourites`, `setRecents`, `addCustomList`, `deleteCustomList`; `UserDataBackup.export`, `UserDataBackup.import` | Theme toggle, list management, backup import/export |
| `SearchScreen.kt` | `SettingsStore.favourites`, `CacheStore.recentSearches`, `addRecentSearch` | Search history and favourite indicator |
| `PopularStationsScreen.kt` | `SettingsStore.favourites`, `CacheStore.popular`, `setPopular` | Popular list caching |
| `RecentsScreen.kt` | `SettingsStore.recent`, `favourites` | Recent stations display |
| `StationDetailScreen.kt` | `SettingsStore.favourites`, `toggleFavourite` | Favourite toggling |

**Section sources**
- [SettingsScreen.kt:39-88](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L39-L88)
- [SettingsScreen.kt:130-180](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L130-L180)
- [SearchScreen.kt:49-110](file://app/src/main/java/com/netradio/app/ui/screens/SearchScreen.kt#L49-L110)
- [PopularStationsScreen.kt:71-109](file://app/src/main/java/com/netradio/app/ui/screens/PopularStationsScreen.kt#L71-L109)
- [RecentsScreen.kt:38-70](file://app/src/main/java/com/netradio/app/ui/screens/RecentsScreen.kt#L38-L70)
- [StationDetailScreen.kt:35-61](file://app/src/main/java/com/netradio/app/ui/screens/StationDetailScreen.kt#L35-L61)

## Performance Considerations

- **Reactive streaming.** All readers emit `Flow<T>` backed by `DataStore.data`. Compose's `collectAsState` re-subscribes lazily, so only the screens currently observing a stream pay for IO. Writes are batched inside `edit {}` blocks, minimizing disk syncs.
- **JSON overhead.** Serializing large structures (custom lists, favourites) on every mutation copies the full array and re-encodes it. `setRecents` and `addRecent` cap at 20 entries to bound this cost, and `addRecentSearch` also caps at 20. When adding a large new field, consider capping or lazy deserialization similarly.
- **Migration cost.** The upgrade path runs once per read that encounters a legacy payload. Keeping the conversion cheap (as `decodeFavourites` does, mapping IDs directly) avoids ANRs.
- **In-process vs. disk.** Prefer `StationStore` for transient selection state, since it avoids Disk I/O entirely. Reserve `SettingsStore` for durable preferences and `CacheStore` for regerrable caches.
- **Default-on behaviour.** Fields that are booleans default to `true` (`isDark`), avoiding expensive UI recomputation paths until the user opts out.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common pitfalls when adding a persisted field and how to detect them:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| App crashes on cold start | JSON decode throws and was not wrapped in `runCatching` | Wrap every `decodeFromString` in `runCatching { ... }.getOrElse { ... }` |
| Value is always the default | Key never written, or wrong key constant used | Confirm the setter writes the same key constant the getter reads |
| Import silently drops a field | Backup schema missing the field | Add the field to `BackupData` and reference it in `export`/`import` |
| Import is not idempotent | Re-import rewrites without deduplicating | Use `filterNot { key in existingKeys }` before merging |
| Test flakiness | Tests share the same `settings` file | Inject a fresh `PreferenceDataStoreFactory` per test via `SettingsStore.storeFactory` |

The robustness guarantee is demonstrated by the existing tests: `legacy id-only favourites decode and migrate on first write` verifies that a raw `fav_set` payload is decoded as a set of IDs, then purged once a write occurs; `import rejects files that are not a backup` confirms that malformed input surfaces as an exception rather than a silent partial load.

**Section sources**
- [SettingsStoreTest.kt:50-56](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L50-L56)
- [UserDataBackupTest.kt:118-122](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L118-L122)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

## Verification Procedure

Follow this checklist after adding a persisted field.

### Automated verification

1. Run the unit tests on the JVM (Robolectric). They spin up a fresh `preferences_pb` file per test and inject it through `SettingsStore.storeFactory`.
   - `./gradlew testDebugUnitTest`
2. Ensure `SettingsStoreTest` asserts the default value on a brand-new file, the persisted value after a write, and the legacy-migration path if applicable.
3. Ensure `UserDataBackupTest` asserts that the field is round-tripped by `export`, that importing twice is idempotent, that absent fields are ignored, and that mismatched or malformed backups fail safely.
4. Run device UI tests to confirm the Settings screen still renders and the backup actions remain functional:
   - `./gradlew connectedDebugAndroidTest`

**Section sources**
- [SettingsStoreTest.kt:24-39](file://app/src/test/java/com/netradio/app/store/SettingsStoreTest.kt#L24-L39)
- [UserDataBackupTest.kt:24-39](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L24-L39)
- [TESTING.md:1-47](file://docs/TESTING.md#L1-L47)

### Manual verification

1. **Cold start on a fresh install.** Install the app (uninstall previous version first). Confirm the default value is applied — for a dark-themed app this means the interface loads in dark mode; for a pager field it means lists render with the expected number of items.
2. **Change the value.** Toggle the setting in Settings and confirm the change takes effect immediately and survives a process kill and restart.
3. **Install the updated app over an old installation.** Confirm the old `settings` file is read correctly and the new default applies (old installations lack the key entirely).
4. **Export/Import.** Export via Settings → Export, delete a persisted item, re-import the file, and confirm the item is restored while nothing else changed. Import a random text file and confirm a clear error is shown with no state mutation.

These manual steps mirror the release checklist described in the repository's testing plan.

**Section sources**
- [TESTING.md:25-46](file://docs/TESTING.md#L25-L46)

## Conclusion

Extending NetRadio's persistence layer is a disciplined three-file operation: declare the key in the appropriate store, expose a `Flow<T>` getter plus a `suspend` setter using `edit { prefs[...] = ... }`, wrap every `decodeFromString` in `runCatching`, propagate the field through `UserDataBackup`'s schema with nullable-sentinel semantics, and finally extend both `SettingsStoreTest` and `UserDataBackupTest`. The existing `decodeFavourites`/`fav_set` pattern already demonstrates the correct migration and compatibility approach: legacy payloads are detected, translated, and cleaned up, while malformed or absent data degrades to a safe default. This ensures old installations continue working, corrupted files do not crash the app, and exports round-trip reliably across devices.