package eu.kanade.presentation.more.settings.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.fastMap
import androidx.core.content.ContextCompat
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.widget.TriStateListDialog
import eu.kanade.presentation.player.components.OutlinedNumericChooser
import eu.kanade.tachiyomi.data.download.FilteredDownloadCleanupWorker
import eu.kanade.tachiyomi.data.download.downloader.VideoDownloader
import eu.kanade.tachiyomi.di.rememberGraph
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.i18n.MR
import tachiyomi.i18n.animiru.AMMR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.ank.AMR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.api.get
import java.io.File

object SettingsDownloadScreen : SearchableSettings {
    private fun readResolve(): Any = SettingsDownloadScreen

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.pref_category_downloads

    @Composable
    override fun getPreferences(): List<Preference> {
        val getCategories = rememberGraph { getCategories }
        val allCategories by getCategories.subscribe().collectAsState(initial = emptyList())

        val downloadPreferences = rememberGraph { downloadPreferences }
        val parallelSourceLimit by downloadPreferences.parallelSourceLimit().collectAsState()
        val basePreferences = rememberGraph { basePreferences }
        // ANK --> Native downloader (Animiru #236)
        val internalDownloader by downloadPreferences.useInternalDownloader.collectAsState()
        val speedLimit by downloadPreferences.downloadSpeedLimit.collectAsState()
        var showSpeedLimitDialog by rememberSaveable { mutableStateOf(false) }
        if (showSpeedLimitDialog) {
            DownloadSpeedLimitDialog(
                initialValue = speedLimit,
                onDismissRequest = { showSpeedLimitDialog = false },
                onConfirm = {
                    downloadPreferences.downloadSpeedLimit.set(it)
                    showSpeedLimitDialog = false
                },
            )
        }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val downloadManager = rememberGraph { downloadManager }
        val queue by downloadManager.queueState.collectAsState()
        var unfinishedRefresh by remember { mutableIntStateOf(0) }
        val unfinished by produceState(emptyList<File>(), queue, unfinishedRefresh) {
            value = withIOContext { VideoDownloader.unfinishedDownloads(context, queue) }
        }
        // ANK <--
        return listOf(
            Preference.PreferenceItem.SwitchPreference(
                preference = downloadPreferences.downloadOnlyOverWifi(),
                title = stringResource(MR.strings.connected_to_wifi),
            ),
            // AM -->
            Preference.PreferenceItem.SwitchPreference(
                preference = downloadPreferences.ignoreBrokenTracks,
                title = stringResource(AMMR.strings.pref_download_ignore_broken_tracks),
            ),
            // <-- AM
            Preference.PreferenceItem.SliderPreference(
                value = parallelSourceLimit,
                valueRange = 1..10,
                title = stringResource(MR.strings.pref_download_concurrent_sources),
                onValueChanged = { downloadPreferences.parallelSourceLimit().set(it) },
            ),
            // ANK -->
            Preference.PreferenceItem.SwitchPreference(
                preference = downloadPreferences.useInternalDownloader,
                title = stringResource(AMR.strings.pref_download_use_internal),
                subtitle = stringResource(AMR.strings.pref_download_use_internal_summary),
            ),
            Preference.PreferenceItem.ListPreference(
                preference = downloadPreferences.downloadThreads,
                entries = (1..64).associateWith { it.toString() }.toImmutableMap(),
                title = stringResource(AMR.strings.pref_download_threads),
                enabled = internalDownloader,
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(AMR.strings.pref_download_speed_limit),
                subtitle = if (speedLimit == 0) {
                    stringResource(MR.strings.off)
                } else {
                    stringResource(AMR.strings.download_speed_limit_value, speedLimit)
                },
                enabled = internalDownloader,
                onClick = { showSpeedLimitDialog = true },
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(AMR.strings.pref_download_clear_unfinished),
                subtitle = pluralStringResource(AMR.plurals.unfinished_downloads, unfinished.size, unfinished.size),
                enabled = unfinished.isNotEmpty(),
                onClick = {
                    val dirs = unfinished
                    scope.launch {
                        withIOContext { dirs.forEach { it.deleteRecursively() } }
                        unfinishedRefresh++
                    }
                },
            ),
            // ANK <--
            getDeleteChaptersGroup(
                downloadPreferences = downloadPreferences,
                categories = allCategories,
            ),
            getAutoDownloadGroup(
                downloadPreferences = downloadPreferences,
                allCategories = allCategories,
            ),
            getDownloadAheadGroup(downloadPreferences = downloadPreferences),
            // KMK -->
            getDownloadCacheRenewInterval(downloadPreferences = downloadPreferences),
            // KMK <--
            getExternalDownloaderGroup(
                downloadPreferences = downloadPreferences,
                basePreferences = basePreferences,
            ),
        )
    }

