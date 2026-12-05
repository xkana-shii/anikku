package eu.kanade.tachiyomi.data.backup.restore.restorers

import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.service.LibraryPreferences

// ANK: Metro
@AssistedInject
class CategoriesRestorer(
    private val handler: DatabaseHandler,
    private val getCategories: GetCategories,
    private val libraryPreferences: LibraryPreferences,
    // ANK -->
    @Assisted private val isSync: Boolean,
    // ANK <--
) {
    // ANK -->
    @AssistedFactory
    fun interface Factory {
        fun create(isSync: Boolean): CategoriesRestorer
    }
    // ANK <--

    suspend operator fun invoke(backupCategories: List<BackupCategory>) {
        if (backupCategories.isEmpty()) return
        // ANK: one transaction, so the library sees the restored list once instead of every row written in turn, and
        // a failed write leaves nothing marked as being synced (Komi-kun #55)
        val (dbCategories, categories) = handler.await(inTransaction = true) { restoreAll(backupCategories) }
        libraryPreferences.categorizedDisplaySettings().set(
            (dbCategories + categories)
                .distinctBy { it.flags }
                .size > 1,
        )
    }

    private suspend fun restoreAll(backupCategories: List<BackupCategory>): Pair<List<Category>, List<Category>> {
        run {
            val dbCategories = getCategories.await()
            val dbCategoriesByName = dbCategories.associateBy { it.name }
            // ANK -->
            // The uid identifies a category across devices and renames (Komi-kun #46); old backups have none
            val dbCategoriesByUid = dbCategories.filter { it.uid != 0L }.associateBy { it.uid }
            // ANK <--
            var nextOrder = dbCategories.maxOfOrNull { it.order }?.plus(1) ?: 0

            val categories = backupCategories
                .sortedBy { it.order }
                .map {
                    // ANK -->
                    val dbCategory = (if (it.uid != 0L) dbCategoriesByUid[it.uid] else null) ?: dbCategoriesByName[it.name]
                    if (dbCategory != null) {
                        if (isSync) return@map updateFromSync(dbCategory, it)
                        return@map dbCategory
                    }
                    if (isSync) return@map insertFromSync(it)
                    // ANK <--
                    val order = nextOrder++
                    handler.awaitOneExecutable {
                        categoriesQueries.insertReturningId(
                            it.name,
                            order,
                            it.flags,
                            // KMK -->
                            hidden = if (it.hidden) 1L else 0L,
                            // KMK <--
                        )
                    }
                        .let { id -> it.toCategory(id).copy(order = order) }
                }

            // ANK: flags only, and nothing is left marked as being restored
            if (isSync) handler.await { categoriesQueries.resetIsSyncing() }
            return dbCategories to categories
        }
    }

    // ANK -->
    /**
     * A synced category keeps the server's identity, order and version, so this restore is not uploaded
     * again as a local change. A local category matched by name adopts the remote uid, so both devices
     * name the same row from now on instead of keeping two categories of that name.
     */
    private suspend fun updateFromSync(dbCategory: Category, remote: BackupCategory): Category {
        val adoptsUid = remote.uid != 0L && dbCategory.uid != remote.uid
        if (!adoptsUid && remote.version < dbCategory.version) return dbCategory
        val remoteIsNewer = remote.version >= dbCategory.version
        val updated = if (remoteIsNewer) {
            dbCategory.copy(
                name = remote.name,
                order = remote.order,
                flags = remote.flags,
                hidden = remote.hidden,
                uid = remote.uid.takeIf { it != 0L } ?: dbCategory.uid,
                version = remote.version,
                lastModifiedAt = remote.lastModifiedAt,
            )
        } else {
            dbCategory.copy(uid = remote.uid)
        }
        handler.await {
            categoriesQueries.updateFromSync(
                name = updated.name,
                order = updated.order,
                flags = updated.flags,
                hidden = if (updated.hidden) 1L else 0L,
                uid = updated.uid,
                version = updated.version,
                lastModifiedAt = updated.lastModifiedAt,
                categoryId = dbCategory.id,
            )
        }
        return updated
    }

    private suspend fun insertFromSync(remote: BackupCategory): Category {
        val id = handler.awaitOneExecutable {
            categoriesQueries.insertFromSync(
                name = remote.name,
                order = remote.order,
                flags = remote.flags,
                hidden = if (remote.hidden) 1L else 0L,
                uid = remote.uid,
                version = remote.version,
                lastModifiedAt = remote.lastModifiedAt,
            )
        }
        return remote.toCategory(id)
    }
    // ANK <--
}
