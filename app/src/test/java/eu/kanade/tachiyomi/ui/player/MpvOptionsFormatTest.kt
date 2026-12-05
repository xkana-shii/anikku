package eu.kanade.tachiyomi.ui.player

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class MpvOptionsFormatTest {

    @Test
    fun `plain values are written as they are`() {
        PlayerMediaHolder.formatMpvOptions(listOf("sid" to "no", "aid" to "no")) shouldBe "sid=no,aid=no"
    }

    @Test
    fun `values the list syntax would eat are length escaped`() {
        val value = "a,\"b c"
        PlayerMediaHolder.formatMpvOptions(listOf("referrer" to value)) shouldBe
            "referrer=%${value.toByteArray().size}%$value"
    }

    @Test
    fun `unusable option names are dropped`() {
        PlayerMediaHolder.formatMpvOptions(listOf("-bad" to "1", "good" to "2")) shouldBe "good=2"
    }
}
// ANK <--
