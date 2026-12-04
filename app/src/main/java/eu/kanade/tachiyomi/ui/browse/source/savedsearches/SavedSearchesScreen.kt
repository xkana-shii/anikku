package eu.kanade.tachiyomi.ui.browse.source.savedsearches

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import eu.kanade.presentation.browse.components.FeedOrderListItem
import eu.kanade.presentation.browse.components.SavedSearchDeleteDialog
import eu.kanade.presentation.browse.components.SavedSearchRenameDialog
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.StateViewModel
import eu.kanade.presentation.util.collectStateWithLifecycle
import eu.kanade.tachiyomi.di.graphViewModel
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import tachiyomi.domain.source.interactor.DeleteSavedSearchById
import tachiyomi.domain.source.interactor.ManageSavedSearches
import tachiyomi.domain.source.model.SavedSearch
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.util.plus

// ANK -->
// Every source's saved searches in one place, to rename, reorder or delete them
// (TachiyomiSY 805b716bc, adapted to Voyager)
class SavedSearchesScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val viewModel = graphViewModel<SavedSearchesViewModel>()
        val state by viewModel.collectStateWithLifecycle()
        val scope = rememberCoroutineScope()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AMR.strings.saved_searches_manage),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            if (state.loaded && state.sections.isEmpty()) {
                EmptyScreen(stringRes = MR.strings.empty_screen, modifier = Modifier.padding(paddingValues))
                return@Scaffold
            }
            val rows = remember(state.sections) {
                state.sections.flatMap { section ->
                    listOf<SavedSearchRow>(SavedSearchRow.Header(section.sourceId, section.sourceName)) +
                        section.searches.map { SavedSearchRow.Search(it) }
                }
            }
            val rowsState = remember { rows.toMutableStateList() }
            val lazyListState = rememberLazyListState()
            val reorderableState = rememberReorderableLazyListState(lazyListState, paddingValues) { from, to ->
                val fromRow = rowsState[from.index] as? SavedSearchRow.Search ?: return@rememberReorderableLazyListState
                val toRow = rowsState[to.index] as? SavedSearchRow.Search ?: return@rememberReorderableLazyListState
                if (fromRow.search.source != toRow.search.source) return@rememberReorderableLazyListState
                rowsState.add(to.index, rowsState.removeAt(from.index))
                viewModel.reorder(
                    rowsState.filterIsInstance<SavedSearchRow.Search>()
                        .filter { it.search.source == fromRow.search.source }
                        .map { it.search.id },
                )
            }
            LaunchedEffect(rows) {
                if (!reorderableState.isAnyItemDragging) {
                    rowsState.clear()
                    rowsState.addAll(rows)
                }
            }
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = paddingValues +
                    topSmallPaddingValues +
                    PaddingValues(horizontal = MaterialTheme.padding.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                items(rowsState, key = { it.key }) { row ->
                    when (row) {
                        is SavedSearchRow.Header -> Text(
                            text = row.sourceName,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(
                                start = MaterialTheme.padding.medium,
                                top = MaterialTheme.padding.small,
                                bottom = MaterialTheme.padding.extraSmall,
                            ),
                        )
                        is SavedSearchRow.Search -> ReorderableItem(reorderableState, row.key) {
                            FeedOrderListItem(
                                modifier = Modifier
                                    .animateItem()
                                    .clickable { viewModel.showDialog(Dialog.Rename(row.search.id, row.search.name)) },
                                title = row.search.name,
                                onDelete = { viewModel.showDialog(Dialog.Delete(row.search.id, row.search.name)) },
                            )
                        }
                    }
                }
            }
        }

        when (val dialog = state.dialog) {
            is Dialog.Rename -> SavedSearchRenameDialog(
                onDismissRequest = viewModel::dismissDialog,
                name = dialog.name,
                renameSavedSearch = { name ->
                    scope.launch {
                        if (!viewModel.rename(dialog.id, name)) context.toast(SYMR.strings.save_search_invalid_name)
                    }
                },
            )
            is Dialog.Delete -> SavedSearchDeleteDialog(
                onDismissRequest = viewModel::dismissDialog,
                name = dialog.name,
                deleteSavedSearch = { viewModel.delete(dialog.id) },
            )
            null -> Unit
        }
    }
}

private sealed interface SavedSearchRow {
    val key: String

    data class Header(val sourceId: Long, val sourceName: String) : SavedSearchRow {
        override val key get() = "header_$sourceId"
    }

    data class Search(val search: SavedSearch) : SavedSearchRow {
        override val key get() = search.id.toString()
    }
}

sealed interface Dialog {
    data class Rename(val id: Long, val name: String) : Dialog
    data class Delete(val id: Long, val name: String) : Dialog
}

@Immutable
data class SavedSearchSection(val sourceId: Long, val sourceName: String, val searches: List<SavedSearch>)

@Immutable
data class SavedSearchesState(
    val loaded: Boolean = false,
    val sections: List<SavedSearchSection> = emptyList(),
    val dialog: Dialog? = null,
)

@Inject
@ClassKey(SavedSearchesViewModel::class)
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SavedSearchesViewModel(
    private val manageSavedSearches: ManageSavedSearches,
    private val deleteSavedSearchById: DeleteSavedSearchById,
    private val sourceManager: SourceManager,
) : StateViewModel<SavedSearchesState>(SavedSearchesState()) {

    init {
        launchWhileActive {
            manageSavedSearches.subscribeAll().collect { searches ->
                val sections = searches.groupBy { it.source }
                    .map { (sourceId, list) ->
                        SavedSearchSection(sourceId, sourceManager.getOrStub(sourceId).name, list)
                    }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.sourceName })
                mutableState.update { it.copy(loaded = true, sections = sections) }
            }
        }
    }

    fun showDialog(dialog: Dialog) = mutableState.update { it.copy(dialog = dialog) }

    fun dismissDialog() = mutableState.update { it.copy(dialog = null) }

    suspend fun rename(id: Long, name: String): Boolean = manageSavedSearches.rename(id, name)

    fun delete(id: Long) {
        viewModelScope.launch { deleteSavedSearchById.await(id) }
    }

    fun reorder(ids: List<Long>) {
        viewModelScope.launch { manageSavedSearches.reorder(ids) }
    }
}
// ANK <--
