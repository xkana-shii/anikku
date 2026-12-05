package tachiyomi.domain.manga.repository

// ANK -->
/**
 * Extension lib 17 memos: JSON objects an extension keeps with an entry or an episode and gets back on later
 * calls. An empty object is not stored.
 */
interface SourceMemoRepository {

    suspend fun getAnimeMemo(animeId: Long): String?

    suspend fun setAnimeMemo(animeId: Long, memo: String)

    suspend fun getEpisodeMemo(episodeId: Long): String?

    suspend fun getEpisodeMemos(animeId: Long): Map<Long, String>

    suspend fun setEpisodeMemos(animeId: Long, memos: Map<Long, String>)
}
// ANK <--
