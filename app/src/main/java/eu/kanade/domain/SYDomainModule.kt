package eu.kanade.domain

import eu.kanade.tachiyomi.di.AppGraph
import tachiyomi.domain.manga.repository.CustomMangaRepository
import tachiyomi.domain.manga.repository.MangaMergeRepository
import tachiyomi.domain.source.repository.FeedSavedSearchRepository
import tachiyomi.domain.source.repository.SavedSearchRepository
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addFactory
import uy.kohesive.injekt.api.addSingletonFactory

// ANK -->
class SYDomainModule(private val graph: AppGraph) : InjektModule {
    // ANK <--

    override fun InjektRegistrar.registerInjectables() {
        addFactory { graph.getShowLatest }
        addFactory { graph.setSourceCategories }
        addFactory { graph.getAllManga }
        addFactory { graph.getMangaBySource }
        addFactory { graph.deleteChapters }
        addFactory { graph.deleteMangaById }
        addFactory { graph.filterSerializer }
        addFactory { graph.getChapterByUrl }
        addFactory { graph.getSourceCategories }
        addFactory { graph.createSourceCategory }
        addFactory { graph.renameSourceCategory }
        addFactory { graph.deleteSourceCategory }
        addFactory { graph.getSortTag }
        addFactory { graph.createSortTag }
        addFactory { graph.deleteSortTag }
        addFactory { graph.reorderSortTag }
        addFactory { graph.searchEngine }
        addFactory { graph.getReadMangaNotInLibraryView }

        addSingletonFactory<MangaMergeRepository> { graph.mangaMergeRepository }
        addFactory { graph.getMergedManga }
        addFactory { graph.getMergedMangaById }
        addFactory { graph.getMergedReferencesById }
        addFactory { graph.getMergedChaptersByMangaId }
        addFactory { graph.insertMergedReference }
        addFactory { graph.updateMergedSettings }
        addFactory { graph.deleteByMergeId }
        addFactory { graph.deleteMergeById }
        addFactory { graph.getMergedMangaForDownloading }
        // KMK -->
        addFactory { graph.smartSearchMerge }
        // KMK <--

        addSingletonFactory<SavedSearchRepository> { graph.savedSearchRepository }
        addFactory { graph.getSavedSearchById }
        addFactory { graph.getSavedSearchBySourceId }
        addFactory { graph.deleteSavedSearchById }
        addFactory { graph.insertSavedSearch }
        addFactory { graph.getExhSavedSearch }

        addSingletonFactory<FeedSavedSearchRepository> { graph.feedSavedSearchRepository }
        addFactory { graph.insertFeedSavedSearch }
        addFactory { graph.deleteFeedSavedSearchById }
        addFactory { graph.getFeedSavedSearchGlobal }
        addFactory { graph.getFeedSavedSearchBySourceId }
        addFactory { graph.countFeedSavedSearchGlobal }
        addFactory { graph.countFeedSavedSearchBySourceId }
        addFactory { graph.getSavedSearchGlobalFeed }
        addFactory { graph.getSavedSearchBySourceIdFeed }
        // KMK -->
        addFactory { graph.reorderFeed }
        // KMK <--

        addSingletonFactory<CustomMangaRepository> { graph.customMangaRepository }
        addFactory { graph.getCustomMangaInfo }
        addFactory { graph.setCustomMangaInfo }
    }
}
