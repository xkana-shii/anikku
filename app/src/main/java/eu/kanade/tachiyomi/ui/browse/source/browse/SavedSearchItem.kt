package eu.kanade.tachiyomi.ui.browse.source.browse

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.SuggestionChip
import eu.kanade.presentation.components.SuggestionChipDefaults
import kotlinx.collections.immutable.ImmutableList
import sh.calvin.reorderable.ReorderableRow
import tachiyomi.domain.source.model.EXHSavedSearch
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import tachiyomi.presentation.core.components.SettingsItemsPaddings
import tachiyomi.presentation.core.i18n.stringResource

// ANK -->
/** What a long press on a saved search offers (TachiyomiSY 855b12de3, 2e531fd30). */
class SavedSearchActions(
    val onRename: (EXHSavedSearch) -> Unit,
    val onUpdate: (EXHSavedSearch) -> Unit,
    val onAddToFeed: (EXHSavedSearch) -> Unit,
    val onDelete: (EXHSavedSearch) -> Unit,
    val onReorder: (List<Long>) -> Unit,
)
// ANK <--

@Composable
fun SavedSearchItem(
    savedSearches: ImmutableList<EXHSavedSearch>,
    onSavedSearch: (EXHSavedSearch) -> Unit,
    onSavedSearchPress: (EXHSavedSearch) -> Unit,
    // KMK -->
    onSavedSearchPressDesc: String,
    // KMK <--
    // ANK: when set, a long press opens a menu instead of [onSavedSearchPress]
    actions: SavedSearchActions? = null,
) {
    if (savedSearches.isEmpty()) return
    // ANK -->
    var menuSearch by remember { mutableStateOf<EXHSavedSearch?>(null) }
    var reorderMode by remember { mutableStateOf(false) }
    val searches = remember { savedSearches.toMutableStateList() }
    LaunchedEffect(savedSearches) {
        if (searches.toList() != savedSearches) {
            searches.clear()
            searches.addAll(savedSearches)
        }
    }
    // ANK <--
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = SettingsItemsPaddings.Horizontal,
                vertical = SettingsItemsPaddings.Vertical,
            ),
    ) {
        // ANK -->
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                // KMK -->
                text = onSavedSearchPressDesc,
                // KMK <--
                style = MaterialTheme.typography.bodySmall,
            )
            if (reorderMode) {
                TextButton(onClick = { reorderMode = false }) {
                    Text(text = stringResource(AMR.strings.save_search_reorder_done))
                }
            }
        }
        if (reorderMode && actions != null) {
            ReorderableRow(
                list = searches,
                onSettle = { from, to ->
                    searches.add(to, searches.removeAt(from))
                    actions.onReorder(searches.map { it.id })
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) { _, search, _ ->
                ReorderableItem {
                    SavedSearchChip(search, modifier = Modifier.draggableHandle())
                }
            }
            return@Column
        }
        // ANK <--
        FlowRow(
            modifier = Modifier.padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            searches.forEach { search ->
                // ANK -->
                Box {
                    SavedSearchChip(
                        search,
                        onClick = { onSavedSearch(search) },
                        onLongClick = {
                            if (actions != null) menuSearch = search else onSavedSearchPress(search)
                        },
                    )
                    if (actions != null) {
                        SavedSearchMenu(
                            expanded = menuSearch == search,
                            onDismiss = { menuSearch = null },
                            onAction = { action ->
                                menuSearch = null
                                when (action) {
                                    0 -> actions.onRename(search)
                                    1 -> actions.onUpdate(search)
                                    2 -> actions.onAddToFeed(search)
                                    3 -> reorderMode = true
                                    else -> actions.onDelete(search)
                                }
                            },
                        )
                    }
                }
                // ANK <--
            }
        }
    }
}

// ANK -->
@Composable
private fun SavedSearchChip(
    search: EXHSavedSearch,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    onLongClick: () -> Unit = {},
) {
    SuggestionChip(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        label = {
            Text(
                text = search.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            labelColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

@Composable
private fun SavedSearchMenu(expanded: Boolean, onDismiss: () -> Unit, onAction: (Int) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        listOf(
            stringResource(AMR.strings.save_search_rename),
            stringResource(AMR.strings.save_search_update),
            stringResource(AMR.strings.save_search_add_to_feed),
            stringResource(AMR.strings.save_search_reorder),
            stringResource(MR.strings.action_delete),
        ).forEachIndexed { index, label ->
            DropdownMenuItem(text = { Text(label) }, onClick = { onAction(index) })
        }
    }
}
// ANK <--
