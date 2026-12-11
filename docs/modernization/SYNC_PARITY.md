# Sync parity with the Komikku fork

Working matrix for the sync phase started 2026-12-11. Each row says what was compared, what Anikku has and how
it was checked. "Unit" means automated tests with fakes; "Live" means against a real stock server or account.
Nothing here is live-tested yet.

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
| Changed-only settings upload | TachiyomiSY `b51717edc` | Every setting with each delta; a stale device won | Per-key record of agreed settings; only changes sent on SyncYomi v2. Drive, WebDAV and v1 send all, as their merge needs | Unit (`SyncedSettingsTest`, 9 cases incl. stale device, concurrent keys, lost answer, edit during restore) |
| Edit made while an answer is restored | TachiyomiSY records it as agreed | n/a | Recorded as the server's value, so the edit is sent next | Unit |
| Clearing an entry's categories from an answer | TachiyomiSY `c66aa2299` | Cleared on every provider | Only on a v2 server with `keeps-unstated-lists` | Unit (gate) |
| Deletion-only answers | Brief §6 | Category, feed and saved-search deletions skipped when an answer had no episode or history deletions | Applied independently | Compile only |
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

## Still open

1. Live runs against stock SyncYomi 1.9.1 and an older release, two clients. Blocked: no Go here; a server
   release download needs permission.
2. Live WebDAV and Google Drive runs; needs a test server and an isolated Google account.
3. Saved-search tombstones carry no time, so a newer recreation elsewhere can still be deleted.
4. Settings sync UI: no toggle text explains that private settings no longer sync.
5. Large-library profiling (40,000 entries) and a no-change sync measurement.
6. Instrumented test of a sync answer with only category deletions against a real database.
