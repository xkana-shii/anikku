package eu.kanade.tachiyomi.data.sync.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.IOException

// ANK -->
class SyncYomiHeadersTest {

    @Test
    fun `extra headers are read as name and value, empty items skipped`() {
        parseExtraHeaders("CF-Access-Client-Id: id.access,,  CF-Access-Client-Secret:  s3cr:et  ,") shouldBe listOf(
            "CF-Access-Client-Id" to "id.access",
            "CF-Access-Client-Secret" to "s3cr:et",
        )
        parseExtraHeaders("") shouldBe emptyList()
    }

    @Test
    fun `a header without a name or one that cannot be sent is refused`() {
        parseExtraHeaders("just-a-token") shouldBe null
        parseExtraHeaders(": value") shouldBe null
        parseExtraHeaders("X-Key: to\u0000ken") shouldBe null
    }

    @Test
    fun `only a connection failure that did not run out of memory is retried`() {
        IOException("reset").isConnectivityFailure() shouldBe true
        IOException("Not enough memory", OutOfMemoryError()).isConnectivityFailure() shouldBe false
        IllegalStateException("bad answer").isConnectivityFailure() shouldBe false
    }

    @Test
    fun `an extra header may not replace one the client sets`() {
        reservedExtraHeader(listOf("CF-Access-Client-Id" to "id")) shouldBe null
        reservedExtraHeader(listOf("CF-Access-Client-Id" to "id", "x-api-token" to "other")) shouldBe "x-api-token"
        reservedExtraHeader(listOf("X-Sync-Known-Fields" to "manga=1")) shouldBe "X-Sync-Known-Fields"
        reservedExtraHeader(listOf("Content-Encoding" to "gzip")) shouldBe "Content-Encoding"
    }
}
