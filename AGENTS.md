# Anikku – AI Agent Guide

Anikku is an Android anime/movie watcher (min SDK 26, target SDK 36, JVM 17 / Kotlin). Stack: Jetpack Compose + Material3, Navigation 3, SQLDelight, Metro DI. `applicationId`: `app.anikku`.

---

## Mandatory rules for AI agents

**Read before every change.** These rules override shortcuts (e.g. copying nearby `MR` imports or only running `compileDebugKotlin`).

### Git

| Rule | Required behavior |
|------|-------------------|
| Branch | Create a **feature branch** (`git checkout -b <type>/<short-description>`). |
| Commit | OK on a feature branch. **Never** commit/push to `master`/`main` unless explicitly asked. |

Before `git push`: confirm current branch is not `master`/`main` (`git branch --show-current`).

### Internationalization (strings)

| String kind | Module | Resource class | Base folder |
|-------------|--------|----------------|-------------|
| Anikku-only | `i18n-ank/` | **`AMR`** | `i18n-ank/src/commonMain/moko-resources/base/` |
| Mihon-only (frozen upstream) | `i18n/` | **`MR`** | `i18n/src/commonMain/moko-resources/base/` |
| TachiyomiSY-only (frozen upstream) | `i18n-sy/` | **`SYMR`** | `i18n-sy/src/commonMain/moko-resources/base/` |
| Aniyomi-only (frozen upstream) | `i18n-aniyomi/` | **`AYMR`** | `i18n-aniyomi/src/commonMain/moko-resources/base/` |
| Komikku-only (frozen upstream) | `i18n-kmk/` | **`KMR`** | `i18n-kmk/src/commonMain/moko-resources/base/` |
| Animiru-only (frozen upstream) | `i18n-animiru/` | **`AMMR`** | `i18n-animiru/src/commonMain/moko-resources/base/` |

**Rules:** Never add Anikku strings to `i18n/`, `i18n-sy/`, or other non-`i18n-ank/` modules. Never edit non-`base` locale files (Weblate owns translations). Inside `// ANK` blocks → use `AMR` + `i18n-ank`. **Self-check:** `git diff` must not add `<string>` or `<plurals>` under non-`base` locales in any `i18n*/src/`.

### Build verification (run in order, after every Kotlin/XML edit)

```bash
./gradlew spotlessApply    # fix formatting
./gradlew spotlessCheck    # must pass (CI gate)
./gradlew assembleDebug    # or :app:compileDebugKotlin for compile-only
```

Never skip `spotlessCheck`. If it fails, run `spotlessApply` and retry.

---

## Module layout

| Module | Purpose |
|--------|---------|
| `app/` | UI (`eu.kanade.*`, `exh/`, `mihon/`), DI, workers, build variants |
| `domain/` | Use cases in `…/interactor/`, models, repo interfaces |
| `data/` | SQLDelight DB, `*RepositoryImpl` |
| `core:common/` | Network (OkHttp), security, storage, shared utils |
| `core:archive/` | Archive reading |
| `core-metadata/` | Comic-info metadata parsing |
| `source-api/` / `source-local/` | Extension `Source` API + local source |
| `presentation-core/` | Shared Compose components |
| `presentation-widget/` | Home-screen Glance widget |
| `i18n/` | Mihon strings → `MR` (frozen upstream) |
| `i18n-ank/` | Anikku strings → `AMR` |
| `i18n-aniyomi/` | Aniyomi strings → `AYMR` (frozen upstream) |
| `i18n-kmk/` | Komikku strings → `KMR` (frozen upstream) |
| `i18n-sy/` | TachiyomiSY strings → `SYMR` (frozen upstream) |
| `i18n-animiru/` | Animiru strings → `AMMR` (frozen upstream) |
| `flagkit/` | Country-flag drawables |

Dependency flow: `app` → `domain` → `source-api`; `data` implements `domain` repos.

