package tachiyomi.domain.manga.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.repository.MangaRepository

/* ANK --> */ @Inject /* ANK <-- */
class SetCustomMangaInfo(
    // ANK -->
    // Edits live in the entry's row; edits.json is only read once by CustomInfoJsonToDbMigration
    private val mangaRepository: MangaRepository,
    // ANK <--
) {

    suspend fun set(mangaInfo: CustomMangaInfo) = mangaRepository.updateCustomInfo(mangaInfo)

    // ANK -->
    suspend fun setAll(mangaInfos: List<CustomMangaInfo>) = mangaRepository.updateCustomInfoAll(mangaInfos)
    // ANK <--
}
