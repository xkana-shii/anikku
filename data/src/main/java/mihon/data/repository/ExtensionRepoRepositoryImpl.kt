package mihon.data.repository

import android.database.SQLException
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import mihon.domain.extensionrepo.exception.SaveExtensionRepoException
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository
import tachiyomi.data.DatabaseHandler

/* ANK --> */ @Inject /* ANK <-- */
class ExtensionRepoRepositoryImpl(
    private val handler: DatabaseHandler,
) : ExtensionRepoRepository {
    override fun subscribeAll(): Flow<List<ExtensionRepo>> {
        return handler.subscribeToList { extension_reposQueries.findAll(::mapExtensionRepo) }
    }

    override suspend fun getAll(): List<ExtensionRepo> {
        return handler.awaitList { extension_reposQueries.findAll(::mapExtensionRepo) }
    }

    override suspend fun getRepo(baseUrl: String): ExtensionRepo? {
        return handler.awaitOneOrNull { extension_reposQueries.findOne(baseUrl, ::mapExtensionRepo) }
    }

    override suspend fun getRepoBySigningKeyFingerprint(fingerprint: String): ExtensionRepo? {
        return handler.awaitOneOrNull {
            extension_reposQueries.findOneBySigningKeyFingerprint(fingerprint, ::mapExtensionRepo)
        }
    }

    override fun getCount(): Flow<Int> {
        return handler.subscribeToOne { extension_reposQueries.count() }.map { it.toInt() }
    }

    override suspend fun insertRepo(
        baseUrl: String,
        name: String,
        shortName: String?,
        website: String,
        signingKeyFingerprint: String,
        // ANK -->
        isLegacy: Boolean,
        extensionListUrl: String?,
        discord: String?,
        // ANK <--
    ) {
        try {
            handler.await {
                extension_reposQueries.insert(
                    baseUrl,
                    name,
                    shortName,
                    website,
                    signingKeyFingerprint,
                    // ANK -->
                    isLegacy.toLong(),
                    extensionListUrl,
                    discord,
                    // ANK <--
                )
            }
        } catch (ex: SQLException) {
            throw SaveExtensionRepoException(ex)
        }
    }

    override suspend fun upsertRepo(
        baseUrl: String,
        name: String,
        shortName: String?,
        website: String,
        signingKeyFingerprint: String,
        // ANK -->
        isLegacy: Boolean,
        extensionListUrl: String?,
        discord: String?,
        // ANK <--
    ) {
        try {
            handler.await {
                extension_reposQueries.upsert(
                    baseUrl,
                    name,
                    shortName,
                    website,
                    signingKeyFingerprint,
                    // ANK -->
                    isLegacy.toLong(),
                    extensionListUrl,
                    discord,
                    // ANK <--
                )
            }
        } catch (ex: SQLException) {
            throw SaveExtensionRepoException(ex)
        }
    }

    override suspend fun replaceRepo(newRepo: ExtensionRepo) {
        handler.await {
            extension_reposQueries.replace(
                newRepo.baseUrl,
                newRepo.name,
                newRepo.shortName,
                newRepo.website,
                newRepo.signingKeyFingerprint,
                // ANK -->
                newRepo.isLegacy.toLong(),
                newRepo.extensionListUrl,
                newRepo.discord,
                // ANK <--
            )
        }
    }

    override suspend fun deleteRepo(baseUrl: String) {
        return handler.await { extension_reposQueries.delete(baseUrl) }
    }

    // ANK -->
    override suspend fun refreshRepo(current: ExtensionRepo, refreshed: ExtensionRepo): Boolean {
        return try {
            handler.await(inTransaction = true) {
                if (extension_reposQueries.findOne(current.baseUrl, ::mapExtensionRepo).awaitAsOneOrNull() == null) {
                    return@await false
                }
                if (refreshed.baseUrl != current.baseUrl) {
                    // The old url goes first, so its signing key does not clash with the moved store
                    extension_reposQueries.delete(current.baseUrl)
                }
                extension_reposQueries.upsert(
                    refreshed.baseUrl,
                    refreshed.name,
                    refreshed.shortName,
                    refreshed.website,
                    refreshed.signingKeyFingerprint,
                    refreshed.isLegacy.toLong(),
                    refreshed.extensionListUrl,
                    refreshed.discord,
                )
                true
            }
        } catch (ex: SQLException) {
            throw SaveExtensionRepoException(ex)
        }
    }
    // ANK <--

    private fun mapExtensionRepo(
        baseUrl: String,
        name: String,
        shortName: String?,
        website: String,
        signingKeyFingerprint: String,
        // ANK -->
        isLegacy: Long,
        extensionListUrl: String?,
        discord: String?,
        // ANK <--
    ): ExtensionRepo = ExtensionRepo(
        baseUrl = baseUrl,
        name = name,
        shortName = shortName,
        website = website,
        signingKeyFingerprint = signingKeyFingerprint,
        // ANK -->
        isLegacy = isLegacy != 0L,
        extensionListUrl = extensionListUrl,
        discord = discord,
        // ANK <--
    )

    // ANK -->
    private fun Boolean.toLong() = if (this) 1L else 0L
    // ANK <--
}
