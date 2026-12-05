@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source

import android.content.Context
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.MergedSource
import exh.source.BlacklistedSources
import exh.source.MERGED_SOURCE_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.LocalFetchTypeManager
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.image.LocalBackgroundManager
import tachiyomi.source.local.image.LocalCoverManager
import tachiyomi.source.local.image.LocalEpisodeThumbnailManager
import tachiyomi.source.local.io.LocalSourceFileSystem
import java.util.concurrent.ConcurrentHashMap

class AndroidSourceManager(
    private val context: Context,
    private val extensionManager: ExtensionManager,
    private val sourceRepository: StubSourceRepository,
    // ANK -->
    // Lazy: DownloadManager depends on SourceManager
    lazyDownloadManager: Lazy<DownloadManager>,
    private val sourcePreferences: SourcePreferences,
    private val getMergedReferencesById: GetMergedReferencesById,
    private val localFileSystem: LocalSourceFileSystem,
    private val localCoverManager: LocalCoverManager,
    private val localBackgroundManager: LocalBackgroundManager,
    private val localThumbnailManager: LocalEpisodeThumbnailManager,
    private val localFetchTypeManager: LocalFetchTypeManager,
    // ANK <--
) : SourceManager {

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val downloadManager: DownloadManager by /* ANK --> */ lazyDownloadManager /* ANK <-- */

    private val scope = CoroutineScope(Job() + Dispatchers.IO)

    private val sourcesMapFlow = MutableStateFlow(ConcurrentHashMap<Long, Source>())

    private val stubSourcesMap = ConcurrentHashMap<Long, StubSource>()

    override val catalogueSources: Flow<List<CatalogueSource>> = sourcesMapFlow.map {
        it.values.filterIsInstance<CatalogueSource>()
    }

    init {
        scope.launch {
            extensionManager.installedExtensionsFlow
                .collectLatest { extensions ->
                    val mutableMap = ConcurrentHashMap<Long, Source>(
                        mapOf(
                            LocalSource.ID to LocalSource(
                                context,
                                // ANK -->
                                localFileSystem,
                                localCoverManager,
                                // ANK <--
                                // SY -->
                                sourcePreferences.allowLocalSourceHiddenFolders()::get,
                                // SY <--
                                // AY -->
                                // ANK -->
                                localBackgroundManager,
                                localThumbnailManager,
                                localFetchTypeManager,
                                // ANK <--
                                // <-- AY
                            ),
                        ),
                    ).apply {
                        // SY -->
                        put(MERGED_SOURCE_ID, MergedSource())
                        // SY <--
                    }
                    extensions.forEach { extension ->
                        extension.sources.forEach { source ->
                            // ANK -->
                            val stub = loadableSource(source, extension.pkgName) ?: return@forEach
                            mutableMap[stub.id] = source
                            registerStubSource(stub)
                            // ANK <--
                        }
                    }
                    sourcesMapFlow.value = mutableMap
                    _isInitialized.value = true
                }
        }

        scope.launch {
            sourceRepository.subscribeAll()
                .collectLatest { sources ->
                    // ANK: the stored stubs replace the cached ones; the copy built here was never published
                    sources.forEach { stubSourcesMap[it.id] = it }
                }
        }
    }

    override fun get(sourceKey: Long): Source? {
        return sourcesMapFlow.value[sourceKey]
    }

    override fun getOrStub(sourceKey: Long): Source {
        return sourcesMapFlow.value[sourceKey] ?: stubSourcesMap.getOrPut(sourceKey) {
            runBlocking { createStubSource(sourceKey) }
        }
    }

    override fun getOnlineSources() = sourcesMapFlow.value.values.filterIsInstance<HttpSource>()

    override fun getCatalogueSources() = sourcesMapFlow.value.values.filterIsInstance<CatalogueSource>()

    override fun getStubSources(): List<StubSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    // SY -->
    override fun getVisibleOnlineSources() = sourcesMapFlow.value.values
        .filterIsInstance<HttpSource>()
        .filter {
            it.id !in BlacklistedSources.HIDDEN_SOURCES
        }

    override fun getVisibleCatalogueSources() = sourcesMapFlow.value.values
        .filterIsInstance<CatalogueSource>()
        .filter {
            it.id !in BlacklistedSources.HIDDEN_SOURCES
        }
    // SY <--

    // KMK -->
    override suspend fun getMergedSources(mangaId: Long): List<Source> {
        val sources = getMergedReferencesById.await(mangaId)
        return sources.distinctBy { it.mangaSourceId }
            .map { getOrStub(it.mangaSourceId) }
    }
    // KMK <--

    private fun registerStubSource(source: StubSource) {
        scope.launch {
            val dbSource = sourceRepository.getStubSource(source.id)
            if (dbSource == source) return@launch
            sourceRepository.upsertStubSource(source.id, source.lang, source.name)
            if (dbSource != null) {
                downloadManager.renameSource(dbSource, source)
            }
        }
    }

    private suspend fun createStubSource(id: Long): StubSource {
        sourceRepository.getStubSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubSource(id = id, lang = "", name = "")
    }
}

// ANK -->
/**
 * The stub of [source], or null when the source cannot be used: a blank name, an id of 0 or one of the
 * built-in sources, or a property that throws, including a linkage error from an extension built against
 * another API. One such source is logged and left out instead of ending the loading of every source.
 */
internal fun loadableSource(source: Source, pkgName: String): StubSource? {
    val stub = try {
        StubSource.from(source)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        source.logcat(LogPriority.ERROR, e) { "Skipping a source of $pkgName" }
        return null
    } catch (e: LinkageError) {
        source.logcat(LogPriority.ERROR, e) { "Skipping a source of $pkgName built against another API" }
        return null
    }
    if (stub.id == 0L || stub.id == LocalSource.ID || stub.id == MERGED_SOURCE_ID || stub.name.isBlank()) {
        source.logcat(LogPriority.ERROR) { "Skipping a source of $pkgName with invalid metadata: ${stub.id} '${stub.name}'" }
        return null
    }
    return stub
}
// ANK <--
