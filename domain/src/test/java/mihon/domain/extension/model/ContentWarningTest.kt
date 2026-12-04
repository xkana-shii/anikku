package mihon.domain.extension.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class ContentWarningTest {

    @Test
    fun `older extensions without the newer key keep using the nsfw flag`() {
        ContentWarning.fromMetadata(null, nsfw = 1) shouldBe ContentWarning.NSFW
        ContentWarning.fromMetadata(null, nsfw = 0) shouldBe ContentWarning.SAFE
    }

    @Test
    fun `the newer key wins, as yuzono extensions publish it`() {
        // yuzono writes nsfw=1 for both mixed and NSFW extensions
        ContentWarning.fromMetadata(1, nsfw = 1) shouldBe ContentWarning.MIXED
        ContentWarning.fromMetadata(2, nsfw = 1) shouldBe ContentWarning.NSFW
        ContentWarning.fromMetadata(0, nsfw = 0) shouldBe ContentWarning.SAFE
    }
}
// ANK <--
