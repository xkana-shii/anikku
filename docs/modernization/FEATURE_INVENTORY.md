# Anikku feature inventory

The baseline of behavior that must survive the modernization, taken at `08f53d49ae` plus the Phase 2 fixes.
Update a row's location in the same commit that moves the code. Run the checker after every batch:

```powershell
python docs/modernization/tools/check_inventory.py
```

The checker fails if a listed file, symbol or test no longer exists. It proves a capability still has an
implementation location, not that the behavior is correct. **Tests** lists automated coverage, and `Device`
means the behavior can only be confirmed on real hardware.

**Path aliases:** `~/` = `app/src/main/java/eu/kanade/tachiyomi/` · `p/` = `app/src/main/java/eu/kanade/presentation/` ·
`d/` = `app/src/main/java/eu/kanade/domain/` · `a/` = `app/src/main/java/` · `dm/` = `domain/src/main/java/tachiyomi/domain/` ·
`dt/` = `data/src/main/java/tachiyomi/data/` · `sql/` = `data/src/main/sqldelight/tachiyomi/` ·
`net/` = `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/` · `src/` = `source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/`

## Player

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| P01 | TV D-pad control | Remote keys map to player actions without leaving the player | `~/ui/player/TvRemoteAction.kt` | `fun tvRemoteAction` | TvRemoteActionTest, Device |
| P02 | TV key consumption | A consumed key-down also consumes its key-up | `~/ui/player/TvRemoteAction.kt` | `fun shouldConsumeTvKeyUp` | TvRemoteActionTest |
| P03 | TV seek bar | D-pad seeks in steps that grow on key repeat | `~/ui/player/controls/components/SeekBar.kt` | `fun tvSeekStepSeconds` | SeekBarTvInputTest |
| P04 | Bounded seek | Seeks clamp inside the episode | `~/ui/player/PlayerSeekTarget.kt` | `boundedSeekTarget` | PlayerSeekTargetTest |
| P05 | Hardware and keyboard keys | Key events reach player actions | `~/ui/player/PlayerActivity.kt` | `override fun onKeyDown` | Device |
| P06 | Media session | System media controls play, pause, close and change episode; title, anime and duration on the lock screen | `~/ui/player/PlayerMediaHolder.kt` | `fun setupMediaSession` | Device |
| P07 | Touch gestures | Tap, seek, brightness and volume gestures | `~/ui/player/controls/GestureHandler.kt` | `fun GestureHandler` | Device |
| P08 | Double-tap seek | Left, center and right double-tap actions | `~/ui/player/PlayerViewModel.kt` | `fun handleLeftDoubleTap` | Device |
| P09 | Hold to fast-forward | Holding plays at the configured speed, release restores it | `~/ui/player/settings/PlayerPreferences.kt` | `fun holdSpeedForward` | Device |
| P10 | Speed presets | User-defined playback speeds | `~/ui/player/settings/PlayerPreferences.kt` | `speedPresets` | Device |
| P11 | MPV user files | Config, scripts, options, shaders and fonts are copied safely | `a/animiru/feature/mpvfiles/MpvConfig.kt` | `MpvConfig` | Device |
| P12 | Script options | `script-opts` are loaded by MPV | `a/animiru/feature/mpvfiles/MpvConfig.kt` | `script-opts` | Device |
| P13 | Shaders | User shaders are available to MPV | `a/animiru/feature/mpvfiles/MpvConfig.kt` | `"shaders"` | Device |
| P14 | Custom fonts | Subtitle fonts are loaded and selectable | `~/ui/player/PlayerViewModel.kt` | `fun fetchFonts` | Device |
| P15 | Custom buttons | Lua-backed buttons load independently of episode start | `~/ui/player/PlayerViewModel.kt` | `fun setCustomButtons` | Device |
| P16 | Lua invocation | Scripts can call back into the player UI | `~/ui/player/PlayerViewModel.kt` | `fun handleLuaInvocation` | Device |
| P17 | Subtitle customization | Colors and styling apply live | `~/ui/player/controls/components/panels/SubtitleSettingsColorsCard.kt` | `SubtitleSettingsColorsCard` | Device |
| P18 | External subtitles | Subtitle files and extension tracks can be added | `~/ui/player/PlayerViewModel.kt` | `fun addSubtitle` | Device |
| P19 | External audio | Audio tracks can be added | `~/ui/player/PlayerViewModel.kt` | `fun addAudio` | Device |
| P20 | Audio selection | Track choice persists through loading | `~/ui/player/PlayerViewModel.kt` | `fun selectAudio` | Device |
| P21 | Subtitle selection | Primary and secondary tracks | `~/ui/player/PlayerViewModel.kt` | `fun selectSub` | Device |
| P22 | Hardware decoding | Decoder mode is configurable | `~/ui/player/settings/DecoderPreferences.kt` | `class DecoderPreferences` | Device |
| P23 | Aspect ratio | Fit, crop and stretch through `panscan` | `~/ui/player/PlayerViewModel.kt` | `fun changeVideoAspect` | Device |
| P24 | Orientation | Configured orientation and rotation cycling | `~/ui/player/PlayerActivity.kt` | `fun setupPlayerOrientation` | Device |
| P25 | Brightness | Gesture and slider control | `~/ui/player/PlayerViewModel.kt` | `fun changeBrightnessTo` | Device |
| P26 | Volume | Gesture, slider and MPV boost | `~/ui/player/PlayerViewModel.kt` | `fun changeMPVVolumeTo` | Device |
| P27 | Picture-in-Picture | Enter, control and leave PiP | `~/ui/player/PlayerActivity.kt` | `fun createPipParams` | Device |
| P28 | Casting | Cast session, progress and resume | `~/ui/player/CastManager.kt` | `class CastManager` | Device |
| P29 | External players | Launch and read back position | `~/ui/player/ExternalIntents.kt` | `class ExternalIntents` | Device |
| P30 | Hoster loading | Hosters load off the main thread | `~/ui/player/loader/HosterLoader.kt` | `HosterLoader` | Device |
| P31 | Hoster and quality selection | User can switch hoster and video | `~/ui/player/PlayerViewModel.kt` | `fun onHosterClicked` | Device |
| P32 | Video fallback | Failed videos fall back to the next candidate | `~/ui/player/PlayerViewModel.kt` | `fun retryPendingVideoFallback` | Device |
| P33 | Best video choice | Preferred quality is selected automatically | `~/ui/player/PlayerViewModel.kt` | `fun loadBestVideo` | Device |
| P34 | Intro skip | AniSkip and manual skip length | `~/ui/player/PlayerViewModel.kt` | `fun onSkipIntro` | Device |
| P35 | Auto-play | Next episode starts when enabled | `~/ui/player/PlayerViewModel.kt` | `fun setAutoPlay` | Device |
| P36 | Episode navigation | Next, previous and list dialog | `~/ui/player/PlayerViewModel.kt` | `fun changeEpisode` | Device |
| P37 | Chapter navigation | MPV chapters and timestamps | `~/ui/player/PlayerMediaHolder.kt` | `fun setupChapters` | Device |
| P38 | Torrent playback | Torrent links stream through the local server | `~/ui/player/PlayerMediaHolder.kt` | `fun torrentLinkHandler` | Device |
| P39 | Extension MPV and FFmpeg args | Video-specific arguments reach the engines | `src/animesource/model/Video.kt` | `mpvArgs` | Device |
| P40 | Screenshots | Save, share or set as cover | `~/ui/player/PlayerViewModel.kt` | `fun takeScreenshot` | Device |
| P41 | Discord RPC | Presence follows playback | `~/ui/player/PlayerMediaHolder.kt` | `fun updateDiscordRPC` | Device |
| P42 | Watch history | History is written for watched episodes | `~/ui/player/PlayerViewModel.kt` | `fun saveEpisodeHistory` | Device |
| P43 | Watch progress | Position and seen state persist | `~/ui/player/PlayerViewModel.kt` | `fun saveEpisodeProgress` | Device |
| P44 | Rewatch prompt | Completing a finished entry can start a rewatch | `~/ui/player/PlayerViewModel.kt` | `fun maybePromptRereadOnEpisodeComplete` | StartRewatchTest, AutoRereadLogicTest |
| P45 | Tracker progress | Completion updates trackers | `~/ui/player/PlayerViewModel.kt` | `fun updateTrackEpisodeSeen` | TrackerProgressSyncTest |
| P46 | Delete after watching | Seen downloads are removed as configured | `~/ui/player/PlayerViewModel.kt` | `fun deleteEpisodeIfNeeded` | Device |
| P47 | Download next | Upcoming episodes download as configured | `~/ui/player/PlayerViewModel.kt` | `fun downloadNextEpisodes` | Device |
| P48 | Bookmark and filler marks | Toggle from the player | `~/ui/player/PlayerViewModel.kt` | `fun fillermarkEpisode` | Device |
| P49 | Control lock | Locked controls ignore gestures | `~/ui/player/PlayerViewModel.kt` | `fun lockControls` | Device |
| P50 | MPV view | Native surface and property handling | `~/ui/player/AniyomiMPVView.kt` | `AniyomiMPVView` | Device |
| P51 | MPV events | Property and file events update state | `~/ui/player/PlayerObserver.kt` | `PlayerObserver` | Device |
| P52 | Background playback | Playback outlives the player screen behind a media notification; reopening attaches to it, Close or a swipe while paused ends it | `~/ui/player/PlayerMediaHolder.kt` | `class PlayerMediaHolder` | PlayerLifecycleTest, Device |

