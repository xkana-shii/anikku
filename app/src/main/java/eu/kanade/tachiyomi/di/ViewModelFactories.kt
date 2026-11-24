package eu.kanade.tachiyomi.di

import eu.kanade.presentation.manga.EpisodeOptionsDialogViewModel
import eu.kanade.presentation.more.settings.screen.player.editor.PlayerSettingsEditorViewModel
import eu.kanade.presentation.more.settings.screen.player.editor.codeeditor.CodeEditViewModel
import eu.kanade.tachiyomi.ui.browse.extension.details.ExtensionDetailsViewModel
import eu.kanade.tachiyomi.ui.browse.migration.manga.MigrateMangaViewModel
import eu.kanade.tachiyomi.ui.browse.migration.search.MigrateSearchViewModel
import eu.kanade.tachiyomi.ui.browse.migration.season.MigrateSeasonSelectViewModel
import eu.kanade.tachiyomi.ui.browse.source.SourcesViewModel
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceViewModel
import eu.kanade.tachiyomi.ui.browse.source.feed.SourceFeedViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchViewModel
import eu.kanade.tachiyomi.ui.deeplink.DeepLinkViewModel
import eu.kanade.tachiyomi.ui.download.DownloadQueueViewModel
import eu.kanade.tachiyomi.ui.manga.MangaCoverViewModel
import eu.kanade.tachiyomi.ui.manga.MangaViewModel
import eu.kanade.tachiyomi.ui.manga.notes.MangaNotesScreen
import eu.kanade.tachiyomi.ui.manga.track.TrackInfoDialogHomeScreen
import eu.kanade.tachiyomi.ui.manga.track.TrackerBatchRemoveScreen
import eu.kanade.tachiyomi.ui.manga.track.TrackerRemoveScreen
import eu.kanade.tachiyomi.ui.manga.track.TrackerSearchScreen
import eu.kanade.tachiyomi.ui.webview.WebViewViewModel
import exh.recs.BrowseRecommendsViewModel
import exh.recs.RecommendsViewModel
import exh.ui.smartsearch.SmartSearchViewModel
import mihon.feature.migration.list.MigrationListViewModel

// ANK -->
/** Assisted factories for ViewModels that take screen arguments. Use them through [assistedViewModel]. */
interface ViewModelFactories {
    val browseRecommendsViewModelFactory: BrowseRecommendsViewModel.Factory
    val browseSourceViewModelFactory: BrowseSourceViewModel.Factory
    val codeEditViewModelFactory: CodeEditViewModel.Factory
    val deepLinkViewModelFactory: DeepLinkViewModel.Factory
    val downloadQueueViewModelFactory: DownloadQueueViewModel.Factory
    val episodeOptionsDialogViewModelFactory: EpisodeOptionsDialogViewModel.Factory
    val extensionDetailsViewModelFactory: ExtensionDetailsViewModel.Factory
    val globalSearchViewModelFactory: GlobalSearchViewModel.Factory
    val mangaCoverViewModelFactory: MangaCoverViewModel.Factory
    val mangaNotesModelFactory: MangaNotesScreen.Model.Factory
    val mangaViewModelFactory: MangaViewModel.Factory
    val migrateMangaViewModelFactory: MigrateMangaViewModel.Factory
    val migrateSearchViewModelFactory: MigrateSearchViewModel.Factory
    val migrateSeasonSelectViewModelFactory: MigrateSeasonSelectViewModel.Factory
    val migrationListViewModelFactory: MigrationListViewModel.Factory
    val playerSettingsEditorViewModelFactory: PlayerSettingsEditorViewModel.Factory
    val recommendsViewModelFactory: RecommendsViewModel.Factory
    val smartSearchViewModelFactory: SmartSearchViewModel.Factory
    val sourceFeedViewModelFactory: SourceFeedViewModel.Factory
    val sourcesViewModelFactory: SourcesViewModel.Factory
    val trackInfoDialogHomeModelFactory: TrackInfoDialogHomeScreen.Model.Factory
    val trackerBatchRemoveModelFactory: TrackerBatchRemoveScreen.Model.Factory
    val trackerRemoveModelFactory: TrackerRemoveScreen.Model.Factory
    val trackerSearchModelFactory: TrackerSearchScreen.Model.Factory
    val webViewViewModelFactory: WebViewViewModel.Factory
}
// ANK <--
