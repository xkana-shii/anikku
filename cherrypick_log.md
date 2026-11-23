# Upstream cherry-pick log

Tracks upstream changes evaluated for Anikku. An entry is only marked as integrated after comparing the
actual code on the current branch, never from a matching commit title.

**Statuses:** Already present · Equivalent · Ported · Adapted · Superseded · Not applicable ·
Pending prerequisite · Blocked · Needs verification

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
| mihonapp/mihon | #3000 | via komikku `bad1dd264d` | Fix install stuck at pending | Extension installer | Pending prerequisite | None | None | Not yet compared with Anikku | None |

## Database

| Upstream | PR | Commit | Title | Subsystem | Status | Local | Depends on | Notes | Tests |
|---|---|---|---|---|---|---|---|---|---|
| komikku-app/komikku | #1673 | `12883ac684` | Fix migrations failing on older databases | Migrations | Needs verification | None | None | Anikku's migration set differs (1, 2, 39-46), so applicability is unconfirmed | None |
