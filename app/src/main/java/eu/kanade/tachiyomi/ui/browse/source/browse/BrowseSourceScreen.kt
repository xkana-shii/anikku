package eu.kanade.tachiyomi.ui.browse.source.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import eu.kanade.core.util.ifSourcesLoaded
import eu.kanade.presentation.browse.BrowseSourceContent
import eu.kanade.presentation.browse.MissingSourceScreen
import eu.kanade.presentation.browse.components.BrowseSourceToolbar
import eu.kanade.presentation.browse.components.BulkFavoriteDialogs
import eu.kanade.presentation.browse.components.RemoveMangaDialog
import eu.kanade.presentation.browse.components.SavedSearchCreateDialog
import eu.kanade.presentation.browse.components.SavedSearchDeleteDialog
import eu.kanade.presentation.browse.components.SavedSearchRenameDialog
import eu.kanade.presentation.browse.components.SavedSearchUpdateDialog
import eu.kanade.presentation.browse.components.SourceFeedAddDialog
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.components.BulkSelectionToolbar
import eu.kanade.presentation.components.rememberTvAppBarContentFocusRequesters
import eu.kanade.presentation.components.tvAppBarContentFocusTarget
import eu.kanade.presentation.manga.DuplicateMangaDialog
import eu.kanade.presentation.util.AssistContentScreen
import eu.kanade.presentation.util.LocalNavigator
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.TvInitialFocusScreen
import eu.kanade.presentation.util.currentOrThrow
import eu.kanade.presentation.util.isTvUi
import eu.kanade.tachiyomi.di.assistedViewModel
import eu.kanade.tachiyomi.di.graphViewModel
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.browse.BulkFavoriteViewModel
import eu.kanade.tachiyomi.ui.browse.extension.details.SourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.migration.season.MigrateSeasonSelectScreen
import eu.kanade.tachiyomi.ui.browse.source.SourcesScreen
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceViewModel.Listing
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import exh.source.anyIs
import exh.ui.smartsearch.SmartSearchScreen
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import mihon.feature.migration.dialog.MigrateMangaDialog
import mihon.presentation.core.util.collectAsLazyPagingItems
import tachiyomi.core.common.Constants
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.LocalSource