    @Composable
    private fun getDeleteChaptersGroup(
        downloadPreferences: DownloadPreferences,
        categories: List<Category>,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(AMR.strings.pref_category_delete_episodes),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadPreferences.removeAfterMarkedAsRead(),
                    title = stringResource(AMR.strings.pref_remove_after_marked_as_seen),
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = downloadPreferences.removeAfterReadSlots(),
                    entries = persistentMapOf(
                        -1 to stringResource(MR.strings.disabled),
                        0 to stringResource(AMR.strings.last_seen_episode),
                        1 to stringResource(AMR.strings.second_to_last_episode),
                        2 to stringResource(AMR.strings.third_to_last_episode),
                        3 to stringResource(AMR.strings.fourth_to_last_episode),
                        4 to stringResource(AMR.strings.fifth_to_last_episode),
                    ),
                    title = stringResource(AMR.strings.pref_remove_after_watching),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadPreferences.removeBookmarkedChapters(),
                    title = stringResource(AMR.strings.pref_remove_bookmarked_episodes),
                ),
                // ANK -->
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadPreferences.removeOrphanedDownloads(),
                    title = stringResource(AMR.strings.pref_remove_orphaned_downloads),
                    subtitle = stringResource(AMR.strings.pref_remove_orphaned_downloads_summary),
                ),
                kotlin.run {
                    val context = LocalContext.current
                    Preference.PreferenceItem.SwitchPreference(
                        preference = downloadPreferences.removeFilteredDownloads(),
                        title = stringResource(AMR.strings.pref_remove_filtered_downloads),
                        subtitle = stringResource(AMR.strings.pref_remove_filtered_downloads_summary),
                        onValueChanged = { enabled ->
                            // The value is stored after this returns, so the job is set up after that
                            ContextCompat.getMainExecutor(context).execute {
                                FilteredDownloadCleanupWorker.setupTask(context, enabled)
                                if (enabled) FilteredDownloadCleanupWorker.enqueueImmediate(context)
                            }
                            true
                        },
                    )
                },
                // ANK <--
                // AY -->
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadPreferences.downloadFillermarkedEpisodes(),
                    title = stringResource(AYMR.strings.pref_download_fillermarked_items),
                ),
                // <-- AY
                getExcludedCategoriesPreference(
                    downloadPreferences = downloadPreferences,
                    categories = { categories },
                ),
            ),
        )
    }

    @Composable
    private fun getExcludedCategoriesPreference(
        downloadPreferences: DownloadPreferences,
        categories: () -> List<Category>,
    ): Preference.PreferenceItem.MultiSelectListPreference {
        return Preference.PreferenceItem.MultiSelectListPreference(
            preference = downloadPreferences.removeExcludeCategories(),
            entries = categories()
                .associate { it.id.toString() to it.visualName }
                .toImmutableMap(),
            title = stringResource(MR.strings.pref_remove_exclude_categories),
        )
    }

    @Composable
    private fun getAutoDownloadGroup(
        downloadPreferences: DownloadPreferences,
        allCategories: List<Category>,
    ): Preference.PreferenceGroup {
        val downloadNewChaptersPref = downloadPreferences.downloadNewChapters()
        val downloadNewUnreadChaptersOnlyPref = downloadPreferences.downloadNewUnreadChaptersOnly()
        val downloadNewChapterCategoriesPref = downloadPreferences.downloadNewChapterCategories()
        val downloadNewChapterCategoriesExcludePref = downloadPreferences.downloadNewChapterCategoriesExclude()

        val downloadNewChapters by downloadNewChaptersPref.collectAsState()

        val included by downloadNewChapterCategoriesPref.collectAsState()
        val excluded by downloadNewChapterCategoriesExcludePref.collectAsState()
        var showDialog by rememberSaveable { mutableStateOf(false) }
        if (showDialog) {
            TriStateListDialog(
                title = stringResource(MR.strings.categories),
                message = stringResource(MR.strings.pref_download_new_categories_details),
                items = allCategories,
                initialChecked = included.mapNotNull { id -> allCategories.find { it.id.toString() == id } },
                initialInversed = excluded.mapNotNull { id -> allCategories.find { it.id.toString() == id } },
                itemLabel = { it.visualName },
                onDismissRequest = { showDialog = false },
                onValueChanged = { newIncluded, newExcluded ->
                    downloadNewChapterCategoriesPref.set(newIncluded.fastMap { it.id.toString() }.toSet())
                    downloadNewChapterCategoriesExcludePref.set(newExcluded.fastMap { it.id.toString() }.toSet())
                    showDialog = false
                },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_category_auto_download),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadNewChaptersPref,
                    title = stringResource(AYMR.strings.pref_download_new_episodes),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadNewUnreadChaptersOnlyPref,
                    title = stringResource(AYMR.strings.pref_download_new_unseen_episodes_only),
                    enabled = downloadNewChapters,
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.categories),
                    subtitle = getCategoriesLabel(
                        allCategories = allCategories,
                        included = included,
                        excluded = excluded,
                    ),
                    onClick = { showDialog = true },
                    enabled = downloadNewChapters,
                ),
            ),
        )
    }

    @Composable
    private fun getDownloadAheadGroup(
        downloadPreferences: DownloadPreferences,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.download_ahead),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = downloadPreferences.autoDownloadWhileReading(),
                    entries = listOf(0, 2, 3, 5, 10)
                        .associateWith {
                            if (it == 0) {
                                stringResource(MR.strings.disabled)
                            } else {
                                pluralStringResource(AYMR.plurals.next_unseen_episodes, count = it, it)
                            }
                        }
                        .toImmutableMap(),
                    title = stringResource(AYMR.strings.auto_download_while_watching),
                ),
                Preference.PreferenceItem.InfoPreference(stringResource(AYMR.strings.download_ahead_info_anime)),
            ),
        )
    }

    @Composable
    private fun getExternalDownloaderGroup(
        downloadPreferences: DownloadPreferences,
        basePreferences: BasePreferences,
    ): Preference.PreferenceGroup {
        val useExternalDownloader = downloadPreferences.useExternalDownloader()
        val externalDownloaderPreference = downloadPreferences.externalDownloaderSelection()

        val pm = basePreferences.context.packageManager
        val installedPackages = pm.getInstalledPackages(0)
        val supportedDownloaders = installedPackages.filter {
            when (it.packageName) {
                "idm.internet.download.manager" -> true
                "idm.internet.download.manager.plus" -> true
                "idm.internet.download.manager.adm.lite" -> true
                "com.dv.adm" -> true
                else -> false
            }
        }
        val packageNames = supportedDownloaders.map { it.packageName }
        val packageNamesReadable = supportedDownloaders
            .map { pm.getApplicationLabel(it.applicationInfo!!).toString() }

        val packageNamesMap: Map<String, String> =
            mapOf("" to "None") + packageNames.zip(packageNamesReadable).toMap()

        return Preference.PreferenceGroup(
            title = stringResource(AYMR.strings.pref_category_external_downloader),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.SwitchPreference(
                    preference = useExternalDownloader,
                    title = stringResource(AYMR.strings.pref_use_external_downloader),
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = externalDownloaderPreference,
                    entries = packageNamesMap.toPersistentMap(),
                    title = stringResource(AYMR.strings.pref_external_downloader_selection),
                ),
            ),
        )
    }

    // KMK -->
    @Composable
    private fun getDownloadCacheRenewInterval(
        downloadPreferences: DownloadPreferences,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(KMR.strings.download_cache_renew_interval),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = downloadPreferences.downloadCacheRenewInterval(),
                    entries = persistentMapOf(
                        -1 to stringResource(KMR.strings.download_cache_renew_interval_manual),
                        1 to stringResource(KMR.strings.download_cache_renew_interval_1hour),
                        2 to stringResource(KMR.strings.download_cache_renew_interval_2hour),
                        6 to stringResource(KMR.strings.download_cache_renew_interval_6hour),
                        12 to stringResource(KMR.strings.download_cache_renew_interval_12hour),
                        24 to stringResource(KMR.strings.download_cache_renew_interval_24hour),
                    ),
                    title = stringResource(KMR.strings.download_cache_renew_interval),
                ),
                Preference.PreferenceItem.InfoPreference(stringResource(AMR.strings.download_cache_renew_interval_info_anime)),
            ),
        )
    }
    // KMK <--

    // ANK -->
    @Composable
    private fun DownloadSpeedLimitDialog(
        initialValue: Int,
        onDismissRequest: () -> Unit,
        onConfirm: (Int) -> Unit,
    ) {
        var value by remember { mutableIntStateOf(initialValue) }
        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = { Text(stringResource(AMR.strings.pref_download_speed_limit)) },
            text = {
                Column {
                    OutlinedNumericChooser(
                        value = value,
                        onChange = { value = it.coerceIn(0, MAX_SPEED_LIMIT) },
                        max = MAX_SPEED_LIMIT,
                        step = 100,
                        min = 0,
                        modifier = Modifier.padding(bottom = MaterialTheme.padding.medium),
                        suffix = { Text(stringResource(AMR.strings.download_speed_limit_unit)) },
                    )
                    Text(text = stringResource(AYMR.strings.download_speed_limit_hint))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRequest) { Text(text = stringResource(MR.strings.action_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = { onConfirm(value) }) { Text(text = stringResource(MR.strings.action_ok)) }
            },
        )
    }

    private const val MAX_SPEED_LIMIT = 1_000_000
    // ANK <--
}
