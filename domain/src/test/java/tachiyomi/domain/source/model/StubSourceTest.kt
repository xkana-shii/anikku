package tachiyomi.domain.source.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class StubSourceTest {

    @Test
    fun `a stub restored without a language shows its name, one without a name its id`() {
        StubSource(id = 42, lang = "en", name = "Source").toString() shouldBe "Source (EN)"
        StubSource(id = 42, lang = "", name = "Source").toString() shouldBe "Source"
        StubSource(id = 42, lang = "en", name = "").toString() shouldBe "42"
    }
}
// ANK <--
