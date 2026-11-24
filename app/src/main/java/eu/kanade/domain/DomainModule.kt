package eu.kanade.domain

import eu.kanade.tachiyomi.di.AppGraph
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.custombuttons.repository.CustomButtonRepository
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.release.service.ReleaseService
import tachiyomi.domain.source.repository.SourceRepository
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.domain.updates.repository.UpdatesRepository
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addFactory
import uy.kohesive.injekt.api.addSingletonFactory

// ANK -->
class DomainModule(private val graph: AppGraph) : InjektModule {
    // ANK <--

    override fun InjektRegistrar.registerInjectables() {
        addSingletonFactory<CategoryRepository> { graph.categoryRepository }
        addFactory { graph.getCategories }
        addFactory { graph.resetCategoryFlags }
        addFactory { graph.setDisplayMode }
        addFactory { graph.setSortModeForCategory }
        addFactory { graph.createCategoryWithName }
        addFactory { graph.renameCategory }
        addFactory { graph.reorderCategory }
        addFactory { graph.updateCategory }
        addFactory { graph.deleteCategory }
        // KMK -->
        addFactory { graph.hideCategory }
        // KMK <--

        addSingletonFactory<MangaRepository> { graph.mangaRepository }
        addFactory { graph.getDuplicateLibraryManga }
        addFactory { graph.getFavorites }
        addFactory { graph.getLibraryManga }
        addFactory { graph.getMangaByUrlAndSourceId }
        addFactory { graph.getManga }
        addFactory { graph.getStructuredRelations }
        addFactory { graph.getNextChapters }
        addFactory { graph.getUpcomingManga }
        addFactory { graph.resetViewerFlags }
        addFactory { graph.setMangaChapterFlags }
        addFactory { graph.fetchInterval }
        addFactory { graph.setMangaDefaultChapterFlags }
        addFactory { graph.setAnimeViewerFlags }
        addFactory { graph.networkToLocalManga }
        addFactory { graph.updateManga }
        addFactory { graph.updateMangaNotes }
        addFactory { graph.setMangaCategories }
        addFactory { graph.getExcludedScanlators }
        addFactory { graph.setExcludedScanlators }
        addFactory { graph.migrateMangaUseCase }
        // AY -->
        addFactory { graph.getMangaWithChaptersAndSeasons }
        addFactory { graph.getAnimeSeasonsByParentId }
        addFactory { graph.setAnimeSeasonFlags }
        addFactory { graph.setAnimeDefaultSeasonFlags }
        addFactory { graph.shouldUpdateDbSeason }
        addFactory { graph.syncSeasonsWithSource }
        // <-- AY

        addSingletonFactory<ReleaseService> { graph.releaseService }
        addFactory { graph.getApplicationRelease }

        addSingletonFactory<TrackRepository> { graph.trackRepository }
        addFactory { graph.trackChapter }
        addFactory { graph.updateTracks }
        addSingletonFactory { graph.webhookNotifier }
        addFactory { graph.addTracks }
        addFactory { graph.refreshTracks }
        addFactory { graph.deleteTrack }
        addFactory { graph.getTracksPerManga }
        addFactory { graph.getTracks }
        addFactory { graph.insertTrack }
        addFactory { graph.syncChapterProgressWithTrack }

        addSingletonFactory<ChapterRepository> { graph.chapterRepository }
        addFactory { graph.getChapter }
        addFactory { graph.getChaptersByMangaId }
        addFactory { graph.getChapterByUrlAndMangaId }
        addFactory { graph.updateChapter }
        addFactory { graph.setReadStatus }
        addFactory { graph.shouldUpdateDbChapter }
        addFactory { graph.syncChaptersWithSource }
        addFactory { graph.getAvailableScanlators }
        addFactory { graph.filterChaptersForDownload }

        addSingletonFactory<HistoryRepository> { graph.historyRepository }
        addFactory { graph.getHistory }
        addFactory { graph.upsertHistory }
        addFactory { graph.removeHistory }
        addFactory { graph.getTotalReadDuration }

        addFactory { graph.deleteDownload }

        addFactory { graph.getExtensionsByType }
        addFactory { graph.getExtensionSources }
        addFactory { graph.getExtensionLanguages }

        addSingletonFactory<UpdatesRepository> { graph.updatesRepository }
        addFactory { graph.getUpdates }

        addSingletonFactory<SourceRepository> { graph.sourceRepository }
        addSingletonFactory<StubSourceRepository> { graph.stubSourceRepository }
        addFactory { graph.getEnabledSources }
        addFactory { graph.getLanguagesWithSources }
        addFactory { graph.getRemoteManga }
        addFactory { graph.getSourcesWithFavoriteCount }
        addFactory { graph.getSourcesWithNonLibraryManga }
        addFactory { graph.setMigrateSorting }
        addFactory { graph.toggleLanguage }
        addFactory { graph.toggleSource }
        addFactory { graph.toggleSourcePin }
        addFactory { graph.trustExtension }

        addSingletonFactory<ExtensionRepoRepository> { graph.extensionRepoRepository }
        addFactory { graph.extensionRepoService }
        addFactory { graph.getExtensionRepo }
        addFactory { graph.getExtensionRepoCount }
        addFactory { graph.createExtensionRepo }
        addFactory { graph.deleteExtensionRepo }
        addFactory { graph.replaceExtensionRepo }
        addFactory { graph.updateExtensionRepo }
        addFactory { graph.toggleIncognito }
        addFactory { graph.getIncognitoState }

        addSingletonFactory<CustomButtonRepository> { graph.customButtonRepository }
        addFactory { graph.createCustomButton }
        addFactory { graph.deleteCustomButton }
        addFactory { graph.getCustomButtons }
        addFactory { graph.updateCustomButton }
        addFactory { graph.reorderCustomButton }
        addFactory { graph.toggleFavoriteCustomButton }

        addFactory { graph.trackSelect }
    }
}
