package mihon.domain.extensionrepo.repository

import kotlinx.coroutines.flow.Flow
import mihon.domain.extensionrepo.model.ExtensionRepo

interface ExtensionRepoRepository {

    fun subscribeAll(): Flow<List<ExtensionRepo>>

    suspend fun getAll(): List<ExtensionRepo>

    suspend fun getRepo(baseUrl: String): ExtensionRepo?

    suspend fun getRepoBySigningKeyFingerprint(fingerprint: String): ExtensionRepo?

    fun getCount(): Flow<Int>

    suspend fun insertRepo(
        baseUrl: String,
        name: String,
        shortName: String?,
        website: String,
        signingKeyFingerprint: String,
        // ANK -->
        isLegacy: Boolean = true,
        extensionListUrl: String? = null,
        discord: String? = null,
        // ANK <--
    )

    suspend fun upsertRepo(
        baseUrl: String,
        name: String,
        shortName: String?,
        website: String,
        signingKeyFingerprint: String,
        // ANK -->
        isLegacy: Boolean = true,
        extensionListUrl: String? = null,
        discord: String? = null,
        // ANK <--
    )

    suspend fun upsertRepo(repo: ExtensionRepo) {
        upsertRepo(
            baseUrl = repo.baseUrl,
            name = repo.name,
            shortName = repo.shortName,
            website = repo.website,
            signingKeyFingerprint = repo.signingKeyFingerprint,
            // ANK -->
            isLegacy = repo.isLegacy,
            extensionListUrl = repo.extensionListUrl,
            discord = repo.discord,
            // ANK <--
        )
    }

    suspend fun replaceRepo(newRepo: ExtensionRepo)

    suspend fun deleteRepo(baseUrl: String)

    // ANK -->
    /**
     * Writes a refreshed repo, which may have moved to [refreshed]'s url, only if [current] still
     * exists, so a repo removed while it was being fetched stays removed (Mihon fc5592ff75).
     *
     * @return whether it was written.
     */
    suspend fun refreshRepo(current: ExtensionRepo, refreshed: ExtensionRepo): Boolean
    // ANK <--
}
