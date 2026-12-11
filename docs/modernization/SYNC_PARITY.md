# Sync parity with the Komikku fork

Working matrix for the sync phase started 2026-12-11. Each row says what was compared, what Anikku has and how
it was checked. "Unit" means automated tests with fakes; "Live" means against a real stock server or account.

Live runs: `SyncYomiLiveTest` against an unmodified SyncYomi 1.9.1 (Windows release, SHA-256 checked against the
release checksums) on 127.0.0.1, a throwaway user and key, two simulated devices on one library, 2026-12-11:
5 of 5 passed. It drives the app's encoder, list headers and settings logic over HTTP, not the full app (no
database, restore or worker).

App runs, same day: the debug build (`app.anikku.kns.dev`) on a phone emulator (API 36, x86_64) and the TV
emulator (x86), both read-only, against that server through 10.0.2.2, syncing on app start over protocol v2:

1. The phone's first sync was a full sync in parts that uploaded no settings and recorded the server's; its second
   uploaded `ank_live_probe=light`. The TV's first sync adopted `light`.
2. The phone changed it to `dark` and synced; the TV, still holding `light`, set `ank_live_other=tv` and synced.
3. Result: the server, the phone and the TV all hold `dark` and `tv`. The stale TV did not overwrite the newer
   value, and each device's own change reached the other.

Found on the way: a sync job cut off by a force-stop stays queued in WorkManager, and the next app-start request
is dropped as a duplicate until the system runs the leftover job (it did, one launch later). The guard was the
same before this phase; nothing is lost, but such a sync is late.

Second app run, same setup, with an entry seeded on the server by a third device (two categories, a MyAnimeList
link, one watched and one unwatched episode):

1. Both apps' first sync stored the entry, both categories and memberships, the tracker link and the watched state.
2. The third device deleted one category and unlinked the tracker. The answer to each app carried those deletions
   and no episode or history deletion (the case `dd06ab5263` fixed).
3. Both apps removed the category and the link, and kept the entry, the other category and both episodes.
4. A further sync from each app left the deleted category and the link absent on the server: nothing came back.

Third app run, seasons, merged entries and history (a seeded third device again):

1. A season listed before its parent in one answer was linked to it. A season whose parent was not on the
   server yet was stored with a pending link; when the parent arrived in a later sync, both apps linked it and
   cleared the pending link.
2. A merged entry arrived with its references but without its two members, which are outside the library: sync
   only kept library entries and seasons. Fixed in `94c7f96d2b` (members named by a merged entry are
   restored with it). A fresh device then received and linked both members; a device that had synced before the
   fix got them after a one-time sync from the beginning, since the server resends only entries newer than the
   cursor, even in a full sync.
3. A history deletion from the third device reset that episode's history on both apps.

Fourth app run, feeds and saved searches (a seeded third device again):

1. Both apps received a saved search, a global feed of it and a global source feed.
2. The third device replaced the search with a renamed one and deleted the old search and both old feeds.
   The source feed went on both apps, but the old search and its feed survived and came back on the server:
   the seeded search had a blank filter list, which the app backs up as `[]`, so the feed looked changed,
   got a version newer than the deletion and was sent again. Fixed in `cf5dcb9c9d`.
3. With the fix, from clean app data: feed versions stayed the same across repeated syncs; after the deletion
   both apps kept only the renamed search and its feed, and the server no longer had the old search.

## References

| Repository | Head used |
|---|---|
| xkana-shii/komikku (primary) | `eae2cc854d` (2026-12-11) |
| jobobby04/TachiyomiSY | `9a88e85a2` (2026-12-10) |
| syncyomi/syncyomi | `ebbaf80` (2026-12-11, release 1.9.1 `d9144ce`) |
| komi-kun/komi-kun | `2d0595bff` (2026-12-09) |

## Server facts this phase relies on

Read from SyncYomi `ebbaf80`, `internal/merge/types.go` and `internal/backup/adapter.go`:

