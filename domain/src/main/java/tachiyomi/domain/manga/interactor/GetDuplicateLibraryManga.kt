package tachiyomi.domain.manga.interactor

import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.repository.MangaRepository

class GetDuplicateLibraryManga(
    private val mangaRepository: MangaRepository,
) {

    suspend operator fun invoke(manga: Manga): List<MangaWithChapterCount> {
        // ANK --> A blank title becomes LIKE '%%', which matches the entire library
        val title = manga.title
        if (title.isBlank()) return emptyList()
        // ANK <--
        return mangaRepository.getDuplicateLibraryManga(manga.id, title.lowercase())
    }
}