### Player regression fixes

| ID | Commit | Behavior to preserve | Location | Symbol | Tests |
|---|---|---|---|---|---|
| PF01 | `1fd5688352` | Hold speed is configurable | `~/ui/player/controls/GestureHandler.kt` | `holdSpeedForward` | Device |
| PF02 | `4479da8f71` | Custom buttons load independently of episode initialization | `~/ui/player/PlayerViewModel.kt` | `fun setCustomButtons` | Device |
| PF03 | `80c01aba4b` | MPV file copies cannot race each other | `a/animiru/feature/mpvfiles/MpvConfig.kt` | `fun copyFiles` | Device |
| PF04 | `6261ab8166` | Player init waits for the copy job | `~/ui/player/PlayerMediaHolder.kt` | `fun writeMpvConfig` | Device |
| PF05 | `80369e8934` | User files are not deleted while MPV may be alive | `a/animiru/feature/mpvfiles/MpvConfig.kt` | `fun copyUserFiles` | Device |
| PF06 | `c97002bbb1` | Copy failures cannot crash the app | `a/animiru/feature/mpvfiles/MpvConfig.kt` | `CoroutineExceptionHandler` | Device |
| PF07 | `35f65db951` | Creating a script works when its directory is missing | `p/more/settings/screen/player/editor/codeeditor/CodeEditScreen.kt` | `CodeEdit` | Device |
| PF08 | `172eef604d` | Track state does not leak into the next episode | `~/ui/player/PlayerViewModel.kt` | `fun clearLoadedTrackStates` | Device |
| PF09 | `d7966df3bc` | Episode loading is released when no external track is pending | `~/ui/player/PlayerViewModel.kt` | `fun onTracksLoaded` | Device |
| PF10 | `66812d6934` | Loading state prevents a double pause or unpause | `~/ui/player/PlayerViewModel.kt` | `fun updateIsLoadingEpisode` | Device |
| PF11 | `79df0dfedd` | Extensions can set MPV and FFmpeg args | `~/ui/player/PlayerMediaHolder.kt` | `fun formatMpvOptions` | MpvOptionsFormatTest |
| PF12 | `1777eccb54` | Hosters and videos load on the IO context | `~/ui/player/PlayerViewModel.kt` | `fun loadHosters` | Device |
| PF13 | `d46efea5b6` | The player holder initializes every property before its init block uses it | `~/ui/player/PlayerMediaHolder.kt` | `fun onAudioFocusChange` | PlayerLifecycleTest |
| PF14 | `bb11529ef0` | Dismissing the notification or its Close action ends playback; a late service instance cannot close newer playback | `~/ui/player/PlayerBackgroundService.kt` | `dismissReceiver` | PlayerLifecycleTest, Device |
| PF15 | `f1076512dd` | Reopening with hardware decoding does not hang on the new surface | `~/ui/player/AniyomiMPVView.kt` | `fun surfaceDestroyed` | PlayerLifecycleTest, Device |
| PF16 | `1ea67a9c9d` | Episode, quality, position and tracks survive process death | `~/ui/player/PlayerMediaHolder.kt` | `fun saveState` | TrackRestoreTest, Device |
| PF17 | `1ea67a9c9d` | Back from a player that is its task's root opens the anime | `~/ui/player/PlayerActivity.kt` | `fun leavePlayer` | Device |