Version catalogs: `gradle/libs.versions.toml`, `kotlinx.versions.toml`, `androidx.versions.toml`, `compose.versions.toml`, `sy.versions.toml`, `aniyomi.versions.toml`.

---

## Architecture

**DI** – Metro (compile-time, not Hilt or Injekt). Classes take their dependencies in the constructor with `@Inject`; app-wide singletons add `@SingleIn(AppScope::class)`. Interfaces and third-party types are bound with `@Binds`/`@Provides` in `di/DomainGraph.kt` and `di/InfrastructureBindings.kt`; `di/AppGraph.kt` is the graph, with accessors for code that has no injection point. Arguments known only at runtime go through an `@AssistedFactory` (e.g. `PlayerViewModel.Factory`, `BackupRestorer.Factory`). Classes Android creates (activities, workers, receivers, services) read `context.appGraph` or have an `inject(target)` member on `AppGraph`; top-level code and objects use `applicationGraph`; composables use `rememberGraph { … }`. Injekt survives only as the bridge extensions resolve through: `AppModule.kt` and the `*DomainModule.kt` bridges register instances owned by `AppGraph` (add a line there only when extensions need the type), plus `MigrationContext`; never add new `Injekt.get`/`injectLazy` calls.

**UI & navigation** – Navigation 3 behind a Voyager-shaped API in `eu.kanade.presentation.util.Navigator`: a `Screen` (or `NavScreen` object) is its own Navigation 3 key and must stay `java.io.Serializable`; `LocalNavigator.currentOrThrow.push/pop/replace`. Screens in `eu.kanade.tachiyomi.ui.*`, composables in `eu.kanade.presentation.*`. Each back-stack entry, tab and sheet owns a `ViewModelStore` that is cleared when it leaves the stack. Screen state lives in AndroidX ViewModels that extend `StateViewModel<State>` (`mutableState`, `state`); get one with `graphViewModel<VM>()` when it is contributed with `@ContributesIntoMap(AppScope::class)` + `@ClassKey`, or with `assistedViewModel { factory.create(args) }` when it takes screen arguments. Use `viewModelScope` for lifecycle-bound coroutines. `launchIO`/`withIOContext` (from `tachiyomi.core.common.util.lang`) run on **GlobalScope** — prefer `viewModelScope` when the work should be tied to the screen. Screen arguments live in the `Screen`'s serializable fields so they survive process death.

**Activities (not screens)** – `MainActivity` (shell), `PlayerActivity` + `PlayerViewModel`, `WebViewActivity`, `UnlockActivity`, OAuth login activities, `DeepLinkActivity`. Player: `PlayerActivity.newIntent(context, animeId, episodeId)`. Web: `WebViewScreen` or `WebViewActivity.newIntent(...)`.

**Domain / data** – One class per operation under `domain/…/interactor/` (verb names, no `*Interactor` suffix). Wire repos in `eu.kanade.domain.DomainModule.kt` (+ `KMKDomainModule`, `SYDomainModule`).

**Source API types** – `SAnime`/`SEpisode` are source-layer interfaces (`source-api`); `Anime`/`Episode` are domain models. Never use source types in domain or UI layers.

**Database** – SQLDelight in `data/src/main/sqldelight/tachiyomi/`. Schema change workflow: add `.sqm` migration → update `.sq` query → update `*RepositoryImpl` mapper → run `./gradlew :data:generateSqlDelightInterface`.

**Images** – Coil 3 (`coil3.*`). No Glide/Picasso.

**App preference migrations** – `app/src/main/java/mihon/core/migration/migrations/`, registered in `Migrations.kt`. The migrator runs every migration above the highest version an install applied (`last_migration_version`), up to the version code or the highest migration, whichever is greater. Number a new migration above every existing one (it may be ahead of the version code); a number at or below one already applied never runs.

---

## Anikku-specific

