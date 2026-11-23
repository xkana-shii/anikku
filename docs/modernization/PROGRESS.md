# Anikku modernization progress

Working state for the multi-phase upstream integration. Update it with every batch so work can resume
from a fresh session. Per-commit upstream status lives in [`cherrypick_log.md`](../../cherrypick_log.md).

## Current state

- **Branch:** `feat/upstream-modernization`, created from `masters` at `08f53d49ae` (local only, not pushed)
- **Current phase:** 1, feature inventory and PR audit, before starting Phase 3
- **Last verified:** `spotlessCheck assemblePreview testReleaseUnitTest` passes at `9161c765ac` (app 60 tests, domain 65 tests, 0 failures)

## Baseline (2026-11-23)

| Item | Value |
|---|---|
| Development branch | `masters`, tracking `origin/master` at the same commit |
| Relation to `upstream/master` | 36 commits ahead, 0 behind |
| Repository | Shallow clone, 1454 commits visible |
| Kotlin files / tests | 1317 Kotlin files, 23 test files tracked |
| SQLDelight migrations | 10 files, highest is `46.sqm` |
| Voyager ScreenModel files | 53 |
| Files using Injekt | 246 |
| Key versions | Kotlin 2.4.20, AGP 8.13.2, Gradle 9.3.1, SQLDelight 2.2.1, OkHttp 5.3.2, Voyager 1.1.0-beta03 |
| Baseline compile | `:app:compileDebugKotlin` passes before any change |

### Reference heads

| Repository | Branch | Head | Date |
|---|---|---|---|
| animiruorg/Animiru | `animiru-new-main` | `cf60ead90` | 2026-11-18 |
| xkana-shii/komikku | `main` | `6786556cb4` | 2026-11-23 |
| komi-kun/komi-kun | `master` | `11e42e3d1` | 2026-11-23 |
| mihonapp/mihon | `main` | `f8e30a860` | 2026-11-22 |
| jobobby04/TachiyomiSY | `master` | `5c77cad30` | 2026-11-13 |
| aniyomiorg/aniyomi | `main` | `97414446b` | 2026-09-14 |
| komikku-app/komikku | `master` | `94fc13cd2` | 2026-11-24 |
| syncyomi/syncyomi | `develop` | `d13f97e` | 2026-11-23 |

Reference clones are blobless and live outside this repository.

## Phase status

| Phase | Subject | Status |
|---|---|---|
| 1 | Audit and inventory | In progress: baseline and log started, feature inventory and PR audit not done |
| 2.1 | Global search | Code done and unit tested, TV navigation not checked on a device |
| 2.2 | Other immediate fixes | Code done except Cloudflare concurrency (moved to Phase 12) and the per-tracker timezone audit (Phase 13). Install, WebView and download lifecycle paths still need a device |
| 3 | ViewModel, Metro, lifecycle, coroutines | Not started |
| 4 | Database and persistence | Not started |
| 5 | SyncYomi v2 | Not started |
| 6 | Extension management | Not started |
| 7 | Library and search performance | Not started |
| 8 | Player re-architecture | Not started |
| 9 | Player performance | Not started |
| 10 | Downloads | Not started |
| 11 | Backup and restore | Not started |
| 12 | Networking and Cloudflare | Not started |
| 13 | Trackers | Not started |
| 14 | UI, settings, dependencies | Not started |
| 15 | Validation and final report | Not started |

## Decisions

- Work stays on a local feature branch. Nothing is pushed without explicit authorization.
- Commits use the configured Git identity and carry no AI attribution.
- Sort ties in search are resolved centrally in `SearchItems.kt`, so subclasses with custom comparators
  cannot drop sources.

## Known limitations

- No Android device or emulator is attached, so device behavior and performance are unmeasured.
- `gh` is not installed. PR metadata has to come from merge commits or the web.
- About 47 GB is free on `C:`. Avoid full clones and repeated clean builds.
- Animiru `6c692db2a` and `4c1cd961e` are not reachable from any cloned Animiru branch.

## Testing notes

- JUnit 5 silently skips test methods that return a value. Use `runBlocking<Unit>` for expression-bodied tests.
- Avoid MockK in highly concurrent tests: its reflection lock stalled a 64-coroutine test.
