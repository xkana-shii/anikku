package exh.ui.smartsearch

import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.presentation.util.StateViewModel
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.ui.browse.source.SourcesScreen
import kotlinx.coroutines.CancellationException
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.api.get

/* ANK --> */ @AssistedInject /* ANK <-- */
class SmartSearchViewModel(
    // ANK -->
    @Assisted sourceId: Long,
    @Assisted private val config: SourcesScreen.SmartSearchConfig,
    // ANK <--
    private val networkToLocalManga: NetworkToLocalManga,
    sourceManager: SourceManager,
) : StateViewModel<SmartSearchViewModel.SearchResults?>(null) {
    // ANK -->
    @AssistedFactory
    fun interface Factory {
        fun create(
            @Assisted sourceId: Long,
            @Assisted config: SourcesScreen.SmartSearchConfig,
        ): SmartSearchViewModel
    }
    // ANK <--

    private val smartSearchEngine = SmartSourceSearchEngine(null)

    val source = sourceManager.get(sourceId) as CatalogueSource

    init {
        viewModelScope.launchIO {
            val result = try {
                val resultManga = smartSearchEngine.deepSearch(source, config.origTitle)
                if (resultManga != null) {
                    val localManga = networkToLocalManga(resultManga)
                    SearchResults.Found(localManga)
                } else {
                    SearchResults.NotFound
                }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    throw e
                } else {
                    SearchResults.Error
                }
            }

            mutableState.value = result
        }
    }

    sealed class SearchResults {
        data class Found(val manga: Manga) : SearchResults()
        data object NotFound : SearchResults()
        data object Error : SearchResults()
    }
}
