package eu.kanade.tachiyomi.extension.api

import android.content.Context
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.di.applicationGraph
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.LoadResult
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extensionrepo.interactor.GetExtensionRepo
import mihon.domain.extensionrepo.interactor.UpdateExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.service.ExtensionRepoService
import mihon.domain.extensionrepo.service.NetworkExtensionStore
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.api.get
import java.time.Instant
import kotlin.time.Duration.Companion.days

internal class ExtensionApi {

    private val networkService: NetworkHelper by lazy { applicationGraph.networkHelper }
    private val preferenceStore: PreferenceStore by lazy { applicationGraph.preferenceStore }
    private val getExtensionRepo: GetExtensionRepo by lazy { applicationGraph.getExtensionRepo }
    private val updateExtensionRepo: UpdateExtensionRepo by lazy { applicationGraph.updateExtensionRepo }
    private val extensionManager: ExtensionManager by lazy { applicationGraph.extensionManager }

    // SY -->
    private val sourcePreferences: SourcePreferences by lazy { applicationGraph.sourcePreferences }

    // SY <--

    private val json: Json by lazy { applicationGraph.json }

    private val lastExtCheck: Preference<Long> by lazy {
        preferenceStore.getLong(Preference.appStateKey("last_ext_check"), 0)
    }

    suspend fun findExtensions(): List<Extension.Available> {
        // KMK -->
        val disabledRepos = sourcePreferences.disabledRepos().get()
        // KMK <--
        return withIOContext {
            getExtensionRepo.getAll()
                // KMK -->
                .filterNot { it.baseUrl in disabledRepos }
                // KMK <--
                .map { async { getExtensions(it) } }
                .awaitAll()
                .flatten()
        }
    }

