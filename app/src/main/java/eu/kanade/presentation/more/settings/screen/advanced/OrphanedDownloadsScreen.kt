package eu.kanade.presentation.more.settings.screen.advanced

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.StateViewModel
import eu.kanade.presentation.util.collectStateWithLifecycle
import eu.kanade.tachiyomi.data.download.OrphanedDownloadScanManager
import eu.kanade.tachiyomi.data.download.OrphanedDownloadScanner
import eu.kanade.tachiyomi.data.download.OrphanedDownloadScanner.OrphanedDownload
import eu.kanade.tachiyomi.di.graphViewModel
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.toSize
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.util.plus

// ANK -->
/**
 * Lists downloaded files no episode reaches any more, to review and delete them (Komi-kun #91, #93).
 * The scan belongs to [OrphanedDownloadScanManager], so leaving the screen does not stop it.
 */
class OrphanedDownloadsScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val viewModel = graphViewModel<OrphanedDownloadsViewModel>()
        val state by viewModel.collectStateWithLifecycle()
        var confirmDelete by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) { viewModel.startIfIdle() }

        val scan = state.scan
        val items = (scan as? OrphanedDownloadScanManager.State.Ready)?.items.orEmpty()
        val sorted = remember(items, state.sortBySize) {
            if (state.sortBySize) {
                items.sortedByDescending { it.sizeBytes }
            } else {
                items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.relativePath })
            }
        }
        val selected = items.filter { it.relativePath in state.selection }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AMR.strings.orphaned_downloads),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(AMR.strings.orphaned_downloads_scan_again),
                                    icon = Icons.Outlined.Refresh,
                                    onClick = viewModel::rescan,
                                    enabled = scan !is OrphanedDownloadScanManager.State.Running && !state.deleting,
                                ),
                                AppBar.Action(
                                    title = stringResource(MR.strings.action_sort),
                                    icon = Icons.AutoMirrored.Outlined.Sort,
                                    onClick = viewModel::toggleSort,
                                ),
                                AppBar.Action(
                                    title = stringResource(MR.strings.action_select_all),
                                    icon = Icons.Outlined.SelectAll,
                                    onClick = { viewModel.selectAll(items) },
                                    enabled = items.isNotEmpty(),
                                ),
                                AppBar.Action(
                                    title = stringResource(MR.strings.action_select_inverse),
                                    icon = Icons.Outlined.FlipToBack,
                                    onClick = { viewModel.invertSelection(items) },
                                    enabled = items.isNotEmpty(),
                                ),
                            ),
                        )
                    },
                )
            },
            floatingActionButton = {
                if (selected.isNotEmpty() && !state.deleting) {
                    ExtendedFloatingActionButton(
                        text = { Text(text = stringResource(MR.strings.action_delete)) },
                        icon = { Icon(imageVector = Icons.Outlined.Delete, contentDescription = null) },
                        onClick = { confirmDelete = true },
                    )
                }
            },
        ) { paddingValues ->
            when (scan) {
                OrphanedDownloadScanManager.State.Idle,
                is OrphanedDownloadScanManager.State.Running,
                -> {
                    val running = scan as? OrphanedDownloadScanManager.State.Running
                    Column(
                        modifier = Modifier.fillMaxSize().padding(paddingValues).padding(MaterialTheme.padding.medium),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(text = stringResource(AMR.strings.orphaned_downloads_scanning))
                        if (running == null || running.total == 0) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(
                                progress = { running.scanned.toFloat() / running.total },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(text = "${running.scanned} / ${running.total}")
                        }
                        TextButton(onClick = viewModel::stop) {
                            Text(text = stringResource(AMR.strings.orphaned_downloads_stop))
                        }
                    }
                }
                is OrphanedDownloadScanManager.State.Failed -> ScanMessage(
                    message = stringResource(AMR.strings.orphaned_downloads_failed) +
                        (scan.message?.let { "\n$it" } ?: ""),
                    onScan = viewModel::rescan,
                    modifier = Modifier.padding(paddingValues),
                )
                OrphanedDownloadScanManager.State.Stopped -> ScanMessage(
                    message = stringResource(AMR.strings.orphaned_downloads_stopped),
                    onScan = viewModel::rescan,
                    modifier = Modifier.padding(paddingValues),
                )
                is OrphanedDownloadScanManager.State.Ready -> {
                    if (items.isEmpty()) {
                        EmptyScreen(
                            stringRes = AMR.strings.orphaned_downloads_none,
                            modifier = Modifier.padding(paddingValues),
                        )
                        return@Scaffold
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = paddingValues + androidx.compose.foundation.layout.PaddingValues(
                            bottom = MaterialTheme.padding.extraLarge * 3,
                        ),
                    ) {
                        item(key = "summary") {
                            Text(
                                text = stringResource(
                                    AMR.strings.orphaned_downloads_list_summary,
                                    items.size,
                                    items.sumOf { it.sizeBytes }.toSize(),
                                    selected.size,
                                    selected.sumOf { it.sizeBytes }.toSize(),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                ),
                            )
                        }
                        items(sorted, key = { it.relativePath }) { item ->
                            OrphanedDownloadRow(
                                item = item,
                                checked = item.relativePath in state.selection,
                                onToggle = { viewModel.toggle(item.relativePath) },
                            )
                        }
                    }
                }
            }
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(text = stringResource(AMR.strings.orphaned_downloads)) },
                text = {
                    Text(
                        text = stringResource(
                            AMR.strings.orphaned_downloads_delete_confirm,
                            selected.size,
                            selected.sumOf { it.sizeBytes }.toSize(),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDelete = false
                            viewModel.delete(selected) { deleted ->
                                context.toast(
                                    context.pluralStringResource(AMR.plurals.orphaned_downloads_deleted, deleted, deleted),
                                )
                            }
                        },
                    ) { Text(text = stringResource(MR.strings.action_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) { Text(text = stringResource(MR.strings.action_cancel)) }
                },
            )
        }
    }
}