## Library and metadata

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| L01 | Library screen state | Categories, filters, sort and badges | `~/ui/library/LibraryViewModel.kt` | `class LibraryViewModel` | LibraryFlagsTest |
| L02 | Advanced search | Parsed search tokens | `dm/library/model/LibrarySearchToken.kt` | `LibrarySearchToken` | LibrarySearchParserTest |
| L03 | Library grouping | Group by category, source, status and tracker | `dm/library/model/LibraryGroup.kt` | `object LibraryGroup` | None |
| L04 | Sorting | All sort modes | `dm/library/model/LibrarySortMode.kt` | `LibrarySort` | LibraryFlagsTest |
| L05 | Seasons | Parent anime, season order and flags | `dm/manga/repository/MangaRepository.kt` | `parentId` | None |
| L06 | Merged anime | References and combined episodes | `dt/manga/MangaMergeRepositoryImpl.kt` | `class MangaMergeRepositoryImpl` | None |
| L07 | Custom metadata | User values override source values; stored in the entry's `custom_*` columns since schema 50 | `dt/manga/MangaRepositoryImpl.kt` | `override suspend fun updateCustomInfo` | CustomInfoRepositoryTest, CustomInfoJsonImportTest |
| L08 | Background artwork | Source background URL is stored | `dt/manga/MangaMapper.kt` | `backgroundUrl` | None |
| L09 | Filler marks | Stored, filtered and displayed | `p/manga/components/MangaChapterListItem.kt` | `fillermark` | None |
| L10 | Recommendations | Source and tracker recommendations | `a/exh/recs/RecommendsViewModel.kt` | `class RecommendsViewModel` | None |
| L11 | Smart search | Find an entry across sources | `a/exh/ui/smartsearch/SmartSearchScreen.kt` | `class SmartSearchScreen` | None |
| L12 | Duplicate detection | Non-blank titles find library matches | `dm/manga/interactor/GetDuplicateLibraryManga.kt` | `class GetDuplicateLibraryManga` | GetDuplicateLibraryMangaTest |
| L13 | Category visibility | Hidden categories | `dm/category/interactor/HideCategory.kt` | `class HideCategory` | None |
| L14 | Library update | Background update job | `~/data/library/LibraryUpdateJob.kt` | `class LibraryUpdateJob` | None |
| L15 | Fetch interval | Predicted release interval | `dm/manga/interactor/FetchInterval.kt` | `class FetchInterval` | FetchIntervalTest |
| L16 | Upcoming | Calendar of predicted releases | `a/mihon/feature/upcoming/UpcomingViewModel.kt` | `class UpcomingViewModel` | None |
| L17 | History | History list and removal | `~/ui/history/HistoryViewModel.kt` | `class HistoryViewModel` | None |
| L18 | Statistics | Library and watch statistics | `~/ui/stats/StatsViewModel.kt` | `class StatsViewModel` | None |
| L19 | Home-screen widgets | Updates grid widgets | `presentation-widget/src/main/java/tachiyomi/presentation/widget/UpdatesGridGlanceReceiver.kt` | `UpdatesGridGlanceReceiver` | None |
| L20 | Reset episode filters | Long press on the episode header restores the default filters | `~/ui/manga/MangaScreen.kt` | `onFilterLongClicked` | None |

