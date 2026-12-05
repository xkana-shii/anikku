package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.animesource.AnimeSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Test

// ANK -->
class LoadableSourceTest {

    private fun source(id: Long = 42, name: String = "Source", lang: String = "en") = mockk<AnimeSource> {
        every { this@mockk.id } returns id
        every { this@mockk.name } returns name
        every { this@mockk.lang } returns lang
    }

    @Test
    fun `a valid source is kept`() {
        loadableSource(source(), "pkg")!!.let { Triple(it.id, it.lang, it.name) } shouldBe Triple(42L, "en", "Source")
    }

    @Test
    fun `invalid metadata and failing or unlinkable sources are left out`() {
        loadableSource(source(id = 0), "pkg") shouldBe null
        loadableSource(source(name = " "), "pkg") shouldBe null
        loadableSource(mockk<AnimeSource> { every { id } throws IllegalStateException() }, "pkg") shouldBe null
        loadableSource(mockk<AnimeSource> { every { id } throws AbstractMethodError() }, "pkg") shouldBe null
    }

    @Test
    fun `cancellation is not swallowed`() {
        shouldThrow<CancellationException> {
            loadableSource(mockk<AnimeSource> { every { id } throws CancellationException() }, "pkg")
        }
    }
}
// ANK <--
