package tachiyomi.data.manga

import dev.zacsweers.metro.Inject
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.repository.SourceMemoRepository

// ANK -->
@Inject
class SourceMemoRepositoryImpl(
    private val handler: DatabaseHandler,
) : SourceMemoRepository {

    override suspend fun getAnimeMemo(animeId: Long): String? =
        handler.awaitOneOrNull { memosQueries.getAnimeMemo(animeId) }

    override suspend fun setAnimeMemo(animeId: Long, memo: String) {
        handler.await {
            if (memo.isEmptyMemo()) memosQueries.deleteAnimeMemo(animeId) else memosQueries.setAnimeMemo(animeId, memo)
        }
    }

    override suspend fun getEpisodeMemo(episodeId: Long): String? =
        handler.awaitOneOrNull { memosQueries.getEpisodeMemo(episodeId) }

    override suspend fun getEpisodeMemos(animeId: Long): Map<Long, String> =
        handler.awaitList { memosQueries.getEpisodeMemosByAnimeId(animeId) }
            .associate { it.episode_id to it.memo }

    override suspend fun setEpisodeMemos(animeId: Long, memos: Map<Long, String>) {
        if (memos.isEmpty()) return
        handler.await(inTransaction = true) {
            memos.forEach { (episodeId, memo) ->
                if (memo.isEmptyMemo()) {
                    memosQueries.deleteEpisodeMemo(episodeId)
                } else {
                    memosQueries.setEpisodeMemo(episodeId, animeId, memo)
                }
            }
        }
    }

    private fun String.isEmptyMemo() = isBlank() || filterNot(Char::isWhitespace) == "{}"
}
// ANK <--