## Browse and extensions

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| B01 | Global search | Bounded, cancellable search across sources | `~/ui/browse/source/globalsearch/SearchViewModel.kt` | `abstract class SearchViewModel` | SearchItemsTest |
| B02 | Feed tab | Global feeds and saved searches | `~/ui/browse/feed/FeedViewModel.kt` | `class FeedViewModel` | None |
| B03 | Source feed | Per-source feed | `~/ui/browse/source/feed/SourceFeedViewModel.kt` | `class SourceFeedViewModel` | None |
| B04 | Saved searches | Stored queries and filters | `d/source/interactor/GetExhSavedSearch.kt` | `class GetExhSavedSearch` | None |
| B05 | Bulk favorite | Multi-select add to library | `~/ui/browse/BulkFavoriteViewModel.kt` | `class BulkFavoriteViewModel` | None |
| B06 | Migration | Move entries between sources | `a/mihon/feature/migration/list/MigrationListViewModel.kt` | `class MigrationListViewModel` | None |
| B07 | TV browse focus | D-pad moves from listings to results | `~/ui/browse/source/browse/BrowseSourceScreen.kt` | `fun canRouteSourceListingToContent` | BrowseSourceTvFocusTest |
| B08 | TV listing return | Up from browse results returns to the listing last focused | `~/ui/browse/source/browse/BrowseSourceScreen.kt` | `focusRestorer(initialListingFocusRequester)` | Device |
| E01 | Extension manager | Available, installed and update state | `~/extension/ExtensionManager.kt` | `class ExtensionManager` | None |
| E02 | Extension loader | Shared and private loading | `~/extension/util/ExtensionLoader.kt` | `object ExtensionLoader` | None |
| E03 | Class loader | Child-first extension loading | `~/util/system/ChildFirstPathClassLoader.kt` | `ChildFirstPathClassLoader` | None |
| E04 | Install flow | Download, install and cancel | `~/extension/util/ExtensionInstaller.kt` | `class ExtensionInstaller` | InstallStepFlowTest, InstallerCancelTest, Device |
| E05 | Shizuku | Silent install through Shizuku | `~/extension/installer/ShizukuInstaller.kt` | `class ShizukuInstaller` | Device |
| E06 | Private install | App-private extensions | `~/extension/util/ExtensionLoader.kt` | `fun installPrivateExtensionFile` | Device |
| E07 | Extension trust | Trust and revoke | `d/extension/interactor/TrustExtension.kt` | `class TrustExtension` | None |
| E08 | Extension repositories | Add, list and remove | `dt/../../mihon/data/repository/ExtensionRepoRepositoryImpl.kt` | `class ExtensionRepoRepositoryImpl` | None |
| E09 | Add-repo deep link | Existing links add a repository | `~/ui/main/MainActivity.kt` | `add-repo` | Device |
| E10 | Hoster API | Sources expose hosters | `src/animesource/AnimeSource.kt` | `fun getHosterList` | None |
| E11 | Extension lib 17 | Combined calls, memos and the lib's runtime helpers next to lib 12-16 | `src/animesource/AnimeSource.kt` | `fun getAnimeEpisodeUpdate` | ExtensionLib17CompatTest, ExtensionLib17UtilTest, Device |
| E12 | Lazy hosters | Opened in turn when no other hoster has a video | `~/ui/player/loader/HosterLoader.kt` | `fun getBestVideo` | HosterLoaderLazyTest, Device |

