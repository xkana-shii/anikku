package eu.kanade.tachiyomi.data.track.myanimelist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.text.SimpleDateFormat
import java.util.Locale

class MALDateTest {

    private fun formatted(epoch: Long?): String? {
        return epoch?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(it) }
    }

    @Test
    fun `full date is parsed`() {
        formatted(parseMalDate("2024-05-17")) shouldBe "2024-05-17"
    }

    @Test
    fun `date without a day resolves to the first of the month`() {
        formatted(parseMalDate("2024-05")) shouldBe "2024-05-01"
    }

    @Test
    fun `date with only a year resolves to the first of January`() {
        formatted(parseMalDate("2024")) shouldBe "2024-01-01"
    }

    @Test
    fun `malformed dates are rejected`() {
        parseMalDate("") shouldBe null
        parseMalDate("not-a-date") shouldBe null
        parseMalDate("2024-13-01") shouldBe null
    }
}