@Composable
private fun ScanMessage(message: String, onScan: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(MaterialTheme.padding.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = message, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onScan) { Text(text = stringResource(AMR.strings.orphaned_downloads_scan_again)) }
    }
}

@Composable
private fun OrphanedDownloadRow(item: OrphanedDownload, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = MaterialTheme.padding.small, vertical = MaterialTheme.padding.extraSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.relativePath,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    when (item.kind) {
                        OrphanedDownloadScanner.Kind.EPISODE -> AMR.strings.orphaned_downloads_kind_episode
                        OrphanedDownloadScanner.Kind.ENTRY -> AMR.strings.orphaned_downloads_kind_entry
                        OrphanedDownloadScanner.Kind.SOURCE -> AMR.strings.orphaned_downloads_kind_source
                    },
                ) + " · " + item.sizeBytes.toSize(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Immutable
data class OrphanedDownloadsState(
    val scan: OrphanedDownloadScanManager.State = OrphanedDownloadScanManager.State.Idle,
    val selection: Set<String> = emptySet(),
    val sortBySize: Boolean = false,
    val deleting: Boolean = false,
)

@Inject
@ClassKey(OrphanedDownloadsViewModel::class)
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class OrphanedDownloadsViewModel(
    private val scanManager: OrphanedDownloadScanManager,
    private val scanner: OrphanedDownloadScanner,
) : StateViewModel<OrphanedDownloadsState>(OrphanedDownloadsState()) {

    init {
        launchWhileActive {
            scanManager.state.collect { scan ->
                mutableState.update { state ->
                    // Nothing is preselected: a source folder may only be uninstalled for now
                    val present = (scan as? OrphanedDownloadScanManager.State.Ready)?.items
                        ?.mapTo(HashSet()) { it.relativePath }
                    state.copy(scan = scan, selection = present?.let { state.selection.intersect(it) } ?: emptySet())
                }
            }
        }
    }

    fun startIfIdle() {
        if (scanManager.state.value == OrphanedDownloadScanManager.State.Idle) scanManager.start()
    }

    fun rescan() = scanManager.start()

    fun stop() = scanManager.cancel()

    fun toggleSort() = mutableState.update { it.copy(sortBySize = !it.sortBySize) }

    fun toggle(path: String) = mutableState.update {
        it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path)
    }

    fun selectAll(items: List<OrphanedDownload>) =
        mutableState.update { it.copy(selection = items.mapTo(HashSet()) { item -> item.relativePath }) }

    fun invertSelection(items: List<OrphanedDownload>) = mutableState.update { state ->
        state.copy(selection = items.map { it.relativePath }.filterNot { it in state.selection }.toSet())
    }

    fun delete(items: List<OrphanedDownload>, onDone: (Int) -> Unit) {
        if (state.value.deleting || items.isEmpty()) return
        mutableState.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val deleted = try {
                scanner.delete(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptySet()
            }
            scanManager.removeFromResults(deleted)
            mutableState.update { it.copy(deleting = false, selection = it.selection - deleted) }
            onDone(deleted.size)
        }
    }
}
// ANK <--