## Downloads

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| D01 | Download manager | Queue, pause, resume and delete | `~/data/download/DownloadManager.kt` | `class DownloadManager` | None |
| D02 | Downloader | Parallel source downloads | `~/data/download/Downloader.kt` | `class Downloader(` | None |
| D03 | Worker lifecycle | Stops on network loss and owns its run | `~/data/download/DownloadJob.kt` | `fun doWork` | DownloadNetworkBlockTest, Device |
| D04 | Download cache | Indexed lookup of downloaded files | `~/data/download/DownloadCache.kt` | `class DownloadCache` | None |
| D05 | Download paths | Stable source, anime and episode names | `~/data/download/DownloadProvider.kt` | `class DownloadProvider` | None |
| D06 | FFmpeg and HLS | Streams are remuxed through FFmpeg | `~/data/download/Downloader.kt` | `FFmpegKit` | Device |
| D07 | Torrent downloads | Torrent videos download | `~/data/download/Downloader.kt` | `TorrentServer` | Device |
| D08 | External downloader | Hand off to another app | `dm/download/service/DownloadPreferences.kt` | `useExternalDownloader` | Device |

## Sync and backup

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| S01 | Sync manager | Selective sync through the backup format | `~/data/sync/SyncManager.kt` | `class SyncManager` | None |
| S02 | SyncYomi | ETag sync with `/api/sync/content` | `~/data/sync/service/SyncYomiSyncService.kt` | `class SyncYomiSyncService` | None |
| S03 | Google Drive | Sync through Drive | `~/data/sync/service/GoogleDriveSyncService.kt` | `class GoogleDriveSyncService` | None |
| S04 | WebDAV | Sync through WebDAV | `~/data/sync/service/WebDavSyncService.kt` | `class WebDavSyncService` | None |
| S05 | Sync job | Scheduled and manual sync | `~/data/sync/SyncDataJob.kt` | `class SyncDataJob` | None |
| S06 | Sync triggers | Episode, app start and resume triggers | `~/data/sync/models/SyncTriggerOptions.kt` | `class SyncTriggerOptions` | None |
| S07 | Sync settings | Section selection | `d/sync/SyncPreferences.kt` | `fun getSyncSettings` | None |
| S08 | Feed items | Feeds merge per record with tombstones on a SyncYomi server that lists `items` | `~/data/sync/syncyomi/FeedSyncItems.kt` | `object FeedSyncItems` | FeedSyncItemsTest, FeedSyncDeletionTest |
| S09 | Tracker unlinks | An unlinked tracker stays unlinked on a SyncYomi server that lists `tracker-unlinks` | `~/data/sync/service/SyncYomiSyncService.kt` | `fun listHeaders` | SyncYomiListHeadersTest, TrackSyncDeletionTest |
| S10 | Changed-only settings | A SyncYomi v2 sync uploads only settings changed since the last agreement | `~/data/sync/SyncedSettings.kt` | `fun settingsUpload` | SyncedSettingsTest |
| S11 | Credentials stay local | Private preference keys never travel in a sync | `~/data/sync/SyncPlans.kt` | `fun filterSyncableSourcePreferences` | SyncPlansTest |
| K01 | Backup creation | Selected sections are written | `~/data/backup/create/BackupCreator.kt` | `class BackupCreator` | BackupEntryFilterTest |
| K02 | Backup restore | Parallel, selective restore | `~/data/backup/restore/BackupRestorer.kt` | `class BackupRestorer` | None |
| K03 | Legacy backups | Older field layout still restores | `~/data/backup/models/Backup.kt` | `class LegacyBackup` | None |
| K04 | Anime backup fields | Seasons, background and fetch type | `~/data/backup/models/BackupManga.kt` | `seasonSourceOrder` | None |
| K05 | Episode backup fields | Position, duration, filler, summary and preview | `~/data/backup/models/BackupChapter.kt` | `totalSeconds` | None |
| K06 | Custom buttons backup | Buttons survive restore | `~/data/backup/models/BackupCustomButtons.kt` | `BackupCustomButtons` | None |
| K07 | Feed and saved search backup | Identities survive restore | `~/data/backup/models/BackupFeed.kt` | `class BackupFeed` | None |