- Settings (sources, app and source preferences, extension stores, saved searches) are stored one item per key,
  with no version. On a conflict the uploading client wins. A key left out of an upload is kept.
- `keeps-unstated-lists` and `known-fields` are listed by 1.9 and later; `keeps-unstated-lists` means an
  entry's categories and trackers an upload does not state are kept.

## Matrix

| Area | Reference | Anikku before | Now | Checked |
|---|---|---|---|---|
| Changed-only settings upload | TachiyomiSY `b51717edc` | Every setting with each delta; a stale device won | Per-key record of agreed settings; only changes sent on SyncYomi v2. Drive, WebDAV and v1 send all, as their merge needs | Unit (`SyncedSettingsTest`, 9 cases); Live: server keeps the newer value, and a full stale upload overwrites it as assumed |
| Edit made while an answer is restored | TachiyomiSY records it as agreed | n/a | Recorded as the server's value, so the edit is sent next | Unit |
| Clearing an entry's categories from an answer | TachiyomiSY `c66aa2299` | Cleared on every provider | Only on a v2 server with `keeps-unstated-lists` | Unit (gate); Live: 1.9.1 keeps categories a device does not state |
| Deletion-only answers | Brief §6 | Category, feed and saved-search deletions skipped when an answer had no episode or history deletions | Applied independently | Live app run: category deletion and tracker unlink applied on both emulators, nothing resurrected |
| App identity headers | TachiyomiSY `1462f2300`, Komikku fork `466583daac` | Missing | `X-App-Name: Anikku`, `X-App-Version` | Compile |
| Reserved extra headers | TachiyomiSY #1711 | Any header accepted | Client and `X-Sync-` headers refused, by name only | Unit |
| Credentials in synced settings | Brief §19 (Komikku syncs private keys by default) | Private keys synced when "private settings" was on (the default) | Never synced either way; manual backups unchanged | Unit |
| Worker result | Komikku fork `SyncDataJob` | Failures reported as success | Failure, bounded retry for automatic runs | Compile |
| Triggered one-off syncs | Komikku fork | Dropped while a periodic interval was set (same unique name, KEEP) | Own name; force requests queued behind a run; a lock prevents overlap | Compile |
| Google Drive file lookup | Komikku fork `7b837d3752` | Searched by a MIME type the upload never had: never found, a new file per sync | By name, newest file, listing errors stop the sync | Compile |
| Google Drive concurrent writes | Brief §14 | Last writer wins | Upload refused if the file's version changed since download | Compile |
| WebDAV writes | Brief §15 | Unreadable remote overwritten; create unguarded; 412 counted as done | Left alone; `If-None-Match: *`; 412 fails and retries | Compile |
| Tracker unlinks, known fields | SyncYomi 1.9 | Done earlier (`1ea406c01d`) | Unchanged | Unit |
| Parts, 413, resume | TachiyomiSY #1706/#1710 | Done earlier | Unchanged; settings now ride part 0 as a delta | Unit (earlier) |

## Settings parity with Komikku

Compared against `xkana-shii/komikku` at `eae2cc854d`, file by file: `SettingsDataScreen`, `SyncSettingsSelector`,
`SyncTriggerOptionsScreen`, `SyncPreferences`, `SyncSettings`, `SyncDataJob`, `BaseActivity`.

