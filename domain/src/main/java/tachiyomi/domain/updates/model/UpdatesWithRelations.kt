package tachiyomi.domain.updates.model

import tachiyomi.domain.manga.model.MangaCover

data class UpdatesWithRelations(
    val mangaId: Long,
    // SY -->
    val ogMangaTitle: String,
    // SY <--
    val chapterId: Long,
    val chapterName: String,
    val scanlator: String?,
    val read: Boolean,
    val bookmark: Boolean,
    // AY -->
    val fillermark: Boolean,
    // <-- AY
    val lastPageRead: Long,
    val totalPages: Long,
    val sourceId: Long,
    val dateFetch: Long,
    val coverData: MangaCover,
) {
    // SY -->
    // ANK: updatesView already applies the user's title
    val mangaTitle: String = ogMangaTitle
    // SY <--

    val animeId = mangaId
    val episodeId = chapterId
}