## Network and trackers

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| N01 | HTTP client | Timeouts, cache, Brotli and redacted logs | `net/NetworkHelper.kt` | `class NetworkHelper` | HttpLogRedactionTest |
| N02 | DNS over HTTPS | Selectable providers | `net/DohProviders.kt` | `fun OkHttpClient.Builder.dohCloudflare` | None |
| N03 | Cloudflare bypass | WebView challenge resolves or fails cleanly | `net/interceptor/CloudflareInterceptor.kt` | `class CloudflareInterceptor` | Device |
| N04 | WebView screen | Browse with isolated source headers | `p/webview/WebViewScreenContent.kt` | `onRenderProcessGone` | WebViewHeadersTest, Device |
| T01 | Tracker manager | All trackers are registered | `~/data/track/TrackerManager.kt` | `class TrackerManager` | TrackerBatchTest |
| T02 | AniList | Tracking and relations | `~/data/track/anilist/Anilist.kt` | `class Anilist(` | AnilistRelationsTest |
| T03 | MyAnimeList | Tracking with partial dates | `~/data/track/myanimelist/MyAnimeList.kt` | `class MyAnimeList(` | MALDateTest |
| T04 | Kitsu | Tracking | `~/data/track/kitsu/Kitsu.kt` | `class Kitsu(` | None |
| T05 | Shikimori | Tracking | `~/data/track/shikimori/Shikimori.kt` | `class Shikimori(` | None |
| T06 | Simkl | Tracking and statuses | `~/data/track/simkl/Simkl.kt` | `class Simkl(` | SimklStatusTest |
| T07 | Bangumi | Tracking | `~/data/track/bangumi/Bangumi.kt` | `class Bangumi(` | None |
| T08 | Jellyfin | Enhanced tracking | `~/data/track/jellyfin/Jellyfin.kt` | `class Jellyfin(` | None |
| T09 | Rewatch mapping | Rewatch status per tracker | `d/track/interactor/StartRewatch.kt` | `fun startRewatch` | StartRewatchTest, RewatchStatusMappingTest |
| T10 | Tracker sheet | Tracker editing UI | `~/ui/manga/track/TrackInfoDialog.kt` | `TrackInfoDialog` | TrackerSheetPresentationTest |

