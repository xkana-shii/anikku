package eu.kanade.tachiyomi.data.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

// ANK -->
class FilteredDownloadPolicyTest {

    // Bit values of the episode flags: bookmarked only, and not fillers
    private val showBookmarkedOnly = Manga.EPISODE_SHOW_BOOKMARKED
    private val hideFillers = Manga.EPISODE_SHOW_NOT_FILLERMARKED

    private fun entry(flags: Long = 0, favorite: Boolean = true) =
        Manga.create().copy(id = 1, source = 100, favorite = favorite, chapterFlags = flags)

    private fun episode(id: Long, bookmark: Boolean = false, filler: Boolean = false, scanlator: String? = null) =
        Chapter.create().copy(id = id, mangaId = 1, name = "E$id", url = "/$id", bookmark = bookmark, fillermark = filler, scanlator = scanlator)

    private val episodes = listOf(
        episode(1),
        episode(2, bookmark = true),
        episode(3, filler = true),
        episode(4, scanlator = "Bad subs"),
        episode(5, scanlator = "Good subs"),
    )

    private fun hidden(manga: Manga, keepBookmarked: Boolean = true, downloaded: Set<Long> = episodes.map { it.id }.toSet()) =
        FilteredDownloadPolicy.hiddenDownloadedChapters(episodes, manga, setOf("Bad subs"), downloaded, keepBookmarked)
            .map { it.id }

    @Test
    fun `excluded fansubs hide their downloads, other filters off`() {
        hidden(entry()) shouldBe listOf(4L)
    }

    @Test
    fun `bookmark and filler filters hide downloads, but kept bookmarks are never deleted`() {
        hidden(entry(showBookmarkedOnly)) shouldBe listOf(1L, 3L, 4L, 5L)
        hidden(entry(hideFillers)) shouldBe listOf(3L, 4L)
    }

    @Test
    fun `nothing outside the library, not downloaded, or protected by a bookmark`() {
        hidden(entry(favorite = false)) shouldBe emptyList()
        hidden(entry(), downloaded = setOf(1, 2)) shouldBe emptyList()
        val bookmarkedFromBadSubs = listOf(episode(6, bookmark = true, scanlator = "Bad subs"))
        FilteredDownloadPolicy.hiddenDownloadedChapters(bookmarkedFromBadSubs, entry(), setOf("Bad subs"), setOf(6), true) shouldBe
            emptyList()
        FilteredDownloadPolicy.hiddenDownloadedChapters(bookmarkedFromBadSubs, entry(), setOf("Bad subs"), setOf(6), false)
            .map { it.id } shouldBe listOf(6L)
    }

    @Test
    fun `an episode sharing its folder name with a kept one is not deleted, ignoring case`() {
        val names = { chapter: Chapter -> listOf(chapter.name) }
        val toDelete = listOf(episode(1), episode(2).copy(name = "Shared"))
        val kept = listOf(episode(3).copy(name = "shared"))

        FilteredDownloadDeletionGuard.safeToDelete(toDelete, kept, names).map { it.id } shouldBe listOf(1L)
    }
}
// ANK <--
