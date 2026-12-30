# Feature: Backup & Restore

<cite>
**Referenced Files in This Document**
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)
- [UserDataBackupTest.kt](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt)
- [README.md](file://README.md)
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

The Backup & Restore feature lets NetRadio users take their personal library off the device — favourites, recents, and custom lists — into a single portable JSON file, and later merge it back onto another device without losing what is already there. It is intentionally **merge-first**: importing never deletes existing data, and duplicate stations are suppressed using stable identity keys. This makes the exported file safe to share, archive, or re-import repeatedly.

The user-facing surface lives on `SettingsScreen`, which offers Export and Import buttons. The logic that builds, serialises, deserialises, and merges the data lives in `UserDataBackup`, while the persistence helpers for every field type live in `SettingsStore`. `Station` (and its `favouriteKey()` identity helper) provides the canonical station model used everywhere.

The README describes this behaviour at the feature level ("export favourites, recents and lists to a JSON file and import it on another device; imports merge into what is already there"), and the unit tests assert the exact merge semantics, including idempotency, theme restoration, and rejection of invalid payloads.

## Project Structure

The Backup & Restore feature spans three packages but touches no networking or playback layer:

```mermaid
graph TB
    subgraph "ui.screens"
        SettingsScreen["SettingsScreen.kt<br/>Export / Import buttons,<br/>file picker contracts"]
    end

    subgraph "store"
        UserDataBackup["UserDataBackup.kt<br/>BackupData schema,<br/>export(), import()"]
        SettingsStore["SettingsStore.kt<br/>DataStore-backed getters/setters<br/>for favourites, recents, lists, dark"]
    end

    subgraph "data"
        Station["Station.kt<br/>Station model + favouriteKey()"]
    end

    SettingsScreen --> UserDataBackup
    UserDataBackup --> SettingsStore
    UserDataBackup --> Station
    SettingsStore --> Station
```

**Diagram sources**
- [SettingsScreen.kt](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt)
- [UserDataBackup.kt](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt)
- [SettingsStore.kt](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt)
- [Station.kt](file://app/src/main/java/com/netradio/app/data/Station.kt)

The directory layout mirrors the app's documented split: `data/` talks to the directory, `store/` owns persisted state, `player/` and `playback/` own streaming, and `ui/` renders. Backup & Restore reads and writes only through `store/` and the JSON contract defined in `UserDataBackup`, so changes to UI screens do not risk the storage layer.

**Section sources**
- [README.md:1-20](file://README.md#L1-L20)
- [README.md:20-45](file://README.md#L20-L45)

## Core Components

### `BackupData` schema

`BackupData` is a `@Serializable` Kotlin `data class` with the following fields. Every field is chosen to be round-trippable: the values read back from JSON must carry enough information to reconstruct each entity.

| Field | Type | Default | Purpose | Why it is included |
| --- | --- | --- | --- | --- |
| `app` | `String` | `"NetRadio"` | Human-readable product identifier | Identifies the payload as belonging to this app and not a generic list. |
| `version` | `Int` | `1` | Schema version number | Allows future schema changes to be detected and handled gracefully. |
| `exportedAt` | `Long` | *(required, `currentTimeMillis()`)* | Epoch-millisecond timestamp when the export was produced | Gives the user and tools a sense of how fresh a backup is; useful for diagnostics and for sorting imported recents. |
| `favourites` | `List<Station>` | `emptyList()` | User's saved stations | Personal collection; the most frequently migrated item, so it is always present even when empty. |
| `recents` | `List<SettingsStore.RecentEntry>` | `emptyList()` | Last twenty played stations | Travel history should follow the user across devices. Entries are trimmed to 20 on write, matching runtime behaviour. |
| `customLists` | `List<SettingsStore.CustomList>` | `emptyList()` | User-created named collections of stations | Complete portability of the "your library" organisation is expected by power users. |
| `darkTheme` | `Boolean?` | `null` | User's preference for dark appearance | Personalisation is restorable; because the nullable sentinel is `null`, absence of the key does not overwrite an unknown target device's setting. |

The `Station` model is itself serialised with explicit `@SerialName` annotations that map each property to the radio-browser API's wire format (`stationuuid`, `url`, `url_resolved`, `favicon`, `tags`, `country`, `bitrate`, `codec`, `geo_lat`, `geo_long`). This means the exported JSON is directly readable and debuggable as plain text, and `ignoreUnknownKeys = true` in the shared `Json` instance protects against adding new fields being written by older versions.

`RecentEntry` and `CustomList` are declared inside `SettingsStore` as `@Serializable` types and referenced by full path from `BackupData`, keeping the serialisable definitions co-located with where they are stored.

**Section sources**
- [UserDataBackup.kt:1-30](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L1-L30)
- [SettingsStore.kt:110-125](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L110-L125)
- [Station.kt:1-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L1-L22)

### Identity resolution

Two identity helpers drive deduplication during import:

- `Station.favouriteKey()` returns the first non-null value among `id`, `name`, `urlResolved`, then `url`. A custom URL-only station therefore falls back to its raw URL as its stable identity.
- `Station.sameAs(other)` compares strictly: two ids match only when both are non-null and equal; otherwise it requires both `url` and `name` to be non-null and equal. The comment in the source explains why nulls are excluded — two stations with `null` ids must never silently match each other.

These helpers are why duplicates can be rejected without expensive lookups: `favouriteKey()` is reduced to a `Set<String>` once, and `sameAs` is used for the per-list deduplication in `addStationToList`.

**Section sources**
- [Station.kt:19-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L19-L22)
- [SettingsStore.kt:141-145](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L141-L145)

## Architecture Overview

The feature follows a thin UI -> service -> store pipeline. `SettingsScreen` never touches DataStore directly for backup operations; it delegates to `UserDataBackup`, which delegates to `SettingsStore`, which serialises into DataStore preferences.

```mermaid
sequenceDiagram
    participant User as "User"
    participant Screen as "SettingsScreen"
    participant Picker as "ActivityResultContracts"
    participant Backup as "UserDataBackup"
    participant Store as "SettingsStore"
    participant FS as "ContentResolver / File System"

    Note over User,FS: Export flow
    User->>Screen: Tap "Export"
    Screen->>Picker: launch("netradio-backup.json")
    Picker-->>Screen: uri
    Screen->>Backup: export(context)
    Backup->>Store: favouriteStations / recent / customLists / isDark
    Store-->>Backup: Flow values collected
    Backup-->>Screen: json string
    Screen->>FS: openOutputStream(uri).write(content)
    FS-->>Screen: success
    Screen->>Screen: show "Backup exported"

    Note over User,FS: Import flow
    User->>Screen: Tap "Import"
    Screen->>Picker: OpenDocument(["application/json", ...])
    Picker-->>Screen: uri
    Screen->>FS: openInputStream(uri)
    FS-->>Screen: bytes
    Screen->>Backup: import(context, content)
    Backup->>Store: setFavourites / setRecents / addCustomList / addStationToList / setDark
    Store-->>Backup: done
    Backup-->>Screen: ImportResult
    Screen->>Screen: show summary string
```

**Diagram sources**
- [SettingsScreen.kt:36-80](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L36-L80)
- [UserDataBackup.kt:25-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L25-L73)

## Detailed Component Analysis

### Export flow

Export is a read-only pass over every backing store:

1. `export(context)` constructs a `BackupData` object with `exportedAt = System.currentTimeMillis()` and the latest snapshot from each store, collecting each `Flow` with `.first()`.
2. It encodes the object to JSON using the module-level `Json` instance configured with `prettyPrint`, `encodeDefaults`, and `ignoreUnknownKeys`.
3. `SettingsScreen` receives the string, opens an output stream to the `uri` returned by the Create Document launcher, writes the byte array, and surfaces either "Backup exported" or a message built from the exception's message.

The filename defaults to `netradio-backup.json` via the launcher argument. If the user cancels the picker, `uri` is `null` and the handler returns early without writing. Any failure during reading/writing is wrapped into a `runCatching` block so the user sees a human-readable error instead of a crash.

**Section sources**
- [UserDataBackup.kt:25-35](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L25-L35)
- [SettingsScreen.kt:36-52](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L36-L52)

### Import merge semantics

Import is the most intricate part of the feature and is deliberately defensive. It is structured so that a malformed payload is caught before any write happens, and every category is merged rather than replaced.

#### Decoding safety

The JSON is decoded with `json.decodeFromString<BackupData>(content)`. Because `Json.ignoreUnknownKeys = true`, extra fields in an older export do not break decoding; because the schema uses explicit `@Serializable` data classes, a payload shaped like `[1,2,3]` or `{not json` fails fast. Both invalid shapes are asserted by the test suite to throw, meaning partial data is never committed after decode.

#### Merge rules

| Category | Existing data | Incoming data | Outcome | Rationale |
| --- | --- | --- | --- | --- |
| Favourites | has stations | same `favouriteKey` | Kept as-is, no duplicate added | `favouriteKey()` resolves to `id` then `name` then resolved url then raw url; equality avoids double entries. |
| Favourites | has stations | different `favouriteKey` | Appended | Distinct identities mean genuinely different stations. |
| Recents | has 20 entries | new entries | Newer entries stay at the front; new entries prepended after existing ones; total capped at 20 | Imported recents trail newer local entries so the user's current play history remains visible. |
| Custom lists | list name matches (case-insensitive) | station matches via `sameAs` | Station is skipped | Station-by-station deduplication prevents duplicate entries in one list. |
| Custom lists | list name matches | station does not match | Station appended | Preserves unique stations from the other device. |
| Custom lists | list name matches | stations differ | Non-duplicate stations joined in | Lists are merged, not overwritten. |
| Custom lists | list name does not match | list | Entire incoming list created anew | Different names mean different organisational schemes. |
| Theme | any `true`/`false` | `darkTheme != null` | Overwritten with incoming value | Users expect personalisation to restore fully. |
| Theme | any `true`/`false` | `darkTheme == null` | Left untouched | Absence of the flag means "do not change my choice". |

The counts reported in `ImportResult` reflect what actually changed: `favourites` is the number appended, `recents` the number appended, `lists` the number of *newly created* lists, and `stationsInLists` the number of stations appended across all merged lists. This granularity matters because merging a list reports `lists = 0` but a positive `stationsInLists`.

#### Idempotency guarantee

Importing the same backup twice produces zero additions the second time, which the test suite verifies explicitly for favourites and recents. This makes the file safe to drop into the device storage and re-import whenever needed.

```mermaid
flowchart TD
    Start(["import(context, content)"]) --> Decode["json.decodeFromString&lt;BackupData&gt;(content)"]
    Decode --> DecodeOk{"Decode succeeded?"}
    DecodeOk -->|No| Fail["Throw readable error<br/>existing data untouched"]
    DecodeOk -->|Yes| FavKeys["Read existing favourites,<br/>compute favouriteKey Set"]
    FavKeys --> FilterNew["Filter favourites not in set"]
    FilterNew --> ApplyFavs{"Any new favourites?"}
    ApplyFavs -->|Yes| WriteFavs["setFavourites(existing + new)"]
    ApplyFavs -->|No| SkipFavs["Keep existing unchanged"]
    WriteFavs --> Recents["Read existing recents,<br/>compute id Set"]
    SkipFavs --> Recents
    Recents --> FilterRecents["Filter recents not in id set"]
    FilterRecents --> ApplyRecents{"Any new recents?"}
    ApplyRecents -->|Yes| WriteRecents["setRecents(existing + new).take(20)"]
    ApplyRecents -->|No| SkipRecents["Keep existing unchanged"]
    WriteRecents --> Lists["Iterate customLists"]
    SkipRecents --> Lists
    Lists --> MatchList{"List name exists?<br/>equalsIgnoreCase"}
    MatchList -->|No| AddList["addCustomList(name, stations)<br/>listsAdded++"]
    MatchList -->|Yes| Dedup["Compute present station keys,<br/>filterNot in keys"]
    Dedup --> AddStations{"Any new stations?"}
    AddStations -->|Yes| Append["forEach addStationToList(id, station)<br/>stationsInLists += count"]
    AddStations -->|No| NextList["Proceed to next list"]
    AddList --> NextList
    Append --> NextList
    NextList --> Done{"More lists?"}
    Done -->|Yes| Lists
    Done -->|No| Theme{"darkTheme != null?"}
    Theme -->|Yes| WriteTheme["setDark(context, darkTheme)"]
    Theme -->|No| NoTheme["Leave current theme alone"]
    WriteTheme --> Return(["return ImportResult"])
    NoTheme --> Return
```

**Diagram sources**
- [UserDataBackup.kt:36-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L36-L73)

#### Round-trip example

A practical cross-device round trip works as follows:

1. On Device A, open Settings, tap Export, confirm the filename `netradio-backup.json` in the file picker.
2. Transfer the file to Device B (for example via cloud storage, USB, or a transfer tool).
3. On Device B, open Settings, tap Import, select the transferred file.
4. Confirm that favourites and custom lists appear, and that stations already present on Device B were not duplicated.
5. Optionally verify that the theme preference matched what was recorded on Device A.

The unit tests exercise each step in isolation: export producing a decodable structure with favourites, recents, lists, and the theme; import appending missing favourites; idempotent re-import; list-name matching and per-station merging; creation of brand-new lists; recent ordering; and theme application. Together these cover the entire observable round-trip contract.

**Section sources**
- [UserDataBackupTest.kt:45-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L45-L123)

### Error handling

Three distinct failure modes are covered:

| Failure mode | Where it is handled | Behaviour |
| --- | --- | --- |
| Malformed JSON (e.g. `{not json`) | `decodeFromString` inside `import` | Throws; caller's `runCatching` converts it to "Import failed: not a valid NetRadio backup". Existing data is untouched because no store write occurs before decode. |
| Schema mismatch (e.g. JSON array `[1,2,3]`) | `decodeFromString` throws `SerializationException` | Same as above; rejected cleanly without corruption. |
| File read / write I/O error | `runCatching` around the whole export/import block in `SettingsScreen` | User-visible error message includes the underlying exception message, e.g. "Could not open file" or "Could not read file". |

Because `runCatching` wraps the entire operation, the UI remains responsive and deterministic regardless of whether the failure came from decoding, from the stores, or from the filesystem.

**Section sources**
- [SettingsScreen.kt:36-80](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L36-L80)
- [UserDataBackupTest.kt:110-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L110-L123)

## Dependency Analysis

The feature sits at the intersection of UI, serialization, and persistence layers.

```mermaid
classDiagram
    class BackupData {
        +String app
        +Int version
        +Long exportedAt
        +List~Station~ favourites
        +List~RecentEntry~ recents
        +List~CustomList~ customLists
        +Boolean darkTheme
    }

    class ImportResult {
        +Int favourites
        +Int recents
        +Int lists
        +Int stationsInLists
    }

    class UserDataBackup {
        +export(context) String
        +import(context, content) ImportResult
        -Json json
    }

    class SettingsStore {
        +isDark(ctx) Flow~Boolean~
        +setDark(ctx, value) void
        +favouriteStations(ctx) Flow~List~Station~~
        +setFavourites(ctx, stations) void
        +recent(ctx) Flow~List~RecentEntry~~
        +setRecents(ctx, entries) void
        +customLists(ctx) Flow~List~CustomList~~
        +addCustomList(ctx, name, stations) void
        +addStationToList(ctx, listId, station) void
    }

    class Station {
        +String id
        +String name
        +String url
        +String urlResolved
        +String favicon
        +String tags
        +String country
        +Int bitrate
        +String codec
        +Double geoLat
        +Double geoLong
        +favouriteKey() String?
        +sameAs(other) Boolean
    }

    class RecentEntry {
        +String id
        +String name
        +String favicon
        +String url
    }

    class CustomList {
        +String id
        +String name
        +List~Station~ stations
    }

    UserDataBackup --> BackupData : "creates"
    UserDataBackup --> SettingsStore : "reads and writes"
    UserDataBackup --> Station : "serialises"
    SettingsStore --> Station : "persists"
    SettingsStore --> RecentEntry : "uses"
    SettingsStore --> CustomList : "uses"
    BackupData ..> Station : "contains"
    BackupData ..> RecentEntry : "contains"
    BackupData ..> CustomList : "contains"
```

**Diagram sources**
- [UserDataBackup.kt:9-30](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L9-L30)
- [SettingsStore.kt:19-158](file://app/src/main/java/com/netradio/app/store/SettingsStore.kt#L19-L158)
- [Station.kt:6-22](file://app/src/main/java/com/netradio/app/data/Station.kt#L6-L22)

The dependency direction is strict: `UserDataBackup` depends on `SettingsStore` and `Station`; nothing else depends on `UserDataBackup` except `SettingsScreen`. There are no circular imports between these modules, which keeps the feature independently testable — the test class swaps in an in-memory `PreferenceDataStoreFactory` so no real disk is touched.

**Section sources**
- [UserDataBackupTest.kt:1-45](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L1-L45)

## Performance Considerations

- **One pass per field.** Each store call is a single `Flow.collect { .first() }`, so exporting performs exactly four asynchronous reads. This is bounded and cheap even for large favourite sets.
- **Set-based deduplication.** Favourite and recent deduplication use hash sets built from `favouriteKey()` and `id` respectively, giving O(1) membership checks. The cost is O(n) for the scan plus O(k) for the resulting filter, where n is the existing count and k is the incoming count.
- **Cap at 20.** Recents are truncated to 20 entries both on write (`setRecents`) and on import, capping growth regardless of how many times a backup is imported. This is important because recents are written as a JSON blob inside DataStore preferences, and unbounded growth would eventually inflate the serialized preference size.
- **Pretty-print is developer-friendly, not production-critical.** The shared `Json` config has `prettyPrint = true`. This makes exported files easy to inspect and diff manually, at the cost of larger files. For very large libraries this inflates transferred sizes noticeably; consider disabling pretty print for release builds if the bundle grows too much.
- **`ignoreUnknownKeys` adds negligible overhead** but saves forward compatibility, so it should remain enabled.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Invalid JSON or wrong shape

**Symptom:** Import reports "Import failed: not a valid NetRadio backup".

**Cause:** The selected file is not valid JSON, or is JSON but not a top-level object with the `BackupData` shape (for example an array or a scalar).

**Resolution:** Re-export from NetRadio and try again. Do not hand-edit the file unless you understand the schema, because manual edits often produce structural mismatches.

**Verification:** The test suite asserts that both broken JSON and an array payload throw from `import`, confirming the failure boundary.

**Section sources**
- [UserDataBackupTest.kt:110-123](file://app/src/test/java/com/netradio/app/store/UserDataBackupTest.kt#L110-L123)

### Partial import caused by a truncated file

**Symptom:** Only some favourites or lists appear after import, or the import crashes mid-process.

**Cause:** The file copy was interrupted or the device ran out of space, so the JSON is incomplete. An incomplete file cannot be decoded as a complete `BackupData` object, so `decodeFromString` throws before any store write happens.

**Resolution:** Re-transfer the file completely and retry. Because `runCatching` wraps the whole import, a truncated payload never partially commits — there is no way to end up with a half-updated data set. Check available storage before importing large backups.

**Section sources**
- [SettingsScreen.kt:36-80](file://app/src/main/java/com/netradio/app/ui/screens/SettingsScreen.kt#L36-L80)

### Conflicts when two devices edited the same exported file offline

**Scenario:** Device A and Device B both edit their favourites independently, then each exports and shares the file. Importing the last-written file discards nothing — duplicates are suppressed — so neither side's unique stations vanish. However, because merge order is deterministic (existing first, then incoming appended), the relative ordering of entries from the older device depends entirely on which file is imported last.

**Resolution:** Prefer importing one device's export first, then the other's; the first import populates everything, the second import becomes a no-op for items already present. To resolve ordering ambiguities manually, compare the files in a text editor (they are plain text thanks to pretty printing) or sort by `exportedAt` to determine which is more recent.

**Mitigation:** When collaborating, keep one master device as the source of truth and only ever import from it, rather than merging two independently-edited backups back and forth.

**Section sources**
- [UserDataBackup.kt:36-73](file://app/src/main/java/com/netradio/app/store/UserDataBackup.kt#L36-L73)

### Security considerations

- **The file may contain stream URLs.** Stations can carry `url` and `url_resolved`, which may point at streams hosted behind per-user tokens, private networks, or IP-restricted endpoints. Such addresses are written verbatim into the exported JSON.
- **Do not commit backup files to version control.** Because stream URLs can be session-bound or environment-specific, committing them risks leaking access details to anyone who gains repository access. The project's git ignore rules should keep generated backup artifacts out of VCS.
- **No encryption.** The exported file is plaintext JSON. Treat it as confidential data containing your listening habits and any embedded URLs.
- **No signature verification.** Import trusts whatever JSON arrives; the only check is structural validity against `BackupData`. Users should only import files they trust or produced themselves.

[No sources needed since this section summarizes security posture without analyzing specific files]

## Conclusion

Backup & Restore is a small, well-bounded feature whose correctness hinges on three decisions: encode every piece of persisted user state into a single `BackupData` schema, merge rather than replace on import, and fail loudly on malformed input. The design delivers all three:

- **Completeness** — `favourites`, `recents`, `customLists`, and `darkTheme` are all captured, with reasons grounded in portability, travel history, organisation, and personalisation.
- **Safety** — decoding happens before any write, so a bad payload leaves data untouched; `ignoreUnknownKeys` guards future expansion.
- **Merge precision** — idempotent deduplication via `favouriteKey()`/`sameAs`, prepended recents that trail newer ones, and name-based list merging give predictable results regardless of import order.
- **Observability** — `ImportResult` reports exactly what changed, and the UI surfaces either a success summary or a human-readable error.

The unit tests lock down the contract, so further changes to the stores or UI must preserve the tested outcomes: round-trip completeness, idempotency, ordered recents, list merging, theme restoration, and strict rejection of non-backup payloads.

[No sources needed since this section summarizes without analyzing specific files]