- Strings: always `AMR` + `i18n-ank/…/base/`. See i18n table above.
- Anikku code/DI: search `// ANK` (e.g. `ANKDomainModule`, `HideCategory`).
- Prefs: `eu.kanade.domain.*.service.*Preferences`.
- Fork markers to preserve: `// KMK`, `// AY`, `// SY`, `// EXH` (legacy — E-Hentai; prefer `// ANK` for new Anikku-only code).

**Extension compatibility (required):** every change to extensions, repos, sources or the source API must keep [yuzono/anime-extensions](https://github.com/yuzono/anime-extensions) and its published store [mojuru/anime-repo](https://github.com/mojuru/anime-repo) (`repo` branch) working, old and new:
- APKs: lib versions 12–17 (yuzono builds 14–16; the lib is the part of `versionName` before the last dot), `uses-feature tachiyomi.animeextension`, the label prefix `Aniyomi: `, and the meta-data `tachiyomi.animeextension.{class,factory,nsfw,torrent}`, plus the newer `aniyomix.{name,contentWarning,extensionLib,torrent}` keys when present (`contentWarning` 0 safe, 1 mixed, 2 NSFW).
- Source IDs never change: they come from the extension, and store indexes publish them as quoted int64 strings.
- Signatures: the store's signing key `cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905` (`ANIKKU_SIGNATURE`) and user-trusted fingerprints keep working; a repo's fingerprint is matched against the installed APK.
- Indexes: the legacy `index.min.json` + `repo.json`, a `repo.json` whose `index_v2` points to a store, and the v2 store in JSON or protobuf, gzipped or not, with the list inline or at `extensionListUrl`.
- Extension lib 17: a lib 17 extension may implement only `getAnimeEpisodeUpdate`/`getAnimeSeasonUpdate` and the suspend catalogue calls, so the app calls sources through `getMangaDetails`/`getChapterList`/`getSeasons` (`source/Source.kt`) and, for stored entries, `getRemoteDetails`/`getRemoteEpisodes`/`getRemoteSeasons`/`toSourceEpisode` (`SourceMemos.kt`), never the separate calls directly. Their defaults in `AnimeSource` fall back to the separate calls older extensions implement. Memos (`SAnime.memo`, `SEpisode.memo`, `Hoster.memo`, `Video.memo`) are stored in `anime_memos`/`episode_memos`, outside the entry and episode rows, and go into backups at Aniyomi's proto numbers (112, 13). Keep the lib 16 `Video`/`Hoster` constructors and copies, `mihon.core.common.extensions.JsonObjectKt` and the non-abstract request/parse helpers of `AnimeHttpSource`; `ExtensionLib17CompatTest` checks them.
- Extension API: yuzono's `keiyoushi.source.AniSource` base runs on both Anikku and Animiru. Keep every member it calls or overrides, including the `@AnikkuOnly` related-anime API (`getRelatedAnimeList*`, `fetchRelatedAnimeList`, `supportsRelatedAnimes`, ...), seasons (`getSeasonList`, `seasonListRequest/Parse`), hosters and both `Video` constructors. Seek thumbnails (`getVideoThumbnails`, `getImageTile`, `ThumbnailInfo`/`TileInfo`) and the HTTP server (`createHttpServer`, `HttpServer` over the app's `fi.iki.elonen` NanoHTTPD, `HttpServer.PLACEHOLDER_URL`) are lib 17 API and must keep their signatures: once `createHttpServer` exists yuzono hands its streams to the app's server, so `HttpServerService`, the player, downloader and external player must keep starting it, and R8 must keep `fi.iki.elonen.**`. Other `@AnimiruOnly` types (`AnimeRelation`, `SAnime*Update`, `getHomeUrl`, `createHttpServer`) are optional: yuzono detects them by reflection and falls back. Adding them is fine, but older extensions that lack them must still load.
- Tests: `domain/src/test/.../ExtensionRepoServiceTest.kt` reads small synthetic stores written in the test (quoted int64 ids and versionCodes, content warnings, torrents, the signing key, a mirror that moved), and `app/src/test/.../animesource/ExtensionLibContractTest.kt` pins the API members; keep both passing offline. `ExtensionStoreLiveTest` checks the published Yuzono/Mojuru indexes and runs only with `ANIKKU_LIVE_TESTS=true`; it downloads them into a JUnit `@TempDir` and asserts properties, never catalog sizes.
- **Never commit third-party catalogs, extension APKs or generated external test data** (copied `index*.json`/`index*.pb`/`repo.json`, extension or app APKs, downloaded responses, generated audit reports such as `docs/modernization/patch_evidence.tsv`). Offline tests build minimal synthetic data inline; tests that need the real thing are opt-in live tests that download into temporary directories.

