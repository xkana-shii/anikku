# Upstream cherry-pick log

Tracks upstream changes evaluated for Anikku. An entry is only marked as integrated after comparing the
actual code on the current branch, never from a matching commit title.

**Statuses:** Already present · Equivalent · Ported · Adapted · Superseded · Not applicable ·
Pending prerequisite · Blocked · Needs verification

This file is the readable record of completed batches. The full per-commit audit is in
[`docs/modernization/UPSTREAM_AUDIT.md`](docs/modernization/UPSTREAM_AUDIT.md).

## Global search

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| mihonapp/mihon | #4036 | via komikku `a60997848` | Use `limitedParallelism` to prevent thread leak | Search | Adapted | `fb7d1e471f` | None | Also applied to both feed models; the global feed stays serial | Compile only |
| mihonapp/mihon | #4037 | via komikku `32cf7a92c` | Fix race when updating search items | Search | Adapted | `fb7d1e471f` | None | Adds a generation guard against superseded searches | `SearchItemsTest` |
| xkana-shii/komikku | #1974 | `3d84751a0` | Fix sources stuck loading and leaked threads | Search, recommendations | Adapted | `fb7d1e471f` | #4036, #4037 | Tie-breaker is central, which also fixes migration search | `SearchItemsTest` |
| animiruorg/Animiru | Unknown | `6c692db2a` | Listed search fix | Search | Needs verification | None | None | SHA not reachable from cloned branches; current Animiru has the dispatcher and atomic update | None |
| animiruorg/Animiru | Unknown | `4c1cd961e` | Listed search fix | Search | Needs verification | None | None | SHA not reachable from cloned branches | None |

## Network

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| mihonapp/mihon | #4156 | via komikku `3cbbd0bd82` | Redact sensitive headers in logcat | Network | Adapted | `cd04862ccc` | None | Always on because logging is debug-only here; also redacts cookies and proxy credentials | `HttpLogRedactionTest` |

## Extensions

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| komikku-app/komikku | #1649 | `94eac94ce7` | Fix cancelling unrelated install and duplicate queue entries | Extension installer | Adapted | `1a8ad4273f` | None | Logging changes not taken; queue iteration also synchronized | `InstallerCancelTest` |
| mihonapp/mihon | #3000 | via komikku #1630 `bad1dd264d` | Fix install stuck at pending | Extension installer | Adapted | `15c79bb034` | None | Keeps the existing install key; adds unique IDs, real download cancellation and a completing flow; the APK survives configuration changes | `InstallStepFlowTest`; install paths need a device |

