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