    private suspend fun getExtensions(extRepo: ExtensionRepo): List<Extension.Available> {
        val repoBaseUrl = extRepo.baseUrl
        // ANK -->
        if (!extRepo.isLegacy) return getStoreExtensions(extRepo)
        // ANK <--
        return try {
            val response = networkService.client
                .newCall(GET("$repoBaseUrl/index.min.json"))
                .awaitSuccess()

            with(json) {
                response
                    .parseAs<List<ExtensionJsonObject>>()
                    .toExtensions(
                        repoBaseUrl,
                        // KMK -->
                        signature = extRepo.signingKeyFingerprint,
                        repoName = extRepo.shortName ?: extRepo.name,
                        // KMK <--
                    )
            }
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "Failed to get extensions from $repoBaseUrl" }
            emptyList()
        }
    }

    suspend fun checkForUpdates(
        context: Context,
        fromAvailableExtensionList: Boolean = false,
    ): List<Extension.Installed>? {
        // Limit checks to once a day at most
        if (!fromAvailableExtensionList &&
            Instant.now().toEpochMilli() < lastExtCheck.get() + 1.days.inWholeMilliseconds
        ) {
            return null
        }

        // Update extension repo details
        updateExtensionRepo.awaitAll()

        val extensions = if (fromAvailableExtensionList) {
            extensionManager.availableExtensionsFlow.value
        } else {
            findExtensions().also { lastExtCheck.set(Instant.now().toEpochMilli()) }
        }

        val installedExtensions = ExtensionLoader.loadExtensions(context)
            .filterIsInstance<LoadResult.Success>()
            .map { it.extension }

        val extensionsWithUpdate = mutableListOf<Extension.Installed>()
        for (installedExt in installedExtensions) {
            val pkgName = installedExt.pkgName
            val availableExt = extensions.find { it.pkgName == pkgName } ?: continue
            val hasUpdatedVer = availableExt.versionCode > installedExt.versionCode
            val hasUpdatedLib = availableExt.libVersion > installedExt.libVersion
            val hasUpdate = hasUpdatedVer || hasUpdatedLib
            if (hasUpdate) {
                extensionsWithUpdate.add(installedExt)
            }
        }

        if (extensionsWithUpdate.isNotEmpty()) {
            ExtensionUpdateNotifier(context).promptUpdates(extensionsWithUpdate.map { it.name })
        }

        return extensionsWithUpdate
    }

    private fun List<ExtensionJsonObject>.toExtensions(
        repoUrl: String,
        // KMK -->
        signature: String,
        repoName: String,
        // KMK <--
    ): List<Extension.Available> {
        return this
            .filter {
                val libVersion = it.extractLibVersion()
                libVersion >= ExtensionLoader.LIB_VERSION_MIN && libVersion <= ExtensionLoader.LIB_VERSION_MAX
            }
            .map {
                Extension.Available(
                    name = it.name.substringAfter("Aniyomi: "),
                    pkgName = it.pkg,
                    versionName = it.version,
                    versionCode = it.code,
                    libVersion = it.extractLibVersion(),
                    lang = it.lang,
                    // ANK -->
                    contentWarning = if (it.nsfw == 1) ContentWarning.NSFW else ContentWarning.SAFE,
                    // ANK <--
                    isTorrent = it.torrent == 1,
                    sources = it.sources?.map(extensionSourceMapper).orEmpty(),
                    apkName = it.apk,
                    iconUrl = "$repoUrl/icon/${it.pkg}.png",
                    repoUrl = repoUrl,
                    // KMK -->
                    signatureHash = signature,
                    repoName = repoName,
                    // KMK <--
                )
            }
    }

    fun getApkUrl(extension: Extension.Available): String {
        // ANK: a store lists the apk's full url
        if (extension.apkName.startsWith("https://")) return extension.apkName
        return "${extension.repoUrl}/apk/${extension.apkName}"
    }

    // ANK --> Extension stores (Mihon #3349, #3472; Aniyomi #2375)
    private suspend fun getStoreExtensions(store: ExtensionRepo): List<Extension.Available> {
        return try {
            applicationGraph.extensionRepoService.fetchStoreExtensions(store).mapNotNull { it.toAvailable(store) }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to get extensions from ${store.baseUrl}" }
            emptyList()
        }
    }

    private fun NetworkExtensionStore.Extension.toAvailable(store: ExtensionRepo): Extension.Available? {
        val libVersion = extensionLib.toDoubleOrNull() ?: return null
        if (libVersion < ExtensionLoader.LIB_VERSION_MIN || libVersion > ExtensionLoader.LIB_VERSION_MAX) return null
        val languages = sources.map { it.language }.toSet()
        return Extension.Available(
            name = name.substringAfter("Aniyomi: "),
            pkgName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            lang = languages.singleOrNull() ?: "all",
            contentWarning = when (contentWarning) {
                NetworkExtensionStore.ContentWarning.NSFW -> ContentWarning.NSFW
                NetworkExtensionStore.ContentWarning.MIXED -> ContentWarning.MIXED
                else -> ContentWarning.SAFE
            },
            isTorrent = isTorrent,
            sources = sources.map {
                Extension.Available.Source(id = it.id, lang = it.language, name = it.name, baseUrl = it.homeUrl)
            },
            apkName = resources.apkUrl,
            iconUrl = resources.iconUrl,
            repoUrl = store.baseUrl,
            // KMK -->
            signatureHash = store.signingKeyFingerprint,
            repoName = store.shortName ?: store.name,
            // KMK <--
        )
    }
    // ANK <--

    private fun ExtensionJsonObject.extractLibVersion(): Double {
        return version.substringBeforeLast('.').toDouble()
    }
}

@Serializable
private data class ExtensionJsonObject(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String,
    val code: Long,
    val version: String,
    val nsfw: Int,
    val torrent: Int = 0,
    val sources: List<ExtensionSourceJsonObject>?,
)

@Serializable
private data class ExtensionSourceJsonObject(
    val id: Long,
    val lang: String,
    val name: String,
    val baseUrl: String,
)

private val extensionSourceMapper: (ExtensionSourceJsonObject) -> Extension.Available.Source = {
    Extension.Available.Source(
        id = it.id,
        lang = it.lang,
        name = it.name,
        baseUrl = it.baseUrl,
    )
}
