# Phase 5: SyncYomi v2 for anime

Findings and plan for moving Anikku's sync from protocol v1 to v2. Verified against the server source at
syncyomi/syncyomi `d13f97e` (2026-11-23) and Komi-kun `74ab61d57` (2026-11-24), the primary client reference.

## What Anikku has today

- SyncYomi v1 only: the client uploads the whole backup and merges locally (`SyncManager`, ETag flow).
- The backup root writes anime at Aniyomi's fields `501`-`506` (`Backup.isLegacy` is `@Required` at `500`).
- Version triggers and `favorite_modified_at` exist; Phase 4 fixed the favorite stamp and nullable version checks.
- No category UID, no device id, no cursor, no tombstones, no history deletion queue, no sync tests.

## Server compatibility (verified, not assumed)

**The v2 server does not know anime.** It models only the manga root fields (`backup_manga = 1`,
`backup_categories = 2`, sources, preferences, extension stores, saved searches) and the tombstone list at
`11000`. Every root field it does not model, Anikku's `501`-`506` included, is stored as one opaque `extra` item
(`internal/backup/adapter.go`). Sent as today, the whole anime library would sync as a single last-writer-wins
blob: no per-entry merge, no tombstones, no history deletions.

**Anime entries are wire-compatible with the server's manga messages.** Field numbers match for every shared
field of `BackupManga` (1-9, 13, 16, 18, 100-111, 600, 602, 603, 800-805), `BackupChapter` (1-12),
`BackupHistory` and `BackupTracking`. The server keeps unknown fields inside each item's payload, so
anime-only fields survive a round trip:

| Message | Anime-only fields carried as unknown |
|---|---|
| `BackupManga` | `customCover` 10, `lastUpdate` 11, `lastInit` 12, `flags` 15, `categories` 17, `brokenHistory` 102, `backgroundUrl` 500, `parentId` 502, `id` 503, `seasonFlags` 504, `seasonNumber` 505, `seasonSourceOrder` 506, `fetchType` 507 |
| `BackupChapter` (episodes) | `fillermarkLegacy` 15, `totalSeconds` 16, `fillermark` 501, `summary` 502, `previewUrl` 503 |
| `BackupCategory` | `hidden` 900 |

`last_page_read` (6) carries the watched position in seconds; the server only compares it, so the meaning holds.

**Conflicts that must be fixed before v2:**

1. **Season links.** A season points at its parent with `parentId` 502, the parent's local database id
   (`id` 503). Ids differ between devices, and the server merges each entry on its own, so a merged response
   can pair a season with another device's id. Seasons need a device-independent link, the parent's source and
   URL, written in new fields and preferred over the id on restore.
2. **Category identity.** Anikku writes `updateInterval` at `BackupCategory` 3, where the server has `id`, and
   has no `uid` (602), `version` (601) or `last_modified_at` (603). The server keys categories by `uid` and
   deletes local categories missing from its list, so stable UIDs are a hard prerequisite.
3. **One library per account.** The server holds one library per account and v2 clients delete local
   categories absent from the response. Anikku must never share an account with a manga client; the settings
   must say so, and the client should refuse a server library whose payloads are manga from another app.

## Implementation (option A, chosen 2026-11-25)

| Piece | Where |
|---|---|
| Server layout mapping, markers, season links, classification of a server library, streamed gzip request | `data/sync/syncyomi/SyncYomiTransport.kt` |
| Capability probe, v2 merge, paged deletions, snapshot, v1 fallback | `data/sync/service/SyncYomiSyncService.kt` |
| Run order, commit after restore, force push, v1 migration, tombstones, pending links | `data/sync/SyncManager.kt`, `data/sync/SyncPlans.kt` |
| Queues, keys, triggers | `migrations/50.sqm`, `data/sync.sq` |
| Settings and confirmations | `presentation/more/settings/screen/data/SyncYomiV2Preferences.kt` |

**Verified against a real server.** syncyomi `d13f97e`, built locally and run on 127.0.0.1 only, with
`SyncYomiServerIntegrationTest` (run with `SYNCYOMI_TEST_URL` and `SYNCYOMI_TEST_KEYS`, skipped otherwise). Two
devices with different ids: every anime-only field (season data, episode duration, fillers, summaries, preview
and background images, fetch type, custom information and its inclusion marker) survives merge, delta, full
render and snapshot; seasons are re-linked to their parent; merged references survive; categories keep their
uid; a delta carries only changes and absence deletes nothing; an equal version goes to the newer change;
history deletions keep a later watch and reach the other device as timestamped tombstones; episode and
category tombstones; cleared custom information is cleared; a manga app's library is classified foreign; an
Anikku v1 library is found for the move; an old Anikku v1 upload does not change v2 entries. Running it found
one real incompatibility: Go omits zero values, which some Anikku models required (fixed).

**Limitations of the stock server:**

- Feeds and the library marker are stored in the server's one opaque item, which the last writer replaces.
  Feeds therefore sync last-writer-wins, and an old Anikku v1 client writing to the account removes the
  marker; entries keep their own markers, so detection does not depend on it.
- Custom buttons are not synced (as before).
- Deletions need a server with SyncYomi #335 (applied counts) for anything but episodes; older servers keep
  them queued. Action times need #340.
- All devices on an account need this version. Older versions keep syncing their own copy in the opaque item
  and do not see v2 changes.

## Options considered

Sync v2 can work two ways:

