package eu.kanade.tachiyomi.ui.browse.migration.search

import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.api.get

/* ANK --> */ @AssistedInject /* ANK <-- */
class MigrateSearchViewModel(
    // ANK -->
    @Assisted val mangaId: Long,
    // ANK <--
    getManga: GetManga,
    private val sourceManager: SourceManager,
    private val sourcePreferences: SourcePreferences,
    // ANK -->
    deps: SearchViewModel.Dependencies,
) : SearchViewModel(SearchViewModel.State(), deps) {
    @AssistedFactory
    fun interface Factory {
        fun create(
            @Assisted mangaId: Long,
        ): MigrateSearchViewModel
    }
    // ANK <--

    private val migrationSources by lazy { sourcePreferences.migrationSources().get() }

    override val sortComparator = { map: Map<CatalogueSource, SearchItemResult> ->
        compareBy<CatalogueSource>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { migrationSources.indexOf(it.id) },
            // ANK: sources outside the list share an index, and equal ones collapse in the sorted map
            { it.id },
        )
    }

    init {
        viewModelScope.launch {
            val manga = getManga.await(mangaId)!!
            mutableState.update {
                it.copy(
                    from = manga,
                    searchQuery = manga.title,
                )
            }
            search()
        }

        // KMK -->
        shouldPinnedSourcesHidden()
        // KMK <--
    }

    override fun getEnabledSources(): List<CatalogueSource> {
        return migrationSources.mapNotNull { sourceManager.get(it) as? CatalogueSource }
    }
}
