package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.data.download.OrphanedDownloadScanner.Kind
import eu.kanade.tachiyomi.data.download.OrphanedDownloadScanner.OrphanedDownload
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

// ANK -->
class OrphanedDownloadsTest {

    private fun episode(name: String, scanlator: String? = null, bookmark: Boolean = false) =
        Chapter.create().copy(name = name, scanlator = scanlator, bookmark = bookmark)

    private val names = { name: String, scanlator: String? -> listOf(if (scanlator == null) name else "${scanlator}_$name") }

    @Test
    fun `a removed episode keeps its files while a survivor uses the same name, ignoring case`() {
        val reachable = OrphanedDownloads.reachableFileNames(listOf(episode("Episode 1"), episode("Ep 2", "Subs")), names)

        OrphanedDownloads.orphaned(listOf("episode 1", "Subs_Ep 2", "Episode 3", null), { it }, reachable) shouldBe
            listOf("Episode 3")
    }

    @Test
    fun `bookmarked episodes keep their files unless bookmarked removal is on`() {
        val removed = listOf(episode("a"), episode("b", bookmark = true))

        OrphanedDownloads.removableChapters(removed, removeBookmarkedChapters = false).map { it.name } shouldBe listOf("a")
        OrphanedDownloads.removableChapters(removed, removeBookmarkedChapters = true).map { it.name } shouldBe
            listOf("a", "b")
        OrphanedDownloads.shouldRun(enabled = false, removed) shouldBe false
        OrphanedDownloads.shouldRun(enabled = true, emptyList()) shouldBe false
    }

    @Test
    fun `a stopped scan stays stopped and never publishes its late result`(): Unit = runBlocking {
        val release = CompletableDeferred<Unit>()
        val result = listOf(OrphanedDownload("src/entry", 10, Kind.ENTRY, mockk()))
        val scanner = mockk<OrphanedDownloadScanner> {
            coEvery { scan(any()) } coAnswers {
                release.await()
                result
            }
        }
        val manager = OrphanedDownloadScanManager(scanner)

        manager.start()
        manager.state.value.shouldBeInstanceOf<OrphanedDownloadScanManager.State.Running>()
        manager.cancel()
        release.complete(Unit)
        manager.state.value shouldBe OrphanedDownloadScanManager.State.Stopped

        val second = CompletableDeferred<Unit>()
        coEvery { scanner.scan(any()) } coAnswers {
            second.await()
            result
        }
        manager.start()
        second.complete(Unit)
        withTimeout(5_000) {
            while (manager.state.value !is OrphanedDownloadScanManager.State.Ready) kotlinx.coroutines.delay(10)
        }
        manager.removeFromResults(setOf("src/entry"))
        manager.state.value shouldBe OrphanedDownloadScanManager.State.Ready(emptyList())
    }
}
// ANK <--