## Database

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| komikku-app/komikku | #1673 | `12883ac684` | Fix migrations failing on older databases | Migrations | Not applicable | None | None | Anikku has migrations 1, 2 and 39-46 only, with no `history_temp` or `COL_MANGA_SOURCE` | None |
| mihonapp/mihon | #3082 | `8c480c6355` | Switch to AndroidX bundled sqlite driver | Driver | Adapted | `e2c097009b` | None | Plain databases use the bundled SQLite; encrypted ones keep their file and password through SQLCipher's AndroidX driver | `AndroidDatabaseHandlerTest`; emulator fresh install, upgrade and encrypted upgrade |
| mihonapp/mihon | Unknown | `f8e82b9322` | Potentially fix 'database is locked' crash | Driver | Equivalent | `e2c097009b` | `8c480c6355` | Metro's `@SingleIn` already creates one driver | Emulator |
| mihonapp/mihon | #3270 | `8e0c911f93` | Update sqldelight-androidx-driver and remove transaction management | Driver | Adapted | `e2c097009b` | `8c480c6355` | `DatabaseHandler` kept over SQLDelight's suspending transacter; the Room-style transaction thread is removed | `AndroidDatabaseHandlerTest` |
| mihonapp/mihon | Unknown | `b4a3ec0b32` | Fix chapters and categories not being added to database | Driver | Adapted | `e2c097009b` | `8e0c911f93` | `insertReturningId` replaces every separate `last_insert_rowid()` read | `AndroidDatabaseHandlerTest`; emulator category insert |
| mihonapp/mihon | Unknown | `38e93086c8` | Configure database connections like Room | Driver | Ported | `e2c097009b` | `8c480c6355` | Busy timeout on every pooled connection, also for SQLCipher | Emulator |
| mihonapp/mihon | Unknown | `61cd786e7f` | Use WAL on every device | Driver | Ported | `e2c097009b` | `38e93086c8` | One reader on low-RAM devices, four otherwise | Emulator `journal_mode` check |
| jobobby04/TachiyomiSY | #1613 | `cd52aad08` | Swap to Room3 Encrypted Driver | Driver | Adapted | `e2c097009b` | `8c480c6355` | Same `SQLCipherDriver` route | Emulator encrypted upgrade |
| komikku-app/komikku | #1919 | `8efcaecbc5` | Route encrypted database through AndroidX sqlite driver | Driver | Adapted | `e2c097009b` | `cd52aad08` | No statement cache in debug builds, for the Database Inspector | Emulator encrypted upgrade |
| mihonapp/mihon | Unknown | `cb0e329716` | Fix wrong exception being caught after 8c480c6355 migration | Driver | Adapted | `44243ccbbc` | `8c480c6355` | Also applied to custom buttons | Compile only |
| mihonapp/mihon | Unknown | `553762fae8` | Fix reading history being double counted | Backup | Adapted | `3e5ad0784e` | None | Player part does not apply: Anikku saves no watch duration | `BackupHistoryTest` |
| animiruorg/Animiru | #239 | `48fb087f2` (Mihon `6ee529c5aa`) | Apply chapter sync in one transaction | Episodes, seasons | Adapted | `35968f1b03` | `8e0c911f93` | Episode and season syncs each in one transaction; failures now reach the caller | `ChapterRepositoryImplTest` |
| animiruorg/Animiru | #239 | `94f7c259b` (Mihon `4df0e6b168`) | Keep category orders unique while reordering | Categories | Adapted | `31a8586622` | None | Delete keeps the system category at -1; migration 48 repairs existing rows | Emulator upgrade |
| animiruorg/Animiru | #245 | `812d2cb8b` (Mihon `179bfaca72`) | Load all tracks in one query for statistics | Statistics | Adapted | `42889612a5` | None | Watch time also summed in SQL | `ChapterRepositoryImplTest` |
| animiruorg/Animiru | #245 | `50be5c79a` (Mihon `5df78e305e`) | Read the library's last read time without joining history to chapters | Library | Adapted | `85f0ee7a4c` | None | History has no anime id here; scoped stats views and a scoped seasons query instead | `SeasonsQueryTest`, `DatabaseMigrationTest`, emulator |
| animiruorg/Animiru | #246 | `1ec679d31` | Fix season and episode stats not showing for non-favorite items | Library | Not applicable | None | None | Anikku's views never filtered on favorites | None |
| komi-kun/komi-kun | #45 | `181a16b797` | Harden manga flags, reading progress, and preference reconciliation | Sync triggers | Adapted | `d511139b85` | None | Favorite stamp on real changes only, insert stamp, `IS NOT` in the version trigger; sync guards wait for Phase 5 | `AnimeTriggersTest`, emulator |
| animiruorg/Animiru | #241 | `560058e4e` | Move custom information to database | Custom info | Adapted | `ff626b9114` | None | Keeps Anikku's custom cover URL; explicit update clears fields; edits show only for library entries, as before | `CustomInfoRepositoryTest`, `CustomInfoJsonImportTest`, emulator |
| jobobby04/TachiyomiSY | Unknown | `992d7972f` | Move edited manga info to the database | Custom info | Adapted | `ff626b9114` | None | edits.json kept as `edits.json.migrated` after a verified import instead of being deleted | `CustomInfoJsonImportTest` |
| komi-kun/komi-kun | #70 | `f0293ff4e4` | Run the edits.json import, keep restore timestamps, restore fork UX | Custom info | Adapted | `6896b0188c` | `992d7972f` | Only the import part: it runs at startup, since preview builds keep the version code | Emulator |

## Library

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| Anikku | None | None | Blank titles matching every favorite | Duplicate detection | Adapted | `6771c89499` | None | Guarded in the interactor; wider duplicate work stays in Phase 7 | `GetDuplicateLibraryMangaTest` |

## Trackers

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| xkana-shii/komikku | Unknown | Current `MyAnimeListApi` | MAL partial dates | MyAnimeList | Adapted | `5d29d90530` | None | Malformed dates keep the existing value instead of failing the sync | `MALDateTest` |
| Anikku | None | None | MAL refresh response leak and token visibility | MyAnimeList | Adapted | `5d29d90530` | None | Expiry handling itself was already present | Compile only |
| Upstream forks | Unknown | Unknown | Tracker date timezone offsets | Trackers | Needs verification | None | None | `TrackInfoDialog` and `UnifiedTrackEditor` convert local and UTC; each tracker not yet audited | None |

## WebView

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| xkana-shii/komikku | Unknown | Current WebView and Cloudflare code | Handle renderer crashes | WebView | Adapted | `938ee31542` | None | Covers the screen and Cloudflare bypass | Needs a device |
| mihonapp/mihon | Unknown | via komikku `2efaafe97b` | Source header isolation and unsafe headers | WebView | Adapted | `8a66b4fd9b` | None | Headers go only to the source host; `Origin` is filtered | `WebViewHeadersTest`; navigation needs a device |
| xkana-shii/komikku | Unknown | `31e050e5c`, `b48576815`, `01f0511cd`, `6d42bfb3c` | Interactive Cloudflare and challenge concurrency | Cloudflare | Pending prerequisite | None | Phase 12 | Large state machine, scheduled with Phase 12 | None |

## Downloads

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| mihonapp/mihon | Unknown | `01d302feb` | Let DownloadJob own the downloader lifecycle | Downloads | Adapted | `9161c765ac` | None | Adds a run ID so a replaced worker cannot stop a newer run; Ethernet still counts as Wi-Fi | `DownloadNetworkBlockTest`; lifecycle needs a device |
| mihonapp/mihon | Unknown | `6490c41e6` | Wait for a cancelled downloader job | Downloads | Adapted | `9161c765ac` | `01d302feb` | Per-source parallel page slots not taken | Compile only |

## Filters

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| Upstream forks | Unknown | Unknown | Invalid extension filters causing crashes | Browse | Already present | None | None | All three saved-filter deserialization sites are guarded by `runCatching` | None |