- **A. Client-side mapping, stock server (recommended).** For v2 only, Anikku writes its anime entries into
  `backup_manga` (1) and categories into `backup_categories` (2), keeps anime-only fields as extra fields, and
  adds a device-independent season link and category UIDs. Works with any SyncYomi server from 1.6 on, needs no
  server change, and matches how Komi-kun talks to the server. Backups on disk keep the Aniyomi layout.
- **B. Anime kinds on the server.** Add anime, episode and season item kinds to the server. Cleaner data on the
  server, but it changes server code (needs the owner's authorization) and every Anikku user's server.

## Plan (option A)

| Batch | Scope | References |
|---|---|---|
| 5.1 | Category UIDs, version and modified time in the database and backups; `updateInterval` moves off field 3 for sync payloads; season parent link by source and URL | Komi-kun #46 (`249ae243b`), server `BackupCategory` |
| 5.2 | v2 transport: capability probe, device id and name, cursor, gzip streamed upload of entries modified since the last push, full sync on first run, on request and daily | Komi-kun `5d0a67227`, #44 (`c58381c96`), server `docs/clients.md` |
| 5.3 | Applying responses: per-entry restore inside one transaction, explicit nullable fields, categories reconciled by UID, cursor committed only after the local apply succeeds | Komi-kun #42, #43, #45, #58, #60, #61, #62 |
| 5.4 | Deletions: chapter (episode) keys and category UIDs queued durably, explicit tombstones (`11000`) applied unless the local row is newer, history deletions with action time | Komi-kun #48, #106 (`63bc10b1b`), #107 (`4e274db8b`), unmerged #108-#110; server #335, #338, #340 |
| 5.5 | Repair and control: force-full sync, force-push repair for stale devices, selective sync per section, sync triggers that only write on real changes | Komi-kun #49 (`b0718fef5`), #53 (`a52730100`), #63 |
| 5.6 | Tests and device checks: protocol round trip against the server's codec expectations, two-device merge scenarios with seasons, history and deletions; a local server in Docker if available | Server `e2e`, Komi-kun sync tests |

Before 5.2, compare TachiyomiSY #1648 (the original v2 client) with Komi-kun's version and record which fixes
each has. Trigger changes deferred from Phase 4 (no stamps or versions for `is_syncing` writes, flags and
notes in the version, episode reads bumping only the episode version, restore writing the backup's favorite
time) land in 5.3 together with the merge code that depends on them.

## SyncYomi 1.8.1 follow-up (2026-12-04)

- Full sync in parts (SyncYomi #368): `SyncYomiParts` buckets entries by `crc32("<source>|<url>") % count`, the
  server's test vectors pinned in `SyncYomiPartsTest`. The count is the capabilities' `fullSync.parts`, raised so a
  part holds at most 400 entries. Every part carries the categories, part 0 the settings; every part sends the
  cursor held before the run and the smallest returned cursor is kept. A server that does not echo `X-Sync-Part`
  answered with the whole library and the run stops there. Servers without the feature get one request as before.
- Each merge request (a part or a whole delta) is retried up to three times on I/O errors and 5xx; 4xx is not retried.
- Komi-kun #118: merge, snapshot and deletions use the server's ten-minute budget; the capabilities probe and
  status events keep 30 s.
- Bounded runs (2026-12-04, after TachiyomiSY #1706): `SyncManager.syncInParts` reads only the entry list
  (`getAnimeSyncRefs`: id, source, URL, episode count), then builds, sends, decodes and restores one part at a time.
  A season whose parent is answered in a later part is linked through `sync_pending_links`. A `FullSyncRun`
  checkpoint (account, cursor before the run, count, next part, smallest cursor) is saved after every applied part;
  a run resumes for the same account and cursor within a day. HTTP 413 doubles the count and starts over (parts are
  idempotent); a delta answered with 413 switches to a run in parts. A missing `X-Sync-Part` echo fails the part
  (TachiyomiSY #1706). Cursor, full-sync state and the delta start (the run's start) are committed only at the end.
  Measured: 20,000 entries with 400,000 episodes encode to 16.5 MB whole and at most 367 KiB per part (50 parts).
- Shared request rules from TachiyomiSY #1706: no redirects (the API token would follow them), error bodies cut
  to 200 characters, the API key trimmed when sent.
- Server checks: an interrupted run resumed with the same baseline receives another device's change made in
  between, keeps every entry and keeps a cursor no newer than that change.
- TachiyomiSY #1708 taken: the safety-net full sync runs weekly instead of daily. #1709 was already equivalent
  (nothing is committed after a failed restore and a full sync is requested). #1707 (one retrying client) is
  covered for merges by the per-request retry; deletions stay queued on failure, so they need no retry.
- Google Drive and WebDAV (Komi-kun #43): the merge keeps the remote copy of every section this device does
  not sync (entries, categories, app and source settings, repositories, saved searches and feeds), and Drive
  always merges instead of overwriting when this device wrote last. Neither backend has a tombstone list;
  Komi-kun has none either, so deletions there stay last-writer-wins as before.
- Komi-kun #43's restore-side items (un-favouriting only on a newer favourite time, per-field track merge,
  episode version checks) still need comparing with `MangaRestorer` and are not yet verified.
- Run against a SyncYomi server with the parts feature (2026-12-04, a dedicated empty test account): 9 of 11
  `SyncYomiServerIntegrationTest` cases pass, the parts case included (30 entries uploaded in 4 parts, each
  returned once in its own part, the header echoed). The foreign-library and v1-move cases need the
  `manga-app` and `legacy` keys and were not run.
