package mihon.domain.extensionrepo.service

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.domain.extensionrepo.model.ExtensionRepo
import okio.BufferedSource
import okio.GzipSource
import okio.buffer
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat

/* ANK --> */ @Inject /* ANK <-- */
class ExtensionRepoService(
    networkHelper: NetworkHelper,
    private val json: Json,
    // ANK -->
    private val protoBuf: ProtoBuf,
    // ANK <--
) {
    val client = networkHelper.client

    suspend fun fetchRepoDetails(
        repo: String,
    ): ExtensionRepo? {
        return withIOContext {
            try {
                // ANK -->
                val meta = fetchLegacyMeta(repo)
                meta.indexV2?.let { fetchStore(it) } ?: meta.toExtensionRepo(baseUrl = repo)
                // ANK <--
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Failed to fetch repo details" }
                null
            }
        }
    }

    // ANK --> Extension stores (Mihon #3349, #3398, #3453, #3454; Aniyomi #2375)

    /**
     * The current details of [repo]: a legacy repo that moved to the store format comes back as that
     * store, and one whose repo.json is gone is tried as a store, as a sync can drop the store flag.
     */
    suspend fun refresh(repo: ExtensionRepo): ExtensionRepo? = withIOContext {
        if (!repo.isLegacy) return@withIOContext fetchStore(repo.baseUrl)
        try {
            val meta = fetchLegacyMeta(repo.baseUrl)
            meta.indexV2?.let { fetchStore(it) } ?: meta.toExtensionRepo(baseUrl = repo.baseUrl)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            fetchStore(repo.baseUrl)
        }
    }

    /**
     * Reads the store at [url]: a store index in either format, a legacy index.min.json or its
     * repo.json. Null when it is none of them.
     */
    suspend fun fetchStore(url: String): ExtensionRepo? = withIOContext {
        try {
            client.newCall(GET(url)).awaitSuccess().body.source().decompressIfGzipped().use { source ->
                when (source.peek().readByte()) {
                    '['.code.toByte() -> {
                        if (!url.endsWith(LEGACY_INDEX)) return@use null
                        val baseUrl = url.removeSuffix(LEGACY_INDEX)
                        val meta = fetchLegacyMeta(baseUrl)
                        meta.indexV2?.let { fetchStore(it) } ?: meta.toExtensionRepo(baseUrl)
                    }
                    '{'.code.toByte() -> {
                        val legacy = runCatching {
                            json.decodeFromBufferedSource<ExtensionRepoMetaDto>(source.peek())
                        }.getOrNull()
                        when {
                            legacy?.indexV2 != null -> fetchStore(legacy.indexV2)
                            legacy != null -> legacy.toExtensionRepo(url.removeSuffix(LEGACY_META))
                            else -> json.decodeFromBufferedSource<NetworkExtensionStore>(source).toExtensionRepo(url)
                        }
                    }
                    else -> protoBuf.decodeFromByteArray<NetworkExtensionStore>(source.readByteArray())
                        .toExtensionRepo(url)
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to read the extension store $url" }
            null
        }
    }

    /** The extensions a store in the new format lists, from its index or its separate list. */
    suspend fun fetchStoreExtensions(store: ExtensionRepo): List<NetworkExtensionStore.Extension> = withIOContext {
        val listUrl = store.extensionListUrl
        client.newCall(GET(listUrl ?: store.baseUrl)).awaitSuccess().body.source().decompressIfGzipped().use { source ->
            val isJson = source.peek().readByte() == '{'.code.toByte()
            if (listUrl != null) {
                if (isJson) {
                    json.decodeFromBufferedSource<NetworkExtensionStore.ExtensionList>(source)
                } else {
                    protoBuf.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(source.readByteArray())
                }
            } else {
                val index = if (isJson) {
                    json.decodeFromBufferedSource<NetworkExtensionStore>(source)
                } else {
                    protoBuf.decodeFromByteArray<NetworkExtensionStore>(source.readByteArray())
                }
                index.extensionList ?: NetworkExtensionStore.ExtensionList()
            }.extensions
        }
    }

    private suspend fun fetchLegacyMeta(baseUrl: String): ExtensionRepoMetaDto {
        return client.newCall(GET("$baseUrl$LEGACY_META")).awaitSuccess().body.source().use {
            json.decodeFromBufferedSource<ExtensionRepoMetaDto>(it)
        }
    }

    private fun BufferedSource.decompressIfGzipped(): BufferedSource {
        val isGzip = try {
            peek().readShort().toInt() and 0xffff == GZIP_MAGIC
        } catch (_: Exception) {
            false
        }
        return if (isGzip) GzipSource(this).buffer() else this
    }

    companion object {
        const val LEGACY_INDEX = "/index.min.json"
        private const val LEGACY_META = "/repo.json"
        private const val GZIP_MAGIC = 0x1f8b
    }
    // ANK <--
}
