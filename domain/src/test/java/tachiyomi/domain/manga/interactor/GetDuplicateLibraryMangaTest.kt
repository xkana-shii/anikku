package tachiyomi.domain.manga.interactor

import io.kotest.matchers.collections.shouldBeEmpty
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository

class GetDuplicateLibraryMangaTest {

    private val repository = mockk<MangaRepository>()
    private val interactor = GetDuplicateLibraryManga(repository)

    private fun manga(title: String): Manga = mockk {
        every { id } returns 1L
        every { this@mockk.title } returns title
    }

    @Test
    fun `blank titles never query the library`() = runBlocking<Unit> {
        listOf("", "   ", "\t").forEach { title ->
            interactor(manga(title)).shouldBeEmpty()
        }

        coVerify(exactly = 0) { repository.getDuplicateLibraryManga(any(), any()) }
    }

    @Test
    fun `titles are matched in lowercase`() = runBlocking<Unit> {
        coEvery { repository.getDuplicateLibraryManga(1L, "frieren") } returns emptyList()

        interactor(manga("Frieren")).shouldBeEmpty()

        coVerify(exactly = 1) { repository.getDuplicateLibraryManga(1L, "frieren") }
    }
}