data class BrowseSourceScreen(
    val sourceId: Long,
    private val listingQuery: String?,
    // SY -->
    private val filtersJson: String? = null,
    private val savedSearch: Long? = null,
    /** being set when called from [SmartSearchScreen] or when click on a manga from this screen
     * which was previously opened from `SmartSearchScreen` */
    private val smartSearchConfig: SourcesScreen.SmartSearchConfig? = null,
    // SY <--
) : Screen(), AssistContentScreen, TvInitialFocusScreen {

    private var assistUrl: String? = null

    override fun onProvideAssistUrl() = assistUrl

    @Composable
    override fun Content() {
        if (!ifSourcesLoaded()) {
            LoadingScreen()
            return
        }

        val screenModel = assistedViewModel {
            browseSourceViewModelFactory.create(
                sourceId = sourceId,
                listingQuery = listingQuery,
                // SY -->
                filtersJson = filtersJson,
                savedSearch = savedSearch,
                // SY <--
            )
        }
        val state by screenModel.state.collectAsState()

        val navigator = LocalNavigator.currentOrThrow
        val navigateUp: () -> Unit = {
            when {
                !state.isUserQuery && state.toolbarQuery != null -> screenModel.setToolbarQuery(null)
                else -> navigator.pop()
            }
        }

        // SY -->
        val context = LocalContext.current
        // SY <--

        // KMK -->
        screenModel.source.let {
            // KMK <--
            if (it is StubSource) {
                MissingSourceScreen(
                    source = it,
                    navigateUp = navigateUp,
                )
                return
            }
        }

        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val uriHandler = LocalUriHandler.current
        val snackbarHostState = remember { SnackbarHostState() }

        val onHelpClick = { uriHandler.openUri(LocalSource.HELP_URL) }
        val onWebViewClick = f@{
            val source = screenModel.source as? HttpSource ?: return@f
            navigator.push(
                WebViewScreen(
                    url = source.baseUrl,
                    initialTitle = source.name,
                    sourceId = source.id,
                ),
            )
        }

        // KMK -->
        val bulkFavoriteScreenModel = graphViewModel<BulkFavoriteViewModel>()
        val bulkFavoriteState by bulkFavoriteScreenModel.state.collectAsState()

        BackHandler(enabled = bulkFavoriteState.selectionMode) {
            bulkFavoriteScreenModel.backHandler()
        }
        // KMK <--

        LaunchedEffect(screenModel.source) {
            assistUrl = (screenModel.source as? HttpSource)?.baseUrl
        }

        // KMK -->
        val mangaList = screenModel.mangaPagerFlowFlow.collectAsLazyPagingItems()

        val isConfigurableSource = screenModel.source.anyIs<ConfigurableSource>()
        // KMK <--

        // AY -->
        var topBarHeight by remember { mutableIntStateOf(0) }
        // <-- AY
        val isTvUi = isTvUi()
        val firstAvailableResultIndex = (0 until mangaList.itemCount).firstOrNull { mangaList.peek(it) != null }
        val canRouteToContent = canRouteSourceListingToContent(isTvUi, firstAvailableResultIndex != null)
        val initialListingFocusRequester = remember { FocusRequester() }
        val initialItemFocusRequester = remember { FocusRequester() }
        val tvAppBarFocusRequesters = rememberTvAppBarContentFocusRequesters()
        var initialFocusRequested by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(isTvUi, initialFocusRequested) {
            if (isTvUi && !initialFocusRequested) {
                withFrameNanos { }
                initialListingFocusRequester.requestFocus()
                initialFocusRequested = true
            }
        }
        Scaffold(
            topBar = {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surface)
                        .pointerInput(Unit) {}
                        // AY -->
                        .onSizeChanged { topBarHeight = it.height },
                    // <-- AY
                ) {
                    // KMK -->
                    if (bulkFavoriteState.selectionMode) {
                        BulkSelectionToolbar(
                            selectedCount = bulkFavoriteState.selection.size,
                            isRunning = bulkFavoriteState.isRunning,
                            onClickClearSelection = bulkFavoriteScreenModel::toggleSelectionMode,
                            onChangeCategoryClick = bulkFavoriteScreenModel::addFavorite,
                            onSelectAll = {
                                mangaList.itemSnapshotList.items
                                    .map { it.value.first }
                                    .forEach { bulkFavoriteScreenModel.select(it) }
                            },
                            onReverseSelection = {
                                mangaList.itemSnapshotList.items
                                    .map { it.value.first }
                                    .let { bulkFavoriteScreenModel.reverseSelection(it) }
                            },
                            tvFocusRequesters = tvAppBarFocusRequesters,
                        )
                    } else {
                        // KMK <--
                        BrowseSourceToolbar(
                            searchQuery = state.toolbarQuery,
                            onSearchQueryChange = screenModel::setToolbarQuery,
                            source = screenModel.source,
                            displayMode = screenModel.displayMode,
                            onDisplayModeChange = { screenModel.displayMode = it },
                            navigateUp = navigateUp,
                            onWebViewClick = onWebViewClick,
                            onHelpClick = onHelpClick,
                            // KMK -->
                            onToggleIncognito = screenModel::toggleIncognitoMode,
                            onSettingsClick = {
                                navigator.push(SourcePreferencesScreen(sourceId))
                            }.takeIf { isConfigurableSource },
                            // KMK <--
                            onSearch = screenModel::search,
                            // KMK -->
                            toggleSelectionMode = bulkFavoriteScreenModel::toggleSelectionMode,
                            isRunning = bulkFavoriteState.isRunning,
                            tvFocusRequesters = tvAppBarFocusRequesters,
                            // KMK <--
                        )
                    }

                    Row(
                        modifier = Modifier
                            .then(
                                if (isTvUi) {
                                    // ANK -->
                                    // Up from any card returns to the listing last used, not the nearest chip
                                    Modifier
                                        .focusRestorer(initialListingFocusRequester)
                                        .focusGroup()
                                    // ANK <--
                                } else {
                                    Modifier.horizontalScroll(rememberScrollState())
                                },
                            )
                            .padding(horizontal = MaterialTheme.padding.small),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        FilterChip(
                            modifier = Modifier
                                .focusRequester(initialListingFocusRequester)
                                .tvAppBarContentFocusTarget(tvAppBarFocusRequesters)
                                .focusProperties {
                                    if (canRouteToContent) down = initialItemFocusRequester
                                },
                            selected = state.listing == Listing.Popular,
                            onClick = {
                                screenModel.resetFilters()
                                screenModel.setListing(Listing.Popular)
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Favorite,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(FilterChipDefaults.IconSize),
                                )
                            },
                            label = {
                                Text(text = stringResource(MR.strings.popular))
                            },
                        )
                        if ((screenModel.source as CatalogueSource).supportsLatest) {
                            FilterChip(
                                modifier = Modifier.focusProperties {
                                    if (canRouteToContent) down = initialItemFocusRequester
                                },
                                selected = state.listing == Listing.Latest,
                                onClick = {
                                    screenModel.resetFilters()
                                    screenModel.setListing(Listing.Latest)
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.NewReleases,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(FilterChipDefaults.IconSize),
                                    )
                                },
                                label = {
                                    Text(text = stringResource(MR.strings.latest))
                                },
                            )
                        }
                        if (/* SY --> */ state.filterable /* SY <-- */) {
                            FilterChip(
                                modifier = Modifier.focusProperties {
                                    if (canRouteToContent) down = initialItemFocusRequester
                                },
                                selected = state.listing is Listing.Search &&
                                    // KMK -->
                                    (state.listing as Listing.Search).savedSearchId == null,
                                // KMK <--
                                onClick = screenModel::openFilterSheet,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterList,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(FilterChipDefaults.IconSize),
                                    )
                                },
                                label = {
                                    // SY -->
                                    Text(
                                        text = if (state.filters.isNotEmpty()) {
                                            stringResource(MR.strings.action_filter)
                                        } else {
                                            stringResource(MR.strings.action_search)
                                        },
                                    )
                                    // SY <--
                                },
                            )
                        }
                        // KMK -->
                        state.savedSearches.forEach { savedSearch ->
                            FilterChip(
                                modifier = Modifier.focusProperties {
                                    if (canRouteToContent) down = initialItemFocusRequester
                                },
                                selected = state.listing is Listing.Search &&
                                    (state.listing as Listing.Search).savedSearchId == savedSearch.id,
                                onClick = {
                                    screenModel.onSavedSearch(savedSearch) {
                                        context.toast(it)
                                    }
                                },
                                label = {
                                    Text(
                                        text = savedSearch.name,
                                    )
                                },
                            )
                        }
                        // KMK <--
                    }

                    HorizontalDivider()
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { paddingValues ->
            BrowseSourceContent(
                source = screenModel.source,
                mangaList = mangaList,
                columns = screenModel.getColumnsPreference(LocalConfiguration.current.orientation),
                // AY -->
                entries = screenModel.getColumnsPreferenceForCurrentOrientation(LocalConfiguration.current.orientation),
                topBarHeight = topBarHeight,
                // <-- AY
                displayMode = screenModel.displayMode,
                snackbarHostState = snackbarHostState,
                contentPadding = paddingValues,
                onWebViewClick = onWebViewClick,
                onHelpClick = { uriHandler.openUri(Constants.URL_HELP) },
                onLocalSourceHelpClick = onHelpClick,
                onMangaClick = { manga ->
                    // KMK -->
                    if (bulkFavoriteState.selectionMode) {
                        bulkFavoriteScreenModel.toggleSelection(manga)
                    } else {
                        // KMK <--
                        navigator.push(
                            MangaScreen(
                                mangaId = manga.id,
                                // KMK -->
                                // Finding the entry to be merged to, so we don't want to expand description
                                // so that user can see the `Merge to another` button
                                fromSource = smartSearchConfig == null,
                                // KMK <--
                                smartSearchConfig = smartSearchConfig,
                            ),
                        )
                    }
                },
                onMangaLongClick = { manga ->
                    // KMK -->
                    if (bulkFavoriteState.selectionMode) {
                        navigator.push(MangaScreen(manga.id, true))
                    } else {
                        // KMK <--
                        scope.launchIO {
                            val duplicates = screenModel.getDuplicateLibraryManga(manga)
                            when {
                                manga.favorite -> screenModel.setDialog(BrowseSourceViewModel.Dialog.RemoveManga(manga))
                                duplicates.isNotEmpty() -> screenModel.setDialog(
                                    BrowseSourceViewModel.Dialog.AddDuplicateManga(manga, duplicates),
                                )
                                else -> screenModel.addFavorite(manga)
                            }
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    }
                },
                // KMK -->
                selection = bulkFavoriteState.selection,
                // KMK <--
                initialItemFocusRequester = initialItemFocusRequester.takeIf { canRouteToContent },
                initialItemIndex = firstAvailableResultIndex ?: 0,
                listingFocusRequester = initialListingFocusRequester.takeIf { isTvUi },
            )
        }

        val onDismissRequest = { screenModel.setDialog(null) }
        when (val dialog = state.dialog) {
            is BrowseSourceViewModel.Dialog.Filter -> {
                SourceFilterDialog(
                    onDismissRequest = onDismissRequest,
                    filters = state.filters,
                    onReset = screenModel::resetFilters,
                    onFilter = { screenModel.search(filters = state.filters) },
                    onUpdate = screenModel::setFilters,
                    // SY -->
                    startExpanded = screenModel.startExpanded,
                    onSave = screenModel::onSaveSearch,
                    savedSearches = state.savedSearches,
                    onSavedSearch = { search ->
                        screenModel.onSavedSearch(search) {
                            context.toast(it)
                        }
                    },
                    onSavedSearchPress = screenModel::onSavedSearchPress,
                    // SY <--
                    // KMK -->
                    onSavedSearchPressDesc = stringResource(KMR.strings.saved_searches_delete),
                    // KMK <--
                    // ANK -->
                    savedSearchActions = SavedSearchActions(
                        onRename = screenModel::onSavedSearchRename,
                        onUpdate = screenModel::onSavedSearchUpdate,
                        onAddToFeed = { screenModel.onSavedSearchAddToFeed(it) { message -> context.toast(message) } },
                        onDelete = screenModel::onSavedSearchPress,
                        onReorder = screenModel::reorderSavedSearches,
                    ),
                    // ANK <--
                )
            }
            is BrowseSourceViewModel.Dialog.AddDuplicateManga -> {
                DuplicateMangaDialog(
                    duplicates = dialog.duplicates,
                    onDismissRequest = onDismissRequest,
                    onConfirm = { screenModel.addFavorite(dialog.manga) },
                    onOpenManga = { navigator.push(MangaScreen(it.id)) },
                    onMigrate = { screenModel.setDialog(BrowseSourceViewModel.Dialog.Migrate(dialog.manga, it)) },
                    // KMK -->
                    targetManga = dialog.manga,
                    // KMK <--
                )
            }

            is BrowseSourceViewModel.Dialog.Migrate -> {
                MigrateMangaDialog(
                    current = dialog.current,
                    target = dialog.target,
                    // Initiated from the context of [dialog.target] so we show [dialog.current].
                    onClickTitle = { navigator.push(MangaScreen(dialog.current.id)) },
                    // AY -->
                    onClickSeasons = { navigator.push(MigrateSeasonSelectScreen(dialog.current, dialog.target)) },
                    // <-- AY
                    onDismissRequest = onDismissRequest,
                )
            }
            is BrowseSourceViewModel.Dialog.RemoveManga -> {
                RemoveMangaDialog(
                    onDismissRequest = onDismissRequest,
                    onConfirm = {
                        screenModel.changeMangaFavorite(dialog.manga)
                    },
                    mangaToRemove = dialog.manga,
                )
            }
            is BrowseSourceViewModel.Dialog.ChangeMangaCategory -> {
                ChangeCategoryDialog(
                    initialSelection = dialog.initialSelection,
                    onDismissRequest = onDismissRequest,
                    onEditCategories = { navigator.push(CategoryScreen()) },
                    onConfirm = { include, _ ->
                        screenModel.changeMangaFavorite(dialog.manga)
                        screenModel.moveMangaToCategories(dialog.manga, include)
                    },
                )
            }
            is BrowseSourceViewModel.Dialog.CreateSavedSearch -> SavedSearchCreateDialog(
                onDismissRequest = onDismissRequest,
                currentSavedSearches = dialog.currentSavedSearches,
                saveSearch = screenModel::saveSearch,
            )
            is BrowseSourceViewModel.Dialog.DeleteSavedSearch -> SavedSearchDeleteDialog(
                onDismissRequest = onDismissRequest,
                name = dialog.name,
                deleteSavedSearch = {
                    screenModel.deleteSearch(dialog.idToDelete)
                },
            )
            // ANK -->
            is BrowseSourceViewModel.Dialog.RenameSavedSearch -> SavedSearchRenameDialog(
                onDismissRequest = onDismissRequest,
                name = dialog.name,
                renameSavedSearch = { name -> screenModel.renameSearch(dialog.id, name) { context.toast(it) } },
            )
            is BrowseSourceViewModel.Dialog.UpdateSavedSearch -> SavedSearchUpdateDialog(
                onDismissRequest = onDismissRequest,
                updateSavedSearch = { screenModel.updateSavedSearch(dialog.id) { context.toast(it) } },
            )
            is BrowseSourceViewModel.Dialog.AddSavedSearchToFeed -> SourceFeedAddDialog(
                onDismissRequest = onDismissRequest,
                name = dialog.name,
                addFeed = {
                    screenModel.addSavedSearchToFeed(dialog.id)
                    onDismissRequest()
                },
            )
            // ANK <--
            else -> {}
        }

        // KMK -->
        // Bulk-favorite actions only
        BulkFavoriteDialogs(
            bulkFavoriteScreenModel = bulkFavoriteScreenModel,
            dialog = bulkFavoriteState.dialog,
        )
        // KMK <--

        LaunchedEffect(Unit) {
            queryEvent.receiveAsFlow()
                .collectLatest {
                    when (it) {
                        is SearchType.Genre -> screenModel.searchGenre(it.txt)
                        is SearchType.Text -> screenModel.search(it.txt)
                    }
                }
        }
    }

    suspend fun search(query: String) = queryEvent.send(SearchType.Text(query))
    suspend fun searchGenre(name: String) = queryEvent.send(SearchType.Genre(name))

    companion object {
        private val queryEvent = Channel<SearchType>()
    }

    sealed class SearchType(val txt: String) {
        class Text(txt: String) : SearchType(txt)
        class Genre(txt: String) : SearchType(txt)
    }
}

internal fun canRouteSourceListingToContent(isTvUi: Boolean, hasLoadedItem: Boolean): Boolean {
    return isTvUi && hasLoadedItem
}