**New Anikku feature workflow:**
1. Domain interactor in `domain/…/interactor/MyFeature.kt`
2. Annotate it `@Inject` (no manual registration); bind any new repository interface in `DomainGraph.kt`
3. `StateViewModel` (`@ContributesIntoMap` + `@ClassKey`, or an assisted factory) + `Screen` under `app/…/ui/`
4. Strings in `i18n-ank/src/commonMain/moko-resources/base/strings.xml` using `AMR`

Reference: `domain/src/main/java/tachiyomi/domain/category/interactor/HideCategory.kt`; `app/…/presentation/more/settings/screen/advanced/ClearDatabaseScreen.kt` for a graph ViewModel.

---

## Build & CI

Build types: `debug`, `release`, `releaseTest`, `foss`, `preview` (CI default), `benchmark`.

Gradle `-P` flags:

| Flag | Effect |
|------|--------|
| `enable-updater` | In-app update checker |
| `disable-code-shrink` | Skip R8 minification |
| `include-dependency-info` | Dependency metadata in APK |

Use `assembleDebug` for local verification; `assemblePreview` for CI-equivalent output.

```bash
./gradlew assemblePreview                                        # main CI/dev APK
./gradlew assemblePreview -Penable-updater                       # full CI build
./gradlew testReleaseUnitTest                                    # CI unit tests
./gradlew installDebug                                           # device install
./gradlew :data:generateSqlDelightInterface                      # after .sq/.sqm changes
```

---

## Conventions

- **Logging** – `xLogE()` / `xLog()` from `exh.log` for Anikku code; `logcat { }` from `tachiyomi.core.common.util.system` for Mihon code.
- **Formatting** – Spotless + ktlint. Always run `spotlessApply` then `spotlessCheck`.
- **Fork edits** – New Anikku features inside `// ANK` islands; keep upstream `// SY` / `// EXH` blocks intact when merging.

---

## Key files

- `App.kt` – creates the Metro `AppGraph`, the Injekt bridge for extensions, logging setup
- `MainActivity.kt` – navigation host (Navigation 3 `NavDisplay`)
- `app/src/main/java/eu/kanade/tachiyomi/di/AppGraph.kt` – the Metro graph; `DomainGraph.kt`/`InfrastructureBindings.kt` – bindings
- `app/src/main/java/eu/kanade/tachiyomi/di/AppModule.kt` – Injekt bridge for extensions only

---

## Tests

Unit tests: `domain/src/test/`, `app/src/test/`. Framework: JUnit 5 + Kotest + Mockk. No broad UI test suite.

---

## Cursor Cloud specific instructions

### Environment

Android SDK installed into `/opt/android-sdk`. JDK 21 pre-installed (compiles to JVM target 17). Export before running Gradle in a fresh shell:

```bash
export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
```

### Gotchas

- First Gradle build downloads ~1 GB of dependencies; subsequent builds use cache.
- `local.properties` is `.gitignore`d — recreate if missing.
- No emulator/device on Cloud VM; use `assembleDebug` for verification.
- There is no telemetry: Firebase was removed, so no `google-services.json` is needed.
- OOM: kill daemon with `./gradlew --stop`.