| Setting or behavior | Komikku | Anikku before | Anikku now | Checked |
|---|---|---|---|---|
| Sync service list (Off, SyncYomi, Drive, WebDAV) | Same | Same | Unchanged | Compile |
| Host, API key, scan button | Host, key, scan | Same | Scan button left out on TV (no camera) | Compile; TV run not done |
| Extra headers toggle and value | Under SyncYomi | Under SyncYomi (v2 section) | Unchanged | Unit (`SyncYomiHeadersTest`) |
| Choose what to sync | Same entries, plus source categories | Same entries, seasons instead | Unchanged; source categories do not exist in Anikku | Compile |
| Private settings row | Same label as backup | Same label | Says credentials are never synced; the sync code excludes tracker tokens, passwords, webhook URLs and sync headers under either setting | Compile |
| Pinned sources sync | Switch on the sync screen, shown with app settings and v2 | Checkbox on the choose-what-to-sync list | Switch on the sync screen with the same condition; the checkbox is removed | Compile; `SyncedSettingsTest` |
| Sync now and trigger options | Same | Same | Unchanged | Compile |
| Force full sync | Shown with library entries | Always shown, enabled after v2 confirmation | Also hidden without library entries; start toast added | Compile |
| Force push | Shown with entries and chapters | Always shown, enabled after v2 confirmation | Hidden without entries and episodes; start toast added | Compile |
| Automatic interval list and last sync | Same | Same | Unchanged | Compile |
| Show syncing progress banner | Shown | Shown | Unchanged | Compile |
| Leaving SyncYomi clears queued history deletions | Done in the screen | Not applicable: Anikku keeps no such queue (no table found) | Unchanged | Search only |
| Theme after sync or restore | Activity recreated on theme or amoled change | Applied only on next launch | Activity recreated on the same change | Compile; device run not done |
| Scheduled runs and connection | Constrained to a network, exponential backoff | Checked in code; retried at once offline | Constrained, backoff added | Compile; sync unit suite passes (83 run, 19 live skipped); device run not done |
| Stop of a running sync | Cancels by tag without blocking | Blocks the main thread on a work query | Unchanged | Not changed |
| Delayed sync after a force-stop | Same one-time policy (KEEP) for ordinary runs | Same | Unchanged; Komikku does not handle it better | Live run recorded above |

Not fixed in this phase: `SyncDataJob.stop` (last but one row) still blocks the main thread on a work query, which
Komikku has replaced with a non-blocking cancel. It cancels queued work too, so it needs its own change.

## Accepted limits

- The first sync after this update adopts the server's settings before uploading any (TachiyomiSY behavior). A
  setting changed on a device and never synced before the update is replaced by the server's value.
- Credentials already uploaded by an older version stay on the server; the server has no setting deletion.
  They are no longer restored.
- Drive's check narrows the overwrite window to the time between the check and the upload; Drive offers no
  conditional write. Two devices creating the file at the same moment leave two files; the newest is used.
- WebDAV servers without ETags still get unconditional writes.
- With Drive, WebDAV or protocol v1, an entry moved out of every category on another device is no longer moved
  out here (the price of not clearing categories a device simply did not sync).

## Device checks

- Phone (emulator-5556) and TV (emulator-5554, AOSP TV) against an isolated SyncYomi 1.9.1 release; the test
  server was not the production one.
- Theme: the phone's Light and Dark switch applied without a restart. Sync-driven and restore-driven theme changes
  on the TV were not re-run in this pass.
- TV D-pad: Settings, Appearance and Data and storage are reachable. On Data and storage, focus starts on the
  app-bar back arrow and takes one or two extra presses to reach the content. Not confirmed as a regression.
- Not run in this pass: API key entry on the TV without the scan button, selective sync, the force full and force
  push conditions on the TV, and cancelling an active sync on a device.
- `assemblePreview` passes. `spotlessCheck` passes. `eu.kanade.tachiyomi.data.sync.*` unit tests pass.

## Still open

1. A run against an older server release.
2. Live WebDAV and Google Drive runs; needs a test server and an isolated Google account.
3. Saved-search tombstones carry no time, so a newer recreation elsewhere can still be deleted.
4. Theme refresh after a sync or restore on the TV, and the remaining TV checks listed under Device checks.
5. `SyncDataJob.stop` now queries WorkManager off the UI thread, but Komikku's `cancelAllWorkByTag` also cancels
   queued requests. Anikku keeps them queued. Not yet verified on a device.
6. Large-library profiling (40,000 entries) and a no-change sync measurement.
7. Instrumented test of a sync answer with only category deletions against a real database.