## App and platform

| ID | Capability | Expected behavior | Location | Symbol | Tests |
|---|---|---|---|---|---|
| A01 | TV UI mode | TV layouts can be selected | `d/ui/model/TvUiMode.kt` | `enum class TvUiMode` | TvUiPolicyTest, TvUtilsTest |
| A02 | TV app bar focus | D-pad reaches app bar actions | `p/components/AppBar.kt` | `fun rememberTvAppBarContentFocusRequesters` | Device |
| A03 | TV media play key | Play key activates focused items | `p/util/TvMediaPlay.kt` | `fun Modifier.tvMediaPlayAction` | Device |
| A12 | Bottom bar swipe | Swiping the bottom bar moves to the next tab | `~/ui/home/HomeScreen.kt` | `fun Modifier.bottomBarSwipe` | None |
| A04 | Themes | App themes | `d/ui/model/AppTheme.kt` | `AppTheme` | None |
| A05 | Main app icon | Fixed launcher icon | `app/src/main/AndroidManifest.xml` | `MainActivity` | None |
| A06 | App updater | Checks and installs updates | `~/data/updater/AppUpdateChecker.kt` | `class AppUpdateChecker` | GetApplicationReleaseTest, AppUpdateProgressTest |
| A07 | Preference migrations | Versioned app migrations | `a/mihon/core/migration/Migrator.kt` | `object Migrator` | MigratorTest |
| A08 | Security settings | Lock and secure screen | `core/common/src/main/kotlin/eu/kanade/tachiyomi/core/security/SecurityPreferences.kt` | `class SecurityPreferences` | None |
| A09 | Webhooks | Download-finished notifications | `~/data/webhook/WebhookNotifier.kt` | `class WebhookNotifier` | None |
| A10 | Storage layout | Scripts, shaders and download folders | `dm/storage/service/StorageManager.kt` | `class StorageManager` | None |
| A11 | Database | Schema and migrations through version 47 | `sql/migrations/46.sqm` | `libraryView` | DatabaseMigrationTest |

## Listed in the brief but not implemented

| Capability | Finding |
|---|---|
| Video zoom and pan | No `video-zoom` or `video-pan` code exists. Only aspect-ratio `panscan` (P23) is implemented, so there is no zoom feature to preserve. |

## Baseline findings for later phases

| Phase | Finding |
|---|---|
| 4 | Released schema is version 47 (`46.sqm` is in `v0.2.4` through `v0.2.6`). This branch adds `47.sqm` to `49.sqm`, so the current schema is 50 and the **next migration file is `50.sqm`**. |
| 4 | Schemas 46 to 50 are snapshotted and verified by `DatabaseMigrationTest`. SQLDelight's verify task cannot run because migrations 3-38 do not exist, which no `app.anikku.kns` install can reach. |
| 4 | `46.sqm` left three views different from their `.sq` definitions; `47.sqm` rebuilds them. |
| 4 | Custom metadata moved from `edits.json` to `animes.custom_*` (`49.sqm`); `CustomInfoJsonImport` imports the file on the next start and keeps it as `edits.json.migrated`. |
| 5 | SyncYomi uses the v1 ETag flow only. There is no capability detection, cursor, tombstone or history deletion queue. |
| 5 | Anime lists use backup fields `501`-`506`, and `Backup.isLegacy` is `@Required` at `500`. Server handling of these fields must be confirmed before any v2 work. |
| 5 | `BackupCategory` has no stable cross-device UID, and sync has no automated tests. |
| 8 | Player logic is concentrated in `PlayerViewModel` (2793 lines) and `PlayerActivity` (1562 lines). |
| 15 | Most player, sync, download and extension behavior has no automated coverage and needs device validation. |
